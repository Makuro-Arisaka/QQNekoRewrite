package com.neko.rewrite.core.ai

import com.neko.rewrite.core.model.ErrorKind
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.core.model.RewriteOutcome
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AiRewriteServiceTest {

    private lateinit var server: MockWebServer
    private lateinit var service: AiRewriteService

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        service = AiRewriteService(
            aiClient = AiClient(baseClient = OkHttpClient()),
            cache = RewriteCache(maxEntries = 10)
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testConfig(enabled: Boolean = true): ModuleConfig {
        return ModuleConfig(
            enabled = enabled,
            apiEndpoint = server.url("/v1/chat/completions").toString(),
            apiKey = "sk-test",
            model = "deepseek-chat",
            rewriteTimeoutMs = 5_000,
            systemPrompt = "prompt"
        )
    }

    @Test
    fun `cache hit returns cached result without second network call`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"晚上好喵~"}}]}""")
        )
        val config = testConfig()

        val first = service.rewrite("晚上好", config)
        assertTrue(first is RewriteOutcome.Rewritten)
        first as RewriteOutcome.Rewritten
        assertEquals("晚上好喵~", first.finalText)
        assertFalse(first.fromCache)
        assertFalse(first.deduplicated)
        assertEquals("晚上好喵~", service.peekCache("晚上好", config))

        val second = service.rewrite("晚上好", config)
        assertTrue(second is RewriteOutcome.Rewritten)
        second as RewriteOutcome.Rewritten
        assertEquals("晚上好喵~", second.finalText)
        assertTrue(second.fromCache)
        assertFalse(second.deduplicated)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `five parallel threads trigger only one MockWebServer request via atomic deduplication`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"并发改写喵~"}}]}""")
                .setBodyDelay(250, TimeUnit.MILLISECONDS)
        )

        val config = testConfig()
        val threadCount = 5
        val barrier = CyclicBarrier(threadCount)
        val pool = Executors.newFixedThreadPool(threadCount)

        try {
            val futures = (1..threadCount).map {
                pool.submit(
                    Callable {
                        barrier.await(5, TimeUnit.SECONDS)
                        service.rewrite("并发测试", config)
                    }
                )
            }

            val outcomes = futures.map { it.get(10, TimeUnit.SECONDS) }

            assertEquals(1, server.requestCount)
            assertEquals(threadCount, outcomes.size)
            assertTrue(outcomes.all { it is RewriteOutcome.Rewritten })

            val rewritten = outcomes.map { it as RewriteOutcome.Rewritten }
            assertTrue(rewritten.all { it.finalText == "并发改写喵~" })
            assertEquals(1, rewritten.count { !it.deduplicated && !it.fromCache })
            assertEquals(threadCount - 1, rewritten.count { it.deduplicated && !it.fromCache })
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `error falls back to original text without caching failure`() {
        server.enqueue(MockResponse().setResponseCode(500).setBody("server down"))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"恢复正常喵~"}}]}""")
        )

        val config = testConfig()
        val first = service.rewrite("测试回退", config)
        assertTrue(first is RewriteOutcome.Fallback)
        first as RewriteOutcome.Fallback
        assertEquals("测试回退", first.finalText)
        assertEquals(ErrorKind.SERVER, first.kind)
        assertNull(service.peekCache("测试回退", config))

        val second = service.rewrite("测试回退", config)
        assertTrue(second is RewriteOutcome.Rewritten)
        assertEquals("恢复正常喵~", second.finalText)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `disabled config and identical response return Unchanged and do not cache`() {
        val disabled = service.rewrite("你好", testConfig(enabled = false))
        assertTrue(disabled is RewriteOutcome.Unchanged)
        assertEquals("你好", disabled.finalText)
        assertEquals(0, server.requestCount)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"一模一样"}}]}""")
        )
        val config = testConfig(enabled = true)
        val second = service.rewrite("一模一样", config)
        assertTrue(second is RewriteOutcome.Unchanged)
        assertNull(service.peekCache("一模一样", config))
    }

    @Test
    fun `rewriteBatch rewrites multiple segments in a single request and caches each segment`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """{"choices":[{"message":{"role":"assistant","content":"<seg id=\"0\">今天好累喵~</seg><seg id=\"1\">不想上班的说...</seg>"}}]}"""
                )
        )

        val config = testConfig()
        val outcomes = service.rewriteBatch(listOf("今天好累", "不想上班"), config)

        assertEquals(1, server.requestCount)
        assertEquals(2, outcomes.size)
        assertEquals("今天好累喵~", outcomes[0].finalText)
        assertEquals("不想上班的说...", outcomes[1].finalText)
        assertEquals("今天好累喵~", service.peekCache("今天好累", config))
        assertEquals("不想上班的说...", service.peekCache("不想上班", config))
    }

    @Test
    fun `rewriteBatch falls back to per-segment rewrite when tags are malformed`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"忘了加标签"}}]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"第一段喵~"}}]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"第二段喵~"}}]}""")
        )

        val outcomes = service.rewriteBatch(listOf("第一段", "第二段"), testConfig())
        assertEquals(3, server.requestCount)
        assertEquals(listOf("第一段喵~", "第二段喵~"), outcomes.map { it.finalText })
    }
}
