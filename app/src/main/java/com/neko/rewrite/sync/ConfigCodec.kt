package com.neko.rewrite.sync

import android.content.SharedPreferences
import com.neko.rewrite.core.ai.PromptBuilder
import com.neko.rewrite.core.ai.ProviderPresets
import com.neko.rewrite.core.model.ModuleConfig
import kotlinx.serialization.json.Json

object ConfigCodec {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private val LEGACY_V1_KEYS = listOf(
        "api_key",
        SyncContract.KEY_LAST_UPDATED,
        "api_endpoint",
        "model",
        "provider",
        "enabled",
        "system_prompt"
    )

    fun encode(config: ModuleConfig): String {
        return json.encodeToString(ModuleConfig.serializer(), config)
    }

    fun decodeOrNull(rawJson: String?): ModuleConfig? {
        if (rawJson.isNullOrBlank()) return null
        return try {
            json.decodeFromString(ModuleConfig.serializer(), rawJson)
        } catch (_: Exception) {
            null
        }
    }

    fun readFromPreferences(prefs: SharedPreferences): ModuleConfig? {
        val rawJson = runCatching { prefs.getString(SyncContract.KEY_CONFIG_JSON, null) }.getOrNull()
        val decoded = decodeOrNull(rawJson)
        if (decoded != null) {
            val storedTs = runCatching {
                prefs.getLong(SyncContract.KEY_LAST_UPDATED, decoded.lastUpdated)
            }.getOrDefault(decoded.lastUpdated)
            return if (decoded.lastUpdated == 0L && storedTs > 0L) {
                decoded.copy(lastUpdated = storedTs)
            } else {
                decoded
            }
        }

        return readLegacyV1FromPreferences(prefs)
    }

    fun writeToPreferences(prefs: SharedPreferences, config: ModuleConfig): Boolean {
        return try {
            val encoded = encode(config)
            prefs.edit()
                .clear()
                .putString(SyncContract.KEY_CONFIG_JSON, encoded)
                .putLong(SyncContract.KEY_LAST_UPDATED, config.lastUpdated)
                .commit()
        } catch (_: Exception) {
            false
        }
    }

    private fun readLegacyV1FromPreferences(prefs: SharedPreferences): ModuleConfig? {
        val hasAnyLegacyKey = runCatching {
            LEGACY_V1_KEYS.any { key -> prefs.contains(key) }
        }.getOrDefault(false)
        if (!hasAnyLegacyKey) return null

        return try {
            val storedTs = runCatching { prefs.getLong(SyncContract.KEY_LAST_UPDATED, 0L) }.getOrDefault(0L)
            val apiKey = runCatching { prefs.getString("api_key", "") }.getOrNull().orEmpty()
            val updated = if (storedTs > 0L) storedTs else 1L

            val rawPrompt = runCatching { prefs.getString("system_prompt", null) }.getOrNull()
            val systemPrompt = if (rawPrompt.isNullOrBlank()) {
                PromptBuilder.DEFAULT_PROMPT
            } else {
                rawPrompt
            }

            ModuleConfig(
                schemaVersion = 2,
                enabled = runCatching { prefs.getBoolean("enabled", true) }.getOrDefault(true),
                provider = runCatching {
                    prefs.getString("provider", ProviderPresets.DEFAULT_PROVIDER_NAME)
                }.getOrNull() ?: ProviderPresets.DEFAULT_PROVIDER_NAME,
                apiEndpoint = runCatching {
                    prefs.getString("api_endpoint", ProviderPresets.DEFAULT_ENDPOINT)
                }.getOrNull() ?: ProviderPresets.DEFAULT_ENDPOINT,
                apiKey = apiKey,
                model = runCatching {
                    prefs.getString("model", "")
                }.getOrNull().orEmpty(),
                showToast = runCatching { prefs.getBoolean("show_toast", true) }.getOrDefault(true),
                showStartupToast = runCatching { prefs.getBoolean("show_startup_toast", false) }.getOrDefault(false),
                asyncRewrite = runCatching { prefs.getBoolean("async_rewrite", true) }.getOrDefault(true),
                rewriteTimeoutMs = runCatching { prefs.getInt("rewrite_timeout_ms", 8_000) }.getOrDefault(8_000),
                systemPrompt = systemPrompt,
                lastUpdated = updated
            )
        } catch (_: Exception) {
            null
        }
    }
}
