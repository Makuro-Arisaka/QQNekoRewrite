package com.neko.rewrite.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThinkStreamSplitterTest {

    @Test
    fun `splits think tag across arbitrary chunk boundaries cleanly`() {
        val splitter = ThinkStreamSplitter()
        splitter.appendContent("<thi")
        splitter.appendContent("nk>先思考一下")
        assertTrue(splitter.snapshot().isThinking)
        assertEquals("", splitter.snapshot().visibleContent)

        splitter.appendContent("结构</thi")
        splitter.appendContent("nk>\n\n# 正式回复\n< 保留比较符号")
        splitter.finish()

        val finalSnap = splitter.snapshot()
        assertFalse(finalSnap.isThinking)
        assertEquals("先思考一下结构", finalSnap.reasoning)
        assertEquals("# 正式回复\n< 保留比较符号", finalSnap.visibleContent)
    }

    @Test
    fun `supports separate reasoning_content deltas directly`() {
        val splitter = ThinkStreamSplitter()
        splitter.appendReasoning("第一步分析 ")
        splitter.appendReasoning("第二步结论")
        assertTrue(splitter.snapshot().isThinking)

        splitter.appendContent("```Persona\nname: 测试\n```")
        splitter.finish()

        val snap = splitter.snapshot()
        assertEquals("第一步分析 第二步结论", snap.reasoning)
        assertTrue(snap.visibleContent.startsWith("```Persona"))
        assertFalse(snap.isThinking)
    }
}
