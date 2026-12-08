package com.neko.rewrite.app.ui.home

import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.neko.rewrite.app.theme.LocalNekoStatusColors
import com.neko.rewrite.app.ui.common.AboutBottomSheet
import com.neko.rewrite.app.ui.common.FeedbackCardBanner
import com.neko.rewrite.app.ui.common.StatusBadge
import com.neko.rewrite.app.ui.common.UiHelpers
import com.neko.rewrite.core.model.ModuleConfig
import com.neko.rewrite.sync.ConfigStorageStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    bottomBar: @Composable () -> Unit,
    onOpenApiConfig: () -> Unit,
    onOpenPromptEditor: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var showAboutSheet by remember { mutableStateOf(false) }
    var showLspGuideSheet by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Pets,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "QQ NekoRewrite",
                            style = MaterialTheme.typography.headlineSmall
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showAboutSheet = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "关于与使用说明"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = bottomBar
    ) { innerPadding ->
        HomeContent(
            uiState = uiState,
            contentPadding = innerPadding,
            onToggleEnabled = viewModel::setModuleEnabled,
            onStorageBannerClick = {
                if (!uiState.storageStatus.worldReadableActive) {
                    showLspGuideSheet = true
                }
            },
            onPlaygroundInputChange = viewModel::updatePlaygroundInput,
            onRunPlayground = viewModel::runPlaygroundRewrite,
            onClearPlaygroundResult = viewModel::clearPlaygroundResult,
            onOpenApiConfig = onOpenApiConfig,
            onOpenPromptEditor = onOpenPromptEditor
        )
    }

    if (showAboutSheet) {
        AboutBottomSheet(
            appVersionLabel = uiState.appVersionLabel,
            onDismiss = { showAboutSheet = false }
        )
    }

    if (showLspGuideSheet) {
        LspActivationGuideSheet(
            worldReadableActive = uiState.storageStatus.worldReadableActive,
            onRefreshStatus = viewModel::refreshStatus,
            onDismiss = { showLspGuideSheet = false }
        )
    }
}

