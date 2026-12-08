package com.neko.rewrite.hook

import com.neko.rewrite.core.model.ModuleConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class HookConfigLoaderTest {

    @Test
    fun `selectNewest chooses newer timestamp between XSharedPreferences and QQ local prefs`() {
        val olderXsp = ModuleConfig(apiKey = "old", lastUpdated = 100L)
        val newerLocal = ModuleConfig(apiKey = "new", lastUpdated = 200L)

        val winner1 = HookConfigLoader.selectNewest(olderXsp, newerLocal)
        assertEquals(HookConfigLoader.ConfigSource.QQ_LOCAL_PREFS, winner1.source)
        assertEquals("new", winner1.config.apiKey)

        val newerXsp = ModuleConfig(apiKey = "xsp-new", lastUpdated = 300L)
        val winner2 = HookConfigLoader.selectNewest(newerXsp, newerLocal)
        assertEquals(HookConfigLoader.ConfigSource.XSHARED_PREFS, winner2.source)
        assertEquals("xsp-new", winner2.config.apiKey)
    }

    @Test
    fun `selectNewest falls back to default when both configs are null or unstamped`() {
        val winner = HookConfigLoader.selectNewest(
            xspConfig = ModuleConfig(lastUpdated = 0L),
            localConfig = null
        )
        assertEquals(HookConfigLoader.ConfigSource.DEFAULT, winner.source)
        assertEquals(0L, winner.config.lastUpdated)
    }
}
