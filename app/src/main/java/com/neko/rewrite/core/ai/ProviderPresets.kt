package com.neko.rewrite.core.ai

object ProviderPresets {
    const val CUSTOM_PROVIDER_NAME = "自定义"
    const val DEFAULT_PROVIDER_NAME = "DeepSeek (深度求索)"
    const val DEFAULT_ENDPOINT = "https://api.deepseek.com/v1/chat/completions"

    data class Provider(
        val name: String,
        val apiEndpoint: String,
        val requiresApiKey: Boolean = true,
        val description: String = ""
    )

    val ALL_PROVIDERS: List<Provider> = listOf(
        Provider(
            name = CUSTOM_PROVIDER_NAME,
            apiEndpoint = "",
            requiresApiKey = true,
            description = "手动填写兼容 OpenAI 的 Chat Completions 端点"
        ),
        Provider(
            name = DEFAULT_PROVIDER_NAME,
            apiEndpoint = DEFAULT_ENDPOINT,
            requiresApiKey = true,
            description = "platform.deepseek.com，支持自动拉取最新模型列表"
        ),
        Provider(
            name = "OpenAI",
            apiEndpoint = "https://api.openai.com/v1/chat/completions",
            requiresApiKey = true,
            description = "platform.openai.com，支持自动拉取可用模型"
        ),
        Provider(
            name = "智谱 AI (GLM)",
            apiEndpoint = "https://open.bigmodel.cn/api/paas/v4/chat/completions",
            requiresApiKey = true,
            description = "open.bigmodel.cn，支持自动拉取可用模型"
        ),
        Provider(
            name = "通义千问 (Qwen)",
            apiEndpoint = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
            requiresApiKey = true,
            description = "阿里云百炼 dashscope.aliyun.com，支持自动拉取可用模型"
        ),
        Provider(
            name = "Moonshot (Kimi)",
            apiEndpoint = "https://api.moonshot.cn/v1/chat/completions",
            requiresApiKey = true,
            description = "platform.moonshot.cn，支持自动拉取可用模型"
        ),
        Provider(
            name = "硅基流动 (SiliconFlow)",
            apiEndpoint = "https://api.siliconflow.cn/v1/chat/completions",
            requiresApiKey = true,
            description = "siliconflow.cn，支持自动拉取全部可用模型"
        )
    )

    fun findByName(name: String): Provider? {
        return ALL_PROVIDERS.find { it.name == name }
    }
}
