package com.neko.rewrite.app.ui.prompt

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neko.rewrite.app.theme.LocalNekoStatusColors
import com.neko.rewrite.app.ui.common.FeedbackCardBanner
import com.neko.rewrite.app.ui.common.StatusBadge
import com.neko.rewrite.app.ui.common.UnsavedChangesDialog
import com.neko.rewrite.core.model.ChatMessage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromptEditorScreen(
    viewModel: PromptEditorViewModel,
    onOpenStudioTab: () -> Unit,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var showDiscardDialog by remember { mutableStateOf(false) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var showProtocolSheet by remember { mutableStateOf(false) }
    var showDraftTestSheet by remember { mutableStateOf(false) }
    var showPersonaSlotsSheet by remember { mutableStateOf(false) }
    var showSaveChoiceDialog by remember { mutableStateOf(false) }
    var showSaveNewDialog by remember { mutableStateOf(false) }
    var showOpenStudioConfirm by remember { mutableStateOf(false) }
    var newSlotName by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.resetDraftFromSaved()
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    val handleBack: () -> Unit = {
        if (uiState.isDirty) {
            showDiscardDialog = true
        } else {
            onNavigateBack()
        }
    }

    BackHandler(enabled = true, onBack = handleBack)

    val openSaveSlotFlow: () -> Unit = {
        if (uiState.draftPrompt.isBlank()) {
            viewModel.saveDraftAsNewSlot("")
        } else if (uiState.editableTargetSlot != null) {
            showSaveChoiceDialog = true
        } else {
            newSlotName = ""
            showSaveNewDialog = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = handleBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                },
                title = {
                    Text(
                        text = "人设提示词",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    IconButton(onClick = { showProtocolSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Visibility,
                            contentDescription = "查看完整拼装协议"
                        )
                    }
                    IconButton(
                        onClick = {
                            if (uiState.isModifiedFromDefault) {
                                showResetConfirmDialog = true
                            } else {
                                viewModel.resetToDefaultPrompt()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = "重置为默认猫娘人设"
                        )
                    }
                    if (uiState.isDirty) {
                        Button(
                            onClick = { viewModel.saveActivePromptToQq() },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text("保存")
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { viewModel.saveActivePromptToQq() },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text("保存")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { innerPadding ->
        PromptEditorContent(
            uiState = uiState,
            contentPadding = innerPadding,
            onPromptChange = viewModel::updateSystemPrompt,
            onOpenLoadSlots = { showPersonaSlotsSheet = true },
            onSaveSlotClick = openSaveSlotFlow,
            onOpenStudioTab = {
                if (!uiState.isDirty) {
                    onOpenStudioTab()
                } else {
                    showOpenStudioConfirm = true
                }
            },
            onOpenDraftTest = { showDraftTestSheet = true }
        )
    }

    if (showPersonaSlotsSheet) {
        PersonaSlotsBottomSheet(
            currentDraftPrompt = uiState.draftPrompt,
            personas = uiState.personas,
            matchedSlotId = uiState.matchedSlot?.id,
            onLoadSlot = viewModel::applySlotToDraft,
            onOverwriteSlot = { slot -> viewModel.overwriteSlotWithDraft(slot.id) },
            onRenameSlot = { slot, name -> viewModel.renameSlot(slot.id, name) },
            onDeleteSlot = { slot -> viewModel.deleteSlot(slot.id) },
            onRequestSaveAsNew = {
                newSlotName = ""
                showSaveNewDialog = true
            },
            onDismiss = { showPersonaSlotsSheet = false }
        )
    }

    if (showSaveChoiceDialog) {
        val target = uiState.editableTargetSlot
        if (target != null) {
            AlertDialog(
                onDismissRequest = { showSaveChoiceDialog = false },
                title = { Text("保存人设存档") },
                text = { Text("要把当前编辑内容直接覆盖保存到「${target.name}」，还是另存为一份新的存档？") },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.overwriteSlotWithDraft(target.id)
                            showSaveChoiceDialog = false
                        }
                    ) {
                        Text("覆盖当前存档")
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { showSaveChoiceDialog = false }) {
                            Text("取消")
                        }
                        TextButton(
                            onClick = {
                                showSaveChoiceDialog = false
                                newSlotName = ""
                                showSaveNewDialog = true
                            }
                        ) {
                            Text("另存为新档")
                        }
                    }
                }
            )
        }
    }

    if (showSaveNewDialog) {
        AlertDialog(
            onDismissRequest = { showSaveNewDialog = false },
            title = { Text("另存为新人设存档") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "为当前编辑区的人设起个名字，保存在本地随时切换。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newSlotName,
                        onValueChange = { newSlotName = it },
                        singleLine = true,
                        label = { Text("存档名称") },
                        placeholder = { Text("例如：傲娇雌小鬼 / 工作严谨模式") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (viewModel.saveDraftAsNewSlot(newSlotName)) {
                            showSaveNewDialog = false
                        }
                    }
                ) {
                    Text("保存存档")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveNewDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            title = { Text("重置为默认猫娘人设？") },
            text = { Text("当前编辑区的文本将被替换为默认猫娘人设（点击右上角「保存」后同步到 QQ）。") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetToDefaultPrompt()
                        showResetConfirmDialog = false
                    }
                ) {
                    Text("确认重置")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showProtocolSheet) {
        ProtocolPreviewBottomSheet(
            messages = viewModel.previewAssembledMessages(),
            onDismiss = { showProtocolSheet = false }
        )
    }

    if (showDraftTestSheet) {
        DraftRewriteTestBottomSheet(
            uiState = uiState,
            onInputChange = viewModel::updateDraftTestInput,
            onRunTest = viewModel::runDraftTest,
            onDismiss = { showDraftTestSheet = false }
        )
    }

    if (showDiscardDialog) {
        UnsavedChangesDialog(
            onSaveAndExit = {
                if (viewModel.saveActivePromptToQq()) {
                    showDiscardDialog = false
                    onNavigateBack()
                } else {
                    showDiscardDialog = false
                }
            },
            onDiscardAndExit = {
                showDiscardDialog = false
                onNavigateBack()
            },
            onDismiss = { showDiscardDialog = false }
        )
    }

    if (showOpenStudioConfirm) {
        UnsavedChangesDialog(
            title = "前往 AI 人设工坊？",
            message = "当前编辑区有未保存的修改，是否先保存后再切换到工坊 Tab？",
            onSaveAndExit = {
                if (viewModel.saveActivePromptToQq()) {
                    showOpenStudioConfirm = false
                    onOpenStudioTab()
                } else {
                    showOpenStudioConfirm = false
                }
            },
            onDiscardAndExit = {
                showOpenStudioConfirm = false
                onOpenStudioTab()
            },
            onDismiss = { showOpenStudioConfirm = false }
        )
    }
}

@Composable
private fun PromptEditorContent(
    uiState: PromptEditorUiState,
    contentPadding: PaddingValues,
    onPromptChange: (String) -> Unit,
    onOpenLoadSlots: () -> Unit,
    onSaveSlotClick: () -> Unit,
    onOpenStudioTab: () -> Unit,
    onOpenDraftTest: () -> Unit
) {
    val scrollState = rememberScrollState()
    val statusColors = LocalNekoStatusColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(contentPadding)
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Persona SL (Save / Load) Bar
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "人设存档 (SL)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val matched = uiState.matchedSlot
                    StatusBadge(
                        label = matched?.name ?: "未存至存档的草稿",
                        containerColor = if (matched != null) {
                            statusColors.okContainer
                        } else {
                            statusColors.warnContainer
                        },
                        contentColor = if (matched != null) {
                            statusColors.onOkContainer
                        } else {
                            statusColors.onWarnContainer
                        }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenLoadSlots,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bookmarks,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "读取存档 (${uiState.personas.size})",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    FilledTonalButton(
                        onClick = onSaveSlotClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("保存存档")
                    }
                }

                TextButton(
                    onClick = onOpenStudioTab,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("去「工坊」用 AI 对话设计新人设")
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "人设与口吻设定",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${uiState.draftPrompt.trim().length} 字",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Text(
            text = "系统已自动在外层注入「第一人称代笔 / 防作答 / 保留链接与数字」协议并剥离 <think> 思考块，下方只需专注描写角色性格与口癖。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        OutlinedTextField(
            value = uiState.draftPrompt,
            onValueChange = onPromptChange,
            minLines = 12,
            maxLines = 24,
            label = { Text("System Prompt (人设文本)") },
            modifier = Modifier.fillMaxWidth()
        )

        FilledTonalButton(
            onClick = onOpenDraftTest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("用当前草稿试改一句")
        }

        Spacer(modifier = Modifier.height(10.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProtocolPreviewBottomSheet(
    messages: List<ChatMessage>,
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
            Text(
                text = "完整请求协议预览",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "实际发往 AI 接口时的 messages 结构（不限制 max_tokens，也不传多余的 temperature 参数）：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            messages.forEach { msg ->
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "role = \"${msg.role}\"",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = msg.content,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DraftRewriteTestBottomSheet(
    uiState: PromptEditorUiState,
    onInputChange: (String) -> Unit,
    onRunTest: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val keyboardController = LocalSoftwareKeyboardController.current
    val statusColors = LocalNekoStatusColors.current
    val isRunning = uiState.draftTestState is DraftTestState.Running

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "草稿实时试改",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "直接使用当前编辑区未保存的人设草稿，通过 ${uiState.activeModelName.ifBlank { "当前模型" }} 实时试改。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = uiState.draftTestInput,
                    onValueChange = onInputChange,
                    singleLine = true,
                    placeholder = { Text("输入测试消息…") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            keyboardController?.hide()
                            onRunTest()
                        }
                    ),
                    modifier = Modifier.weight(1f)
                )

                FilledTonalIconButton(
                    onClick = {
                        keyboardController?.hide()
                        onRunTest()
                    },
                    enabled = !isRunning,
                    modifier = Modifier.size(50.dp)
                ) {
                    if (isRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "运行试改"
                        )
                    }
                }
            }

            when (val testState = uiState.draftTestState) {
                DraftTestState.Idle -> Unit
                DraftTestState.Running -> {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "正在用当前草稿试改…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                is DraftTestState.Success -> {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatusBadge(
                                label = "试改完成 · ${testState.elapsedMs} ms",
                                containerColor = statusColors.okContainer,
                                contentColor = statusColors.onOkContainer
                            )
                            Text(
                                text = "原文：${testState.original}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                            Text(
                                text = testState.output,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                is DraftTestState.Failure -> {
                    FeedbackCardBanner(
                        isSuccess = false,
                        title = testState.title,
                        detail = testState.detail
                    )
                }
            }
        }
    }
}
