package com.neko.rewrite.app.ui.studio

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.neko.rewrite.app.NekoApp
import com.neko.rewrite.app.ui.common.UiHelpers
import com.neko.rewrite.core.ai.AiClient
import com.neko.rewrite.core.ai.ThinkStreamSplitter
import com.neko.rewrite.core.markdown.MarkdownBlock
import com.neko.rewrite.core.markdown.MarkdownParser
import com.neko.rewrite.core.model.ChatMessage
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.core.model.PersonaSlot
import com.neko.rewrite.core.model.StudioChatMessage
import com.neko.rewrite.core.model.StudioChatSession
import com.neko.rewrite.core.persona.ParsedPersonaBlock
import com.neko.rewrite.core.persona.PersonaBlockParser
import com.neko.rewrite.core.persona.PersonaDesignerPrompt
import com.neko.rewrite.core.persona.PersonaParseResult
import com.neko.rewrite.sync.GroupedSessions
import com.neko.rewrite.sync.ModuleConfigRepository
import com.neko.rewrite.sync.PersonaRepository
import com.neko.rewrite.sync.StudioChatRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import okhttp3.Call
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ActiveStreamingOverlay(
    val sessionId: String,
    val messageId: String,
    val content: String,
    val reasoning: String,
    val isThinking: Boolean
)

data class ImportNameConflict(
    val parsed: ParsedPersonaBlock,
    val existingSlot: PersonaSlot,
    val suggestedAliasName: String
)

data class PersonaStudioUiState(
    val sessions: List<StudioChatSession>,
    val groupedSessions: List<GroupedSessions>,
    val activeSessionId: String?,
    val activeSessionTitle: String,
    val messages: List<StudioChatMessage>,
    val streamingMessageId: String?,
    val isStreamingThinking: Boolean,
    val inputText: String,
    val hasValidApiConfig: Boolean,
    val activeModelName: String,
    val personas: List<PersonaSlot>,
    val activeQqPrompt: String,
    val activeQqPersonaName: String?,
    val pendingConflict: ImportNameConflict?,
    val pendingManualImportPrompt: String?
)

class PersonaStudioViewModel(application: Application) : AndroidViewModel(application) {

    private val configRepository: ModuleConfigRepository = NekoApp.repositoryOf(application)
    private val personaRepository: PersonaRepository = NekoApp.personaRepositoryOf(application)
    private val chatRepository: StudioChatRepository = NekoApp.studioChatRepositoryOf(application)
    private val aiClient: AiClient = NekoApp.aiClientOf(application)

    private val _inputText = MutableStateFlow("")
    private val _streamingOverlay = MutableStateFlow<ActiveStreamingOverlay?>(null)
    private val _pendingConflict = MutableStateFlow<ImportNameConflict?>(null)
    private val _pendingManualImportPrompt = MutableStateFlow<String?>(null)

    private val _snackbarEvents = Channel<String>(Channel.BUFFERED)
    val snackbarEvents: Flow<String> = _snackbarEvents.receiveAsFlow()

    @Volatile
    private var activeCall: Call? = null
    private var activeStreamJob: Job? = null

