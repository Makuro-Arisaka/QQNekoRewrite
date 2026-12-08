package com.neko.rewrite.core.ai

import com.neko.rewrite.core.logging.NekoLogger
import com.neko.rewrite.core.logging.NoOpLogger
import com.neko.rewrite.core.model.ErrorKind
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.core.model.RewriteOutcome
import com.neko.rewrite.core.pipeline.RewriteGuard
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class AiRewriteService(
    private val aiClient: AiClient = AiClient(),
    val cache: RewriteCache = RewriteCache(),
    private val logger: NekoLogger = NoOpLogger
) {
    private val inFlight = ConcurrentHashMap<String, InFlightCall>()

    private class InFlightCall {
        private val latch = CountDownLatch(1)
        private val outcomeRef = AtomicReference<RewriteOutcome?>(null)

        fun complete(outcome: RewriteOutcome) {
            if (outcomeRef.compareAndSet(null, outcome)) {
                latch.countDown()
            }
        }

        fun completeFallback(
            originalText: String,
            kind: ErrorKind = ErrorKind.UNKNOWN,
            error: String = "在途改写请求未正常完成"
        ) {
            complete(
                RewriteOutcome.Fallback(
                    finalText = originalText,
                    kind = kind,
                    error = error
                )
            )
        }

        fun await(originalText: String, timeoutMs: Int): RewriteOutcome {
            val startNanos = System.nanoTime()
            val waitMs = if (timeoutMs > 0) timeoutMs.toLong() else DEFAULT_WAIT_MS
            return try {
                val finished = latch.await(waitMs, TimeUnit.MILLISECONDS)
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
                if (!finished) {
                    return RewriteOutcome.Fallback(
                        finalText = originalText,
                        kind = ErrorKind.TIMEOUT,
                        error = "等待在途改写超时 (${waitMs}ms)",
                        elapsedMs = elapsedMs
                    )
                }
                when (val shared = outcomeRef.get()) {
                    is RewriteOutcome.Rewritten -> shared.copy(
                        fromCache = false,
                        deduplicated = true,
                        elapsedMs = elapsedMs
                    )
                    is RewriteOutcome.Unchanged -> shared.copy(finalText = originalText)
                    is RewriteOutcome.Fallback -> shared.copy(
                        finalText = originalText,
                        elapsedMs = elapsedMs
                    )
                    null -> RewriteOutcome.Fallback(
                        finalText = originalText,
                        kind = ErrorKind.UNKNOWN,
                        error = "并发合并结果为空",
                        elapsedMs = elapsedMs
                    )
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
                RewriteOutcome.Fallback(
                    finalText = originalText,
                    kind = ErrorKind.TIMEOUT,
                    error = "等待在途改写被中断",
                    elapsedMs = elapsedMs
                )
            }
        }
    }

    fun peekCache(originalText: String, config: ModuleConfig): String? {
        if (originalText.isBlank()) return null
        val effectiveModel = config.model.trim()
        if (effectiveModel.isEmpty()) return null
        return cache.get(originalText, config.systemPrompt, effectiveModel)
    }

    fun rewrite(
        originalText: String,
        config: ModuleConfig,
        timeoutMs: Int = config.rewriteTimeoutMs
    ): RewriteOutcome {
        if (originalText.isBlank()) {
            return RewriteOutcome.Unchanged(originalText, "blank_text")
        }
        if (RewriteGuard.shouldSkipRewrite(originalText)) {
            return RewriteOutcome.Unchanged(originalText, "filtered_non_verbal_or_url")
        }
        if (!config.enabled) {
            return RewriteOutcome.Unchanged(originalText, "module_disabled")
        }
        if (config.apiKey.isBlank()) {
            return RewriteOutcome.Fallback(
                finalText = originalText,
                kind = ErrorKind.INVALID_INPUT,
                error = "API Key 为空"
            )
        }
        if (config.apiEndpoint.isBlank()) {
            return RewriteOutcome.Fallback(
                finalText = originalText,
                kind = ErrorKind.INVALID_INPUT,
                error = "API 端点为空"
            )
        }

        val effectiveModel = config.model.trim()
        if (effectiveModel.isBlank()) {
            return RewriteOutcome.Fallback(
                finalText = originalText,
                kind = ErrorKind.INVALID_INPUT,
                error = "模型名称为空"
            )
        }
        val key = cache.buildKey(originalText, config.systemPrompt, effectiveModel)

        cache.getByKey(key)?.let { cached ->
            logger.debug(TAG, "改写缓存命中")
            return RewriteOutcome.Rewritten(
                finalText = cached,
                fromCache = true,
                deduplicated = false,
                elapsedMs = 0L
            )
        }

        val newCall = InFlightCall()
        val existing = inFlight.putIfAbsent(key, newCall)
        if (existing != null) {
            logger.debug(TAG, "复用在途相同改写请求")
            return existing.await(originalText, timeoutMs)
        }

        return try {
            // Re-check cache after claiming in-flight slot in case a previous call just completed
            cache.getByKey(key)?.let { cached ->
                val hit = RewriteOutcome.Rewritten(
                    finalText = cached,
                    fromCache = true,
                    deduplicated = false,
                    elapsedMs = 0L
                )
                newCall.complete(hit)
                return hit
            }

            val startNanos = System.nanoTime()
            val callResult = aiClient.requestRewrite(originalText, config, timeoutMs)
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)

            val outcome = when (callResult) {
                is AiClient.ChatCallResult.Success -> {
                    val rewritten = RewriteGuard.sanitize(originalText, callResult.content)
                    when {
                        rewritten.isBlank() -> RewriteOutcome.Fallback(
                            finalText = originalText,
                            kind = ErrorKind.PARSE,
                            error = "AI 返回内容为空",
                            elapsedMs = elapsedMs
                        )
                        rewritten == originalText -> RewriteOutcome.Unchanged(
                            finalText = originalText,
                            reason = "identical_to_original"
                        )
                        else -> {
                            cache.putByKey(key, rewritten)
                            logger.debug(TAG, "改写结果已缓存 (当前条目=${cache.size()})")
                            RewriteOutcome.Rewritten(
                                finalText = rewritten,
                                fromCache = false,
                                deduplicated = false,
                                elapsedMs = elapsedMs
                            )
                        }
                    }
                }
                is AiClient.ChatCallResult.Failure -> {
                    RewriteOutcome.Fallback(
                        finalText = originalText,
                        kind = callResult.kind,
                        error = callResult.message,
                        elapsedMs = elapsedMs
                    )
                }
            }

            newCall.complete(outcome)
            outcome
        } finally {
            inFlight.remove(key, newCall)
            newCall.completeFallback(originalText)
        }
    }

    /**
     * Rewrites multiple plain-text segments from a single message (e.g. text split by emojis)
     * in one coherent API request, falling back cleanly to per-segment [rewrite] if tag parsing fails.
     */
    fun rewriteBatch(
        segments: List<String>,
        config: ModuleConfig,
        timeoutMs: Int = config.rewriteTimeoutMs
    ): List<RewriteOutcome> {
        if (segments.isEmpty()) return emptyList()
        if (segments.size == 1) {
            return listOf(rewrite(segments[0], config, timeoutMs))
        }
        if (!config.enabled) {
            return segments.map { RewriteOutcome.Unchanged(it, "module_disabled") }
        }
        if (config.apiKey.isBlank() || config.apiEndpoint.isBlank()) {
            return segments.map { rewrite(it, config, timeoutMs) }
        }

        val effectiveModel = config.model.trim()
        if (effectiveModel.isBlank()) {
            return segments.map {
                RewriteOutcome.Fallback(it, ErrorKind.INVALID_INPUT, "模型名称为空")
            }
        }
        val preResolved = segments.map { text ->
            when {
                text.isBlank() -> RewriteOutcome.Unchanged(text, "blank_text")
                RewriteGuard.shouldSkipRewrite(text) -> RewriteOutcome.Unchanged(text, "filtered_non_verbal_or_url")
                else -> cache.get(text, config.systemPrompt, effectiveModel)?.let { cached ->
                    RewriteOutcome.Rewritten(finalText = cached, fromCache = true)
                }
            }
        }
        if (preResolved.all { it != null }) {
            return preResolved.map { it!! }
        }

        val startNanos = System.nanoTime()
        val batchCall = aiClient.requestMultiSegmentRewrite(segments, config, timeoutMs)
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)

        if (batchCall is AiClient.ChatCallResult.Success) {
            val parsed = PromptBuilder.parseMultiSegmentResponse(batchCall.content, segments.size)
            if (parsed != null) {
                return segments.mapIndexed { index, original ->
                    preResolved[index]?.let { return@mapIndexed it }
                    val cleaned = RewriteGuard.sanitize(original, parsed[index])
                    if (cleaned.isBlank() || cleaned == original) {
                        RewriteOutcome.Unchanged(original, "identical_to_original")
                    } else {
                        cache.put(original, cleaned, config.systemPrompt, effectiveModel)
                        RewriteOutcome.Rewritten(
                            finalText = cleaned,
                            fromCache = false,
                            deduplicated = false,
                            elapsedMs = elapsedMs
                        )
                    }
                }
            }
            logger.warn(TAG, "多段改写标签解析失败，回退逐段改写")
        } else if (batchCall is AiClient.ChatCallResult.Failure) {
            logger.warn(TAG, "多段改写请求失败 (${batchCall.kind})，回退逐段改写")
        }

        return segments.map { rewrite(it, config, timeoutMs) }
    }

    companion object {
        private const val TAG = "AiRewriteService"
        private const val DEFAULT_WAIT_MS = 20_000L
    }
}
