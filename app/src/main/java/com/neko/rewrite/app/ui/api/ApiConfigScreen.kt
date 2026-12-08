package com.neko.rewrite.app.ui.api

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neko.rewrite.app.ui.common.FeedbackCardBanner
import com.neko.rewrite.app.ui.common.UnsavedChangesDialog
import com.neko.rewrite.core.ai.ProviderPresets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApiConfigScreen(
    viewModel: ApiConfigViewModel,
    onNavigateBack: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showModelPicker by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.resetDraftFromSaved()
    }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.events.collect { event ->
            snackbarHostState.currentSnackbarData?.dismiss()
            when (event) {
                is ApiSnackbarEvent.Info -> {
                    snackbarHostState.showSnackbar(event.message)
                }
                is ApiSnackbarEvent.PresetSwitched -> {
                    val result = snackbarHostState.showSnackbar(
                        message = "已切换为 ${event.providerName}",
                        actionLabel = "撤销",
                        duration = SnackbarDuration.Short
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        viewModel.restoreDraft(event.previousDraft)
                    }
                }
            }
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
                        text = "AI 接口与模型",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    if (uiState.isDirty) {
                        Button(
                            onClick = { viewModel.saveConfig() },
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text("保存")
                        }
                    } else {
                        FilledTonalButton(
                            onClick = { viewModel.saveConfig() },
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
        ApiConfigContent(
            uiState = uiState,
            contentPadding = innerPadding,
            onSelectProvider = viewModel::selectProvider,
            onEndpointChange = viewModel::updateApiEndpoint,
            onCompleteEndpointSuffix = viewModel::completeChatCompletionsSuffix,
            onApiKeyChange = viewModel::updateApiKey,
            onModelChange = viewModel::updateModel,
            onOpenModelPicker = { showModelPicker = true },
            onProbeConnection = viewModel::probeCurrentDraft
        )
    }

    if (showModelPicker) {
        ModelPickerBottomSheet(
            currentModel = uiState.draft.model,
            apiEndpoint = uiState.draft.apiEndpoint.trim(),
            apiKey = uiState.draft.apiKey.trim(),
            availableModels = uiState.draft.availableModels,
            isFetching = uiState.isFetchingModels,
            fetchError = uiState.fetchModelsError,
            onAutoFetchOnOpen = viewModel::fetchModelsOnSheetOpen,
            onRefreshModels = viewModel::fetchModelsForCurrentDraft,
            onSelectModel = viewModel::updateModel,
            onDismiss = { showModelPicker = false }
        )
    }

    if (showDiscardDialog) {
        UnsavedChangesDialog(
            onSaveAndExit = {
                if (viewModel.saveConfig()) {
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
}

@Composable
private fun ApiConfigContent(
    uiState: ApiConfigUiState,
    contentPadding: PaddingValues,
    onSelectProvider: (String) -> Unit,
    onEndpointChange: (String) -> Unit,
    onCompleteEndpointSuffix: () -> Unit,
    onApiKeyChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onOpenModelPicker: () -> Unit,
    onProbeConnection: () -> Unit
) {
    val draft = uiState.draft
    val scrollState = rememberScrollState()
    var apiKeyVisible by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(contentPadding)
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Horizontal scrollable provider preset chips
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "提供方预设",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp)
            ) {
                items(ProviderPresets.ALL_PROVIDERS, key = { it.name }) { preset ->
                    val selected = draft.provider == preset.name
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectProvider(preset.name) },
                        label = { Text(preset.name) },
                        leadingIcon = if (selected) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else {
                            null
                        }
                    )
                }
            }
            val activeDesc = ProviderPresets.findByName(draft.provider)?.description.orEmpty()
            if (activeDesc.isNotBlank()) {
                Text(
                    text = activeDesc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = draft.apiEndpoint,
                    onValueChange = onEndpointChange,
                    singleLine = true,
                    label = { Text("API 端点 (Chat Completions URL)") },
                    placeholder = { Text("https://api.deepseek.com/v1/chat/completions") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                val trimmedEndpoint = draft.apiEndpoint.trim().removeSuffix("/")
                if (trimmedEndpoint.startsWith("http") && !trimmedEndpoint.endsWith("/chat/completions")) {
                    SuggestionChip(
                        onClick = onCompleteEndpointSuffix,
                        icon = {
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("检测到缺少 /chat/completions · 点此一键补全") }
                    )
                }

                OutlinedTextField(
                    value = draft.apiKey,
                    onValueChange = onApiKeyChange,
                    singleLine = true,
                    label = { Text("API Key") },
                    placeholder = { Text("sk-...") },
                    leadingIcon = {
                        Icon(imageVector = Icons.Rounded.Key, contentDescription = null)
                    },
                    trailingIcon = {
                        IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                            Icon(
                                imageVector = if (apiKeyVisible) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = if (apiKeyVisible) "隐藏密钥" else "显示密钥"
                            )
                        }
                    },
                    visualTransformation = if (apiKeyVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Next
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = draft.model,
                        onValueChange = onModelChange,
                        singleLine = true,
                        label = { Text("模型名称") },
                        placeholder = { Text("例如 deepseek-chat 或 gpt-4o-mini") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier.weight(1f)
                    )

                    OutlinedButton(
                        onClick = onOpenModelPicker,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.List,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("模型列表")
                    }
                }

                Text(
                    text = "默认不内置过时列表，点击「模型列表」将在填好 API Key 后自动从服务商 /models 实时拉取；也可直接手输。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        FilledTonalButton(
            onClick = onProbeConnection,
            enabled = uiState.probeState !is ApiProbeBannerState.Probing,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (uiState.probeState is ApiProbeBannerState.Probing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("正在测试当前草稿配置连通性…")
            } else {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "测试当前配置连通性",
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (uiState.probeState is ApiProbeBannerState.Feedback) {
            FeedbackCardBanner(
                isSuccess = uiState.probeState.isSuccess,
                title = uiState.probeState.title,
                detail = uiState.probeState.detail
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}
