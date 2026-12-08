package com.neko.rewrite.core.ai

/**
 * Separates reasoning tokens (`reasoning_content` or inline `<think>...</think>` tags split across
 * arbitrary SSE chunk boundaries) from user-visible Markdown response content.
 */
class ThinkStreamSplitter {

    data class Snapshot(
        val reasoning: String,
        val visibleContent: String,
        val isThinking: Boolean
    )

    private val reasoningBuffer = StringBuilder()
    private val visibleBuffer = StringBuilder()
    private val pendingTag = StringBuilder()

    private var insideThinkTag = false
    private var trimNextVisibleLeadingNewlines = false

    fun appendReasoning(delta: String) {
        if (delta.isEmpty()) return
        reasoningBuffer.append(delta)
    }

    fun appendContent(delta: String) {
        if (delta.isEmpty()) return
        for (ch in delta) {
            processChar(ch)
        }
    }

    fun finish() {
        if (pendingTag.isNotEmpty()) {
            flushPendingTag()
        }
        insideThinkTag = false
    }

    fun snapshot(): Snapshot {
        return Snapshot(
            reasoning = reasoningBuffer.toString().trim(),
            visibleContent = visibleBuffer.toString(),
            isThinking = insideThinkTag || (reasoningBuffer.isNotEmpty() && visibleBuffer.isEmpty())
        )
    }

    private fun processChar(ch: Char) {
        if (pendingTag.isNotEmpty()) {
            val candidate = pendingTag.toString() + ch
            val expectedTag = if (insideThinkTag) CLOSE_TAG else OPEN_TAG
            if (expectedTag.startsWith(candidate, ignoreCase = true)) {
                pendingTag.append(ch)
                if (pendingTag.length == expectedTag.length) {
                    pendingTag.clear()
                    insideThinkTag = !insideThinkTag
                    if (!insideThinkTag && visibleBuffer.isEmpty()) {
                        trimNextVisibleLeadingNewlines = true
                    }
                }
                return
            } else {
                flushPendingTag()
                // Re-process current char outside pending state in case it starts a tag ('<')
                if (ch == '<') {
                    pendingTag.append(ch)
                    return
                }
            }
        } else if (ch == '<') {
            pendingTag.append(ch)
            return
        }

        appendToActiveBuffer(ch)
    }

    private fun flushPendingTag() {
        val text = pendingTag.toString()
        pendingTag.clear()
        for (c in text) {
            appendToActiveBuffer(c)
        }
    }

    private fun appendToActiveBuffer(ch: Char) {
        if (insideThinkTag) {
            reasoningBuffer.append(ch)
        } else {
            if (trimNextVisibleLeadingNewlines) {
                if (ch == '\n' || ch == '\r' || ch == ' ') {
                    return
                }
                trimNextVisibleLeadingNewlines = false
            }
            visibleBuffer.append(ch)
        }
    }

    companion object {
        private const val OPEN_TAG = "<think>"
        private const val CLOSE_TAG = "</think>"
    }
}
