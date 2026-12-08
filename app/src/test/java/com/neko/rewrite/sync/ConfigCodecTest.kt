package com.neko.rewrite.sync

import android.content.SharedPreferences
import com.neko.rewrite.core.ai.PromptBuilder
import com.neko.rewrite.core.model.ModuleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigCodecTest {

    @Test
    fun `encode and decodeOrNull perform lossless JSON roundtrip`() {
        val original = ModuleConfig(
            schemaVersion = 2,
            enabled = false,
            provider = "OpenAI",
            apiEndpoint = "https://api.openai.com/v1/chat/completions",
            apiKey = "sk-roundtrip",
            model = "gpt-4o-mini",
            showToast = false,
            showStartupToast = true,
            asyncRewrite = false,
            rewriteTimeoutMs = 12_345,
            systemPrompt = "custom neko prompt",
            lastUpdated = 1_700_000_000_000L
        )

        val encoded = ConfigCodec.encode(original)
        val decoded = ConfigCodec.decodeOrNull(encoded)

        assertEquals(original, decoded)
    }

    @Test
    fun `decodeOrNull tolerates unknown keys and rejects blank or invalid JSON`() {
        val jsonWithExtras = """
            {
              "schemaVersion": 2,
              "enabled": true,
              "provider": "自定义",
              "apiEndpoint": "https://example.com/v1/chat/completions",
              "apiKey": "sk-extra",
              "model": "custom-model",
              "temperature": 0.75,
              "maxTokens": 500,
              "unknownFutureField": "ignored",
              "nestedExtra": {"foo": 123},
              "lastUpdated": 999
            }
        """.trimIndent()

        val decoded = ConfigCodec.decodeOrNull(jsonWithExtras)
        assertNotNull(decoded)
        assertEquals("自定义", decoded!!.provider)
        assertEquals("custom-model", decoded.model)
        assertEquals("sk-extra", decoded.apiKey)
        assertEquals(999L, decoded.lastUpdated)

        assertNull(ConfigCodec.decodeOrNull(null))
        assertNull(ConfigCodec.decodeOrNull("   "))
        assertNull(ConfigCodec.decodeOrNull("{broken json"))
    }

    @Test
    fun `writeToPreferences stores v2 JSON and clears legacy keys`() {
        val prefs = InMemorySharedPreferences().apply {
            edit()
                .putString("api_key", "old-key")
                .putString("model", "old-model")
                .commit()
        }

        val config = ModuleConfig(
            apiKey = "sk-new",
            model = "deepseek-reasoner",
            lastUpdated = 555_555L
        )

        assertTrue(ConfigCodec.writeToPreferences(prefs, config))
        assertFalse(prefs.contains("api_key"))
        assertFalse(prefs.contains("model"))
        assertTrue(prefs.contains(SyncContract.KEY_CONFIG_JSON))
        assertEquals(555_555L, prefs.getLong(SyncContract.KEY_LAST_UPDATED, 0L))

        val loaded = ConfigCodec.readFromPreferences(prefs)
        assertEquals(config, loaded)
    }

    @Test
    fun `readFromPreferences migrates legacy v1 flat SP keys transparently`() {
        val legacyPrefs = InMemorySharedPreferences().apply {
            edit()
                .putBoolean("enabled", false)
                .putString("provider", "OpenAI")
                .putString("api_endpoint", "https://api.openai.com/v1/chat/completions")
                .putString("api_key", "sk-v1-key")
                .putString("model", "gpt-4o")
                .putBoolean("show_toast", false)
                .putBoolean("show_startup_toast", true)
                .putBoolean("async_rewrite", false)
                .putInt("rewrite_timeout_ms", 6_000)
                .putString("system_prompt", "v1 custom prompt")
                .putLong(SyncContract.KEY_LAST_UPDATED, 123_456_789L)
                .commit()
        }

        val migrated = ConfigCodec.readFromPreferences(legacyPrefs)
        assertNotNull(migrated)
        migrated!!
        assertEquals(2, migrated.schemaVersion)
        assertFalse(migrated.enabled)
        assertEquals("OpenAI", migrated.provider)
        assertEquals("https://api.openai.com/v1/chat/completions", migrated.apiEndpoint)
        assertEquals("sk-v1-key", migrated.apiKey)
        assertEquals("gpt-4o", migrated.model)
        assertFalse(migrated.showToast)
        assertTrue(migrated.showStartupToast)
        assertFalse(migrated.asyncRewrite)
        assertEquals(6_000, migrated.rewriteTimeoutMs)
        assertEquals("v1 custom prompt", migrated.systemPrompt)
        assertEquals(123_456_789L, migrated.lastUpdated)
    }

    @Test
    fun `readFromPreferences migrates v1 without timestamp or prompt using safe defaults`() {
        val legacyPrefs = InMemorySharedPreferences().apply {
            edit()
                .putString("api_key", "sk-ancient")
                .putString("system_prompt", "   ")
                .commit()
        }

        val migrated = ConfigCodec.readFromPreferences(legacyPrefs)
        assertNotNull(migrated)
        migrated!!
        assertEquals("sk-ancient", migrated.apiKey)
        assertEquals(1L, migrated.lastUpdated)
        assertEquals(PromptBuilder.DEFAULT_PROMPT, migrated.systemPrompt)

        val emptyPrefs = InMemorySharedPreferences()
        assertNull(ConfigCodec.readFromPreferences(emptyPrefs))
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = LinkedHashMap<String, Any?>()
        private val listeners = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()

        override fun getAll(): MutableMap<String, *> = LinkedHashMap(data)

        override fun getString(key: String?, defValue: String?): String? {
            return (data[key] as? String) ?: defValue
        }

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? {
            return (data[key] as? Set<String>)?.toMutableSet() ?: defValues
        }

        override fun getInt(key: String?, defValue: Int): Int {
            return (data[key] as? Int) ?: defValue
        }

        override fun getLong(key: String?, defValue: Long): Long {
            return (data[key] as? Long) ?: defValue
        }

        override fun getFloat(key: String?, defValue: Float): Float {
            return (data[key] as? Float) ?: defValue
        }

        override fun getBoolean(key: String?, defValue: Boolean): Boolean {
            return (data[key] as? Boolean) ?: defValue
        }

        override fun contains(key: String?): Boolean = data.containsKey(key)

        override fun edit(): SharedPreferences.Editor = EditorImpl()

        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) {
            if (listener != null) listeners.add(listener)
        }

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?
        ) {
            if (listener != null) listeners.remove(listener)
        }

        private inner class EditorImpl : SharedPreferences.Editor {
            private val staged = LinkedHashMap<String, Any?>()
            private val removals = LinkedHashSet<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
                if (key != null) {
                    if (value == null) removals.add(key) else staged[key] = value
                }
            }

            override fun putStringSet(
                key: String?,
                values: MutableSet<String>?
            ): SharedPreferences.Editor = apply {
                if (key != null) {
                    if (values == null) removals.add(key) else staged[key] = values.toSet()
                }
            }

            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = value
            }

            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = value
            }

            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = value
            }

            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
                if (key != null) staged[key] = value
            }

            override fun remove(key: String?): SharedPreferences.Editor = apply {
                if (key != null) {
                    staged.remove(key)
                    removals.add(key)
                }
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearAll = true
                staged.clear()
                removals.clear()
            }

            override fun commit(): Boolean {
                if (clearAll) {
                    data.clear()
                }
                for (key in removals) {
                    data.remove(key)
                }
                data.putAll(staged)
                return true
            }

            override fun apply() {
                commit()
            }
        }
    }
}
