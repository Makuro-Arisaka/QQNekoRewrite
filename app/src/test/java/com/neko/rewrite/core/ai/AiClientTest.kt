package com.neko.rewrite.core.ai

import com.neko.rewrite.core.model.ChatMessage
import com.neko.rewrite.core.model.ErrorKind
import com.neko.rewrite.core.model.ModelsFetchResult
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.core.model.ProbeResult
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
import java.util.concurrent.TimeUnit

class AiClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: AiClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = AiClient(baseClient = OkHttpClient())
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testConfig(timeoutMs: Int = 5_000): ModuleConfig {
        return ModuleConfig(
            enabled = true,
            apiEndpoint = server.url("/v1/chat/completions").toString(),
            apiKey = "sk-test-secret",
            model = "deepseek-chat",
            rewriteTimeoutMs = timeoutMs,
            systemPrompt = "test prompt"
        )
    }

    @Test
    fun `requestRewrite returns Success on HTTP 200 and sends expected payload`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"  今天也要加油喵~  "}}]}""")
        )

        val result = client.requestRewrite("今天也要加油", testConfig())
        assertTrue(result is AiClient.ChatCallResult.Success)
        assertEquals("今天也要加油喵~", (result as AiClient.ChatCallResult.Success).content)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertEquals("/v1/chat/completions", recorded.path)
        assertEquals("Bearer sk-test-secret", recorded.getHeader("Authorization"))
        val body = recorded.body.readUtf8()
        assertTrue(body.contains(""""model":"deepseek-chat""""))
        assertFalse(body.contains("temperature"))
        assertFalse(body.contains("max_tokens"))
        assertTrue(body.contains("今天也要加油"))
        assertTrue(body.contains("test prompt"))
    }

    @Test
    fun `requestRewrite maps 401 and 403 to AUTH error`() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("unauthorized"))
        val r401 = client.requestRewrite("hi", testConfig())
        assertTrue(r401 is AiClient.ChatCallResult.Failure)
        assertEquals(ErrorKind.AUTH, (r401 as AiClient.ChatCallResult.Failure).kind)

        server.enqueue(MockResponse().setResponseCode(403).setBody("forbidden"))
        val r403 = client.requestRewrite("hi", testConfig())
        assertTrue(r403 is AiClient.ChatCallResult.Failure)
        assertEquals(ErrorKind.AUTH, (r403 as AiClient.ChatCallResult.Failure).kind)
    }

    @Test
    fun `requestRewrite maps 429 to RATE_LIMIT error`() {
        server.enqueue(MockResponse().setResponseCode(429).setBody("too many requests"))
        val result = client.requestRewrite("hi", testConfig())
        assertTrue(result is AiClient.ChatCallResult.Failure)
        assertEquals(ErrorKind.RATE_LIMIT, (result as AiClient.ChatCallResult.Failure).kind)
    }

    @Test
    fun `requestRewrite maps 500 to SERVER error`() {
        server.enqueue(MockResponse().setResponseCode(500).setBody("internal error"))
        val result = client.requestRewrite("hi", testConfig())
        assertTrue(result is AiClient.ChatCallResult.Failure)
        assertEquals(ErrorKind.SERVER, (result as AiClient.ChatCallResult.Failure).kind)
    }

    @Test
    fun `requestRewrite maps 400 and malformed JSON to CLIENT and PARSE`() {
        server.enqueue(MockResponse().setResponseCode(400).setBody("bad model"))
        val r400 = client.requestRewrite("hi", testConfig())
        assertEquals(ErrorKind.CLIENT, (r400 as AiClient.ChatCallResult.Failure).kind)

        server.enqueue(MockResponse().setResponseCode(200).setBody("{not json"))
        val rParse = client.requestRewrite("hi", testConfig())
        assertEquals(ErrorKind.PARSE, (rParse as AiClient.ChatCallResult.Failure).kind)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[]}"""))
        val rEmpty = client.requestRewrite("hi", testConfig())
        assertEquals(ErrorKind.PARSE, (rEmpty as AiClient.ChatCallResult.Failure).kind)
    }

    @Test
    fun `requestRewrite maps delayed response to TIMEOUT`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"too late"}}]}""")
                .setBodyDelay(1_200, TimeUnit.MILLISECONDS)
        )

        val result = client.requestRewrite("hi", testConfig(timeoutMs = 150), timeoutMs = 150)
        assertTrue(result is AiClient.ChatCallResult.Failure)
        assertEquals(ErrorKind.TIMEOUT, (result as AiClient.ChatCallResult.Failure).kind)
    }

    @Test
    fun `requestRewrite validates blank inputs without making network call`() {
        val blankText = client.requestRewrite("   ", testConfig())
        assertEquals(ErrorKind.INVALID_INPUT, (blankText as AiClient.ChatCallResult.Failure).kind)

        val blankKey = client.requestRewrite("hi", testConfig().copy(apiKey = " "))
        assertEquals(ErrorKind.INVALID_INPUT, (blankKey as AiClient.ChatCallResult.Failure).kind)

        val badUrl = client.requestRewrite("hi", testConfig().copy(apiEndpoint = "not-a-url"))
        assertEquals(ErrorKind.INVALID_INPUT, (badUrl as AiClient.ChatCallResult.Failure).kind)

        val blankModel = client.requestRewrite("hi", testConfig().copy(model = "  "))
        assertEquals(ErrorKind.INVALID_INPUT, (blankModel as AiClient.ChatCallResult.Failure).kind)

        assertEquals(0, server.requestCount)
    }

    @Test
    fun `probe handles 200 and error status codes`() {
        val endpoint = server.url("/v1/chat/completions").toString()

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"choices":[]}"""))
        val ok = client.probe(endpoint, "sk-key", "deepseek-chat")
        assertTrue(ok is ProbeResult.Ok)
        assertTrue(ok.isSuccess)
        assertEquals(200, (ok as ProbeResult.Ok).code)

        server.enqueue(MockResponse().setResponseCode(401))
        val auth = client.probe(endpoint, "sk-bad", "deepseek-chat")
        assertTrue(auth is ProbeResult.Failure)
        assertEquals(ErrorKind.AUTH, (auth as ProbeResult.Failure).kind)
    }

    @Test
    fun `deriveModelsUrl resolves chat completions variants and rejects invalid urls`() {
        assertEquals(
            "https://api.deepseek.com/v1/models",
            AiClient.deriveModelsUrl("https://api.deepseek.com/v1/chat/completions")
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            AiClient.deriveModelsUrl("  https://api.openai.com/v1/chat/completions/  ")
        )
        assertEquals(
            "https://open.bigmodel.cn/api/paas/v4/models",
            AiClient.deriveModelsUrl("https://open.bigmodel.cn/api/paas/v4/chat/completions")
        )
        assertNull(AiClient.deriveModelsUrl(""))
        assertNull(AiClient.deriveModelsUrl("https://api.openai.com/v1/responses"))
        assertNull(AiClient.deriveModelsUrl("not-a-url/chat/completions"))
    }

    @Test
    fun `fetchModels requests derived models URL and deduplicates ids`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "data": [
                        {"id": "deepseek-chat"},
                        {"id": "  "},
                        {"id": "deepseek-chat"},
                        {"id": "deepseek-reasoner"}
                      ]
                    }
                    """.trimIndent()
                )
        )

        val endpoint = server.url("/v1/chat/completions").toString()
        val result = client.fetchModels(endpoint, "sk-test")
        assertTrue(result is ModelsFetchResult.Success)
        assertEquals(
            listOf("deepseek-chat", "deepseek-reasoner"),
            (result as ModelsFetchResult.Success).models
        )

        val recorded = server.takeRequest()
        assertEquals("GET", recorded.method)
        assertEquals("/v1/models", recorded.path)
        assertEquals("Bearer sk-test", recorded.getHeader("Authorization"))
    }

    @Test
    fun `fetchModels returns PARSE on empty list and AUTH on 401`() {
        val endpoint = server.url("/v1/chat/completions").toString()

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":[]}"""))
        val emptyResult = client.fetchModels(endpoint, "sk-test")
        assertEquals(ErrorKind.PARSE, (emptyResult as ModelsFetchResult.Failure).kind)

        server.enqueue(MockResponse().setResponseCode(401))
        val authResult = client.fetchModels(endpoint, "sk-test")
        assertEquals(ErrorKind.AUTH, (authResult as ModelsFetchResult.Failure).kind)
    }

    @Test
    fun `streamChat parses SSE reasoning and content chunks cleanly`() {
        val sseBody = """
            : keep-alive

            data: {"choices":[{"delta":{"reasoning_content":"分析用户"}}]}

            data: {"choices":[{"delta":{"reasoning_content":"需求"}}]}

            data: {"choices":[{"delta":{"content":"```Persona\n"}}]}

            data: {"choices":[{"delta":{"content":"name: 测试\n```"}}]}

            data: [DONE]

        """.trimIndent() + "\n"

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream; charset=utf-8")
                .setBody(sseBody)
        )

        val reasoningAcc = StringBuilder()
        val contentAcc = StringBuilder()
        val result = client.streamChat(
            messages = listOf(ChatMessage("user", "设计人设")),
            config = testConfig(),
            onReasoningDelta = { reasoningAcc.append(it) },
            onContentDelta = { contentAcc.append(it) }
        )

        assertTrue(result is AiClient.StreamChatResult.Success)
        val ok = result as AiClient.StreamChatResult.Success
        assertEquals("分析用户需求", ok.reasoning)
        assertEquals("```Persona\nname: 测试\n```", ok.content)
        assertEquals(ok.reasoning, reasoningAcc.toString())
        assertEquals(ok.content, contentAcc.toString())

        val recorded = server.takeRequest()
        val reqBody = recorded.body.readUtf8()
        assertTrue(reqBody.contains(""""stream":true"""))
    }

    @Test
    fun `streamChat falls back cleanly when proxy returns non-streaming JSON and supports cancel`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"非流式兜底响应"}}]}""")
        )

        val deltas = mutableListOf<String>()
        val fallbackResult = client.streamChat(
            messages = listOf(ChatMessage("user", "hi")),
            config = testConfig(),
            onContentDelta = { deltas += it }
        )
        assertTrue(fallbackResult is AiClient.StreamChatResult.Success)
        assertEquals(listOf("非流式兜底响应"), deltas)

        // Verify Call cancellation maps cleanly to StreamChatResult.Cancelled
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .addHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"部分内容\"}}]}\n\n")
                .setBodyDelay(1_500, TimeUnit.MILLISECONDS)
        )

        var activeCall: okhttp3.Call? = null
        val thread = Thread {
            Thread.sleep(100)
            activeCall?.cancel()
        }
        thread.start()
        val cancelledResult = client.streamChat(
            messages = listOf(ChatMessage("user", "cancel me")),
            config = testConfig(),
            onCallCreated = { activeCall = it },
            onContentDelta = {}
        )
        thread.join(2_000)
        assertTrue(cancelledResult is AiClient.StreamChatResult.Cancelled)
    }
}
