package com.neko.rewrite.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptBuilderTest {

    @Test
    fun `buildMessages embeds user persona under protocol shell and isolates original text`() {
        val messages = PromptBuilder.buildMessages("自定义雌小鬼人设", "明天会下雨吗？")
        assertEquals(2, messages.size)
        assertEquals("system", messages[0].role)
        assertEquals("user", messages[1].role)

        assertTrue(messages[0].content.contains("发信人语气润色器"))
        assertTrue(messages[0].content.contains("自定义雌小鬼人设"))
        assertFalse(messages[1].content.contains("猫娘"))
        assertTrue(messages[1].content.contains("消息草稿"))
        assertTrue(messages[1].content.contains("<source_msg>\n明天会下雨吗？\n</source_msg>"))
    }

    @Test
    fun `buildMessages falls back to DEFAULT_PROMPT when systemPrompt is blank`() {
        val messages = PromptBuilder.buildMessages("   ", "你好")
        assertTrue(messages[0].content.contains("猫娘"))
    }

    @Test
    fun `buildMultiSegmentMessages and parseMultiSegmentResponse roundtrip cleanly`() {
        val messages = PromptBuilder.buildMultiSegmentMessages("猫娘人设", listOf("今天好累", "不想上班"))
        assertTrue(messages[0].content.contains("多段文本格式要求"))
        assertTrue(messages[1].content.contains("""<seg id="0">今天好累</seg>"""))
        assertTrue(messages[1].content.contains("""<seg id="1">不想上班</seg>"""))

        val parsed = PromptBuilder.parseMultiSegmentResponse(
            """<seg id="0">今天好累喵~</seg><seg id="1">不想上班的说...</seg>""",
            expectedCount = 2
        )
        assertEquals(listOf("今天好累喵~", "不想上班的说..."), parsed)
    }

    @Test
    fun `parseMultiSegmentResponse returns null on missing or duplicate segment ids`() {
        assertNull(PromptBuilder.parseMultiSegmentResponse("""<seg id="0">only one</seg>""", 2))
        assertNull(
            PromptBuilder.parseMultiSegmentResponse(
                """<seg id="0">a</seg><seg id="0">b</seg><seg id="1">c</seg>""",
                2
            )
        )
        assertNull(PromptBuilder.parseMultiSegmentResponse("plain text without tags", 2))
    }
}
