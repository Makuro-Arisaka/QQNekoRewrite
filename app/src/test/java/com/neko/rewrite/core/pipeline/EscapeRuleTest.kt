package com.neko.rewrite.core.pipeline

import org.junit.Assert.assertEquals
import org.junit.Test

class EscapeRuleTest {

    @Test
    fun `double slash directly before text strips prefix`() {
        val result = EscapeRule.evaluate("//hello")
        assertEquals(EscapeRule.Decision.StripAndSkip("hello"), result)
    }

    @Test
    fun `double slash followed by spaces trims leading whitespace`() {
        val result = EscapeRule.evaluate("// hello")
        assertEquals(EscapeRule.Decision.StripAndSkip("hello"), result)
    }

    @Test
    fun `double slash preserves internal and trailing content after trimStart`() {
        val result = EscapeRule.evaluate("//   hello world  ")
        assertEquals(EscapeRule.Decision.StripAndSkip("hello world  "), result)
    }

    @Test
    fun `double slash with only whitespace keeps raw and skips`() {
        assertEquals(EscapeRule.Decision.KeepRawAndSkip, EscapeRule.evaluate("//   "))
        assertEquals(EscapeRule.Decision.KeepRawAndSkip, EscapeRule.evaluate("//"))
        assertEquals(EscapeRule.Decision.KeepRawAndSkip, EscapeRule.evaluate("//\t\n "))
    }

    @Test
    fun `normal text without leading double slash returns Normal`() {
        assertEquals(EscapeRule.Decision.Normal, EscapeRule.evaluate("normal text"))
        assertEquals(EscapeRule.Decision.Normal, EscapeRule.evaluate(""))
        assertEquals(EscapeRule.Decision.Normal, EscapeRule.evaluate("/single slash"))
        assertEquals(EscapeRule.Decision.Normal, EscapeRule.evaluate(" //leading space"))
        assertEquals(EscapeRule.Decision.Normal, EscapeRule.evaluate("hello // world"))
    }
}
