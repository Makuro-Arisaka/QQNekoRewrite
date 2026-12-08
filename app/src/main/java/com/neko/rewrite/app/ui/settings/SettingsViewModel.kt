package com.neko.rewrite.app.ui.settings

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.neko.rewrite.app.NekoApp
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.sync.ConfigBroadcast
import com.neko.rewrite.sync.ConfigStorageStatus
import com.neko.rewrite.sync.ModuleConfigRepository
import com.neko.rewrite.sync.PersonaRepository
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn

data class SettingsHomeUiState(
    val config: ModuleConfig,
    val activePersonaName: String?,
    val personaCount: Int,
    val storageStatus: ConfigStorageStatus,
    val appVersionLabel: String
)

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: ModuleConfigRepository = NekoApp.repositoryOf(application)
    private val personaRepository: PersonaRepository = NekoApp.personaRepositoryOf(application)
    private val appVersionLabel: String = resolveAppVersion(application)

    private val _snackbarEvents = Channel<String>(Channel.BUFFERED)
    val snackbarEvents: Flow<String> = _snackbarEvents.receiveAsFlow()

    val uiState: StateFlow<SettingsHomeUiState> = combine(
        repository.configFlow,
        personaRepository.personasFlow,
        repository.storageStatusFlow
    ) { config, personas, storageStatus ->
        val matched = personas.firstOrNull { it.prompt.trim() == config.systemPrompt.trim() }
        SettingsHomeUiState(
            config = config,
            activePersonaName = matched?.name,
            personaCount = personas.size,
            storageStatus = storageStatus,
            appVersionLabel = appVersionLabel
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = run {
            val cfg = repository.configFlow.value
            val personas = personaRepository.currentPersonas
            val matched = personas.firstOrNull { it.prompt.trim() == cfg.systemPrompt.trim() }
            SettingsHomeUiState(
                config = cfg,
                activePersonaName = matched?.name,
                personaCount = personas.size,
                storageStatus = repository.storageStatusFlow.value,
                appVersionLabel = appVersionLabel
            )
        }
    )

    fun setAsyncRewrite(enabled: Boolean) {
        repository.updateTransform { it.copy(asyncRewrite = enabled) }
    }

    fun setShowToast(enabled: Boolean) {
        repository.updateTransform { it.copy(showToast = enabled) }
    }

    fun setShowStartupToast(enabled: Boolean) {
        repository.updateTransform { it.copy(showStartupToast = enabled) }
    }

    fun setRewriteTimeoutMs(timeoutMs: Int) {
        val clamped = timeoutMs.coerceIn(MIN_TIMEOUT_MS, MAX_TIMEOUT_MS)
        repository.updateTransform { it.copy(rewriteTimeoutMs = clamped) }
        _snackbarEvents.trySend("超时阈值已设为 ${clamped / 1000.0} 秒并同步至 QQ")
    }

    fun rebroadcastConfig() {
        val latest = repository.reload()
        val ok = runCatching {
            ConfigBroadcast.send(getApplication(), latest)
            true
        }.getOrDefault(false)
        _snackbarEvents.trySend(
            if (ok) "已向 QQ 重新推送当前完整配置"
            else "配置推送发送失败，请检查 QQ 状态"
        )
    }

    companion object {
        const val MIN_TIMEOUT_MS = 1_000
        const val MAX_TIMEOUT_MS = 60_000

        private fun resolveAppVersion(application: Application): String {
            return try {
                val pm = application.packageManager
                val pkgInfo: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        application.packageName,
                        PackageManager.PackageInfoFlags.of(0)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(application.packageName, 0)
                }
                val versionName = pkgInfo.versionName ?: "2.0.0"
                val versionCode = PackageInfoCompat.getLongVersionCode(pkgInfo)
                "v$versionName ($versionCode)"
            } catch (_: Exception) {
                "v2.0.0"
            }
        }
    }
}