    val uiState: StateFlow<PersonaStudioUiState> = combine(
        chatRepository.sessionsFlow,
        chatRepository.activeSessionIdFlow,
        _streamingOverlay,
        _inputText,
        configRepository.configFlow,
        personaRepository.personasFlow,
        _pendingConflict,
        _pendingManualImportPrompt
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val sessions = values[0] as List<StudioChatSession>
        val activeId = values[1] as String?
        val overlay = values[2] as ActiveStreamingOverlay?
        val input = values[3] as String
        val config = values[4] as ModuleConfig
        @Suppress("UNCHECKED_CAST")
        val personas = values[5] as List<PersonaSlot>
        val conflict = values[6] as ImportNameConflict?
        val manualPrompt = values[7] as String?

        buildUiState(
            sessions = sessions,
            activeId = activeId,
            overlay = overlay,
            input = input,
            config = config,
            personas = personas,
            conflict = conflict,
            manualPrompt = manualPrompt
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = buildUiState(
            sessions = chatRepository.currentSessions,
            activeId = chatRepository.currentActiveSessionId,
            overlay = _streamingOverlay.value,
            input = _inputText.value,
            config = configRepository.currentConfig,
            personas = personaRepository.currentPersonas,
            conflict = _pendingConflict.value,
            manualPrompt = _pendingManualImportPrompt.value
        )
    )

    private fun buildUiState(
        sessions: List<StudioChatSession>,
        activeId: String?,
        overlay: ActiveStreamingOverlay?,
        input: String,
        config: ModuleConfig,
        personas: List<PersonaSlot>,
        conflict: ImportNameConflict?,
        manualPrompt: String?
    ): PersonaStudioUiState {
        val activeSession = activeId?.let { id -> sessions.firstOrNull { it.id == id } }
        val baseMessages = activeSession?.messages.orEmpty()
        val effectiveOverlay = overlay?.takeIf { it.sessionId == activeId }
        val mergedMessages = if (effectiveOverlay != null) {
            baseMessages + StudioChatMessage(
                id = effectiveOverlay.messageId,
                role = ROLE_ASSISTANT,
                content = effectiveOverlay.content,
                reasoning = effectiveOverlay.reasoning,
                createdAt = System.currentTimeMillis()
            )
        } else {
            baseMessages
        }

        val activeMatchedSlot = personas.firstOrNull {
            it.prompt.trim() == config.systemPrompt.trim()
        }

        return PersonaStudioUiState(
            sessions = sessions,
            groupedSessions = StudioChatRepository.groupByRecency(sessions),
            activeSessionId = activeSession?.id,
            activeSessionTitle = activeSession?.title ?: "新对话",
            messages = mergedMessages,
            streamingMessageId = effectiveOverlay?.messageId,
            isStreamingThinking = effectiveOverlay?.isThinking == true,
            inputText = input,
            hasValidApiConfig = config.apiEndpoint.isNotBlank() &&
                config.apiKey.isNotBlank() &&
                config.model.isNotBlank(),
            activeModelName = config.model,
            personas = personas,
            activeQqPrompt = config.systemPrompt,
            activeQqPersonaName = activeMatchedSlot?.name,
            pendingConflict = conflict,
            pendingManualImportPrompt = manualPrompt
        )
    }

    fun updateInputText(text: String) {
        _inputText.value = text
    }

    fun startNewChat() {
        if (_streamingOverlay.value != null) {
            stopGeneration()
        }
        if (chatRepository.currentActiveSessionId == null && uiState.value.messages.isEmpty()) {
            _snackbarEvents.trySend("当前已经是新对话")
            return
        }
        chatRepository.startNewChat()
    }

    fun selectSession(sessionId: String) {
        if (chatRepository.currentActiveSessionId == sessionId) return
        if (_streamingOverlay.value != null) {
            stopGeneration()
        }
        chatRepository.selectSession(sessionId)
    }

    fun renameSession(sessionId: String, newTitle: String): Boolean {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) {
            _snackbarEvents.trySend("对话标题不能为空")
            return false
        }
        val updated = chatRepository.renameSession(sessionId, trimmed) ?: return false
        _snackbarEvents.trySend("对话已重命名为「${updated.title}」")
        return true
    }

    fun deleteSession(sessionId: String) {
        if (_streamingOverlay.value?.sessionId == sessionId) {
            stopGeneration()
        }
        if (chatRepository.deleteSession(sessionId)) {
            _snackbarEvents.trySend("已删除该历史对话")
        }
    }

    fun sendCurrentInput() {
        sendPrompt(_inputText.value, clearInput = true)
    }

    fun sendQuickStarter(prompt: String) {
        sendPrompt(prompt, clearInput = false)
    }

