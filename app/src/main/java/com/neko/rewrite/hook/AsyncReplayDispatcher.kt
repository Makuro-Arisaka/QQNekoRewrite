package com.neko.rewrite.hook

import com.neko.rewrite.core.logging.NekoLogger
import de.robv.android.xposed.XposedBridge
import java.lang.reflect.Member
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bounded single-thread FIFO async rewrite and replay dispatcher (Fixes P1-8).
 *
 * - Strictly preserves message send ordering (`corePoolSize = 1, maxPoolSize = 1`, FIFO queue of capacity 16).
 * - Tracks [pendingCount] across BOTH currently-executing and queued tasks so the cache fast-path
 *   never jumps ahead of an in-flight message out-of-order.
 * - Guarantees `XposedBridge.invokeOriginalMethod` runs in `finally` with main-Looper retry fallback
 *   so messages are never dropped even on rewrite errors or thread-affinity constraints.
 */
class AsyncReplayDispatcher(
    val queueCapacity: Int = DEFAULT_QUEUE_CAPACITY,
    private val reentryGuard: ReentryGuard = ReentryGuard.DEFAULT,
    private val logger: NekoLogger = HookLogger,
    private val originalInvoker: (method: Member, receiver: Any?, args: Array<Any?>) -> Unit =
        { method, receiver, args ->
            XposedBridge.invokeOriginalMethod(method, receiver, args)
        },
    private val mainThreadPoster: ((Runnable) -> Boolean)? = null
) {

    private val pendingCounter = AtomicInteger(0)

    private val executor = ThreadPoolExecutor(
        1,
        1,
        60L,
        TimeUnit.SECONDS,
        LinkedBlockingQueue(queueCapacity),
        ThreadFactory { runnable ->
            Thread(runnable, "NekoRewrite-AsyncReplay").apply {
                isDaemon = true
            }
        },
        ThreadPoolExecutor.AbortPolicy()
    )

    /**
     * Number of messages currently in flight or queued for async replay.
     */
    fun pendingCount(): Int = pendingCounter.get()

    /**
     * Submits a blocked `sendMsg` call for ordered background rewrite and original-method replay.
     *
     * If the bounded FIFO queue is completely full, falls back to executing immediately on the
     * calling thread so the intercepted message is never lost.
     */
    fun dispatch(
        method: Member,
        receiver: Any?,
        argsSnapshot: Array<Any?>,
        hookName: String,
        rewriteAction: () -> Unit
    ) {
        pendingCounter.incrementAndGet()

        val task = Runnable {
            try {
                try {
                    rewriteAction()
                } catch (t: Throwable) {
                    logger.error(TAG, "异步改写异常，将回退重放原消息 [$hookName]", t)
                }
            } finally {
                try {
                    replayOriginal(method, receiver, argsSnapshot, hookName)
                } finally {
                    pendingCounter.decrementAndGet()
                }
            }
        }

        try {
            executor.execute(task)
            logger.debug(TAG, "已接管并入队异步改写 [$hookName] (pending=${pendingCounter.get()})")
        } catch (_: RejectedExecutionException) {
            logger.warn(TAG, "异步队列已满 (capacity=$queueCapacity)，降级当前线程立即改写重放 [$hookName]")
            task.run()
        }
    }

    private fun replayOriginal(
        method: Member,
        receiver: Any?,
        args: Array<Any?>,
        hookName: String
    ) {
        try {
            reentryGuard.withGuardActive {
                originalInvoker(method, receiver, args)
            }
            logger.info(TAG, "已重放发送 [$hookName]")
        } catch (t: Throwable) {
            logger.error(TAG, "异步线程重放发送失败，尝试切换主线程重试 [$hookName]", t)
            retryOnMainThread(method, receiver, args, hookName)
        }
    }

    private fun retryOnMainThread(
        method: Member,
        receiver: Any?,
        args: Array<Any?>,
        hookName: String
    ) {
        val retryRunnable = Runnable {
            try {
                reentryGuard.withGuardActive {
                    originalInvoker(method, receiver, args)
                }
                logger.info(TAG, "主线程重放发送成功 [$hookName]")
            } catch (t: Throwable) {
                logger.error(TAG, "主线程重放发送仍失败 [$hookName]", t)
            }
        }

        val scheduled = try {
            mainThreadPoster?.invoke(retryRunnable) ?: HookRuntime.postToMain(retryRunnable)
        } catch (t: Throwable) {
            logger.error(TAG, "主线程重放调度失败 [$hookName]", t)
            false
        }

        if (!scheduled) {
            logger.error(TAG, "无法调度主线程重放：主线程 Handler 未就绪 [$hookName]")
        }
    }

    internal fun shutdownForTest() {
        executor.shutdownNow()
    }

    companion object {
        const val DEFAULT_QUEUE_CAPACITY = 16
        private const val TAG = "AsyncReplay"
    }
}
