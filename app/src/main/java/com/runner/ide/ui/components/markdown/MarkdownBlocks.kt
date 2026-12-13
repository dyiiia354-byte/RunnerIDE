package com.runner.ide.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.components.RunnerIcons

@Composable
internal fun HeaderElement(
    element: MarkdownElement.Header,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    // Шкала сжата: заголовки не должны перекрикивать основной текст (15sp).
    val (style, topPadding) = when (element.level) {
        1 -> MaterialTheme.typography.titleLarge.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = TypeScale.title,
            lineHeight = 23.sp
        ) to 8.dp

        2 -> MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = TypeScale.title,
            lineHeight = 22.sp
        ) to 6.dp

        else -> MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = TypeScale.bodyLarge,
            lineHeight = 21.sp
        ) to 5.dp
    }
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val annotated = remember(element.content, primaryColor, secondaryColor, isStreaming) {
        renderInlineMarkdown(
            element.content,
            primaryColor = primaryColor,
            secondaryColor = secondaryColor,
            showCursor = isStreaming
        )
    }
    LinkAwareText(
        text = annotated,
        style = style,
        color = MaterialTheme.colorScheme.onSurface,
        inlineContent = if (isStreaming) cursorInlineContent(primaryColor, cursorHeight = 16.dp, exitAlpha = exitAlpha) else emptyMap(),
        modifier = Modifier.padding(top = topPadding)
    )
}

@Composable
internal fun ListBlockElement(
    element: MarkdownElement.ListBlock,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        element.items.forEachIndexed { idx, item ->
            val isLast = idx == element.items.lastIndex
            when (item) {
                is MarkdownElement.BulletItem -> BulletElement(item, isStreaming = isStreaming && isLast, exitAlpha = exitAlpha)
                is MarkdownElement.NumberedItem -> NumberedElement(item, isStreaming = isStreaming && isLast, exitAlpha = exitAlpha)
                else -> {}
            }
        }
    }
}

@Composable
internal fun BulletElement(
    element: MarkdownElement.BulletItem,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    val indentPadding = (4 + element.indentLevel.coerceIn(0, 4) * 16).dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indentPadding, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.Top
    ) {
        val checked = element.checked
        if (checked != null) {
            Box(
                modifier = Modifier
                    .padding(top = 3.dp, end = 8.dp)
                    .size(16.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                        else Color.Transparent
                    )
                    .border(
                        BorderStroke(
                            1.2.dp,
                            if (checked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
                        ),
                        RoundedCornerShape(4.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (checked) {
                    Icon(
                        imageVector = RunnerIcons.Check,
                        contentDescription = "Выполнено",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
        } else {
            val bulletGlyph = when {
                element.indentLevel <= 0 -> "•"
                element.indentLevel == 1 -> "◦"
                else -> "▪"
            }
            val bulletColor = if (element.indentLevel <= 0) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline
            }
            Text(
                text = bulletGlyph,
                color = bulletColor,
                fontWeight = FontWeight.Bold,
                fontSize = if (element.indentLevel <= 0) TypeScale.headline else TypeScale.body,
                lineHeight = 22.sp,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
        val textColor = if (checked == true) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurface
        }
        MarkdownText(
            text = element.text,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
            color = textColor,
            modifier = Modifier.weight(1f),
            isStreaming = isStreaming,
            exitAlpha = exitAlpha
        )
    }
}

@Composable
internal fun NumberedElement(
    element: MarkdownElement.NumberedItem,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    val indentPadding = (4 + element.indentLevel.coerceIn(0, 4) * 16).dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = indentPadding, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "${element.number}.",
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            fontSize = TypeScale.body,
            lineHeight = 22.sp,
            modifier = Modifier
                .widthIn(min = 22.dp)
                .padding(end = 6.dp)
        )
        MarkdownText(
            text = element.text,
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
            modifier = Modifier.weight(1f),
            isStreaming = isStreaming,
            exitAlpha = exitAlpha
        )
    }
}

@Composable
internal fun HorizontalRuleElement() {
    HorizontalDivider(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        thickness = 0.8.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    )
}

@Composable
internal fun BlockquoteElement(
    element: MarkdownElement.Blockquote,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val annotated = remember(element.text, primaryColor, secondaryColor, isStreaming) {
        renderInlineMarkdown(
            element.text,
            primaryColor = primaryColor,
            secondaryColor = secondaryColor,
            showCursor = isStreaming
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(topEnd = 6.dp, bottomEnd = 6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.30f))
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(primaryColor.copy(alpha = 0.65f))
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 10.dp, top = 7.dp, bottom = 7.dp)
        ) {
            LinkAwareText(
                text = annotated,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontStyle = FontStyle.Italic,
                    lineHeight = 21.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                inlineContent = if (isStreaming) cursorInlineContent(primaryColor, exitAlpha = exitAlpha) else emptyMap()
            )
        }
    }
}

