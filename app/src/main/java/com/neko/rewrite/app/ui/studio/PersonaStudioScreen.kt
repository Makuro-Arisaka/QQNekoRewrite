package com.neko.rewrite.app.ui.studio

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neko.rewrite.app.theme.LocalNekoStatusColors
import com.neko.rewrite.app.ui.common.FeedbackCardBanner
import com.neko.rewrite.core.model.StudioChatMessage
import com.neko.rewrite.core.persona.ParsedPersonaBlock
import com.neko.rewrite.core.persona.PersonaDesignerPrompt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonaStudioScreen(
    viewModel: PersonaStudioViewModel,
    uiState: PersonaStudioUiState,
    bottomBar: @Composable () -> Unit,
    showSpecGuideSheet: Boolean,
    onDismissSpecGuideSheet: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenApiConfig: () -> Unit,
    onOpenPromptEditor: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var manualImportName by remember { mutableStateOf("") }

    val showToast: (String) -> Unit = { msg ->
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(uiState.pendingManualImportPrompt) {
        if (uiState.pendingManualImportPrompt != null) {
            manualImportName = ""
        }
    }

    // Keep pinned to latest message during active streaming or when user sends a new turn.
    val tailKey = uiState.messages.lastOrNull()?.let { "${it.id}:${it.content.length}:${it.reasoning.length}" }
    LaunchedEffect(uiState.activeSessionId, uiState.messages.size, tailKey) {
        if (uiState.messages.isNotEmpty()) {
            val lastIdx = uiState.messages.lastIndex
            val layout = listState.layoutInfo
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (uiState.streamingMessageId != null || lastVisible >= lastIdx - 2) {
                listState.scrollToItem(lastIdx)
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(
                            imageVector = Icons.Rounded.Menu,
                            contentDescription = "打开对话历史"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = uiState.activeSessionTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = if (uiState.hasValidApiConfig) {
                            uiState.activeModelName
                        } else {
                            "未配置 AI 模型"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::startNewChat) {
                        Icon(
                            imageVector = Icons.Rounded.AddComment,
                            contentDescription = "开启新对话"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            if (!uiState.hasValidApiConfig) {
                ApiMissingBanner(
                    onOpenApiConfig = onOpenApiConfig,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (uiState.messages.isEmpty()) {
                    StudioEmptyWelcome(
                        activePersonaName = uiState.activeQqPersonaName,
                        onSelectStarter = { starter ->
                            viewModel.sendQuickStarter(starter)
                        },
                        onOptimizeCurrent = viewModel::sendOptimizeCurrentPersona
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(uiState.messages, key = { it.id }) { msg ->
                            if (msg.role == PersonaStudioViewModel.ROLE_USER) {
                                UserChatBubble(message = msg)
                            } else {
                                val isStreamingThis = msg.id == uiState.streamingMessageId
                                AssistantChatCard(
                                    message = msg,
                                    isStreaming = isStreamingThis,
                                    isThinking = isStreamingThis && uiState.isStreamingThinking,
                                    uiState = uiState,
                                    onImportPersona = viewModel::requestImportPersona,
                                    onManualImport = viewModel::openManualImportDialog,
                                    onRequestRepair = viewModel::sendRepairRequest,
                                    onRetry = { viewModel.retryAssistantTurn(msg.id) },
                                    onOpenPromptEditor = onOpenPromptEditor,
                                    onCopied = showToast
                                )
                            }
                        }
                    }
                }
            }

            StudioInputComposer(
                inputText = uiState.inputText,
                isGenerating = uiState.streamingMessageId != null,
                onInputChange = viewModel::updateInputText,
                onSend = viewModel::sendCurrentInput,
                onStop = viewModel::stopGeneration
            )
        }
    }

    // Same-name custom slot conflict confirmation
    uiState.pendingConflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = viewModel::dismissConflictDialog,
            title = { Text("已存在同名存档") },
            text = {
                Text("本地已有名为「${conflict.existingSlot.name}」的人设存档。要直接覆盖它，还是另存为「${conflict.suggestedAliasName}」？（不会修改当前 QQ 生效配置）")
            },
            confirmButton = {
                Button(onClick = viewModel::overwriteConflictingSlot) {
                    Text("覆盖原存档")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = viewModel::dismissConflictDialog) {
                        Text("取消")
                    }
                    TextButton(onClick = viewModel::saveConflictingAsNewSlot) {
                        Text("另存为新档")
                    }
                }
            }
        )
    }

    // Manual naming fallback when Persona header is incomplete
    if (uiState.pendingManualImportPrompt != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissManualImportDialog,
            title = { Text("手动命名导入存档") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "代码块头部缺少 `name`，但已提取到可用的人设正文。请输入存档名称即可导入：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = manualImportName,
                        onValueChange = { manualImportName = it },
                        singleLine = true,
                        label = { Text("存档名称") },
                        placeholder = { Text("例如：高冷剑修师兄") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmManualImport(manualImportName) }) {
                    Text("确认导入")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissManualImportDialog) {
                    Text("取消")
                }
            }
        )
    }

    if (showSpecGuideSheet) {
        PersonaSpecGuideBottomSheet(
            onDismiss = onDismissSpecGuideSheet
        )
    }
}

@Composable
private fun ApiMissingBanner(
    onOpenApiConfig: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusColors = LocalNekoStatusColors.current
    Surface(
        shape = MaterialTheme.shapes.small,
        color = statusColors.warnContainer,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenApiConfig)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Warning,
                contentDescription = null,
                tint = statusColors.onWarnContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "尚未配置完整 API Key 或模型，点击前往配置接口后即可对话设计人设。",
                style = MaterialTheme.typography.bodySmall,
                color = statusColors.onWarnContainer,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = statusColors.onWarnContainer
            )
        }
    }
}