    fun sendOptimizeCurrentPersona() {
        val cfg = configRepository.currentConfig
        val activeName = personaRepository.findMatchingSlot(cfg.systemPrompt)?.name
        val prompt = PersonaDesignerPrompt.buildOptimizeExistingPrompt(
            currentName = activeName,
            currentPrompt = cfg.systemPrompt
        )
        sendPrompt(prompt, clearInput = false)
    }

    fun sendRepairRequest(parseErrors: List<String>) {
        sendPrompt(PersonaDesignerPrompt.buildRepairPrompt(parseErrors), clearInput = false)
    }

    fun retryAssistantTurn(assistantMessageId: String) {
        if (_streamingOverlay.value != null) {
            _snackbarEvents.trySend("正在生成中，请先停止当前回复")
            return
        }
        val session = chatRepository.currentActiveSession ?: return
        val messages = session.messages
        val targetIndex = messages.indexOfFirst { it.id == assistantMessageId }
        if (targetIndex < 0) return

        val precedingUser = messages.subList(0, targetIndex).lastOrNull { it.role == ROLE_USER }
        if (precedingUser == null) {
            _snackbarEvents.trySend("未找到对应的用户提问，无法重试")
            return
        }

        val updatedSession = chatRepository.truncateFromMessage(session.id, assistantMessageId) ?: return
        launchStreamingReply(
            sessionId = updatedSession.id,
            historyForApi = updatedSession.messages
        )
    }

    fun stopGeneration() {
        activeCall?.cancel()
    }

    private fun sendPrompt(rawPrompt: String, clearInput: Boolean) {
        if (_streamingOverlay.value != null) {
            _snackbarEvents.trySend("请等待当前回复完成或先点击停止")
            return
        }

        val trimmed = rawPrompt.trim()
        if (trimmed.isEmpty()) {
            _snackbarEvents.trySend("请输入想设计的人设要求")
            return
        }

        val config = configRepository.currentConfig
        if (config.apiEndpoint.isBlank() || config.apiKey.isBlank() || config.model.isBlank()) {
            _snackbarEvents.trySend("请先在「AI 接口与模型」填好端点、API Key 并选择模型")
            return
        }

        val userMsg = StudioChatMessage(
            id = "msg-${UUID.randomUUID()}",
            role = ROLE_USER,
            content = trimmed,
            createdAt = System.currentTimeMillis()
        )

        val currentSessionId = chatRepository.currentActiveSessionId
        val session = if (currentSessionId == null) {
            chatRepository.createSession(userMsg)
        } else {
            chatRepository.appendMessage(currentSessionId, userMsg)
                ?: chatRepository.createSession(userMsg)
        }

        if (clearInput) {
            _inputText.value = ""
        }

        launchStreamingReply(
            sessionId = session.id,
            historyForApi = session.messages,
            configSnapshot = config
        )
    }

