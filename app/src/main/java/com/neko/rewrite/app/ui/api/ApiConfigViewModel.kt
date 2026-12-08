package com.neko.rewrite.app.ui.api

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.neko.rewrite.app.NekoApp
import com.neko.rewrite.app.ui.common.UiHelpers
import com.neko.rewrite.core.ai.AiClient
import com.neko.rewrite.core.ai.ProviderPresets
import com.neko.rewrite.core.model.ModelsFetchResult
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.core.model.ProbeResult
import com.neko.rewrite.sync.ModuleConfigRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ApiDraft(
    val provider: String,
    val apiEndpoint: String,
    val apiKey: String,
    val model: String,
    val availableModels: List<String>,
    val fetchedSourceKey: Pair<String, String>?
)

sealed interface ApiProbeBannerState {
    data object Idle : ApiProbeBannerState
    data object Probing : ApiProbeBannerState
    data class Feedback(
        val isSuccess: Boolean,
        val title: String,
        val detail: String
    ) : ApiProbeBannerState
}

sealed interface ApiSnackbarEvent {
    data class Info(val message: String) : ApiSnackbarEvent
    data class PresetSwitched(val providerName: String, val previousDraft: ApiDraft) : ApiSnackbarEvent
}

data class ApiConfigUiState(
    val draft: ApiDraft,
    val isDirty: Boolean,
    val probeState: ApiProbeBannerState,
    val isFetchingModels: Boolean,
    val fetchModelsError: String?
)

class ApiConfigViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: ModuleConfigRepository = NekoApp.repositoryOf(application)
    private val aiClient: AiClient = NekoApp.aiClientOf(application)

    private val _draft = MutableStateFlow(draftFromConfig(repository.currentConfig))
    private val _probeState = MutableStateFlow<ApiProbeBannerState>(ApiProbeBannerState.Idle)
    private val _isFetchingModels = MutableStateFlow(false)
    private val _fetchModelsError = MutableStateFlow<String?>(null)

    private val _events = Channel<ApiSnackbarEvent>(Channel.BUFFERED)
    val events: Flow<ApiSnackbarEvent> = _events.receiveAsFlow()

    val uiState: StateFlow<ApiConfigUiState> = combine(
        repository.configFlow,
        _draft,
        _probeState,
        _isFetchingModels,
        _fetchModelsError
    ) { saved, draft, probeState, fetchingModels, fetchError ->
        ApiConfigUiState(
            draft = draft,
            isDirty = isDraftDirty(draft, saved),
            probeState = probeState,
            isFetchingModels = fetchingModels,
            fetchModelsError = fetchError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ApiConfigUiState(
            draft = _draft.value,
            isDirty = false,
            probeState = ApiProbeBannerState.Idle,
            isFetchingModels = false,
            fetchModelsError = null
        )
    )

    fun resetDraftFromSaved() {
        val saved = repository.reload()
        _draft.value = draftFromConfig(saved)
        _probeState.value = ApiProbeBannerState.Idle
        _fetchModelsError.value = null
    }

    fun selectProvider(providerName: String) {
        val preset = ProviderPresets.findByName(providerName) ?: return
        val current = _draft.value
        if (current.provider == preset.name) return

        val nextDraft = if (preset.name == ProviderPresets.CUSTOM_PROVIDER_NAME) {
            current.copy(
                provider = preset.name,
                availableModels = emptyList(),
                fetchedSourceKey = null
            )
        } else {
            current.copy(
                provider = preset.name,
                apiEndpoint = preset.apiEndpoint,
                model = "",
                availableModels = emptyList(),
                fetchedSourceKey = null
            )
        }
        _draft.value = nextDraft
        _probeState.value = ApiProbeBannerState.Idle
        _fetchModelsError.value = null
        _events.trySend(ApiSnackbarEvent.PresetSwitched(preset.name, current))
    }

    fun restoreDraft(previousDraft: ApiDraft) {
        _draft.value = previousDraft
        _probeState.value = ApiProbeBannerState.Idle
        _fetchModelsError.value = null
    }

    fun updateApiEndpoint(endpoint: String) {
        _draft.update {
            it.copy(
                apiEndpoint = endpoint,
                availableModels = emptyList(),
                fetchedSourceKey = null
            )
        }
        _probeState.value = ApiProbeBannerState.Idle
        _fetchModelsError.value = null
    }

    fun completeChatCompletionsSuffix() {
        val trimmed = _draft.value.apiEndpoint.trim().removeSuffix("/")
        if (trimmed.isEmpty()) return
        val completed = when {
            trimmed.endsWith("/chat/completions") -> trimmed
            trimmed.endsWith("/v1") || trimmed.endsWith("/v4") -> "$trimmed/chat/completions"
            trimmed.endsWith("/chat") -> "$trimmed/completions"
            else -> "$trimmed/v1/chat/completions"
        }
        updateApiEndpoint(completed)
    }

    fun updateApiKey(apiKey: String) {
        _draft.update {
            it.copy(
                apiKey = apiKey,
                availableModels = emptyList(),
                fetchedSourceKey = null
            )
        }
        _probeState.value = ApiProbeBannerState.Idle
        _fetchModelsError.value = null
    }

    fun updateModel(model: String) {
        _draft.update { it.copy(model = model) }
        _probeState.value = ApiProbeBannerState.Idle
    }

    fun probeCurrentDraft() {
        if (_probeState.value is ApiProbeBannerState.Probing) return
        val current = _draft.value
        val endpoint = current.apiEndpoint.trim()
        val apiKey = current.apiKey.trim()
        val model = current.model.trim()

        if (endpoint.isEmpty() || apiKey.isEmpty()) {
            _probeState.value = ApiProbeBannerState.Feedback(
                isSuccess = false,
                title = "缺少必填参数",
                detail = "请先填写 API 端点与 API Key 再进行连通性测试"
            )
            return
        }
        if (model.isEmpty()) {
            _probeState.value = ApiProbeBannerState.Feedback(
                isSuccess = false,
                title = "未选择模型",
                detail = "请先点击「模型列表」拉取并选择模型，或手动输入模型名称"
            )
            return
        }

        _probeState.value = ApiProbeBannerState.Probing
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                aiClient.probe(endpoint = endpoint, apiKey = apiKey, model = model)
            }
            _probeState.value = when (result) {
                is ProbeResult.Ok -> ApiProbeBannerState.Feedback(
                    isSuccess = true,
                    title = "连接正常 (HTTP ${result.code})",
                    detail = result.message
                )
                is ProbeResult.Failure -> ApiProbeBannerState.Feedback(
                    isSuccess = false,
                    title = "连接失败 · ${UiHelpers.errorKindLabel(result.kind)}",
                    detail = result.message
                )
            }
        }
    }

    fun fetchModelsOnSheetOpen() {
        val current = _draft.value
        val sourceKey = current.apiEndpoint.trim() to current.apiKey.trim()
        if (sourceKey.first.isEmpty() || sourceKey.second.isEmpty()) {
            _fetchModelsError.value = null
            return
        }
        if (current.fetchedSourceKey == sourceKey && current.availableModels.isNotEmpty()) {
            return
        }
        fetchModelsForCurrentDraft()
    }

    fun fetchModelsForCurrentDraft() {
        if (_isFetchingModels.value) return
        val current = _draft.value
        val endpoint = current.apiEndpoint.trim()
        val apiKey = current.apiKey.trim()

        if (endpoint.isEmpty()) {
            _fetchModelsError.value = "请先填写 API 端点地址"
            return
        }
        if (apiKey.isEmpty()) {
            _fetchModelsError.value = "请先填写 API Key 才能从服务商拉取模型列表"
            return
        }

        val requestKey = endpoint to apiKey
        _isFetchingModels.value = true
        _fetchModelsError.value = null

        viewModelScope.launch {
            val fetchResult = withContext(Dispatchers.IO) {
                aiClient.fetchModels(endpoint = endpoint, apiKey = apiKey)
            }
            _isFetchingModels.value = false
            when (fetchResult) {
                is ModelsFetchResult.Success -> {
                    val models = fetchResult.models
                    if (models.isEmpty()) {
                        _fetchModelsError.value = "服务端返回了空的模型列表，可直接手动输入模型 ID"
                    } else {
                        _draft.update { draft ->
                            if ((draft.apiEndpoint.trim() to draft.apiKey.trim()) != requestKey) {
                                draft
                            } else {
                                draft.copy(
                                    availableModels = models,
                                    fetchedSourceKey = requestKey
                                )
                            }
                        }
                    }
                }
                is ModelsFetchResult.Failure -> {
                    _fetchModelsError.value =
                        "${UiHelpers.errorKindLabel(fetchResult.kind)}：${fetchResult.message}"
                }
            }
        }
    }

    fun saveConfig(): Boolean {
        val current = _draft.value
        val endpoint = current.apiEndpoint.trim()
        val apiKey = current.apiKey.trim()
        val model = current.model.trim()

        if (endpoint.isEmpty()) {
            _events.trySend(ApiSnackbarEvent.Info("请填写 API 端点"))
            return false
        }
        if (!endpoint.startsWith("http://") && !endpoint.startsWith("https://")) {
            _events.trySend(ApiSnackbarEvent.Info("API 端点必须以 http:// 或 https:// 开头"))
            return false
        }
        if (apiKey.isEmpty()) {
            _events.trySend(ApiSnackbarEvent.Info("请填写 API Key"))
            return false
        }
        if (model.isEmpty()) {
            _events.trySend(ApiSnackbarEvent.Info("请填写或选择模型名称"))
            return false
        }

        return try {
            repository.updateTransform(broadcast = true) { latest ->
                latest.copy(
                    provider = current.provider,
                    apiEndpoint = endpoint,
                    apiKey = apiKey,
                    model = model
                )
            }
            _draft.update {
                it.copy(
                    apiEndpoint = endpoint,
                    apiKey = apiKey,
                    model = model
                )
            }
            _events.trySend(ApiSnackbarEvent.Info("接口配置已保存并热同步至 QQ"))
            true
        } catch (e: Exception) {
            _events.trySend(ApiSnackbarEvent.Info("保存失败: ${e.message ?: e.javaClass.simpleName}"))
            false
        }
    }

    companion object {
        private fun draftFromConfig(config: ModuleConfig): ApiDraft {
            val matched = ProviderPresets.findByName(config.provider)
            val providerName = matched?.name ?: config.provider.ifBlank {
                ProviderPresets.DEFAULT_PROVIDER_NAME
            }
            return ApiDraft(
                provider = providerName,
                apiEndpoint = config.apiEndpoint,
                apiKey = config.apiKey,
                model = config.model,
                availableModels = emptyList(),
                fetchedSourceKey = null
            )
        }

        private fun isDraftDirty(draft: ApiDraft, saved: ModuleConfig): Boolean {
            return draft.provider != saved.provider ||
                draft.apiEndpoint.trim() != saved.apiEndpoint.trim() ||
                draft.apiKey.trim() != saved.apiKey.trim() ||
                draft.model.trim() != saved.model.trim()
        }
    }
}
