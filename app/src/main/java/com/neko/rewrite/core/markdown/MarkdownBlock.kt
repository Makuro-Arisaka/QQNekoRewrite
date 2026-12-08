package com.neko.rewrite.core.markdown

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class CodeBlock(
        val language: String,
        val code: String,
        val isClosed: Boolean
    ) : MarkdownBlock

    data class BlockQuote(val text: String) : MarkdownBlock
    data class BulletList(val items: List<String>) : MarkdownBlock
    data class OrderedList(val items: List<OrderedListItem>) : MarkdownBlock
    data object ThematicBreak : MarkdownBlock
}

data class OrderedListItem(
    val number: Int,
    val text: String
)

sealed interface InlineSegment {
    data class Plain(val text: String) : InlineSegment
    data class Bold(val children: List<InlineSegment>) : InlineSegment
    data class Italic(val children: List<InlineSegment>) : InlineSegment
    data class Strike(val children: List<InlineSegment>) : InlineSegment
    data class InlineCode(val code: String) : InlineSegment
    data class Link(val label: String, val url: String) : InlineSegment
}
