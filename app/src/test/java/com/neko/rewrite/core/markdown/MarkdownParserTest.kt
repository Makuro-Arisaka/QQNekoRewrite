package com.neko.rewrite.core.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun `parses headings, lists, quotes, thematic break, paragraphs, and closed Persona code block`() {
        val md = """
            # 人设方案

            这是一段包含 **加粗**、*斜体*、~~删去~~、`行内代码` 和 [文档](https://example.com) 的说明。

            > 注意事项：保持短句风格

            - 特点一
            - 特点二

            1. 第一步
            2. 第二步

            ---

            ```Persona
            name: 测试人设
            ---
            发信人身份：测试人设正文内容超过二十个字。
            ```
        """.trimIndent()

        val blocks = MarkdownParser.parseBlocks(md)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertEquals(1, (blocks[0] as MarkdownBlock.Heading).level)
        assertTrue(blocks[1] is MarkdownBlock.Paragraph)
        assertTrue(blocks[2] is MarkdownBlock.BlockQuote)
        assertTrue(blocks[3] is MarkdownBlock.BulletList)
        assertEquals(listOf("特点一", "特点二"), (blocks[3] as MarkdownBlock.BulletList).items)
        assertTrue(blocks[4] is MarkdownBlock.OrderedList)
        assertEquals(2, (blocks[4] as MarkdownBlock.OrderedList).items.size)
        assertTrue(blocks[5] is MarkdownBlock.ThematicBreak)
        assertTrue(blocks[6] is MarkdownBlock.CodeBlock)
        val personaBlock = blocks[6] as MarkdownBlock.CodeBlock
        assertEquals("Persona", personaBlock.language)
        assertTrue(personaBlock.isClosed)
        assertTrue(personaBlock.code.contains("name: 测试人设"))
    }

    @Test
    fun `handles unclosed streaming code fence and nested 4-backtick outer fences cleanly`() {
        val streamingMd = "初稿如下：\n\n```Persona\nname: 流式人设\n---\n正在输出"
        val blocks = MarkdownParser.parseBlocks(streamingMd)
        assertEquals(2, blocks.size)
        val codeBlock = blocks[1] as MarkdownBlock.CodeBlock
        assertEquals("Persona", codeBlock.language)
        assertFalse(codeBlock.isClosed)
        assertTrue(codeBlock.code.contains("正在输出"))

        val nestedGuide = """
            ````markdown
            ```Persona
            name: 示例
            ```
            ````
        """.trimIndent()
        val guideBlocks = MarkdownParser.parseBlocks(nestedGuide)
        assertEquals(1, guideBlocks.size)
        val outer = guideBlocks[0] as MarkdownBlock.CodeBlock
        assertTrue(outer.isClosed)
        assertTrue(outer.code.contains("```Persona"))
    }

    @Test
    fun `parses inline styles and falls back safely on incomplete streaming delimiters`() {
        val segments = MarkdownParser.parseInline("请用 **傲娇** 口吻并保留 `code_1` 和 **未闭合部分")
        assertTrue(segments.any { it is InlineSegment.Bold })
        assertTrue(segments.any { it is InlineSegment.InlineCode && it.code == "code_1" })
        val lastPlain = segments.last() as InlineSegment.Plain
        assertTrue(lastPlain.text.contains("**未闭合部分"))
    }
}
