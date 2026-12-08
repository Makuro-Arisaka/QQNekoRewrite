package com.neko.rewrite.core.ai

import com.neko.rewrite.core.logging.NekoLogger
import com.neko.rewrite.core.logging.NoOpLogger
import com.neko.rewrite.core.model.ChatMessage
import com.neko.rewrite.core.model.ChatRequest
import com.neko.rewrite.core.model.ChatResponse
import com.neko.rewrite.core.model.ChatStreamChunk
import com.neko.rewrite.core.model.ChatStreamRequest
import com.neko.rewrite.core.model.ErrorKind
import com.neko.rewrite.core.model.ModelsFetchResult
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.core.model.ProbeResult
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSource
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

class AiClient(
    private val baseClient: OkHttpClient = defaultOkHttpClient(),
    private val logger: NekoLogger = NoOpLogger
) {
    sealed interface ChatCallResult {
        data class Success(val content: String) : ChatCallResult
        data class Failure(val kind: ErrorKind, val message: String) : ChatCallResult
    }

    sealed interface StreamChatResult {
        data class Success(val content: String, val reasoning: String) : StreamChatResult
        data class Cancelled(val partialContent: String, val partialReasoning: String) : StreamChatResult
        data class Failure(val kind: ErrorKind, val message: String) : StreamChatResult
    }

    @Serializable
    private data class ProbeRequest(
        val model: String,
        val messages: List<ChatMessage>,
        @SerialName("max_tokens") val maxTokens: Int = 1
    )

    @Serializable
    private data class ModelsResponse(
        val data: List<ModelInfo> = emptyList()
    )

    @Serializable
    private data class ModelInfo(
        val id: String = ""
    )

    fun requestRewrite(
        originalText: String,
        config: ModuleConfig,
        timeoutMs: Int = config.rewriteTimeoutMs
    ): ChatCallResult {
        if (originalText.isBlank()) {
            return ChatCallResult.Failure(ErrorKind.INVALID_INPUT, "待改写文本为空")
        }
        return executeChatRequest(
            messages = PromptBuilder.buildMessages(config.systemPrompt, originalText),
            config = config,
            timeoutMs = timeoutMs
        )
    }

    fun requestMultiSegmentRewrite(
        segments: List<String>,
        config: ModuleConfig,
        timeoutMs: Int = config.rewriteTimeoutMs
    ): ChatCallResult {
        if (segments.isEmpty() || segments.all { it.isBlank() }) {
            return ChatCallResult.Failure(ErrorKind.INVALID_INPUT, "待改写文本为空")
        }
        return executeChatRequest(
            messages = PromptBuilder.buildMultiSegmentMessages(config.systemPrompt, segments),
            config = config,
            timeoutMs = timeoutMs
        )
    }

    fun streamChat(
        messages: List<ChatMessage>,
        config: ModuleConfig,
        onCallCreated: (Call) -> Unit = {},
        onReasoningDelta: (String) -> Unit = {},
        onContentDelta: (String) -> Unit
    ): StreamChatResult {
        if (messages.isEmpty()) {
            return StreamChatResult.Failure(ErrorKind.INVALID_INPUT, "对话消息为空")
        }
        val validated = validateConfigForChat(config)
            ?: return StreamChatResult.Failure(ErrorKind.INVALID_INPUT, validateConfigError(config))

        val payload = ChatStreamRequest(
            model = validated.model,
            messages = messages,
            stream = true
        )
        val request = Request.Builder()
            .url(validated.endpoint)
            .addHeader("Authorization", "Bearer ${validated.apiKey}")
            .addHeader("Accept", "text/event-stream, application/json")
            .addHeader("Content-Type", "application/json")
            .post(json.encodeToString(ChatStreamRequest.serializer(), payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val call = buildStreamClient().newCall(request)
        onCallCreated(call)

        val rawContent = StringBuilder()
        val rawReasoning = StringBuilder()

        return try {
            logger.debug(TAG, "发起人设工坊流式对话: model=${validated.model}")
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val (kind, message) = mapHttpError(resp.code, body)
                    return@use StreamChatResult.Failure(kind, message)
                }

                val body = resp.body ?: return@use StreamChatResult.Failure(ErrorKind.PARSE, "响应体为空")
                val contentType = resp.header("Content-Type").orEmpty()
                parseStreamOrFallbackResponse(
                    source = body.source(),
                    contentType = contentType,
                    rawContent = rawContent,
                    rawReasoning = rawReasoning,
                    onReasoningDelta = onReasoningDelta,
                    onContentDelta = onContentDelta
                )
            }
        } catch (e: IOException) {
            if (call.isCanceled()) {
                StreamChatResult.Cancelled(
                    partialContent = rawContent.toString(),
                    partialReasoning = rawReasoning.toString()
                )
            } else {
                val (kind, msg) = mapNetworkException(e, timeoutMs = 0)
                StreamChatResult.Failure(kind, msg)
            }
        } catch (e: Exception) {
            if (call.isCanceled()) {
                StreamChatResult.Cancelled(
                    partialContent = rawContent.toString(),
                    partialReasoning = rawReasoning.toString()
                )
            } else {
                val (kind, msg) = mapNetworkException(e, timeoutMs = 0)
                StreamChatResult.Failure(kind, msg)
            }
        }
    }

    private data class ValidatedChatConfig(
        val endpoint: String,
        val apiKey: String,
        val model: String
    )

    private fun validateConfigForChat(config: ModuleConfig): ValidatedChatConfig? {
        val endpoint = config.apiEndpoint.trim()
        val apiKey = config.apiKey.trim()
        val modelName = config.model.trim()
        if (endpoint.isBlank() || endpoint.toHttpUrlOrNull() == null || apiKey.isBlank() || modelName.isBlank()) {
            return null
        }
        return ValidatedChatConfig(endpoint = endpoint, apiKey = apiKey, model = modelName)
    }

    private fun validateConfigError(config: ModuleConfig): String {
        val endpoint = config.apiEndpoint.trim()
        return when {
            endpoint.isBlank() -> "API 端点为空"
            endpoint.toHttpUrlOrNull() == null -> "API 端点格式无效"
            config.apiKey.trim().isBlank() -> "API Key 为空"
            else -> "模型名称为空，请先选择或填写模型"
        }
    }

    private fun executeChatRequest(
        messages: List<ChatMessage>,
        config: ModuleConfig,
        timeoutMs: Int
    ): ChatCallResult {
        val validated = validateConfigForChat(config)
            ?: return ChatCallResult.Failure(ErrorKind.INVALID_INPUT, validateConfigError(config))

        val chatRequest = ChatRequest(
            model = validated.model,
            messages = messages
        )

        val request = Request.Builder()
            .url(validated.endpoint)
            .addHeader("Authorization", "Bearer ${validated.apiKey}")
            .addHeader("Content-Type", "application/json")
            .post(json.encodeToString(ChatRequest.serializer(), chatRequest).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val callClient = buildTimeoutClient(timeoutMs)

        return try {
            logger.debug(TAG, "调用 AI 改写接口: model=${chatRequest.model}")
            callClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.code in 200..299) {
                    parseChatSuccess(body)
                } else {
                    val (kind, message) = mapHttpError(resp.code, body)
                    ChatCallResult.Failure(kind, message)
                }
            }
        } catch (e: Exception) {
            val (kind, message) = mapNetworkException(e, timeoutMs)
            ChatCallResult.Failure(kind, message)
        }
    }

    fun probe(endpoint: String, apiKey: String, model: String): ProbeResult {
        val trimmedEndpoint = endpoint.trim()
        val trimmedKey = apiKey.trim()
        if (trimmedEndpoint.isBlank() || trimmedKey.isBlank()) {
            return ProbeResult.Failure(ErrorKind.INVALID_INPUT, "请先填写 API 端点与 API Key")
        }
        if (trimmedEndpoint.toHttpUrlOrNull() == null) {
            return ProbeResult.Failure(ErrorKind.INVALID_INPUT, "API 端点地址格式无效，请确认以 http(s):// 开头")
        }

        val trimmedModel = model.trim()
        if (trimmedModel.isBlank()) {
            return ProbeResult.Failure(ErrorKind.INVALID_INPUT, "请先填写或拉取选择模型名称")
        }

        val body = ProbeRequest(
            model = trimmedModel,
            messages = listOf(ChatMessage(role = "user", content = "ping")),
            maxTokens = 1
        )

        val request = Request.Builder()
            .url(trimmedEndpoint)
            .addHeader("Authorization", "Bearer $trimmedKey")
            .addHeader("Content-Type", "application/json")
            .post(json.encodeToString(ProbeRequest.serializer(), body).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val probeClient = buildProbeClient()

        return try {
            probeClient.newCall(request).execute().use { resp ->
                when (resp.code) {
                    in 200..299 -> ProbeResult.Ok(code = resp.code)
                    401, 403 -> ProbeResult.Failure(
                        ErrorKind.AUTH,
                        "鉴权失败 (HTTP ${resp.code})，请检查 API Key"
                    )
                    429 -> ProbeResult.Failure(
                        ErrorKind.RATE_LIMIT,
                        "触发限流 (HTTP 429)，API Key 有效但请求过频"
                    )
                    in 400..499 -> {
                        val detail = brief(resp.body?.string())
                        ProbeResult.Failure(
                            ErrorKind.CLIENT,
                            if (detail.isNotEmpty()) "端点可达但返回 ${resp.code}（请检查模型名）：$detail"
                            else "端点可达但返回 HTTP ${resp.code}（请检查模型名）"
                        )
                    }
                    in 500..599 -> ProbeResult.Failure(
                        ErrorKind.SERVER,
                        "服务端错误 (HTTP ${resp.code})，请稍后重试"
                    )
                    else -> ProbeResult.Failure(
                        ErrorKind.UNKNOWN,
                        "意外响应 (HTTP ${resp.code})"
                    )
                }
            }
        } catch (e: SocketTimeoutException) {
            ProbeResult.Failure(ErrorKind.TIMEOUT, "连接超时，请检查端点地址或网络")
        } catch (e: UnknownHostException) {
            ProbeResult.Failure(ErrorKind.DNS, "无法解析域名，请检查端点地址")
        } catch (e: SSLException) {
            ProbeResult.Failure(ErrorKind.SSL, "SSL 错误：${e.message ?: "证书/握手失败"}")
        } catch (e: IOException) {
            val msg = e.message.orEmpty()
            if (msg.contains("timeout", ignoreCase = true)) {
                ProbeResult.Failure(ErrorKind.TIMEOUT, "连接超时，请检查端点地址或网络")
            } else {
                ProbeResult.Failure(ErrorKind.NETWORK, "网络错误：${msg.ifBlank { e.javaClass.simpleName }}")
            }
        } catch (e: Exception) {
            ProbeResult.Failure(ErrorKind.UNKNOWN, "探测失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun fetchModels(endpoint: String, apiKey: String): ModelsFetchResult {
        val trimmedEndpoint = endpoint.trim()
        val trimmedKey = apiKey.trim()
        if (trimmedEndpoint.isBlank() || trimmedKey.isBlank()) {
            return ModelsFetchResult.Failure(ErrorKind.INVALID_INPUT, "请先填写 API 端点与 API Key")
        }

        val modelsUrl = deriveModelsUrl(trimmedEndpoint)
            ?: return ModelsFetchResult.Failure(
                ErrorKind.INVALID_INPUT,
                "无法从端点推导模型列表地址，请确认端点以 /chat/completions 结尾"
            )

        val request = Request.Builder()
            .url(modelsUrl)
            .addHeader("Authorization", "Bearer $trimmedKey")
            .get()
            .build()

        val probeClient = buildProbeClient()

        return try {
            probeClient.newCall(request).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                when (resp.code) {
                    in 200..299 -> parseModelsSuccess(bodyStr)
                    401, 403 -> ModelsFetchResult.Failure(
                        ErrorKind.AUTH,
                        "鉴权失败 (HTTP ${resp.code})，请检查 API Key"
                    )
                    429 -> ModelsFetchResult.Failure(
                        ErrorKind.RATE_LIMIT,
                        "请求受限流控制 (HTTP 429)，请稍后重试"
                    )
                    in 400..499 -> {
                        val detail = brief(bodyStr)
                        ModelsFetchResult.Failure(
                            ErrorKind.CLIENT,
                            if (detail.isNotEmpty()) "该提供方可能不支持模型列表接口 (HTTP ${resp.code})：$detail"
                            else "该提供方可能不支持模型列表接口 (HTTP ${resp.code})"
                        )
                    }
                    in 500..599 -> ModelsFetchResult.Failure(
                        ErrorKind.SERVER,
                        "服务端错误 (HTTP ${resp.code})，请稍后重试"
                    )
                    else -> ModelsFetchResult.Failure(
                        ErrorKind.UNKNOWN,
                        "意外响应 (HTTP ${resp.code})"
                    )
                }
            }
        } catch (e: SocketTimeoutException) {
            ModelsFetchResult.Failure(ErrorKind.TIMEOUT, "连接超时，请检查端点地址或网络")
        } catch (e: UnknownHostException) {
            ModelsFetchResult.Failure(ErrorKind.DNS, "无法解析域名，请检查端点地址")
        } catch (e: SSLException) {
            ModelsFetchResult.Failure(ErrorKind.SSL, "SSL 错误：${e.message ?: "证书/握手失败"}")
        } catch (e: IOException) {
            val msg = e.message.orEmpty()
            if (msg.contains("timeout", ignoreCase = true)) {
                ModelsFetchResult.Failure(ErrorKind.TIMEOUT, "请求模型列表超时，请检查端点或网络")
            } else {
                ModelsFetchResult.Failure(ErrorKind.NETWORK, "网络错误：${msg.ifBlank { e.javaClass.simpleName }}")
            }
        } catch (e: Exception) {
            ModelsFetchResult.Failure(ErrorKind.UNKNOWN, "获取模型失败：${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun parseChatSuccess(body: String): ChatCallResult {
        if (body.isBlank()) {
            logger.warn(TAG, "AI 响应体为空")
            return ChatCallResult.Failure(ErrorKind.PARSE, "响应体为空")
        }
        val chatResponse = try {
            json.decodeFromString(ChatResponse.serializer(), body)
        } catch (e: SerializationException) {
            logger.error(TAG, "解析 AI 响应 JSON 失败: ${e.message}", e)
            return ChatCallResult.Failure(ErrorKind.PARSE, "解析响应失败：${e.message ?: "JSON 格式错误"}")
        } catch (e: IllegalArgumentException) {
            logger.error(TAG, "解析 AI 响应失败: ${e.message}", e)
            return ChatCallResult.Failure(ErrorKind.PARSE, "解析响应失败：${e.message ?: "格式异常"}")
        }

        val content = chatResponse.choices.firstOrNull()?.message?.content?.trim()
        if (content.isNullOrEmpty()) {
            logger.warn(TAG, "AI 响应 choices 内容为空")
            return ChatCallResult.Failure(ErrorKind.PARSE, "响应中未包含有效改写文本")
        }
        return ChatCallResult.Success(content)
    }

    private fun parseModelsSuccess(bodyStr: String): ModelsFetchResult {
        return try {
            val parsed = json.decodeFromString(ModelsResponse.serializer(), bodyStr)
            val ids = parsed.data
                .map { it.id.trim() }
                .filter { it.isNotBlank() }
                .distinct()
            if (ids.isEmpty()) {
                ModelsFetchResult.Failure(ErrorKind.PARSE, "返回了模型列表但为空，请检查服务配置")
            } else {
                ModelsFetchResult.Success(ids)
            }
        } catch (e: Exception) {
            ModelsFetchResult.Failure(ErrorKind.PARSE, "解析模型列表失败：${e.message ?: "响应格式异常"}")
        }
    }

    private fun parseStreamOrFallbackResponse(
        source: BufferedSource,
        contentType: String,
        rawContent: StringBuilder,
        rawReasoning: StringBuilder,
        onReasoningDelta: (String) -> Unit,
        onContentDelta: (String) -> Unit
    ): StreamChatResult {
        val firstNonBlank = readFirstNonBlankLine(source)
            ?: return StreamChatResult.Failure(ErrorKind.PARSE, "AI 响应内容为空")

        // Some OpenAI proxies ignore stream=true and respond with a single JSON payload
        val looksLikeSse = contentType.contains("event-stream", ignoreCase = true) ||
            firstNonBlank.startsWith("data:", ignoreCase = true) ||
            firstNonBlank.startsWith("event:", ignoreCase = true) ||
            firstNonBlank.startsWith(":")

        if (!looksLikeSse && firstNonBlank.trimStart().startsWith("{")) {
            val remaining = source.readUtf8()
            val fullJson = firstNonBlank + "\n" + remaining
            return when (val fallback = parseChatSuccess(fullJson)) {
                is ChatCallResult.Success -> {
                    rawContent.append(fallback.content)
                    onContentDelta(fallback.content)
                    StreamChatResult.Success(content = fallback.content, reasoning = "")
                }
                is ChatCallResult.Failure -> {
                    StreamChatResult.Failure(fallback.kind, fallback.message)
                }
            }
        }

        processSseLine(firstNonBlank, rawContent, rawReasoning, onReasoningDelta, onContentDelta)
        while (true) {
            val line = source.readUtf8Line() ?: break
            val done = processSseLine(line, rawContent, rawReasoning, onReasoningDelta, onContentDelta)
            if (done) break
        }

        val finalContent = rawContent.toString()
        val finalReasoning = rawReasoning.toString()
        if (finalContent.isBlank() && finalReasoning.isBlank()) {
            return StreamChatResult.Failure(ErrorKind.PARSE, "响应流中未收到有效内容")
        }
        return StreamChatResult.Success(content = finalContent, reasoning = finalReasoning)
    }

    private fun readFirstNonBlankLine(source: BufferedSource): String? {
        while (true) {
            val line = source.readUtf8Line() ?: return null
            if (line.isNotBlank()) return line
        }
    }

    private fun processSseLine(
        rawLine: String,
        rawContent: StringBuilder,
        rawReasoning: StringBuilder,
        onReasoningDelta: (String) -> Unit,
        onContentDelta: (String) -> Unit
    ): Boolean {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(":") || !trimmed.startsWith("data:", ignoreCase = true)) {
            return false
        }
        val data = trimmed.substring(5).trim()
        if (data.isEmpty()) return false
        if (data == "[DONE]") return true

        val chunk = runCatching { json.decodeFromString(ChatStreamChunk.serializer(), data) }.getOrNull()
            ?: return false

        for (choice in chunk.choices) {
            val delta = choice.delta
            val fallbackMsg = choice.message
            val reasoningPiece = delta.reasoningContent ?: delta.reasoning
                ?: fallbackMsg?.reasoningContent ?: fallbackMsg?.reasoning
            if (!reasoningPiece.isNullOrEmpty()) {
                rawReasoning.append(reasoningPiece)
                onReasoningDelta(reasoningPiece)
            }
            val contentPiece = delta.content ?: fallbackMsg?.content
            if (!contentPiece.isNullOrEmpty()) {
                rawContent.append(contentPiece)
                onContentDelta(contentPiece)
            }
        }
        return false
    }

    private fun mapHttpError(code: Int, body: String): Pair<ErrorKind, String> {
        return when (code) {
            401, 403 -> {
                logger.error(TAG, "API 鉴权失败 (HTTP $code)")
                ErrorKind.AUTH to "API Key 无效或无权限 (HTTP $code)"
            }
            429 -> {
                logger.warn(TAG, "API 限流 (HTTP 429)")
                ErrorKind.RATE_LIMIT to "请求过于频繁，触发限流 (HTTP 429)"
            }
            in 400..499 -> {
                val detail = brief(body)
                logger.error(TAG, "API 客户端错误 (HTTP $code): $detail")
                ErrorKind.CLIENT to if (detail.isNotEmpty()) {
                    "客户端请求错误 (HTTP $code)：$detail"
                } else {
                    "客户端请求错误 (HTTP $code)"
                }
            }
            in 500..599 -> {
                logger.warn(TAG, "API 服务端错误 (HTTP $code)")
                ErrorKind.SERVER to "AI 服务端错误 (HTTP $code)"
            }
            else -> {
                logger.error(TAG, "API 意外状态码 (HTTP $code)")
                ErrorKind.UNKNOWN to "意外响应 (HTTP $code)"
            }
        }
    }

    private fun mapNetworkException(e: Exception, timeoutMs: Int): Pair<ErrorKind, String> {
        return when (e) {
            is SocketTimeoutException -> {
                logger.warn(TAG, "AI 请求超时: ${e.message}")
                ErrorKind.TIMEOUT to "连接或读取超时：${e.message ?: "timeout"}"
            }
            is UnknownHostException -> {
                logger.warn(TAG, "无法解析域名: ${e.message}")
                ErrorKind.DNS to "无法解析服务器域名：${e.message ?: "DNS error"}"
            }
            is SSLException -> {
                logger.error(TAG, "SSL 连接错误: ${e.message}", e)
                ErrorKind.SSL to "SSL 安全连接错误：${e.message ?: "证书或握手失败"}"
            }
            is IOException -> {
                val msg = e.message.orEmpty()
                if (msg.contains("timeout", ignoreCase = true)) {
                    val label = if (timeoutMs > 0) "请求总超时 (${timeoutMs}ms)" else "流式读取超时"
                    logger.warn(TAG, "$label: $msg")
                    ErrorKind.TIMEOUT to label
                } else {
                    logger.error(TAG, "AI 网络错误: $msg", e)
                    ErrorKind.NETWORK to "网络错误：${msg.ifBlank { e.javaClass.simpleName }}"
                }
            }
            else -> {
                logger.error(TAG, "AI 调用未知异常: ${e.message}", e)
                ErrorKind.UNKNOWN to "调用异常：${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    private fun buildStreamClient(): OkHttpClient {
        return baseClient.newBuilder()
            .connectTimeout(STREAM_CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(STREAM_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(0L, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun buildTimeoutClient(timeoutMs: Int): OkHttpClient {
        if (timeoutMs <= 0) return baseClient
        val timeoutLong = timeoutMs.toLong()
        val connectMs = if (baseClient.connectTimeoutMillis > 0) {
            minOf(baseClient.connectTimeoutMillis.toLong(), timeoutLong)
        } else {
            minOf(DEFAULT_CONNECT_TIMEOUT_MS, timeoutLong)
        }
        return baseClient.newBuilder()
            .connectTimeout(connectMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutLong, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutLong, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun buildProbeClient(): OkHttpClient {
        return if (baseClient.callTimeoutMillis > 0) {
            baseClient
        } else {
            baseClient.newBuilder()
                .callTimeout(PROBE_CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
                .build()
        }
    }

    private fun brief(raw: String?, maxLen: Int = 120): String {
        if (raw.isNullOrBlank()) return ""
        val singleLine = raw.replace('\n', ' ').replace('\r', ' ').trim()
        return if (singleLine.length > maxLen) {
            singleLine.take(maxLen) + "…"
        } else {
            singleLine
        }
    }

    companion object {
        private const val TAG = "AiClient"
        private const val DEFAULT_CONNECT_TIMEOUT_SEC = 5L
        private const val DEFAULT_CONNECT_TIMEOUT_MS = 5_000L
        private const val DEFAULT_READ_TIMEOUT_SEC = 15L
        private const val PROBE_CALL_TIMEOUT_SEC = 20L
        private const val STREAM_CONNECT_TIMEOUT_SEC = 10L
        private const val STREAM_READ_TIMEOUT_SEC = 60L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        fun defaultOkHttpClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(DEFAULT_CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(DEFAULT_READ_TIMEOUT_SEC, TimeUnit.SECONDS)
                .build()
        }

        fun deriveModelsUrl(chatUrl: String): String? {
            val trimmed = chatUrl.trim().removeSuffix("/")
            if (trimmed.isEmpty() || !trimmed.endsWith("/chat/completions")) {
                return null
            }
            if (trimmed.toHttpUrlOrNull() == null) {
                return null
            }
            return trimmed.removeSuffix("/chat/completions") + "/models"
        }
    }
}
