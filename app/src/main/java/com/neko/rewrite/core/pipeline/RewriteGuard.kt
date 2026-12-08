package com.neko.rewrite.core.pipeline

/**
 * Lightweight pre-filter and post-sanitizer guarding LLM rewrites against:
 * 1. Wasting tokens or corrupting pure URLs / numeric verification codes / punctuation-only texts.
 * 2. Leaked `<think>...</think>` reasoning blocks, XML wrapper tags, unwanted outer quote pairs, or meta prefixes.
 * 3. URL suffix gluing (e.g. `https://example.com喵~`), which breaks clickable links in QQ.
 */
object RewriteGuard {

    private val PURE_URL_REGEX = Regex("""^(https?://\S+)(\s+https?://\S+)*$""", RegexOption.IGNORE_CASE)
    private val URL_TOKEN_REGEX = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]+""", RegexOption.IGNORE_CASE)
    private val VERBAL_CHAR_REGEX = Regex("""[\p{IsHan}A-Za-z]""")

    private val THINK_BLOCK_REGEX = Regex("""<think>[\s\S]*?</think>""", RegexOption.IGNORE_CASE)
    private val UNCLOSED_THINK_REGEX = Regex("""<think>[\s\S]*$""", RegexOption.IGNORE_CASE)
    private val WRAPPER_TAG_REGEX = Regex("""</?(?:source_msg|seg(?:\s+id=["']?\d+["']?)?)>""", RegexOption.IGNORE_CASE)
    private val META_PREFIX_REGEX = Regex("""^(?:改写如下|改写结果|改写后|输出)[:：]\s*""")

    private val QUOTE_PAIRS = listOf(
        '"' to '"',
        '“' to '”',
        '\'' to '\'',
        '‘' to '’',
        '「' to '」',
        '『' to '』'
    )

    /**
     * Returns `true` when [text] should bypass AI rewriting and be sent as-is:
     * - blank text
     * - pure URL(s)
     * - texts containing no CJK ideographs or ASCII letters (e.g. numeric OTPs, amounts, punctuation, emojis)
     */
    fun shouldSkipRewrite(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return true
        if (PURE_URL_REGEX.matches(trimmed)) return true
        if (!VERBAL_CHAR_REGEX.containsMatchIn(trimmed)) return true
        return false
    }

    /**
     * Cleans LLM output while preserving original intent and link boundaries.
     */
    fun sanitize(original: String, rawRewritten: String): String {
        var result = rawRewritten
            .replace(THINK_BLOCK_REGEX, "")
            .replace(UNCLOSED_THINK_REGEX, "")
            .replace(WRAPPER_TAG_REGEX, "")
            .trim()

        if (result.isEmpty()) return original

        result = META_PREFIX_REGEX.replaceFirst(result, "").trim()
        result = stripUnwantedOuterQuotes(original.trim(), result)
        result = preserveUrlBoundaries(original, result)

        return result.ifBlank { original }
    }

    private fun stripUnwantedOuterQuotes(originalTrimmed: String, text: String): String {
        if (text.length < 2) return text
        for ((open, close) in QUOTE_PAIRS) {
            if (text.first() == open && text.last() == close) {
                val originalHadPair = originalTrimmed.length >= 2 &&
                    originalTrimmed.first() == open &&
                    originalTrimmed.last() == close
                if (!originalHadPair) {
                    return text.substring(1, text.length - 1).trim()
                }
            }
        }
        return text
    }

    private fun preserveUrlBoundaries(original: String, text: String): String {
        val urls = URL_TOKEN_REGEX.findAll(original).map { it.value }.distinct().toList()
        if (urls.isEmpty()) return text

        var updated = text
        for (url in urls) {
            var searchFrom = 0
            while (true) {
                val idx = updated.indexOf(url, startIndex = searchFrom)
                if (idx < 0) break
                val endIdx = idx + url.length
                if (endIdx < updated.length) {
                    val nextChar = updated[endIdx]
                    if (!nextChar.isWhitespace() && nextChar !in ALLOWED_URL_TRAILERS) {
                        updated = updated.substring(0, endIdx) + " " + updated.substring(endIdx)
                        searchFrom = endIdx + 1
                        continue
                    }
                }
                searchFrom = endIdx
            }
        }
        return updated
    }

    private val ALLOWED_URL_TRAILERS = setOf('.', ',', '!', '?', ';', ':', ')', ']')
}
