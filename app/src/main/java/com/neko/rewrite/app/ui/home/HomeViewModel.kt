package com.neko.rewrite.app.ui.home

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.neko.rewrite.app.NekoApp
import com.neko.rewrite.core.ai.AiClient
import com.neko.rewrite.core.model.ErrorKind
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.core.model.PersonaSlot
import com.neko.rewrite.core.pipeline.EscapeRule
import com.neko.rewrite.core.pipeline.RewriteGuard
import com.neko.rewrite.sync.ConfigStorageStatus
import com.neko.rewrite.sync.ModuleConfigRepository
import com.neko.rewrite.sync.PersonaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

enum class PlaygroundOutcomeKind {
    REWRITTEN,
    UNCHANGED,
    SKIPPED_ESCAPE,
    SKIPPED_FILTER
}

sealed interface PlaygroundState {
    data object Idle : PlaygroundState
    data object Running : PlaygroundState
    data class Result(
        val kind: PlaygroundOutcomeKind,
        val original: String,
        val output: String,
        val elapsedMs: Long
    ) : PlaygroundState

    data class Error(
        val kind: ErrorKind,
        val message: String,
        val elapsedMs: Long
    ) : PlaygroundState
}

data class HomeUiState(
    val config: ModuleConfig,
    val activePersonaName: String?,
    val storageStatus: ConfigStorageStatus,
    val playgroundInput: String,
    val playgroundState: PlaygroundState,
    val appVersionLabel: String
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: ModuleConfigRepository = NekoApp.repositoryOf(application)
    private val personaRepository: PersonaRepository = NekoApp.personaRepositoryOf(application)
    private val aiClient: AiClient = NekoApp.aiClientOf(application)

    private val appVersionLabel: String = resolveAppVersion(application)
    private val _playgroundInput = MutableStateFlow("明天有空一起吃饭吗？")
    private val _playgroundState = MutableStateFlow<PlaygroundState>(PlaygroundState.Idle)

    val uiState: StateFlow<HomeUiState> = combine(
        repository.configFlow,
        personaRepository.personasFlow,
        repository.storageStatusFlow,
        _playgroundInput,
        _playgroundState
    ) { config, personas, storageStatus, input, playgroundState ->
        val matched = personas.firstOrNull { it.prompt.trim() == config.systemPrompt.trim() }
        HomeUiState(
            config = config,
            activePersonaName = matched?.name,
            storageStatus = storageStatus,
            playgroundInput = input,
            playgroundState = playgroundState,
            appVersionLabel = appVersionLabel
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = run {
            val cfg = repository.configFlow.value
            val matched = personaRepository.findMatchingSlot(cfg.systemPrompt)
            HomeUiState(
                config = cfg,
                activePersonaName = matched?.name,
                storageStatus = repository.storageStatusFlow.value,
                playgroundInput = _playgroundInput.value,
                playgroundState = PlaygroundState.Idle,
                appVersionLabel = appVersionLabel
            )
        }
    )

    fun setModuleEnabled(enabled: Boolean) {
        repository.updateEnabled(enabled)
    }

    fun refreshStatus() {
        repository.reload()
    }

    fun updatePlaygroundInput(text: String) {
        _playgroundInput.value = text
    }

    fun clearPlaygroundResult() {
        _playgroundState.value = PlaygroundState.Idle
    }

    fun runPlaygroundRewrite() {
        if (_playgroundState.value is PlaygroundState.Running) return
        val rawInput = _playgroundInput.value
        if (rawInput.isBlank()) {
            _playgroundState.value = PlaygroundState.Error(
                kind = ErrorKind.INVALID_INPUT,
                message = "请先输入一句想要试改的消息文本",
                elapsedMs = 0L
            )
            return
        }

        // Mirror SendMsgHook pipeline: 1) EscapeRule -> 2) RewriteGuard -> 3) Config check -> 4) AiClient
        when (val decision = EscapeRule.evaluate(rawInput)) {
            is EscapeRule.Decision.StripAndSkip -> {
                _playgroundState.value = PlaygroundState.Result(
                    kind = PlaygroundOutcomeKind.SKIPPED_ESCAPE,
                    original = rawInput,
                    output = decision.strippedText,
                    elapsedMs = 0L
                )
                return
            }
            EscapeRule.Decision.KeepRawAndSkip -> {
                _playgroundState.value = PlaygroundState.Result(
                    kind = PlaygroundOutcomeKind.SKIPPED_ESCAPE,
                    original = rawInput,
                    output = rawInput,
                    elapsedMs = 0L
                )
                return
            }
            EscapeRule.Decision.Normal -> Unit
        }

        if (RewriteGuard.shouldSkipRewrite(rawInput)) {
            _playgroundState.value = PlaygroundState.Result(
                kind = PlaygroundOutcomeKind.SKIPPED_FILTER,
                original = rawInput,
                output = rawInput,
                elapsedMs = 0L
            )
            return
        }

        val snapshot = repository.configFlow.value
        if (snapshot.apiEndpoint.isBlank() || snapshot.apiKey.isBlank() || snapshot.model.isBlank()) {
            _playgroundState.value = PlaygroundState.Error(
                kind = ErrorKind.INVALID_INPUT,
                message = "尚未完善 API 端点、API Key 或模型名称，请先前往接口页配置",
                elapsedMs = 0L
            )
            return
        }

        _playgroundState.value = PlaygroundState.Running
        viewModelScope.launch {
            val startNanos = System.nanoTime()
            val callResult = withContext(Dispatchers.IO) {
                aiClient.requestRewrite(
                    originalText = rawInput,
                    config = snapshot,
                    timeoutMs = snapshot.rewriteTimeoutMs
                )
            }
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)

            _playgroundState.value = when (callResult) {
                is AiClient.ChatCallResult.Success -> {
                    val sanitized = RewriteGuard.sanitize(rawInput, callResult.content)
                    if (sanitized.isBlank()) {
                        PlaygroundState.Error(
                            kind = ErrorKind.PARSE,
                            message = "AI 返回内容为空",
                            elapsedMs = elapsedMs
                        )
                    } else if (sanitized == rawInput) {
                        PlaygroundState.Result(
                            kind = PlaygroundOutcomeKind.UNCHANGED,
                            original = rawInput,
                            output = sanitized,
                            elapsedMs = elapsedMs
                        )
                    } else {
                        PlaygroundState.Result(
                            kind = PlaygroundOutcomeKind.REWRITTEN,
                            original = rawInput,
                            output = sanitized,
                            elapsedMs = elapsedMs
                        )
                    }
                }
                is AiClient.ChatCallResult.Failure -> {
                    PlaygroundState.Error(
                        kind = callResult.kind,
                        message = callResult.message,
                        elapsedMs = elapsedMs
                    )
                }
            }
        }
    }

    companion object {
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
