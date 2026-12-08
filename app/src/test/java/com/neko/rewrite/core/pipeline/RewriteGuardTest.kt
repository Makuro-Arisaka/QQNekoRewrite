package com.neko.rewrite.core.pipeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RewriteGuardTest {

    @Test
    fun `shouldSkipRewrite bypasses blank, pure URLs, numbers, and symbols`() {
        assertTrue(RewriteGuard.shouldSkipRewrite(""))
        assertTrue(RewriteGuard.shouldSkipRewrite("   "))
        assertTrue(RewriteGuard.shouldSkipRewrite("https://github.com/Makuro-Arisaka/QQNekoRewrite"))
        assertTrue(RewriteGuard.shouldSkipRewrite("http://example.com/a https://example.com/b"))
        assertTrue(RewriteGuard.shouldSkipRewrite("482910"))
        assertTrue(RewriteGuard.shouldSkipRewrite("123.45"))
        assertTrue(RewriteGuard.shouldSkipRewrite("???"))
        assertTrue(RewriteGuard.shouldSkipRewrite("🎉👍"))

        assertFalse(RewriteGuard.shouldSkipRewrite("看这个 https://example.com"))
        assertFalse(RewriteGuard.shouldSkipRewrite("ok"))
        assertFalse(RewriteGuard.shouldSkipRewrite("验证码 482910"))
    }

    @Test
    fun `sanitize strips leaked tags, meta prefix, and unwanted outer quotes`() {
        assertEquals(
            "今晚一起吃饭喵~",
            RewriteGuard.sanitize("今晚一起吃饭", """<source_msg>“今晚一起吃饭喵~”</source_msg>""")
        )
        assertEquals(
            "好的喵~",
            RewriteGuard.sanitize("好的", """改写如下："好的喵~"""")
        )
        assertEquals(
            "「保留原本引号」喵~",
            RewriteGuard.sanitize("「保留原本引号」", "「保留原本引号」喵~")
        )
    }

    @Test
    fun `sanitize inserts space after URL when LLM glues suffix directly to URL`() {
        val original = "快看 https://example.com/path?a=1"
        val raw = "快看 https://example.com/path?a=1喵~"
        assertEquals(
            "快看 https://example.com/path?a=1 喵~",
            RewriteGuard.sanitize(original, raw)
        )
    }

    @Test
    fun `sanitize strips closed and unclosed think blocks cleanly`() {
        val rawWithThink = "<think>首先分析一下用户想问啥...</think>\n明天会下雨吗喵~"
        assertEquals("明天会下雨吗喵~", RewriteGuard.sanitize("明天会下雨吗", rawWithThink))

        val truncatedThinkOnly = "<think>思考了一半被截断了"
        assertEquals("明天会下雨吗", RewriteGuard.sanitize("明天会下雨吗", truncatedThinkOnly))
    }
}
