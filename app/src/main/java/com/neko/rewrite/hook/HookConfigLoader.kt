package com.neko.rewrite.hook

import android.content.Context
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.sync.ConfigCodec
import com.neko.rewrite.sync.SyncContract
import de.robv.android.xposed.XSharedPreferences

/**
 * Loads initial [ModuleConfig] inside the QQ main process by arbitrating between
 * LSPosed API 93+ [XSharedPreferences] (`xposedsharedprefs`) and QQ's local
 * `MODE_PRIVATE` cache by [ModuleConfig.lastUpdated] timestamp.
 */
object HookConfigLoader {

    private const val TAG = "ConfigLoader"

    enum class ConfigSource(val label: String) {
        DEFAULT("默认配置（尚未保存）"),
        XSHARED_PREFS("LSPosed XSharedPreferences"),
        QQ_LOCAL_PREFS("QQ 本地缓存 SharedPreferences"),
        BROADCAST("签名广播实时热更新")
    }

    data class LoadedConfig(
        val config: ModuleConfig,
        val source: ConfigSource
    )

    /**
     * Loads the newest available configuration on QQ startup.
     */
    fun loadInitial(context: Context): LoadedConfig {
        val xspConfig = readFromXSharedPreferences()
        val localPrefs = runCatching {
            context.getSharedPreferences(SyncContract.PREFS_NAME, Context.MODE_PRIVATE)
        }.onFailure { t ->
            HookLogger.warn(TAG, "读取 QQ 本地 SP 失败: ${t.javaClass.simpleName}: ${t.message}")
        }.getOrNull()

        val localConfig = localPrefs?.let { prefs ->
            runCatching { ConfigCodec.readFromPreferences(prefs) }
                .onFailure { t ->
                    HookLogger.warn(TAG, "解析 QQ 本地 SP 失败: ${t.javaClass.simpleName}: ${t.message}")
                }
                .getOrNull()
        }

        val winner = selectNewest(xspConfig = xspConfig, localConfig = localConfig)

        // Warm QQ local cache when XSharedPreferences has a newer snapshot
        if (winner.source == ConfigSource.XSHARED_PREFS && localPrefs != null) {
            val localTs = localConfig?.lastUpdated ?: 0L
            if (winner.config.lastUpdated > localTs) {
                runCatching {
                    ConfigCodec.writeToPreferences(localPrefs, winner.config)
                }
            }
        }

        return winner
    }

    /**
     * Pure arbitration helper comparing [xspConfig] and [localConfig] by `lastUpdated > 0`.
     */
    internal fun selectNewest(
        xspConfig: ModuleConfig?,
        localConfig: ModuleConfig?
    ): LoadedConfig {
        val candidates = ArrayList<LoadedConfig>(2)
        if (xspConfig != null && xspConfig.lastUpdated > 0L) {
            candidates.add(LoadedConfig(xspConfig, ConfigSource.XSHARED_PREFS))
        }
        if (localConfig != null && localConfig.lastUpdated > 0L) {
            candidates.add(LoadedConfig(localConfig, ConfigSource.QQ_LOCAL_PREFS))
        }

        return candidates.maxByOrNull { it.config.lastUpdated }
            ?: LoadedConfig(ModuleConfig(), ConfigSource.DEFAULT)
    }

    private fun readFromXSharedPreferences(): ModuleConfig? {
        return runCatching {
            val xsp = XSharedPreferences(SyncContract.MODULE_PACKAGE, SyncContract.PREFS_NAME)
            val file = runCatching { xsp.file }.getOrNull()
            if (file == null || (file.exists() && file.canRead())) {
                runCatching { xsp.reload() }
            } else {
                HookLogger.debug(
                    TAG,
                    "XSharedPreferences 文件暂不可读 (exists=${file.exists()}, canRead=${file.canRead()})"
                )
            }
            ConfigCodec.readFromPreferences(xsp)
        }.onFailure { t ->
            HookLogger.warn(TAG, "XSharedPreferences 不可用: ${t.javaClass.simpleName}: ${t.message}")
        }.getOrNull()
    }
}
