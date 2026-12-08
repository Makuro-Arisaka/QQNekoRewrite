package com.neko.rewrite.core.model

import com.neko.rewrite.core.ai.PromptBuilder
import com.neko.rewrite.core.ai.ProviderPresets
import kotlinx.serialization.Serializable

@Serializable
data class ModuleConfig(
    val schemaVersion: Int = 2,
    val enabled: Boolean = true,
    val provider: String = ProviderPresets.DEFAULT_PROVIDER_NAME,
    val apiEndpoint: String = ProviderPresets.DEFAULT_ENDPOINT,
    val apiKey: String = "",
    val model: String = "",
    val showToast: Boolean = true,
    val showStartupToast: Boolean = false,
    val asyncRewrite: Boolean = true,
    val rewriteTimeoutMs: Int = 8_000,
    val systemPrompt: String = PromptBuilder.DEFAULT_PROMPT,
    val lastUpdated: Long = 0L
) {
    val hasValidApiKey: Boolean get() = apiKey.isNotBlank()
    val canRewrite: Boolean
        get() = enabled && apiKey.isNotBlank() && apiEndpoint.isNotBlank() && model.isNotBlank()
}
