package com.neko.rewrite.app.ui.studio

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neko.rewrite.app.theme.LocalNekoStatusColors
import com.neko.rewrite.app.ui.common.StatusBadge
import com.neko.rewrite.core.markdown.MarkdownBlock
import com.neko.rewrite.core.model.PersonaSlot
import com.neko.rewrite.core.persona.ParsedPersonaBlock
import com.neko.rewrite.core.persona.PersonaBlockParser
import com.neko.rewrite.core.persona.PersonaParseResult

@Composable
fun PersonaImportCard(
    codeBlock: MarkdownBlock.CodeBlock,
    savedPersonas: List<PersonaSlot>,
    onImportPersona: (ParsedPersonaBlock) -> Unit,
    onManualImport: (String) -> Unit,
    onRequestRepair: (List<String>) -> Unit,
    onOpenPromptEditor: () -> Unit,
    onCopied: (String) -> Unit
) {
    if (!codeBlock.isClosed) {
        StreamingPersonaPlaceholder(rawCode = codeBlock.code)
        return
    }

    val parseResult = remember(codeBlock.code) {
        PersonaBlockParser.parse(codeBlock.code)
    }

    when (parseResult) {
        is PersonaParseResult.Valid -> {
            val matchedSlot = remember(savedPersonas, parseResult.persona.prompt) {
                savedPersonas.firstOrNull {
                    it.prompt.trim() == parseResult.persona.prompt.trim()
                }
            }
            ValidPersonaCard(
                persona = parseResult.persona,
                matchedSlot = matchedSlot,
                onImport = { onImportPersona(parseResult.persona) },
                onOpenPromptEditor = onOpenPromptEditor,
                onCopied = onCopied
            )
        }

        is PersonaParseResult.Invalid -> {
            InvalidPersonaCard(
                rawCode = codeBlock.code,
                errors = parseResult.errors,
                fallbackPrompt = parseResult.fallbackPrompt,
                onRequestRepair = { onRequestRepair(parseResult.errors) },
                onManualImport = {
                    val fallback = parseResult.fallbackPrompt
                    if (fallback != null) {
                        onManualImport(fallback)
                    }
                },
                onCopied = onCopied
            )
        }
    }
}

@Composable
private fun StreamingPersonaPlaceholder(rawCode: String) {
    val placeholderContainer = MaterialTheme.colorScheme.secondaryContainer
        .copy(alpha = 0.45f)
        .compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = placeholderContainer
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Text(
                    text = "正在生成 Persona 存档卡片…",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (rawCode.isNotBlank()) {
                val preview = rawCode.lines().takeLast(6).joinToString("\n")
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = preview,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 17.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ValidPersonaCard(
    persona: ParsedPersonaBlock,
    matchedSlot: PersonaSlot?,
    onImport: () -> Unit,
    onOpenPromptEditor: () -> Unit,
    onCopied: (String) -> Unit
) {
    val statusColors = LocalNekoStatusColors.current
    val clipboard = LocalClipboardManager.current
    var expanded by remember(persona.prompt) { mutableStateOf(false) }

    val previewLines = remember(persona.prompt) { persona.prompt.lines() }
    val canCollapse = previewLines.size > 6 || persona.prompt.length > 260
    val shownPrompt = remember(persona.prompt, expanded, canCollapse) {
        if (expanded || !canCollapse) {
            persona.prompt
        } else {
            previewLines.take(6).joinToString("\n")
        }
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            width = 1.dp,
            color = if (matchedSlot != null) {
                statusColors.ok.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = persona.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                StatusBadge(
                    label = if (matchedSlot != null) "已存入存档" else "Spec v${persona.specVersion}",
                    containerColor = if (matchedSlot != null) {
                        statusColors.okContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = if (matchedSlot != null) {
                        statusColors.onOkContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                )
            }

            if (persona.description.isNotBlank()) {
                Text(
                    text = persona.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (persona.tags.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(persona.tags) { tag ->
                        StatusBadge(
                            label = "#$tag",
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (persona.warnings.isNotEmpty()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = statusColors.warnContainer.copy(alpha = 0.72f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = statusColors.onWarnContainer,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(15.dp)
                        )
                        Text(
                            text = persona.warnings.joinToString("\n") { "• ${it.message}" },
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColors.onWarnContainer
                        )
                    }
                }
            }

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    SelectionContainer {
                        Text(
                            text = if (!expanded && canCollapse) "$shownPrompt\n…" else shownPrompt,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${persona.prompt.length} 字",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (canCollapse) {
                            TextButton(
                                onClick = { expanded = !expanded },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(if (expanded) "收起全文" else "展开全文 (${previewLines.size} 行)")
                                Spacer(modifier = Modifier.width(2.dp))
                                Icon(
                                    imageVector = if (expanded) {
                                        Icons.Rounded.ExpandLess
                                    } else {
                                        Icons.Rounded.ExpandMore
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (matchedSlot != null) {
                    FilledTonalButton(
                        onClick = onOpenPromptEditor,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "去人设页查看存档",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Button(
                        onClick = onImport,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("一键导入存档")
                    }
                }

                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(persona.prompt))
                        onCopied("已复制人设正文")
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("复制")
                }
            }
        }
    }
}

@Composable
private fun InvalidPersonaCard(
    rawCode: String,
    errors: List<String>,
    fallbackPrompt: String?,
    onRequestRepair: () -> Unit,
    onManualImport: () -> Unit,
    onCopied: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
                .copy(alpha = 0.28f)
                .compositeOver(MaterialTheme.colorScheme.surface)
        ),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Persona 格式未通过校验",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Text(
                text = errors.joinToString("\n") { "• $it" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )

            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = rawCode,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(10.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onRequestRepair,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Build,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("让 AI 按规范修正")
                }

                if (fallbackPrompt != null) {
                    OutlinedButton(onClick = onManualImport) {
                        Text("手动命名导入")
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(rawCode))
                            onCopied("已复制原内容")
                        }
                    ) {
                        Text("复制")
                    }
                }
            }
        }
    }
}