@Composable
private fun HomeContent(
    uiState: HomeUiState,
    contentPadding: PaddingValues,
    onToggleEnabled: (Boolean) -> Unit,
    onStorageBannerClick: () -> Unit,
    onPlaygroundInputChange: (String) -> Unit,
    onRunPlayground: () -> Unit,
    onClearPlaygroundResult: () -> Unit,
    onOpenApiConfig: () -> Unit,
    onOpenPromptEditor: () -> Unit
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(contentPadding)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        HeroStatusCard(
            config = uiState.config,
            storageStatus = uiState.storageStatus,
            onToggleEnabled = onToggleEnabled,
            onStorageBannerClick = onStorageBannerClick
        )

        RewritePlaygroundCard(
            config = uiState.config,
            input = uiState.playgroundInput,
            playgroundState = uiState.playgroundState,
            onInputChange = onPlaygroundInputChange,
            onRunTest = onRunPlayground,
            onClearResult = onClearPlaygroundResult,
            onOpenApiConfig = onOpenApiConfig
        )

        QuickSummaryTilesRow(
            config = uiState.config,
            activePersonaName = uiState.activePersonaName,
            onOpenApiConfig = onOpenApiConfig,
            onOpenPromptEditor = onOpenPromptEditor
        )

        Text(
            text = "提示：消息以「//」开头直发 · 纯链接与验证码自动跳过 · @提及自动保护",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun HeroStatusCard(
    config: ModuleConfig,
    storageStatus: ConfigStorageStatus,
    onToggleEnabled: (Boolean) -> Unit,
    onStorageBannerClick: () -> Unit
) {
    val statusColors = LocalNekoStatusColors.current
    val cardContainer = if (config.enabled) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val cardContent = if (config.enabled) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(containerColor = cardContainer)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (config.enabled) {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Pets,
                        contentDescription = null,
                        tint = if (config.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (config.enabled) "猫娘改写运行中" else "猫娘改写已暂停",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = cardContent
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (config.enabled) {
                            "QQ 消息发出前将自动改写为目标语气"
                        } else {
                            "所有 QQ 消息目前将按原文直接发出"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cardContent.copy(alpha = 0.82f)
                    )
                }

                Switch(
                    checked = config.enabled,
                    onCheckedChange = onToggleEnabled
                )
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = if (storageStatus.worldReadableActive) {
                    statusColors.okContainer
                } else {
                    statusColors.warnContainer
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !storageStatus.worldReadableActive, onClick = onStorageBannerClick)
            ) {
                val bannerContentColor = if (storageStatus.worldReadableActive) {
                    statusColors.onOkContainer
                } else {
                    statusColors.onWarnContainer
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (storageStatus.worldReadableActive) {
                            Icons.Rounded.Storage
                        } else {
                            Icons.Rounded.Warning
                        },
                        contentDescription = null,
                        tint = bannerContentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (storageStatus.worldReadableActive) {
                                "跨进程共享配置已就绪 (API 93)"
                            } else {
                                "等待 LSPosed 激活（点击查看启用指引）"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = bannerContentColor
                        )
                        val timeText = UiHelpers.formatTimestamp(storageStatus.lastUpdated)
                        val detail = when {
                            storageStatus.hasSavedConfig && timeText != null ->
                                "${config.model.ifBlank { "未选模型" }} · 更新于 $timeText"
                            storageStatus.hasSavedConfig ->
                                "${config.model.ifBlank { "未选模型" }} · 已保存配置"
                            else -> "尚未保存自定义配置，当前使用默认参数"
                        }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = bannerContentColor.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!storageStatus.worldReadableActive) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = bannerContentColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RewritePlaygroundCard(
    config: ModuleConfig,
    input: String,
    playgroundState: PlaygroundState,
    onInputChange: (String) -> Unit,
    onRunTest: () -> Unit,
    onClearResult: () -> Unit,
    onOpenApiConfig: () -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val statusColors = LocalNekoStatusColors.current
    val isRunning = playgroundState is PlaygroundState.Running
    val keyReady = config.apiKey.isNotBlank() && config.apiEndpoint.isNotBlank() && config.model.isNotBlank()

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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "改写演练场",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (playgroundState !is PlaygroundState.Idle && !isRunning) {
                    TextButton(onClick = onClearResult) {
                        Text("清除结果")
                    }
                }
            }

            if (!keyReady) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = statusColors.warnContainer,
                    modifier = Modifier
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
                            text = "尚未配置完整 API Key 或模型，点击前往接口页配置后即可实时试改。",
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
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = onInputChange,
                        singleLine = true,
                        placeholder = { Text("输入一句试试改写与接口连通性…") },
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

                // Quick sample chips for testing key scenarios in one tap
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(listOf("明天会下雨吗？", "//正经工作消息", "482910")) { sample ->
                        SuggestionChip(
                            onClick = {
                                onInputChange(sample)
                            },
                            label = {
                                Text(
                                    text = sample,
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }
            }

            when (playgroundState) {
                PlaygroundState.Idle -> Unit

                PlaygroundState.Running -> {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "正在使用 ${config.model.ifBlank { "默认模型" }} 执行真实改写测试…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }

                is PlaygroundState.Result -> {
                    val (badgeText, isWarn) = when (playgroundState.kind) {
                        PlaygroundOutcomeKind.REWRITTEN -> "改写成功 · ${playgroundState.elapsedMs} ms" to false
                        PlaygroundOutcomeKind.UNCHANGED -> "未改动原文 · ${playgroundState.elapsedMs} ms" to false
                        PlaygroundOutcomeKind.SKIPPED_ESCAPE -> "// 跳过前缀 · 本地直发" to false
                        PlaygroundOutcomeKind.SKIPPED_FILTER -> "纯数字/链接 · 本地短路保护" to false
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusBadge(
                                    label = badgeText,
                                    containerColor = if (isWarn) statusColors.warnContainer else statusColors.okContainer,
                                    contentColor = if (isWarn) statusColors.onWarnContainer else statusColors.onOkContainer
                                )
                                Text(
                                    text = config.model,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "原文：${playgroundState.original}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                            Text(
                                text = playgroundState.output,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                is PlaygroundState.Error -> {
                    FeedbackCardBanner(
                        isSuccess = false,
                        title = "试改失败 · ${UiHelpers.errorKindLabel(playgroundState.kind)}",
                        detail = playgroundState.message,
                        trailingText = if (playgroundState.elapsedMs > 0L) "${playgroundState.elapsedMs} ms" else null,
                        actionLabel = "检查接口配置",
                        onActionClick = onOpenApiConfig
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickSummaryTilesRow(
    config: ModuleConfig,
    activePersonaName: String?,
    onOpenApiConfig: () -> Unit,
    onOpenPromptEditor: () -> Unit
) {
    val apiMissing = config.apiKey.isBlank() || config.apiEndpoint.isBlank() || config.model.isBlank()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ShortcutSummaryCard(
            icon = Icons.Rounded.Bolt,
            title = "AI 接口",
            primaryLine = config.provider.ifBlank { "未设置" },
            secondaryLine = when {
                config.apiKey.isBlank() || config.apiEndpoint.isBlank() -> "点击配置 API Key"
                config.model.isBlank() -> "点击选择模型"
                else -> "${config.model} · 已就绪"
            },
            highlightWarn = apiMissing,
            onClick = onOpenApiConfig,
            modifier = Modifier.weight(1f)
        )

        ShortcutSummaryCard(
            icon = Icons.Rounded.Tune,
            title = "人设与存档",
            primaryLine = activePersonaName ?: "自定义草稿人设",
            secondaryLine = "${config.systemPrompt.trim().length} 字 · 点击编辑与切换",
            highlightWarn = false,
            onClick = onOpenPromptEditor,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ShortcutSummaryCard(
    icon: ImageVector,
    title: String,
    primaryLine: String,
    secondaryLine: String,
    highlightWarn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusColors = LocalNekoStatusColors.current
    val containerColor = if (highlightWarn) {
        statusColors.warnContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val titleColor = if (highlightWarn) {
        statusColors.onWarnContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val subColor = if (highlightWarn) {
        statusColors.onWarnContainer.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    ElevatedCard(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.elevatedCardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (highlightWarn) statusColors.onWarnContainer else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = titleColor
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = subColor,
                    modifier = Modifier.size(18.dp)
                )
            }

            Text(
                text = primaryLine,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = secondaryLine,
                style = MaterialTheme.typography.bodySmall,
                color = subColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LspActivationGuideSheet(
    worldReadableActive: Boolean,
    onRefreshStatus: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "启用 LSPosed 共享配置 (API 93+)",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = if (worldReadableActive) {
                    "当前共享存储权限已激活！"
                } else {
                    "目前系统未能以 MODE_WORLD_READABLE 打开模块配置，QQ 重启后可能无法直接跨进程读取。请按以下步骤检查："
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "1. 打开 LSPosed 管理器 → 进入「模块」页。\n" +
                    "2. 启用「QQ NekoRewrite」，并勾选作用域「QQ (com.tencent.mobileqq)」。\n" +
                    "3. 完全关闭再重新打开本应用，然后强行停止并重启一次 QQ。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Button(
                onClick = {
                    onRefreshStatus()
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("重新检测存储状态")
            }
        }
    }
}
