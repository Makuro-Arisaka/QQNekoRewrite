package com.neko.rewrite.sync

import android.content.Context
import android.content.SharedPreferences
import com.neko.rewrite.core.model.ModuleConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ModuleConfigRepository private constructor(private val appContext: Context) {

    private val lock = Any()

    private val _configFlow = MutableStateFlow(ModuleConfig())
    val configFlow: StateFlow<ModuleConfig> = _configFlow.asStateFlow()

    private val _storageStatusFlow = MutableStateFlow(
        ConfigStorageStatus(
            worldReadableActive = false,
            hasSavedConfig = false,
            lastUpdated = 0L
        )
    )
    val storageStatusFlow: StateFlow<ConfigStorageStatus> = _storageStatusFlow.asStateFlow()

    val currentConfig: ModuleConfig
        get() = _configFlow.value

    var onAfterSave: ((ModuleConfig) -> Unit)? = null

    init {
        reload()
    }

    fun reload(): ModuleConfig = synchronized(lock) {
        val (prefs, worldReadable) = openTargetPreferencesLocked()
        val loaded = ConfigCodec.readFromPreferences(prefs)
        val effective = loaded ?: ModuleConfig()
        _configFlow.value = effective
        _storageStatusFlow.value = ConfigStorageStatus(
            worldReadableActive = worldReadable,
            hasSavedConfig = loaded != null,
            lastUpdated = loaded?.lastUpdated ?: 0L
        )
        effective
    }

    fun save(newConfig: ModuleConfig, broadcast: Boolean = true): ModuleConfig {
        val saved = synchronized(lock) {
            persistLocked(newConfig)
        }
        notifyAfterSave(saved, broadcast)
        return saved
    }

    fun updateTransform(
        broadcast: Boolean = true,
        transform: (ModuleConfig) -> ModuleConfig
    ): ModuleConfig {
        val saved = synchronized(lock) {
            val (prefs, _) = openTargetPreferencesLocked()
            val base = ConfigCodec.readFromPreferences(prefs) ?: _configFlow.value
            persistLocked(transform(base))
        }
        notifyAfterSave(saved, broadcast)
        return saved
    }

    fun updateEnabled(enabled: Boolean): ModuleConfig {
        return updateTransform(broadcast = true) { current ->
            current.copy(enabled = enabled)
        }
    }

    private fun persistLocked(candidate: ModuleConfig): ModuleConfig {
        val (prefs, worldReadable) = openTargetPreferencesLocked()
        val now = System.currentTimeMillis()
        val prevTs = maxOf(_configFlow.value.lastUpdated, candidate.lastUpdated)
        val timestamp = if (now > prevTs) now else prevTs + 1L
        val stamped = candidate.copy(
            schemaVersion = 2,
            lastUpdated = timestamp
        )
        ConfigCodec.writeToPreferences(prefs, stamped)
        _configFlow.value = stamped
        _storageStatusFlow.value = ConfigStorageStatus(
            worldReadableActive = worldReadable,
            hasSavedConfig = true,
            lastUpdated = stamped.lastUpdated
        )
        return stamped
    }

    private fun notifyAfterSave(saved: ModuleConfig, broadcast: Boolean) {
        if (broadcast) {
            runCatching { ConfigBroadcast.send(appContext, saved) }
        }
        runCatching { onAfterSave?.invoke(saved) }
    }

    @Suppress("DEPRECATION")
    private fun openTargetPreferencesLocked(): Pair<SharedPreferences, Boolean> {
        return try {
            val worldPrefs = appContext.getSharedPreferences(
                SyncContract.PREFS_NAME,
                Context.MODE_WORLD_READABLE
            )
            migratePrivateToWorldReadableIfNeeded(worldPrefs)
            worldPrefs to true
        } catch (_: SecurityException) {
            val privatePrefs = appContext.getSharedPreferences(
                SyncContract.PREFS_NAME,
                Context.MODE_PRIVATE
            )
            privatePrefs to false
        }
    }

    private fun migratePrivateToWorldReadableIfNeeded(worldPrefs: SharedPreferences) {
        runCatching {
            val privatePrefs = appContext.getSharedPreferences(
                SyncContract.PREFS_NAME,
                Context.MODE_PRIVATE
            )
            if (privatePrefs === worldPrefs) return
            val worldConfig = ConfigCodec.readFromPreferences(worldPrefs)
            val privateConfig = ConfigCodec.readFromPreferences(privatePrefs)
            if (privateConfig != null &&
                (worldConfig == null || privateConfig.lastUpdated > worldConfig.lastUpdated)
            ) {
                val migrated = if (privateConfig.lastUpdated > 0L) {
                    privateConfig
                } else {
                    privateConfig.copy(lastUpdated = System.currentTimeMillis())
                }
                ConfigCodec.writeToPreferences(worldPrefs, migrated)
            }
        }
    }

    companion object {
        @Volatile
        private var instance: ModuleConfigRepository? = null

        fun getInstance(context: Context): ModuleConfigRepository {
            return instance ?: synchronized(this) {
                instance ?: ModuleConfigRepository(context.applicationContext ?: context).also {
                    instance = it
                }
            }
        }

        internal fun createForTest(context: Context): ModuleConfigRepository {
            return ModuleConfigRepository(context)
        }
    }
}