    private fun launchStreamingReply(
        sessionId: String,
        historyForApi: List<StudioChatMessage>,
        configSnapshot: ModuleConfig = configRepository.currentConfig
    ) {
        val assistantMsgId = "msg-${UUID.randomUUID()}"
        val requestMessages = buildContextMessages(historyForApi)
        val splitter = ThinkStreamSplitter()

        _streamingOverlay.value = ActiveStreamingOverlay(
            sessionId = sessionId,
            messageId = assistantMsgId,
            content = "",
            reasoning = "",
            isThinking = false
        )

        activeStreamJob = viewModelScope.launch {
            val startNanos = System.nanoTime()
            var lastUiEmitNanos = 0L

            fun emitOverlay(force: Boolean = false) {
                val now = System.nanoTime()
                if (!force && now - lastUiEmitNanos < STREAM_UI_THROTTLE_NANOS) return
                lastUiEmitNanos = now
                val snap = splitter.snapshot()
                _streamingOverlay.value = ActiveStreamingOverlay(
                    sessionId = sessionId,
                    messageId = assistantMsgId,
                    content = snap.visibleContent,
                    reasoning = snap.reasoning,
                    isThinking = snap.isThinking
                )
            }

            val result = withContext(Dispatchers.IO) {
                aiClient.streamChat(
                    messages = requestMessages,
                    config = configSnapshot,
                    onCallCreated = { call -> activeCall = call },
                    onReasoningDelta = { delta ->
                        splitter.appendReasoning(delta)
                        emitOverlay()
                    },
                    onContentDelta = { delta ->
                        splitter.appendContent(delta)
                        emitOverlay()
                    }
                )
            }

            activeCall = null
            splitter.finish()
            val finalSnap = splitter.snapshot()
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos)
            _streamingOverlay.value = null

            when (result) {
                is AiClient.StreamChatResult.Success -> {
                    val savedMsg = StudioChatMessage(
                        id = assistantMsgId,
                        role = ROLE_ASSISTANT,
                        content = finalSnap.visibleContent.trim(),
                        reasoning = finalSnap.reasoning,
                        createdAt = System.currentTimeMillis(),
                        elapsedMs = elapsedMs
                    )
                    chatRepository.appendMessage(sessionId, savedMsg)
                    maybeAutoTitleFromOutput(sessionId, savedMsg.content)
                }

                is AiClient.StreamChatResult.Cancelled -> {
                    val partialContent = finalSnap.visibleContent.trim()
                    val partialReasoning = finalSnap.reasoning
                    if (partialContent.isNotEmpty() || partialReasoning.isNotEmpty()) {
                        val interruptedContent = if (partialContent.isNotEmpty()) {
                            "$partialContent\n\n*（已手动停止生成）*"
                        } else {
                            "*（已在思考阶段手动停止生成）*"
                        }
                        chatRepository.appendMessage(
                            sessionId,
                            StudioChatMessage(
                                id = assistantMsgId,
                                role = ROLE_ASSISTANT,
                                content = interruptedContent,
                                reasoning = partialReasoning,
                                createdAt = System.currentTimeMillis(),
                                elapsedMs = elapsedMs
                            )
                        )
                    } else {
                        _snackbarEvents.trySend("已停止生成")
                    }
                }

                is AiClient.StreamChatResult.Failure -> {
                    val partial = finalSnap.visibleContent.trim()
                    val errorTitle = "生成失败 · ${UiHelpers.errorKindLabel(result.kind)}"
                    chatRepository.appendMessage(
                        sessionId,
                        StudioChatMessage(
                            id = assistantMsgId,
                            role = ROLE_ASSISTANT,
                            content = partial,
                            reasoning = finalSnap.reasoning,
                            createdAt = System.currentTimeMillis(),
                            elapsedMs = elapsedMs,
                            errorDetail = "$errorTitle：${result.message}"
                        )
                    )
                }
            }
        }
    }

    private fun buildContextMessages(history: List<StudioChatMessage>): List<ChatMessage> {
        val validHistory = history
            .filter { it.errorDetail == null && it.content.isNotBlank() }
            .takeLast(MAX_CONTEXT_MESSAGES)
            .map { msg ->
                ChatMessage(
                    role = if (msg.role == ROLE_USER) ROLE_USER else ROLE_ASSISTANT,
                    content = msg.content
                )
            }
        return listOf(
            ChatMessage(role = "system", content = PersonaDesignerPrompt.SYSTEM_PROMPT)
        ) + validHistory
    }

    private fun maybeAutoTitleFromOutput(sessionId: String, markdown: String) {
        val blocks = MarkdownParser.parseBlocks(markdown)
        val personaBlock = blocks
            .filterIsInstance<MarkdownBlock.CodeBlock>()
            .firstOrNull { it.isClosed && it.language.equals("persona", ignoreCase = true) }
            ?: return
        val parsed = PersonaBlockParser.parse(personaBlock.code)
        if (parsed is PersonaParseResult.Valid) {
            chatRepository.applyAutoTitleFromPersona(sessionId, parsed.persona.name)
        }
    }

    // ---- One-click import strictly into local PersonaRepository ----

    fun requestImportPersona(parsed: ParsedPersonaBlock) {
        val exactMatch = personaRepository.findMatchingSlot(parsed.prompt)
        if (exactMatch != null) {
            _snackbarEvents.trySend("该人设已在本地存档「${exactMatch.name}」中")
            return
        }

        val allSlots = personaRepository.currentPersonas
        val sameNameSlot = allSlots.firstOrNull {
            it.name.trim().equals(parsed.name.trim(), ignoreCase = true)
        }

        if (sameNameSlot == null) {
            val saved = personaRepository.saveAsNew(parsed.name, parsed.prompt)
            _snackbarEvents.trySend("已导入到本地人设存档「${saved.name}」（未改动当前 QQ 生效人设）")
            return
        }

        if (sameNameSlot.isBuiltIn) {
            val aliasName = suggestNonCollidingName("${parsed.name} (定制)")
            val saved = personaRepository.saveAsNew(aliasName, parsed.prompt)
            _snackbarEvents.trySend("与内置档同名，已另存为「${saved.name}」")
            return
        }

        _pendingConflict.value = ImportNameConflict(
            parsed = parsed,
            existingSlot = sameNameSlot,
            suggestedAliasName = suggestNonCollidingName(parsed.name)
        )
    }

    fun overwriteConflictingSlot() {
        val conflict = _pendingConflict.value ?: return
        _pendingConflict.value = null
        val updated = personaRepository.overwrite(
            id = conflict.existingSlot.id,
            prompt = conflict.parsed.prompt,
            newName = conflict.parsed.name
        )
        if (updated != null) {
            _snackbarEvents.trySend("已覆盖本地人设存档「${updated.name}」")
        }
    }

    fun saveConflictingAsNewSlot() {
        val conflict = _pendingConflict.value ?: return
        _pendingConflict.value = null
        val created = personaRepository.saveAsNew(conflict.suggestedAliasName, conflict.parsed.prompt)
        _snackbarEvents.trySend("已另存为本地人设存档「${created.name}」")
    }

    fun dismissConflictDialog() {
        _pendingConflict.value = null
    }

    fun openManualImportDialog(promptBody: String) {
        _pendingManualImportPrompt.value = promptBody.trim()
    }

    fun confirmManualImport(name: String): Boolean {
        val prompt = _pendingManualImportPrompt.value?.trim().orEmpty()
        val trimmedName = name.trim()
        if (trimmedName.isEmpty()) {
            _snackbarEvents.trySend("请输入人设存档名称")
            return false
        }
        if (prompt.length < PersonaBlockParser.MIN_BODY_LENGTH) {
            _snackbarEvents.trySend("人设正文过短，无法导入")
            return false
        }
        _pendingManualImportPrompt.value = null
        val uniqueName = if (personaRepository.currentPersonas.any { it.name.equals(trimmedName, true) }) {
            suggestNonCollidingName(trimmedName)
        } else {
            trimmedName
        }
        val created = personaRepository.saveAsNew(uniqueName, prompt)
        _snackbarEvents.trySend("已手动导入到本地人设存档「${created.name}」")
        return true
    }

    fun dismissManualImportDialog() {
        _pendingManualImportPrompt.value = null
    }

    private fun suggestNonCollidingName(baseName: String): String {
        val existingNames = personaRepository.currentPersonas.map { it.name.trim().lowercase() }.toSet()
        val cleanBase = baseName.trim().ifBlank { "AI 新人设" }
        if (cleanBase.lowercase() !in existingNames) return cleanBase
        var index = 2
        while (true) {
            val candidate = "$cleanBase ($index)"
            if (candidate.lowercase() !in existingNames) return candidate
            index++
        }
    }

    override fun onCleared() {
        super.onCleared()
        activeCall?.cancel()
        activeStreamJob?.cancel()
    }

    companion object {
        const val ROLE_USER = "user"
        const val ROLE_ASSISTANT = "assistant"
        private const val MAX_CONTEXT_MESSAGES = 16
        private val STREAM_UI_THROTTLE_NANOS = TimeUnit.MILLISECONDS.toNanos(45L)
    }
}
