package com.neko.rewrite.hook

import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.core.model.RewriteOutcome
import com.neko.rewrite.core.pipeline.EscapeRule
import com.neko.rewrite.core.pipeline.RewriteGuard
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import java.lang.reflect.Member
import java.lang.reflect.Method

/**
 * Hooks NTQQ message-sending entrypoints and executes the v2 rewrite pipeline:
 *
 * 1. `config.enabled` guard
 * 2. [ReentryGuard] (prevents double-interception on overloaded `sendMsg` delegation, Fixes P1-2)
 * 3. [MsgElementExtractor] (extracts plain text `atType == 0`, preserving `@mentions`, Fixes P1-1)
 * 4. [EscapeRule] on leading segment (handles `//` before API key check, in-place without blocking)
 * 5. `config.canRewrite` guard
 * 6. Cache fast-path (when `dispatcher.pendingCount() == 0` and all segments hit LRU cache)
 * 7. Ordered async takeover via [AsyncReplayDispatcher] (FIFO capacity 16, Fixes P1-8)
 */
object SendMsgHook {

    private const val TAG = "SendMsgHook"

    private data class HookTarget(
        val className: String,
        val methodName: String,
        val label: String
    )

    private val HOOK_TARGETS = listOf(
        HookTarget(
            className = "com.tencent.qqnt.kernel.api.impl.MsgService",
            methodName = "sendMsg",
            label = "MsgService.sendMsg"
        ),
        HookTarget(
            className = "com.tencent.qqnt.kernel.api.IMsgService",
            methodName = "sendMsg",
            label = "IMsgService.sendMsg"
        ),
        HookTarget(
            className = "com.tencent.qqnt.kernel.nativeinterface.IKernelMsgService\$CppProxy",
            methodName = "addSendMsg",
            label = "IKernelMsgService\$CppProxy.addSendMsg"
        )
    )

    private val reentryGuard: ReentryGuard = ReentryGuard.DEFAULT

    internal val dispatcher: AsyncReplayDispatcher = AsyncReplayDispatcher(
        queueCapacity = AsyncReplayDispatcher.DEFAULT_QUEUE_CAPACITY,
        reentryGuard = reentryGuard,
        logger = HookLogger
    )

    /**
     * Installs the first matching tier from the 3-tier NTQQ `sendMsg` fallback list.
     */
    fun install(classLoader: ClassLoader) {
        for (target in HOOK_TARGETS) {
            if (tryHookTarget(classLoader, target)) {
                HookLogger.info(TAG, "已成功安装消息发送 Hook: ${target.label}(*)")
                return
            }
        }
        HookLogger.error(TAG, "三级消息发送 Hook 点均未能安装，请检查宿主 QQ 版本兼容性")
    }

