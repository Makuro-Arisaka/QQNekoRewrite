package com.neko.rewrite.app.ui.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neko.rewrite.core.markdown.InlineSegment
import com.neko.rewrite.core.markdown.MarkdownBlock
import com.neko.rewrite.core.markdown.MarkdownParser

@Composable
fun MarkdownRenderer(
    markdown: String,
    modifier: Modifier = Modifier,
    baseTextStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    baseTextColor: Color = MaterialTheme.colorScheme.onSurface,
    onCopied: (String) -> Unit = {},
    personaBlockContent: (@Composable (MarkdownBlock.CodeBlock) -> Unit)? = null
) {
    val blocks = remember(markdown) { MarkdownParser.parseBlocks(markdown) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        3 -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        else -> MaterialTheme.typography.titleSmall
                    }
                    MarkdownInlineText(
                        text = block.text,
                        style = style,
                        color = baseTextColor
                    )
                }

                is MarkdownBlock.Paragraph -> {
                    MarkdownInlineText(
                        text = block.text,
                        style = baseTextStyle,
                        color = baseTextColor
                    )
                }

                is MarkdownBlock.BulletList -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        block.items.forEach { itemText ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "•",
                                    style = baseTextStyle.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    MarkdownInlineText(
                                        text = itemText,
                                        style = baseTextStyle,
                                        color = baseTextColor
                                    )
                                }
                            }
                        }
                    }
                }

                is MarkdownBlock.OrderedList -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        block.items.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = "${item.number}.",
                                    style = baseTextStyle.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Box(modifier = Modifier.weight(1f)) {
                                    MarkdownInlineText(
                                        text = item.text,
                                        style = baseTextStyle,
                                        color = baseTextColor
                                    )
                                }
                            }
                        }
                    }
                }

                is MarkdownBlock.BlockQuote -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(2.dp)
                                )
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 2.dp)
                        ) {
                            MarkdownInlineText(
                                text = block.text,
                                style = baseTextStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                MarkdownBlock.ThematicBreak -> {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 2.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                }

                is MarkdownBlock.CodeBlock -> {
                    if (personaBlockContent != null && block.language.equals("persona", ignoreCase = true)) {
                        personaBlockContent(block)
                    } else {
                        StandardCodeBlockCard(
                            block = block,
                            onCopied = onCopied
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownInlineText(
    text: String,
    style: TextStyle,
    color: Color
) {
    val inlineSegments = remember(text) { MarkdownParser.parseInline(text) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val inlineCodeBg = MaterialTheme.colorScheme.surfaceContainerHighest
    val inlineCodeFg = MaterialTheme.colorScheme.onSurface

    val annotated = remember(inlineSegments, primaryColor, inlineCodeBg, inlineCodeFg) {
        buildAnnotatedString {
            appendInlineSegments(
                segments = inlineSegments,
                primaryColor = primaryColor,
                inlineCodeBg = inlineCodeBg,
                inlineCodeFg = inlineCodeFg
            )
        }
    }

    SelectionContainer {
        Text(
            text = annotated,
            style = style.copy(color = color)
        )
    }
}

private fun AnnotatedString.Builder.appendInlineSegments(
    segments: List<InlineSegment>,
    primaryColor: Color,
    inlineCodeBg: Color,
    inlineCodeFg: Color
) {
    for (segment in segments) {
        when (segment) {
            is InlineSegment.Plain -> append(segment.text)
            is InlineSegment.Bold -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    appendInlineSegments(segment.children, primaryColor, inlineCodeBg, inlineCodeFg)
                }
            }
            is InlineSegment.Italic -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    appendInlineSegments(segment.children, primaryColor, inlineCodeBg, inlineCodeFg)
                }
            }
            is InlineSegment.Strike -> {
                withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    appendInlineSegments(segment.children, primaryColor, inlineCodeBg, inlineCodeFg)
                }
            }
            is InlineSegment.InlineCode -> {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        background = inlineCodeBg,
                        color = inlineCodeFg
                    )
                ) {
                    append(" ${segment.code} ")
                }
            }
            is InlineSegment.Link -> {
                withLink(
                    LinkAnnotation.Url(
                        url = segment.url,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = primaryColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            )
                        )
                    )
                ) {
                    append(segment.label)
                }
            }
        }
    }
}

@Composable
private fun StandardCodeBlockCard(
    block: MarkdownBlock.CodeBlock,
    onCopied: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current

    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = block.language.ifBlank { "text" },
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(block.code))
                        onCopied("已复制代码")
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

            SelectionContainer {
                Text(
                    text = block.code,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 18.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp)
                )
            }
        }
    }
}
