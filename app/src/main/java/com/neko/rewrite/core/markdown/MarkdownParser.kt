package com.neko.rewrite.core.markdown

/**
 * Lightweight, streaming-safe pure Kotlin Markdown parser covering common chat formatting:
 * headings, fenced code blocks (supporting nested fence lengths and unclosed streams),
 * blockquotes, unordered/ordered lists, thematic breaks, and inline styling.
 */
object MarkdownParser {

    private val HEADING_REGEX = Regex("""^\s{0,3}(#{1,4})\s+(.+?)\s*#*\s*$""")
    private val FENCE_OPEN_REGEX = Regex("""^\s{0,3}(`{3,}|~{3,})(.*)$""")
    private val THEMATIC_BREAK_REGEX = Regex("""^\s{0,3}([-*_])(?:\s*\1){2,}\s*$""")
    private val BULLET_REGEX = Regex("""^\s{0,3}[-*+]\s+(.*)$""")
    private val ORDERED_REGEX = Regex("""^\s{0,3}(\d{1,4})[.)]\s+(.*)$""")
    private val QUOTE_REGEX = Regex("""^\s{0,3}>\s?(.*)$""")

    fun parseBlocks(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()

        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').lines()
        val blocks = mutableListOf<MarkdownBlock>()
        var index = 0

        while (index < lines.size) {
            val line = lines[index]
            if (line.isBlank()) {
                index++
                continue
            }

            // 1. Fenced code block (supports ``` / ~~~~ and unclosed streaming blocks)
            val fenceMatch = FENCE_OPEN_REGEX.matchEntire(line)
            if (fenceMatch != null) {
                val fenceToken = fenceMatch.groupValues[1]
                val fenceChar = fenceToken.first()
                val fenceLen = fenceToken.length
                val info = fenceMatch.groupValues[2].trim()
                val language = info.split(Regex("""\s+""")).firstOrNull().orEmpty()

                val codeLines = mutableListOf<String>()
                var closed = false
                index++
                while (index < lines.size) {
                    val candidate = lines[index]
                    if (isClosingFence(candidate, fenceChar, fenceLen)) {
                        closed = true
                        index++
                        break
                    }
                    codeLines += candidate
                    index++
                }
                blocks += MarkdownBlock.CodeBlock(
                    language = language,
                    code = codeLines.joinToString("\n"),
                    isClosed = closed
                )
                continue
            }

            // 2. Thematic break (---, ***, ___)
            if (THEMATIC_BREAK_REGEX.matches(line)) {
                blocks += MarkdownBlock.ThematicBreak
                index++
                continue
            }

            // 3. Heading (# .. ####)
            val headingMatch = HEADING_REGEX.matchEntire(line)
            if (headingMatch != null) {
                blocks += MarkdownBlock.Heading(
                    level = headingMatch.groupValues[1].length,
                    text = headingMatch.groupValues[2].trim()
                )
                index++
                continue
            }

            // 4. BlockQuote (> ...)
            if (QUOTE_REGEX.matches(line)) {
                val quoteLines = mutableListOf<String>()
                while (index < lines.size) {
                    val match = QUOTE_REGEX.matchEntire(lines[index]) ?: break
                    quoteLines += match.groupValues[1]
                    index++
                }
                blocks += MarkdownBlock.BlockQuote(quoteLines.joinToString("\n").trimEnd())
                continue
            }

            // 5. Unordered bullet list (- / * / +)
            if (BULLET_REGEX.matches(line)) {
                val items = mutableListOf<String>()
                while (index < lines.size) {
                    val match = BULLET_REGEX.matchEntire(lines[index]) ?: break
                    items += match.groupValues[1].trimEnd()
                    index++
                }
                blocks += MarkdownBlock.BulletList(items)
                continue
            }

            // 6. Ordered list (1. / 1) ...)
            if (ORDERED_REGEX.matches(line)) {
                val items = mutableListOf<OrderedListItem>()
                while (index < lines.size) {
                    val match = ORDERED_REGEX.matchEntire(lines[index]) ?: break
                    val number = match.groupValues[1].toIntOrNull() ?: (items.size + 1)
                    items += OrderedListItem(number = number, text = match.groupValues[2].trimEnd())
                    index++
                }
                blocks += MarkdownBlock.OrderedList(items)
                continue
            }

            // 7. Paragraph: consume until blank line or next block opener
            val paragraphLines = mutableListOf<String>()
            while (index < lines.size) {
                val current = lines[index]
                if (current.isBlank()) break
                if (paragraphLines.isNotEmpty() && isBlockOpener(current)) break
                paragraphLines += current.trimEnd()
                index++
            }
            if (paragraphLines.isNotEmpty()) {
                blocks += MarkdownBlock.Paragraph(paragraphLines.joinToString("\n"))
            }
        }

        return blocks
    }

    fun parseInline(text: String): List<InlineSegment> {
        if (text.isEmpty()) return emptyList()
        return parseInlineRecursive(text, depth = 0)
    }

