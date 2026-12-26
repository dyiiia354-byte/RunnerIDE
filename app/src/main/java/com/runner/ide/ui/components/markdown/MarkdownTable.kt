package com.runner.ide.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.components.RunnerIcons

@Composable
internal fun TableElement(
    element: MarkdownElement.Table,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var sortColumnIndex by remember { mutableStateOf<Int?>(null) }
    var sortAscending by remember { mutableStateOf(true) }

    val sortedRows = remember(element.rows, sortColumnIndex, sortAscending) {
        val col = sortColumnIndex
        if (col == null || col >= element.headers.size) {
            element.rows
        } else {
            element.rows.sortedWith { r1, r2 ->
                val v1 = r1.getOrElse(col) { "" }
                val v2 = r2.getOrElse(col) { "" }
                val comp = compareTableCells(v1, v2)
                if (sortAscending) comp else -comp
            }
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary

    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header bar: Table icon, title, row count and Copy CSV button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Table,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Таблица",
                        fontSize = TypeScale.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "· ${element.rows.size} ${formatTableRowCount(element.rows.size)}",
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.outline
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (sortColumnIndex != null) {
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                sortColumnIndex = null
                            },
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                        ) {
                            Text(
                                text = "Сброс",
                                fontSize = TypeScale.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val csv = exportTableToCsv(element.headers, sortedRows)
                            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            manager.setPrimaryClip(ClipData.newPlainText("Таблица CSV", csv))
                            Toast.makeText(context, "Таблица скопирована как CSV", Toast.LENGTH_SHORT).show()
                        },
                        shape = RunnerShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.5.dp)
                        ) {
                            Icon(
                                imageVector = RunnerIcons.ContentCopy,
                                contentDescription = "Скопировать как CSV",
                                tint = primaryColor,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "CSV",
                                fontSize = TypeScale.caption,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryColor
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), thickness = 0.5.dp)

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val availableWidth = maxWidth
                val colCount = element.headers.size

                val colWidths = remember(element.headers, sortedRows, availableWidth) {
                    if (colCount == 0) emptyList()
                    else {
                        val estimated = element.headers.indices.map { col ->
                            val headerChars = element.headers[col].length
                            val maxRowChars = sortedRows.maxOfOrNull { it.getOrElse(col) { "" }.length } ?: 0
                            val maxChars = maxOf(headerChars, maxRowChars)
                            (maxChars * 8.5f + 36f).dp.coerceIn(90.dp, 260.dp)
                        }
                        val totalEstimated = estimated.fold(0.dp) { acc, w -> acc + w }
                        if (totalEstimated < availableWidth && totalEstimated > 0.dp) {
                            val ratio = availableWidth.value / totalEstimated.value
                            estimated.map { (it.value * ratio).dp }
                        } else {
                            estimated
                        }
                    }
                }

                val totalContentWidth = remember(colWidths) {
                    colWidths.fold(0.dp) { acc, w -> acc + w }
                }
                val tableWidth = if (totalContentWidth > availableWidth) totalContentWidth else availableWidth

                // Scrollable table area
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    Column(modifier = Modifier.width(tableWidth)) {
                        // Header Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.45f)),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            element.headers.forEachIndexed { colIndex, header ->
                                val width = colWidths.getOrElse(colIndex) { 90.dp }
                                val isSorted = sortColumnIndex == colIndex
                                val align = element.alignments.getOrElse(colIndex) { TableAlignment.START }

                                Box(
                                    modifier = Modifier
                                        .width(width)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (sortColumnIndex != colIndex) {
                                                sortColumnIndex = colIndex
                                                sortAscending = true
                                            } else if (sortAscending) {
                                                sortAscending = false
                                            } else {
                                                sortColumnIndex = null
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    contentAlignment = when (align) {
                                        TableAlignment.CENTER -> Alignment.Center
                                        TableAlignment.END -> Alignment.CenterEnd
                                        TableAlignment.START -> Alignment.CenterStart
                                    }
                                ) {
                                    val headerAnnotated = remember(header, primaryColor, secondaryColor) {
                                        renderInlineMarkdown(
                                            text = header,
                                            primaryColor = primaryColor,
                                            secondaryColor = secondaryColor
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = headerAnnotated,
                                            fontSize = TypeScale.label,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (isSorted) primaryColor else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (isSorted) {
                                            Icon(
                                                imageVector = if (sortAscending) RunnerIcons.ArrowUpward else RunnerIcons.ArrowDownward,
                                                contentDescription = if (sortAscending) "По возрастанию" else "По убыванию",
                                                tint = primaryColor,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }

                                if (colIndex < element.headers.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .width(0.5.dp)
                                            .height(20.dp)
                                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f), thickness = 0.5.dp)

                        // Data Rows
                        sortedRows.forEachIndexed { rowIndex, row ->
                            val isLastRow = rowIndex == sortedRows.lastIndex
                            val isStreamingRow = isStreaming && isLastRow
                            val rowBg = if (rowIndex % 2 == 1) {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.22f)
                            } else {
                                Color.Transparent
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(rowBg),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                element.headers.indices.forEach { colIndex ->
                                    val width = colWidths.getOrElse(colIndex) { 90.dp }
                                    val cellText = row.getOrElse(colIndex) { "" }
                                    val align = element.alignments.getOrElse(colIndex) { TableAlignment.START }
                                    val isLastCell = colIndex == element.headers.lastIndex
                                    val showStreamingCursor = isStreamingRow && isLastCell

                                    val annotated = remember(cellText, primaryColor, secondaryColor, showStreamingCursor) {
                                        renderInlineMarkdown(
                                            text = cellText,
                                            primaryColor = primaryColor,
                                            secondaryColor = secondaryColor,
                                            showCursor = showStreamingCursor
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .width(width)
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        contentAlignment = when (align) {
                                            TableAlignment.CENTER -> Alignment.Center
                                            TableAlignment.END -> Alignment.CenterEnd
                                            TableAlignment.START -> Alignment.CenterStart
                                        }
                                    ) {
                                        LinkAwareText(
                                            text = annotated,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = TypeScale.label,
                                                lineHeight = 17.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            inlineContent = if (showStreamingCursor) {
                                                cursorInlineContent(primaryColor, cursorHeight = 14.dp, exitAlpha = exitAlpha)
                                            } else {
                                                emptyMap()
                                            }
                                        )
                                    }

                                    if (colIndex < element.headers.lastIndex) {
                                        Box(
                                            modifier = Modifier
                                                .width(0.5.dp)
                                                .height(20.dp)
                                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f))
                                        )
                                    }
                                }
                            }

                            if (rowIndex < sortedRows.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f),
                                    thickness = 0.5.dp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTableRowCount(count: Int): String {
    val mod10 = count % 10
    val mod100 = count % 100
    return when {
        mod100 in 11..14 -> "строк"
        mod10 == 1 -> "строка"
        mod10 in 2..4 -> "строки"
        else -> "строк"
    }
}

private fun compareTableCells(v1: String, v2: String): Int {
    val (num1, str1) = parseCellSortKey(v1)
    val (num2, str2) = parseCellSortKey(v2)
    return when {
        num1 != null && num2 != null -> num1.compareTo(num2)
        num1 != null -> -1
        num2 != null -> 1
        else -> str1.compareTo(str2, ignoreCase = true)
    }
}

private val THOUSANDS_COMMA_NUMBER = Regex("""^[+-]?\d{1,3}(,\d{3})+$""")

internal fun parseCellSortKey(raw: String): Pair<Double?, String> {
    val stripped = raw.replace(Regex("""[*_`$]"""), "").trim()
    val sizeMatch = Regex(
        """^([+-]?\d+(?:[.,]\d+)?)\s*(B|KB|MB|GB|TB|КБ|МБ|ГБ|ТБ|байт)$""",
        RegexOption.IGNORE_CASE
    ).find(stripped)
    if (sizeMatch != null) {
        val num = sizeMatch.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0
        val unit = sizeMatch.groupValues[2].uppercase()
        val multiplier = when {
            unit.startsWith("K") || unit.startsWith("К") -> 1024.0
            unit.startsWith("M") || unit.startsWith("М") -> 1024.0 * 1024.0
            unit.startsWith("G") || unit.startsWith("Г") -> 1024.0 * 1024.0 * 1024.0
            unit.startsWith("T") || unit.startsWith("Т") -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            else -> 1.0
        }
        return (num * multiplier) to stripped.lowercase()
    }
    var numStr = stripped.replace(Regex("""[%\$€₽\s\u00A0]"""), "")
    val hasComma = numStr.contains(',')
    val hasDot = numStr.contains('.')
    numStr = when {
        hasComma && hasDot -> {
            if (numStr.lastIndexOf(',') > numStr.lastIndexOf('.')) {
                // Европейский формат: 1.234,56 -> 1234.56
                numStr.replace(".", "").replace(',', '.')
            } else {
                // Английский формат: 1,234.56 -> 1234.56
                numStr.replace(",", "")
            }
        }
        hasComma -> {
            if (THOUSANDS_COMMA_NUMBER.matches(numStr)) {
                numStr.replace(",", "")
            } else if (numStr.count { it == ',' } == 1) {
                // Десятичная запятая: 3,14 -> 3.14
                numStr.replace(',', '.')
            } else {
                numStr
            }
        }
        else -> numStr
    }
    val numVal = numStr.toDoubleOrNull()
    if (numVal != null) {
        return numVal to stripped.lowercase()
    }
    return null to stripped.lowercase()
}

private fun exportTableToCsv(headers: List<String>, rows: List<List<String>>): String {
    fun escapeCsv(cell: String): String {
        val clean = cell.replace(Regex("""[*_`$]"""), "").trim()
        return if (clean.contains(",") || clean.contains("\"") || clean.contains("\n") || clean.contains(";")) {
            "\"" + clean.replace("\"", "\"\"") + "\""
        } else {
            clean
        }
    }
    val sb = StringBuilder()
    if (headers.isNotEmpty()) {
        sb.append(headers.joinToString(",") { escapeCsv(it) }).append("\n")
    }
    rows.forEach { row ->
        sb.append(row.joinToString(",") { escapeCsv(it) }).append("\n")
    }
    return sb.toString().trimEnd()
}



/** Экспортирует таблицу в читаемый текст (удобно вставлять в Telegram и заметки). */
internal fun exportTableToPlainText(headers: List<String>, rows: List<List<String>>): String {
    if (headers.isEmpty() && rows.isEmpty()) return ""
    val cleanCell: (String) -> String = { raw ->
        raw.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), " / ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
    val sb = StringBuilder()
    if (headers.isNotEmpty()) {
        sb.appendLine(headers.joinToString(" | ", transform = cleanCell))
    }
    rows.forEach { row ->
        sb.appendLine(row.joinToString(" | ", transform = cleanCell))
    }
    return sb.toString().trimEnd()
}
