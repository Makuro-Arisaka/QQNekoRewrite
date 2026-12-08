package com.neko.rewrite.core.persona

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonaBlockParserTest {

    @Test
    fun `parses valid Persona Spec v1 block cleanly`() {
        val raw = """
            name: "傲娇大小姐"
            description: 嘴硬心软、爱使唤人的二次元少女
            tags: 傲娇, 大小姐，反差萌, 傲娇
            spec: 1
            ---
            发信人身份：嘴硬心软、自尊心很高的二次元傲娇大小姐（自称“本小姐”）。
            语气特点：矜持中带着别扭关心，短句直白。

            改写参考（草稿 → 发出）：
            - 今晚几点开会？ → 哼，今晚到底几点开会呀？快点告诉本小姐！
        """.trimIndent()

        val result = PersonaBlockParser.parse(raw)
        assertTrue(result is PersonaParseResult.Valid)
        val persona = (result as PersonaParseResult.Valid).persona
        assertEquals("傲娇大小姐", persona.name)
        assertEquals("嘴硬心软、爱使唤人的二次元少女", persona.description)
        assertEquals(listOf("傲娇", "大小姐", "反差萌"), persona.tags)
        assertEquals("1", persona.specVersion)
        assertTrue(persona.prompt.startsWith("发信人身份："))
        assertTrue(persona.warnings.isEmpty())
    }

    @Test
    fun `supports full-width colon, desc alias, CRLF, and emits soft warnings when missing examples`() {
        val raw = "name： 「毒舌损友」\r\ndesc： 嘴毒心软\r\n---\r\n发信人身份：说话带刺但极其护短的好友，擅长简短锐评。"
        val result = PersonaBlockParser.parse(raw)
        assertTrue(result is PersonaParseResult.Valid)
        val persona = (result as PersonaParseResult.Valid).persona
        assertEquals("毒舌损友", persona.name)
        assertEquals("嘴毒心软", persona.description)
        assertTrue(PersonaWarning.MISSING_EXAMPLES in persona.warnings)
    }

    @Test
    fun `rejects missing separator or missing name while preserving usable fallbackPrompt`() {
        val missingName = """
            description: 没有名字的块
            ---
            发信人身份：这是一段足够长且原本可以当作人设使用的详细描述文本。
        """.trimIndent()
        val r1 = PersonaBlockParser.parse(missingName)
        assertTrue(r1 is PersonaParseResult.Invalid)
        val inv1 = r1 as PersonaParseResult.Invalid
        assertTrue(inv1.errors.any { it.contains("name") })
        assertNotNull(inv1.fallbackPrompt)
        assertTrue(inv1.fallbackPrompt!!.startsWith("发信人身份："))

        val missingSeparator = "发信人身份：这是一段忘了写分隔线和头部的完整人设描述文本，一共超过二十个字。"
        val r2 = PersonaBlockParser.parse(missingSeparator)
        assertTrue(r2 is PersonaParseResult.Invalid)
        val inv2 = r2 as PersonaParseResult.Invalid
        assertTrue(inv2.errors.any { it.contains("---") })
        assertEquals(missingSeparator, inv2.fallbackPrompt)
    }

    @Test
    fun `rejects nested backtick code fence inside body and warns on protocol leaks`() {
        val nestedFence = """
            name: 非法嵌套
            ---
            发信人身份：测试人物描述超过二十个字然后意外写了代码块
            ```
            nested
            ```
        """.trimIndent()
        val rFence = PersonaBlockParser.parse(nestedFence)
        assertTrue(rFence is PersonaParseResult.Invalid)
        assertNull((rFence as PersonaParseResult.Invalid).fallbackPrompt)

        val leaked = """
            name: 泄露天机
            ---
            发信人身份：总是在句尾加喵的猫娘，请勿保留 <source_msg> 标签！
            改写参考（草稿 → 发出）：
            - 你好 → 你好喵
        """.trimIndent()
        val rLeak = PersonaBlockParser.parse(leaked)
        assertTrue(rLeak is PersonaParseResult.Valid)
        assertTrue(
            PersonaWarning.CONTAINS_PROTOCOL_LEAK in (rLeak as PersonaParseResult.Valid).persona.warnings
        )
    }
}
