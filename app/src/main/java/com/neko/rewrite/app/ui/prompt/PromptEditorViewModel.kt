package com.neko.rewrite.app.ui.prompt

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.neko.rewrite.app.NekoApp
import com.neko.rewrite.app.ui.common.UiHelpers
import com.neko.rewrite.core.ai.AiClient
import com.neko.rewrite.core.ai.PromptBuilder
import com.neko.rewrite.core.model.ChatMessage
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.core.model.PersonaSlot
import com.neko.rewrite.core.pipeline.EscapeRule
import com.neko.rewrite.core.pipeline.RewriteGuard
import com.neko.rewrite.sync.ModuleConfigRepository
import com.neko.rewrite.sync.PersonaRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

sealed interface DraftTestState {
    data object Idle : DraftTestState
    data object Running : DraftTestState
    data class Success(
        val original: String,
        val output: String,
        val elapsedMs: Long
    ) : DraftTestState

    data class Failure(
        val title: String,
        val detail: String
    ) : DraftTestState
}

data class PromptEditorUiState(
    val draftPrompt: String,
    val isDirty: Boolean,
    val isModifiedFromDefault: Boolean,
    val personas: List<PersonaSlot>,
    val matchedSlot: PersonaSlot?,
    val editableTargetSlot: PersonaSlot?,
    val hasValidApiConfig: Boolean,
    val activeModelName: String,
    val draftTestInput: String,
    val draftTestState: DraftTestState
)

class PromptEditorViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: ModuleConfigRepository = NekoApp.repositoryOf(application)
    private val personaRepository: PersonaRepository = NekoApp.personaRepositoryOf(application)
    private val aiClient: AiClient = NekoApp.aiClientOf(application)

    private val _draftPrompt = MutableStateFlow(repository.currentConfig.systemPrompt)
    private val _loadedCustomSlotId = MutableStateFlow<String?>(null)
    private val _draftTestInput = MutableStateFlow("快去把这个 bug 修了，别摸鱼了")
    private val _draftTestState = MutableStateFlow<DraftTestState>(DraftTestState.Idle)

    private val _snackbarEvents = Channel<String>(Channel.BUFFERED)
    val snackbarEvents: Flow<String> = _snackbarEvents.receiveAsFlow()

    val uiState: StateFlow<PromptEditorUiState> = combine(
        repository.configFlow,
        personaRepository.personasFlow,
        _draftPrompt,
        _loadedCustomSlotId,
        _draftTestInput,
        _draftTestState
    ) { values ->
        val saved = values[0] as ModuleConfig
        @Suppress("UNCHECKED_CAST")
        val personas = values[1] as List<PersonaSlot>
        val draftPrompt = values[2] as String
        val loadedCustomId = values[3] as String?
        val testInput = values[4] as String
        val testState = values[5] as DraftTestState

        val normalizedDraft = draftPrompt.trim()
        val matched = personas.firstOrNull { it.prompt.trim() == normalizedDraft }
        val editableSlot = (matched?.takeUnless { it.isBuiltIn })
            ?: personas.firstOrNull { it.id == loadedCustomId && !it.isBuiltIn }

        PromptEditorUiState(
            draftPrompt = draftPrompt,
            isDirty = normalizedDraft != saved.systemPrompt.trim(),
            isModifiedFromDefault = normalizedDraft != PromptBuilder.DEFAULT_PROMPT.trim(),
            personas = personas,
            matchedSlot = matched,
            editableTargetSlot = editableSlot,
            hasValidApiConfig = saved.apiEndpoint.isNotBlank() &&
                saved.apiKey.isNotBlank() &&
                saved.model.isNotBlank(),
            activeModelName = saved.model,
            draftTestInput = testInput,
            draftTestState = testState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = run {
            val saved = repository.configFlow.value
            val personas = personaRepository.currentPersonas
            val draftPrompt = _draftPrompt.value
            val normalizedDraft = draftPrompt.trim()
            val matched = personas.firstOrNull { it.prompt.trim() == normalizedDraft }
            PromptEditorUiState(
                draftPrompt = draftPrompt,
                isDirty = false,
                isModifiedFromDefault = normalizedDraft != PromptBuilder.DEFAULT_PROMPT.trim(),
                personas = personas,
                matchedSlot = matched,
                editableTargetSlot = matched?.takeUnless { it.isBuiltIn },
                hasValidApiConfig = saved.apiEndpoint.isNotBlank() &&
                    saved.apiKey.isNotBlank() &&
                    saved.model.isNotBlank(),
                activeModelName = saved.model,
                draftTestInput = _draftTestInput.value,
                draftTestState = DraftTestState.Idle
            )
        }
    )

    fun resetDraftFromSaved() {
        val saved = repository.reload()
        personaRepository.reload()
        _draftPrompt.value = saved.systemPrompt
        val matched = personaRepository.findMatchingSlot(saved.systemPrompt)
        _loadedCustomSlotId.value = matched?.takeUnless { it.isBuiltIn }?.id
        _draftTestState.value = DraftTestState.Idle
    }

    fun updateSystemPrompt(text: String) {
        _draftPrompt.value = text
    }

    fun applySlotToDraft(slot: PersonaSlot) {
        val alreadySame = _draftPrompt.value.trim() == slot.prompt.trim()
        _draftPrompt.value = slot.prompt
        _loadedCustomSlotId.value = if (slot.isBuiltIn) null else slot.id
        _draftTestState.value = DraftTestState.Idle
        _snackbarEvents.trySend(
            if (alreadySame) "当前草稿已经是「${slot.name}」"
            else "已载入「${slot.name}」到草稿区，可试改后点击右上角「保存」生效"
        )
    }

    fun saveDraftAsNewSlot(name: String): Boolean {
        val trimmedName = name.trim()
        val trimmedPrompt = _draftPrompt.value.trim()
        if (trimmedName.isEmpty()) {
            _snackbarEvents.trySend("请输入人设存档名称")
            return false
        }
        if (trimmedPrompt.isEmpty()) {
            _snackbarEvents.trySend("人设文本不能为空")
            return false
        }
        val created = personaRepository.saveAsNew(trimmedName, trimmedPrompt)
        _loadedCustomSlotId.value = created.id
        _snackbarEvents.trySend("已将当前草稿保存为存档「${created.name}」")
        return true
    }

    fun overwriteSlotWithDraft(slotId: String): Boolean {
        val trimmedPrompt = _draftPrompt.value.trim()
        if (trimmedPrompt.isEmpty()) {
            _snackbarEvents.trySend("人设文本不能为空")
            return false
        }
        val updated = personaRepository.overwrite(slotId, trimmedPrompt) ?: run {
            _snackbarEvents.trySend("内置人设不可直接覆盖，请选择另存为新存档")
            return false
        }
        _loadedCustomSlotId.value = updated.id
        _snackbarEvents.trySend("已用当前草稿覆盖更新存档「${updated.name}」")
        return true
    }

    fun renameSlot(slotId: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            _snackbarEvents.trySend("存档名称不能为空")
            return false
        }
        val renamed = personaRepository.rename(slotId, trimmed) ?: return false
        _snackbarEvents.trySend("存档已重命名为「${renamed.name}」")
        return true
    }

    fun deleteSlot(slotId: String) {
        val target = personaRepository.currentPersonas.find { it.id == slotId }
        if (personaRepository.delete(slotId)) {
            if (_loadedCustomSlotId.value == slotId) {
                _loadedCustomSlotId.value = null
            }
            _snackbarEvents.trySend("已删除存档「${target?.name ?: ""}」")
        }
    }

    fun resetToDefaultPrompt() {
        if (_draftPrompt.value.trim() == PromptBuilder.DEFAULT_PROMPT.trim()) {
            _snackbarEvents.trySend("当前已经是默认猫娘人设")
            return
        }
        _draftPrompt.value = PromptBuilder.DEFAULT_PROMPT
        _loadedCustomSlotId.value = null
        _snackbarEvents.trySend("已还原为默认猫娘人设，点击右上角「保存」生效")
    }

    fun previewAssembledMessages(): List<ChatMessage> {
        return PromptBuilder.buildMessages(
            systemPrompt = _draftPrompt.value,
            originalText = "明天有空一起吃饭吗？"
        )
    }

    fun updateDraftTestInput(text: String) {
        _draftTestInput.value = text
    }

    fun runDraftTest() {
        if (_draftTestState.value is DraftTestState.Running) return
        val input = _draftTestInput.value
        if (input.isBlank()) {
            _draftTestState.value = DraftTestState.Failure("输入为空", "请输入想要试改的句子")
            return
        }

        when (val decision = EscapeRule.evaluate(input)) {
            is EscapeRule.Decision.StripAndSkip -> {
                _draftTestState.value = DraftTestState.Success(input, decision.strippedText, 0L)
                return
            }
            EscapeRule.Decision.KeepRawAndSkip -> {
                _draftTestState.value = DraftTestState.Success(input, input, 0L)
                return
            }
            EscapeRule.Decision.Normal -> Unit
        }

        if (RewriteGuard.shouldSkipRewrite(input)) {
            _draftTestState.value = DraftTestState.Success(input, input, 0L)
            return
        }

        val saved = repository.configFlow.value
        if (saved.apiEndpoint.isBlank() || saved.apiKey.isBlank() || saved.model.isBlank()) {
            _draftTestState.value = DraftTestState.Failure(
                "尚未配置接口或模型",
                "请先前往「AI 接口与模型」填写端点、API Key 并选择模型"
            )
            return
        }

        val testConfig = saved.copy(
            systemPrompt = _draftPrompt.value.trim().ifBlank { PromptBuilder.DEFAULT_PROMPT }
        )

        _draftTestState.value = DraftTestState.Running
        viewModelScope.launch {
            val startNanos = System.nanoTime()
            val result = withContext(Dispatchers.IO) {
                aiClient.requestRewrite(input, testConfig, testConfig.rewriteTimeoutMs)
            }
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)

            _draftTestState.value = when (result) {
                is AiClient.ChatCallResult.Success -> {
                    val sanitized = RewriteGuard.sanitize(input, result.content)
                    if (sanitized.isBlank()) {
                        DraftTestState.Failure("解析异常", "AI 返回内容为空")
                    } else {
                        DraftTestState.Success(input, sanitized, elapsedMs)
                    }
                }
                is AiClient.ChatCallResult.Failure -> {
                    DraftTestState.Failure(
                        title = "试改失败 · ${UiHelpers.errorKindLabel(result.kind)}",
                        detail = result.message
                    )
                }
            }
        }
    }

    fun saveActivePromptToQq(): Boolean {
        val prompt = _draftPrompt.value.trim()
        if (prompt.isEmpty()) {
            _snackbarEvents.trySend("系统提示词不能为空（可点击右上角重置图标恢复默认）")
            return false
        }

        return try {
            repository.updateTransform(broadcast = true) { latest ->
                latest.copy(systemPrompt = prompt)
            }
            _draftPrompt.value = prompt
            _snackbarEvents.trySend("人设提示词已保存并同步至 QQ")
            true
        } catch (e: Exception) {
            _snackbarEvents.trySend("保存失败: ${e.message ?: e.javaClass.simpleName}")
            false
        }
    }
}
