package com.neko.rewrite.app.ui.prompt

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neko.rewrite.app.theme.LocalNekoStatusColors
import com.neko.rewrite.app.ui.common.StatusBadge
import com.neko.rewrite.app.ui.common.UiHelpers
import com.neko.rewrite.core.model.PersonaSlot

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonaSlotsBottomSheet(
    currentDraftPrompt: String,
    personas: List<PersonaSlot>,
    matchedSlotId: String?,
    onLoadSlot: (PersonaSlot) -> Unit,
    onOverwriteSlot: (PersonaSlot) -> Unit,
    onRenameSlot: (PersonaSlot, String) -> Boolean,
    onDeleteSlot: (PersonaSlot) -> Unit,
    onRequestSaveAsNew: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var pendingLoadSlot by remember { mutableStateOf<PersonaSlot?>(null) }
    var pendingOverwriteSlot by remember { mutableStateOf<PersonaSlot?>(null) }
    var pendingDeleteSlot by remember { mutableStateOf<PersonaSlot?>(null) }
    var renamingSlot by remember { mutableStateOf<PersonaSlot?>(null) }
    var renameText by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "人设存档 (SL)",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "点击载入到编辑器草稿区，预览试改满意后再点保存同步给 QQ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onRequestSaveAsNew()
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("新存档")
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(personas, key = { it.id }) { slot ->
                    val isMatched = slot.id == matchedSlotId
                    PersonaSlotCard(
                        slot = slot,
                        isMatched = isMatched,
                        onSelectLoad = {
                            if (currentDraftPrompt.trim() != slot.prompt.trim()) {
                                pendingLoadSlot = slot
                            } else {
                                onLoadSlot(slot)
                                onDismiss()
                            }
                        },
                        onRequestOverwrite = {
                            if (currentDraftPrompt.trim() != slot.prompt.trim()) {
                                pendingOverwriteSlot = slot
                            } else {
                                onOverwriteSlot(slot)
                            }
                        },
                        onRequestRename = {
                            renamingSlot = slot
                            renameText = slot.name
                        },
                        onRequestDelete = { pendingDeleteSlot = slot }
                    )
                }
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                }
            }
        }
    }

    // Overwrite-draft confirmation when draft prompt != target slot prompt
    pendingLoadSlot?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingLoadSlot = null },
            title = { Text("覆盖当前草稿内容？") },
            text = {
                Text("当前编辑区的人设文本与存档「${target.name}」不一致，继续载入将覆盖当前草稿内容（如还没保存进存档可能会丢失）。")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingLoadSlot = null
                        onLoadSlot(target)
                        onDismiss()
                    }
                ) {
                    Text("确认载入")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingLoadSlot = null }) {
                    Text("取消")
                }
            }
        )
    }

    pendingOverwriteSlot?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingOverwriteSlot = null },
            title = { Text("覆盖此存档？") },
            text = { Text("确定要用当前编辑区的人设文本覆盖「${target.name}」吗？") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingOverwriteSlot = null
                        onOverwriteSlot(target)
                    }
                ) {
                    Text("确认覆盖")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingOverwriteSlot = null }) {
                    Text("取消")
                }
            }
        )
    }

    renamingSlot?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingSlot = null },
            title = { Text("重命名存档") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("存档名称") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (onRenameSlot(target, renameText)) {
                            renamingSlot = null
                        }
                    }
                ) {
                    Text("保存名称")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingSlot = null }) {
                    Text("取消")
                }
            }
        )
    }

    pendingDeleteSlot?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteSlot = null },
            title = { Text("删除存档？") },
            text = { Text("确定要永久删除自定义存档「${target.name}」吗？此操作无法撤销。") },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteSlot = null
                        onDeleteSlot(target)
                    }
                ) {
                    Text("删除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteSlot = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun PersonaSlotCard(
    slot: PersonaSlot,
    isMatched: Boolean,
    onSelectLoad: () -> Unit,
    onRequestOverwrite: () -> Unit,
    onRequestRename: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val statusColors = LocalNekoStatusColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    val surfaceLow = MaterialTheme.colorScheme.surfaceContainerLow
    val matchedContainer = MaterialTheme.colorScheme.primaryContainer
        .copy(alpha = 0.55f)
        .compositeOver(surfaceLow)

    ElevatedCard(
        onClick = onSelectLoad,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = if (isMatched) matchedContainer else surfaceLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = slot.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        StatusBadge(
                            label = if (slot.isBuiltIn) "内置" else "自定义",
                            containerColor = if (slot.isBuiltIn) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            },
                            contentColor = if (slot.isBuiltIn) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            }
                        )
                        if (isMatched) {
                            StatusBadge(
                                label = "当前草稿",
                                containerColor = statusColors.okContainer,
                                contentColor = statusColors.onOkContainer
                            )
                        }
                    }

                    val timeText = UiHelpers.formatTimestamp(slot.updatedAt)
                    val meta = buildString {
                        append("${slot.prompt.trim().length} 字")
                        if (timeText != null) append(" · 更新于 $timeText")
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                TextButton(onClick = onSelectLoad) {
                    Text("载入")
                }

                if (!slot.isBuiltIn) {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "更多操作"
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("用当前草稿覆盖此存档") },
                                onClick = {
                                    menuExpanded = false
                                    onRequestOverwrite()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("重命名") },
                                onClick = {
                                    menuExpanded = false
                                    onRequestRename()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "删除",
                                        color = MaterialTheme.colorScheme.error
                                    )
                                },
                                onClick = {
                                    menuExpanded = false
                                    onRequestDelete()
                                }
                            )
                        }
                    }
                }
            }

            Text(
                text = slot.prompt.replace('\n', ' '),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 10.dp)
            )
        }
    }
}