@Composable
private fun StudioEmptyWelcome(
    activePersonaName: String?,
    onSelectStarter: (String) -> Unit,
    onOptimizeCurrent: () -> Unit
) {
    val scrollState = rememberScrollState()
    val quickIdeas = remember {
        listOf(
            "傲娇大小姐" to "帮我设计一个「傲娇大小姐」QQ 改写人设，自称本小姐，嘴硬心软，发问时催人回答。",
            "毒舌护短损友" to "帮我设计一个「毒舌但护短的死党损友」QQ 改写人设，说话损人带点关照，节奏轻快短句为主。",
            "慵懒温柔大姐姐" to "帮我设计一个「慵懒温柔又带点腹黑的大姐姐」QQ 改写人设，常用柔缓尾音，喜欢捉弄聊天对象。",
            "高冷精简打工人" to "帮我设计一个「外冷内吐槽的深夜打工人」人设，言简意赅、自带一点疲惫感与冷幽默。"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(56.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(14.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = "今天想捏一个什么样的人设？",
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = "描述你想要的角色性格、自称与说话习惯，AI 会按 Persona 规范生成可一键存入本地存档的提示词卡片。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(20.dp))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "optimize-current") {
                SuggestionChip(
                    onClick = onOptimizeCurrent,
                    label = {
                        Text("优化当前：${activePersonaName ?: "自定义"}")
                    }
                )
            }
            items(quickIdeas, key = { it.first }) { (label, prompt) ->
                SuggestionChip(
                    onClick = { onSelectStarter(prompt) },
                    label = { Text(label) }
                )
            }
        }
    }
}

@Composable
private fun UserChatBubble(message: StudioChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 6.dp,
                bottomStart = 18.dp,
                bottomEnd = 18.dp
            ),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Text(
                text = message.content,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun AssistantChatCard(
    message: StudioChatMessage,
    isStreaming: Boolean,
    isThinking: Boolean,
    uiState: PersonaStudioUiState,
    onImportPersona: (ParsedPersonaBlock) -> Unit,
    onManualImport: (String) -> Unit,
    onRequestRepair: (List<String>) -> Unit,
    onRetry: () -> Unit,
    onOpenPromptEditor: () -> Unit,
    onCopied: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (message.reasoning.isNotBlank() || isThinking) {
                ThinkingCollapsiblePill(
                    reasoning = message.reasoning,
                    isThinking = isThinking
                )
            }

            if (isStreaming && message.content.isBlank() && !isThinking) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "正在构思人设中…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (message.content.isNotBlank()) {
                MarkdownRenderer(
                    markdown = message.content,
                    onCopied = onCopied
                ) { personaCodeBlock ->
                    PersonaImportCard(
                        codeBlock = personaCodeBlock,
                        savedPersonas = uiState.personas,
                        onImportPersona = onImportPersona,
                        onManualImport = onManualImport,
                        onRequestRepair = onRequestRepair,
                        onOpenPromptEditor = onOpenPromptEditor,
                        onCopied = onCopied
                    )
                }
            }

            if (!message.errorDetail.isNullOrBlank()) {
                FeedbackCardBanner(
                    isSuccess = false,
                    title = "对话请求中断",
                    detail = message.errorDetail
                )
            }

            if (!isStreaming) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (message.elapsedMs > 0L) "耗时 ${message.elapsedMs} ms" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (message.content.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(message.content))
                                    onCopied("已复制完整回复")
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "复制",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }

                        TextButton(
                            onClick = onRetry,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "重新生成",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThinkingCollapsiblePill(
    reasoning: String,
    isThinking: Boolean
) {
    var expanded by remember { mutableStateOf(false) }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = reasoning.isNotBlank()) { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isThinking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = if (isThinking) "正在深度思考…" else "已深度思考（${reasoning.length} 字）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (reasoning.isNotBlank()) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded && reasoning.isNotBlank()) {
                Column {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                    Text(
                        text = reasoning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioInputComposer(
    inputText: String,
    isGenerating: Boolean,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = onInputChange,
                    minLines = 1,
                    maxLines = 4,
                    placeholder = { Text("告诉 AI 你想设计什么样的人设…") },
                    shape = RoundedCornerShape(22.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                        unfocusedBorderColor = Color.Transparent
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    keyboardActions = KeyboardActions(),
                    modifier = Modifier.weight(1f)
                )

                if (isGenerating) {
                    FilledTonalIconButton(
                        onClick = onStop,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = "停止生成"
                        )
                    }
                } else {
                    FilledIconButton(
                        onClick = {
                            keyboardController?.hide()
                            onSend()
                        },
                        enabled = inputText.isNotBlank(),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "发送"
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PersonaSpecGuideBottomSheet(
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scrollState = rememberScrollState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MarkdownRenderer(markdown = PersonaDesignerPrompt.SPEC_GUIDE_MARKDOWN)
        }
    }
}
