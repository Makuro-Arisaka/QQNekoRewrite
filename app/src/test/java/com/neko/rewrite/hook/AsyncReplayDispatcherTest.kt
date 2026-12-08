package com.neko.rewrite.hook

import com.neko.rewrite.core.logging.NoOpLogger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Member
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class AsyncReplayDispatcherTest {

    @Suppress("unused")
    private fun dummyTarget(text: String) {}

    private val dummyMember: Member =
        AsyncReplayDispatcherTest::class.java.getDeclaredMethod("dummyTarget", String::class.java)

    @Test
    fun `dispatches tasks in strict FIFO order and tracks pendingCount`() {
        val guard = ReentryGuard()
        val order = Collections.synchronizedList(mutableListOf<String>())
        val allDone = CountDownLatch(3)

        val dispatcher = AsyncReplayDispatcher(
            queueCapacity = 4,
            reentryGuard = guard,
            logger = NoOpLogger,
            originalInvoker = { _, _, args ->
                order.add(args[0] as String)
                allDone.countDown()
            },
            mainThreadPoster = { false }
        )

        try {
            val firstStarted = CountDownLatch(1)
            val releaseFirst = CountDownLatch(1)

            dispatcher.dispatch(dummyMember, this, arrayOf("msg-1"), "test") {
                firstStarted.countDown()
                releaseFirst.await(5, TimeUnit.SECONDS)
            }
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS))

            dispatcher.dispatch(dummyMember, this, arrayOf("msg-2"), "test") {}
            dispatcher.dispatch(dummyMember, this, arrayOf("msg-3"), "test") {}

            assertEquals(3, dispatcher.pendingCount())
            releaseFirst.countDown()

            assertTrue(allDone.await(5, TimeUnit.SECONDS))
            // Wait briefly for pendingCounter.decrementAndGet() after originalInvoker returns
            val deadline = System.currentTimeMillis() + 2000L
            while (dispatcher.pendingCount() > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10)
            }
            assertEquals(0, dispatcher.pendingCount())
            assertEquals(listOf("msg-1", "msg-2", "msg-3"), order)
        } finally {
            dispatcher.shutdownForTest()
        }
    }

    @Test
    fun `replays original method in finally even when rewriteAction throws`() {
        val guard = ReentryGuard()
        val replayed = CountDownLatch(1)
        var guardActiveDuringReplay = false

        val dispatcher = AsyncReplayDispatcher(
            queueCapacity = 4,
            reentryGuard = guard,
            logger = NoOpLogger,
            originalInvoker = { _, _, _ ->
                guardActiveDuringReplay = guard.isEntered
                replayed.countDown()
            },
            mainThreadPoster = { false }
        )

        try {
            dispatcher.dispatch(dummyMember, this, arrayOf("original"), "test") {
                throw IllegalStateException("simulated rewrite error")
            }

            assertTrue(replayed.await(5, TimeUnit.SECONDS))
            assertTrue(guardActiveDuringReplay)
        } finally {
            dispatcher.shutdownForTest()
        }
    }

    @Test
    fun `retries on mainThreadPoster when async replay fails`() {
        val guard = ReentryGuard()
        val attempts = AtomicInteger(0)
        val mainRetryDone = CountDownLatch(1)

        val dispatcher = AsyncReplayDispatcher(
            queueCapacity = 4,
            reentryGuard = guard,
            logger = NoOpLogger,
            originalInvoker = { _, _, _ ->
                if (attempts.incrementAndGet() == 1) {
                    throw IllegalStateException("thread affinity error")
                }
                mainRetryDone.countDown()
            },
            mainThreadPoster = { runnable ->
                Thread(runnable, "fake-main").start()
                true
            }
        )

        try {
            dispatcher.dispatch(dummyMember, this, arrayOf("retry-msg"), "test") {}

            assertTrue(mainRetryDone.await(5, TimeUnit.SECONDS))
            assertEquals(2, attempts.get())
        } finally {
            dispatcher.shutdownForTest()
        }
    }
}
