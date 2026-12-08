package com.neko.rewrite.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RewriteCacheTest {

    @Test
    fun `lru eviction removes least recently used entry when exceeding maxEntries`() {
        val cache = RewriteCache(maxEntries = 3)

        cache.put("text1", "喵1", "prompt", "model")
        cache.put("text2", "喵2", "prompt", "model")
        cache.put("text3", "喵3", "prompt", "model")
        assertEquals(3, cache.size())

        // Touch text1 so text2 becomes the least recently used entry
        assertEquals("喵1", cache.get("text1", "prompt", "model"))

        // Adding text4 should evict text2
        cache.put("text4", "喵4", "prompt", "model")

        assertEquals(3, cache.size())
        assertEquals("喵1", cache.get("text1", "prompt", "model"))
        assertNull(cache.get("text2", "prompt", "model"))
        assertEquals("喵3", cache.get("text3", "prompt", "model"))
        assertEquals("喵4", cache.get("text4", "prompt", "model"))
    }

    @Test
    fun `keys are isolated across model prompt and original text`() {
        val cache = RewriteCache(maxEntries = 10)

        cache.put("你好", "你好喵~", "promptA", "deepseek-chat")
        cache.put("你好", "你好nyan~", "promptB", "deepseek-chat")
        cache.put("你好", "你好呀喵!", "promptA", "gpt-4o-mini")
        cache.put("再见", "再见喵~", "promptA", "deepseek-chat")

        assertEquals(4, cache.size())
        assertEquals("你好喵~", cache.get("你好", "promptA", "deepseek-chat"))
        assertEquals("你好nyan~", cache.get("你好", "promptB", "deepseek-chat"))
        assertEquals("你好呀喵!", cache.get("你好", "promptA", "gpt-4o-mini"))
        assertEquals("再见喵~", cache.get("再见", "promptA", "deepseek-chat"))

        assertNotEquals(
            cache.buildKey("a", "b", "c"),
            cache.buildKey("a", "b", "d")
        )
        assertNotEquals(
            cache.buildKey("a", "b", "c"),
            cache.buildKey("a", "x", "c")
        )
        assertNotEquals(
            cache.buildKey("a", "b", "c"),
            cache.buildKey("x", "b", "c")
        )
    }

    @Test
    fun `blank rewritten value is ignored and clear resets cache`() {
        val cache = RewriteCache(maxEntries = 5)
        cache.put("hello", "   ", "prompt", "model")
        assertEquals(0, cache.size())
        assertNull(cache.get("hello", "prompt", "model"))

        cache.put("hello", "hello喵", "prompt", "model")
        assertEquals(1, cache.size())

        cache.clear()
        assertEquals(0, cache.size())
        assertNull(cache.get("hello", "prompt", "model"))
    }

    @Test
    fun `non-positive maxEntries disables caching safely`() {
        val cache = RewriteCache(maxEntries = 0)
        cache.put("hello", "hello喵", "prompt", "model")
        assertEquals(0, cache.size())
        assertNull(cache.get("hello", "prompt", "model"))
    }
}