    private fun parseInlineRecursive(text: String, depth: Int): List<InlineSegment> {
        if (text.isEmpty()) return emptyList()
        if (depth >= MAX_INLINE_DEPTH) return listOf(InlineSegment.Plain(text))

        val result = mutableListOf<InlineSegment>()
        val plainBuffer = StringBuilder()
        var index = 0

        fun flushPlain() {
            if (plainBuffer.isNotEmpty()) {
                result += InlineSegment.Plain(plainBuffer.toString())
                plainBuffer.clear()
            }
        }

        while (index < text.length) {
            val ch = text[index]

            // Backslash escape for punctuation
            if (ch == '\\' && index + 1 < text.length && text[index + 1] in ESCAPABLE_CHARS) {
                plainBuffer.append(text[index + 1])
                index += 2
                continue
            }

            // Inline code `...`
            if (ch == '`') {
                val close = text.indexOf('`', startIndex = index + 1)
                if (close > index + 1 && '\n' !in text.substring(index + 1, close)) {
                    flushPlain()
                    result += InlineSegment.InlineCode(text.substring(index + 1, close))
                    index = close + 1
                    continue
                }
            }

            // Markdown link [label](url)
            if (ch == '[') {
                val parsedLink = tryParseLink(text, index)
                if (parsedLink != null) {
                    flushPlain()
                    result += InlineSegment.Link(label = parsedLink.label, url = parsedLink.url)
                    index = parsedLink.nextIndex
                    continue
                }
            }

            // Bold **...** or __...__
            if ((ch == '*' && text.startsWith("**", index)) || (ch == '_' && text.startsWith("__", index))) {
                val delimiter = text.substring(index, index + 2)
                val close = findClosingDelimiter(text, startIndex = index + 2, delimiter = delimiter)
                if (close > index + 2) {
                    flushPlain()
                    val inner = text.substring(index + 2, close)
                    result += InlineSegment.Bold(parseInlineRecursive(inner, depth + 1))
                    index = close + 2
                    continue
                }
            }

            // Strikethrough ~~...~~
            if (ch == '~' && text.startsWith("~~", index)) {
                val close = findClosingDelimiter(text, startIndex = index + 2, delimiter = "~~")
                if (close > index + 2) {
                    flushPlain()
                    val inner = text.substring(index + 2, close)
                    result += InlineSegment.Strike(parseInlineRecursive(inner, depth + 1))
                    index = close + 2
                    continue
                }
            }

            // Italic *...* (single asterisk only; skips double ** and snake_case underscores)
            if (ch == '*' && !text.startsWith("**", index)) {
                val close = findSingleAsteriskClose(text, startIndex = index + 1)
                if (close > index + 1) {
                    flushPlain()
                    val inner = text.substring(index + 1, close)
                    result += InlineSegment.Italic(parseInlineRecursive(inner, depth + 1))
                    index = close + 1
                    continue
                }
            }

            plainBuffer.append(ch)
            index++
        }

        flushPlain()
        return mergeAdjacentPlain(result)
    }

    private fun isClosingFence(line: String, fenceChar: Char, minLength: Int): Boolean {
        val trimmed = line.trim()
        if (trimmed.length < minLength) return false
        return trimmed.all { it == fenceChar }
    }

    private fun isBlockOpener(line: String): Boolean {
        return FENCE_OPEN_REGEX.matches(line) ||
            THEMATIC_BREAK_REGEX.matches(line) ||
            HEADING_REGEX.matches(line) ||
            QUOTE_REGEX.matches(line) ||
            BULLET_REGEX.matches(line) ||
            ORDERED_REGEX.matches(line)
    }

    private data class ParsedLink(val label: String, val url: String, val nextIndex: Int)

    private fun tryParseLink(text: String, openBracketIndex: Int): ParsedLink? {
        val closeBracket = text.indexOf(']', startIndex = openBracketIndex + 1)
        if (closeBracket <= openBracketIndex + 1) return null
        if (closeBracket + 1 >= text.length || text[closeBracket + 1] != '(') return null

        val closeParen = text.indexOf(')', startIndex = closeBracket + 2)
        if (closeParen <= closeBracket + 2) return null

        val label = text.substring(openBracketIndex + 1, closeBracket)
        val url = text.substring(closeBracket + 2, closeParen).trim()
        if ('\n' in label || '\n' in url || url.contains(' ')) return null
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }
        return ParsedLink(label = label, url = url, nextIndex = closeParen + 1)
    }

    private fun findClosingDelimiter(text: String, startIndex: Int, delimiter: String): Int {
        var pos = startIndex
        while (pos <= text.length - delimiter.length) {
            if (text[pos] == '\\') {
                pos += 2
                continue
            }
            if (text.startsWith(delimiter, pos)) {
                return pos
            }
            pos++
        }
        return -1
    }

    private fun findSingleAsteriskClose(text: String, startIndex: Int): Int {
        var pos = startIndex
        while (pos < text.length) {
            if (text[pos] == '\\') {
                pos += 2
                continue
            }
            if (text[pos] == '*') {
                val prevIsStar = pos > 0 && text[pos - 1] == '*'
                val nextIsStar = pos + 1 < text.length && text[pos + 1] == '*'
                if (!prevIsStar && !nextIsStar) {
                    return pos
                }
            }
            pos++
        }
        return -1
    }

    private fun mergeAdjacentPlain(segments: List<InlineSegment>): List<InlineSegment> {
        if (segments.size <= 1) return segments
        val merged = mutableListOf<InlineSegment>()
        for (segment in segments) {
            val prev = merged.lastOrNull()
            if (prev is InlineSegment.Plain && segment is InlineSegment.Plain) {
                merged[merged.lastIndex] = InlineSegment.Plain(prev.text + segment.text)
            } else {
                merged += segment
            }
        }
        return merged
    }

    private const val MAX_INLINE_DEPTH = 4
    private val ESCAPABLE_CHARS = setOf('\\', '`', '*', '_', '~', '[', ']')
}