    private fun tryHookTarget(classLoader: ClassLoader, target: HookTarget): Boolean {
        return try {
            val clazz = XposedHelpers.findClass(target.className, classLoader)
            val unhooks = XposedBridge.hookAllMethods(
                clazz,
                target.methodName,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val isTopLevel = reentryGuard.enter()
                        if (!isTopLevel) {
                            return
                        }
                        try {
                            handleBeforeSendMsg(param, target.label)
                        } catch (t: Throwable) {
                            HookLogger.error(TAG, "onBeforeSendMsg 处理异常 [${target.label}]", t)
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        reentryGuard.exit()
                    }
                }
            )
            if (unhooks.isNullOrEmpty()) {
                HookLogger.warn(TAG, "${target.className}#${target.methodName} 未找到可 Hook 的方法")
                false
            } else {
                HookLogger.debug(TAG, "${target.label} 已挂载 ${unhooks.size} 个重载方法")
                true
            }
        } catch (t: Throwable) {
            HookLogger.warn(
                TAG,
                "尝试挂载 ${target.className}#${target.methodName} 未命中: ${t.javaClass.simpleName}: ${t.message}"
            )
            false
        }
    }

    private fun handleBeforeSendMsg(param: XC_MethodHook.MethodHookParam, hookName: String) {
        val configSnapshot = HookRuntime.config
        if (!configSnapshot.enabled) return

        val segments = MsgElementExtractor.extractRewritableSegments(param.args)
        if (segments.isEmpty()) return

        // Step 4: Evaluate "//" escape prefix on leading segment BEFORE API key check
        val leading = segments.first()
        when (val decision = EscapeRule.evaluate(leading.content)) {
            is EscapeRule.Decision.StripAndSkip -> {
                MsgElementExtractor.writeContent(leading.textElement, decision.strippedText)
                HookLogger.info(TAG, "// 前缀跳过改写 [$hookName]: ${decision.strippedText.take(50)}")
                if (configSnapshot.showToast) {
                    HookRuntime.showSkipToast(decision.strippedText)
                }
                return
            }

            EscapeRule.Decision.KeepRawAndSkip -> {
                HookLogger.info(TAG, "// 前缀无后续正文，保持原文发送 [$hookName]")
                return
            }

            EscapeRule.Decision.Normal -> Unit
        }

        // Step 5: Verify API key & endpoint readiness, and bypass non-verbal/pure-URL messages
        if (!configSnapshot.canRewrite) return
        if (segments.all { RewriteGuard.shouldSkipRewrite(it.content) }) {
            HookLogger.debug(TAG, "纯链接/数字/符号消息，跳过 AI 改写 [$hookName]")
            return
        }

        val rewriteService = HookRuntime.rewriteService

        // Step 6: Cache fast-path (ONLY when async queue has 0 pending/in-flight messages!)
        if (dispatcher.pendingCount() == 0) {
            val cachedResults = ArrayList<Pair<MsgElementExtractor.TextSegment, String>>(segments.size)
            var allResolved = true
            var anyRewritten = false
            for (segment in segments) {
                if (RewriteGuard.shouldSkipRewrite(segment.content)) {
                    cachedResults.add(segment to segment.content)
                    continue
                }
                val cached = rewriteService.peekCache(segment.content, configSnapshot)
                if (cached == null) {
                    allResolved = false
                    break
                }
                val formatted = preserveLeadingSpace(segment.content, cached)
                if (formatted != segment.content) anyRewritten = true
                cachedResults.add(segment to formatted)
            }

            if (allResolved && cachedResults.isNotEmpty()) {
                if (anyRewritten) {
                    for ((segment, rewritten) in cachedResults) {
                        if (rewritten != segment.content) {
                            MsgElementExtractor.writeContent(segment.textElement, rewritten)
                        }
                    }
                    val originalJoined = segments.joinToString(" ") { it.content.trim() }
                    val rewrittenJoined = cachedResults.joinToString(" ") { it.second.trim() }
                    HookLogger.info(TAG, "命中缓存快速通道 [$hookName]: ${rewrittenJoined.take(60)}")
                    if (configSnapshot.showToast) {
                        HookRuntime.showRewriteToast(originalJoined, rewrittenJoined)
                    }
                }
                return
            }
        }

        // Step 7: Ordered Async Takeover (for void-returning methods when asyncRewrite is enabled)
        val hookedMethod = param.method
        val javaMethod = hookedMethod as? Method
        if (configSnapshot.asyncRewrite && javaMethod != null && javaMethod.returnType == Void.TYPE) {
            val targetMethod: Member = hookedMethod
            val receiver: Any? = param.thisObject
            val argsSnapshot: Array<Any?> = param.args?.copyOf() ?: emptyArray()

            // Suppress original method on QQ send thread; AsyncReplayDispatcher replays in finally
            param.setResult(null)

            dispatcher.dispatch(
                method = targetMethod,
                receiver = receiver,
                argsSnapshot = argsSnapshot,
                hookName = hookName
            ) {
                rewriteSegmentsInPlace(segments, configSnapshot, mode = "异步")
            }
        } else {
            if (configSnapshot.asyncRewrite && javaMethod != null && javaMethod.returnType != Void.TYPE) {
                HookLogger.debug(
                    TAG,
                    "${javaMethod.name} 返回类型为 ${javaMethod.returnType.simpleName}，退回同步原地改写"
                )
            }
            rewriteSegmentsInPlace(segments, configSnapshot, mode = "同步")
        }
    }

    private fun rewriteSegmentsInPlace(
        segments: List<MsgElementExtractor.TextSegment>,
        config: ModuleConfig,
        mode: String
    ) {
        val service = HookRuntime.rewriteService
        val outcomes = try {
            service.rewriteBatch(
                segments = segments.map { it.content },
                config = config,
                timeoutMs = config.rewriteTimeoutMs
            )
        } catch (t: Throwable) {
            HookLogger.error(TAG, "改写调用异常 [$mode]", t)
            emptyList()
        }

        val originals = ArrayList<String>(segments.size)
        val finals = ArrayList<String>(segments.size)
        var anyRewritten = false

        segments.forEachIndexed { index, segment ->
            originals.add(segment.content.trim())
            val outcome = outcomes.getOrNull(index)
            val rawFinal = outcome?.finalText?.ifBlank { segment.content } ?: segment.content
            val finalContent = if (outcome is RewriteOutcome.Rewritten) {
                preserveLeadingSpace(segment.content, rawFinal)
            } else {
                rawFinal
            }

            if (finalContent != segment.content) {
                MsgElementExtractor.writeContent(segment.textElement, finalContent)
            }
            finals.add(finalContent.trim())

            if (outcome is RewriteOutcome.Rewritten && finalContent != segment.content) {
                anyRewritten = true
            }
        }

        val originalSummary = originals.joinToString(" ")
        val finalSummary = finals.joinToString(" ")

        if (anyRewritten) {
            HookLogger.info(TAG, "改写成功 [$mode]: ${finalSummary.take(60)}")
            if (config.showToast) {
                HookRuntime.showRewriteToast(originalSummary, finalSummary)
            }
        } else {
            HookLogger.warn(TAG, "改写未生效，已回退原文发送 [$mode]")
            if (config.showToast) {
                HookRuntime.showFallbackToast(originalSummary)
            }
        }
    }

    /**
     * When a plain-text segment follows an `@mention` element in NTQQ, it typically starts
     * with a leading `' '` separator (e.g. `" 晚上吃饭吗"`). Preserving leading spaces if the
     * LLM stripped them keeps `@张三 晚上吃饭吗喵~` visually separated.
     */
    internal fun preserveLeadingSpace(original: String, rewritten: String): String {
        if (original.startsWith(' ') && !rewritten.startsWith(' ')) {
            val prefix = original.takeWhile { it == ' ' }
            return prefix + rewritten
        }
        return rewritten
    }
}
