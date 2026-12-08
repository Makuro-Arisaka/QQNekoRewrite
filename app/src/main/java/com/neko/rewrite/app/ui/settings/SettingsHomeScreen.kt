package com.neko.rewrite.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neko.rewrite.app.ui.common.AboutBottomSheet
import com.neko.rewrite.app.ui.common.PreferenceGroupHeader
import com.neko.rewrite.app.ui.common.PreferenceNavigationRow
import com.neko.rewrite.app.ui.common.PreferenceSwitchRow
import com.neko.rewrite.app.ui.common.UiHelpers
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHomeScreen(
    viewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState,
    bottomBar: @Composable () -> Unit,
    onOpenApiConfig: () -> Unit,
    onOpenPromptEditor: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showTimeoutSheet by remember { mutableStateOf(false) }
    var showAboutSheet by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "设置",
                        style = MaterialTheme.typography.headlineSmall
                    )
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
        SettingsHomeContent(
            uiState = uiState,
            contentPadding = innerPadding,
            onOpenApiConfig = onOpenApiConfig,
            onOpenPromptEditor = onOpenPromptEditor,
            onToggleAsyncRewrite = viewModel::setAsyncRewrite,
            onToggleShowToast = viewModel::setShowToast,
            onToggleStartupToast = viewModel::setShowStartupToast,
            onOpenTimeoutSheet = { showTimeoutSheet = true },
            onRebroadcast = viewModel::rebroadcastConfig,
            onOpenAbout = { showAboutSheet = true }
        )
    }

    if (showTimeoutSheet) {
        TimeoutPickerBottomSheet(
            currentTimeoutMs = uiState.config.rewriteTimeoutMs,
            onSelectTimeout = { ms ->
                viewModel.setRewriteTimeoutMs(ms)
                showTimeoutSheet = false
            },
            onDismiss = { showTimeoutSheet = false }
        )
    }

    if (showAboutSheet) {
        AboutBottomSheet(
            appVersionLabel = uiState.appVersionLabel,
            onDismiss = { showAboutSheet = false }
        )
    }
}

@Composable
private fun SettingsHomeContent(
    uiState: SettingsHomeUiState,
    contentPadding: PaddingValues,
    onOpenApiConfig: () -> Unit,
    onOpenPromptEditor: () -> Unit,
    onToggleAsyncRewrite: (Boolean) -> Unit,
    onToggleShowToast: (Boolean) -> Unit,
    onToggleStartupToast: (Boolean) -> Unit,
    onOpenTimeoutSheet: () -> Unit,
    onRebroadcast: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val config = uiState.config
    val storageStatus = uiState.storageStatus
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(contentPadding)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Group 1: Core Config Sub-screens
        PreferenceGroupHeader(title = "核心配置")
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                val apiMissing = config.apiKey.isBlank() || config.apiEndpoint.isBlank() || config.model.isBlank()
                PreferenceNavigationRow(
                    icon = Icons.Rounded.Bolt,
                    title = "AI 接口与模型",
                    subtitle = "${config.provider} · ${config.model.ifBlank { "未选模型" }} · ${UiHelpers.maskApiKey(config.apiKey)}",
                    badgeLabel = if (apiMissing) "待配置" else "已就绪",
                    badgeWarn = apiMissing,
                    onClick = onOpenApiConfig
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                val personaSummary = buildString {
                    append(uiState.activePersonaName ?: "自定义人设")
                    append(" · ${config.systemPrompt.trim().length} 字")
                    append(" · 共 ${uiState.personaCount} 份存档")
                }
                PreferenceNavigationRow(
                    icon = Icons.Rounded.Tune,
                    title = "人设提示词与存档 (SL)",
                    subtitle = personaSummary,
                    onClick = onOpenPromptEditor
                )
            }
        }

        // Group 2: Immediate Behavior Settings
        PreferenceGroupHeader(title = "改写行为（实时生效）")
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                PreferenceSwitchRow(
                    title = "异步无感改写（推荐）",
                    subtitle = "先行放行发送线程，并在后台单线程保序队列完成改写后重放",
                    checked = config.asyncRewrite,
                    onCheckedChange = onToggleAsyncRewrite
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                PreferenceSwitchRow(
                    title = "显示改写结果 Toast",
                    subtitle = "每次消息改写或跳过后在底部提示实际发送文本",
                    checked = config.showToast,
                    onCheckedChange = onToggleShowToast
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                PreferenceSwitchRow(
                    title = "显示 QQ 启动加载 Toast",
                    subtitle = "QQ 主进程挂载模块与读取配置后弹出提示（默认关）",
                    checked = config.showStartupToast,
                    onCheckedChange = onToggleStartupToast
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                PreferenceNavigationRow(
                    icon = Icons.Rounded.Timer,
                    title = "改写超时熔断",
                    subtitle = String.format(
                        Locale.US,
                        "当前 %.1f 秒（超时后自动回退原文发出，绝不丢消息）",
                        config.rewriteTimeoutMs / 1000.0
                    ),
                    onClick = onOpenTimeoutSheet
                )
            }
        }

        // Group 3: Sync & About
        PreferenceGroupHeader(title = "同步与关于")
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                val timeStr = UiHelpers.formatTimestamp(storageStatus.lastUpdated)
                val syncSubtitle = buildString {
                    append(if (storageStatus.worldReadableActive) "LSPosed 共享模式 (API 93)" else "本地沙箱回退模式")
                    if (timeStr != null) append(" · 更新于 $timeStr")
                    append(" · 点击重新推送给 QQ")
                }
                PreferenceNavigationRow(
                    icon = Icons.Rounded.Storage,
                    title = "跨进程配置同步",
                    subtitle = syncSubtitle,
                    badgeLabel = if (storageStatus.worldReadableActive) "共享正常" else "未激活",
                    badgeWarn = !storageStatus.worldReadableActive,
                    onClick = onRebroadcast
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                PreferenceNavigationRow(
                    icon = Icons.Rounded.Info,
                    title = "关于与开源仓库",
                    subtitle = "${uiState.appVersionLabel} · 免责声明 · 使用提示",
                    onClick = onOpenAbout
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeoutPickerBottomSheet(
    currentTimeoutMs: Int,
    onSelectTimeout: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val presets = listOf(5_000, 8_000, 12_000, 15_000, 30_000)
    val isPreset = currentTimeoutMs in presets
    var customText by remember(currentTimeoutMs) { mutableStateOf(currentTimeoutMs.toString()) }
    var customMode by remember(currentTimeoutMs) { mutableStateOf(!isPreset) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "选择改写超时阈值",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "单次请求超过该时间未返回将自动发送原文，避免消息长期卡住。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(4.dp))

            presets.forEach { ms ->
                val selected = !customMode && currentTimeoutMs == ms
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectTimeout(ms) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selected,
                        onClick = { onSelectTimeout(ms) }
                    )
                    Text(
                        text = "${ms / 1000} 秒" + if (ms == 8_000) "（默认推荐）" else "",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { customMode = true }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = customMode,
                    onClick = { customMode = true }
                )
                Text(
                    text = "自定义毫秒数 (1000 ~ 60000)",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (customMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customText,
                        onValueChange = { customText = it.filter { ch -> ch.isDigit() } },
                        singleLine = true,
                        label = { Text("毫秒 (ms)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val parsed = customText.toIntOrNull() ?: 8_000
                            onSelectTimeout(parsed)
                        }
                    ) {
                        Text("应用")
                    }
                }
            }
        }
    }
}
