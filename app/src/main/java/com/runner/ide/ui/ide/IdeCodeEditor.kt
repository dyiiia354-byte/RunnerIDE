package com.runner.ide.ui.ide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ide.IdeTab
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.highlightCodeSyntax
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

/**
 * VisualTransformation с подсветкой синтаксиса через существующий CodeSyntaxHighlighter
 * и подсветкой совпадений поиска в файле. Строго сохраняет длину текста 1:1.
 */
private class SyntaxHighlightTransformation(
    private val language: String,
    private val isDarkTheme: Boolean,
    private val findMatches: List<IntRange>,
    private val activeMatchIndex: Int,
    private val matchBg: Color,
    private val activeMatchBg: Color
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val highlighted = highlightCodeSyntax(
            code = raw,
            language = language,
            isDarkTheme = isDarkTheme
        )
        val safeBase = if (highlighted.text.length == raw.length) highlighted else AnnotatedString(raw)

        val finalAnnotated = if (findMatches.isEmpty()) {
            safeBase
        } else {
            buildAnnotatedString {
                append(safeBase)
                findMatches.forEachIndexed { idx, range ->
                    val start = range.first.coerceIn(0, raw.length)
                    val end = (range.last + 1).coerceIn(start, raw.length)
                    if (end > start) {
                        addStyle(
                            SpanStyle(background = if (idx == activeMatchIndex) activeMatchBg else matchBg),
                            start,
                            end
                        )
                    }
                }
            }
        }
        return TransformedText(finalAnnotated, OffsetMapping.Identity)
    }
}

private val QUICK_CODING_SYMBOLS = listOf(
    "Tab" to "    ",
    "{" to "{",
    "}" to "}",
    "(" to "(",
    ")" to ")",
    "[" to "[",
    "]" to "]",
    "=" to "=",
    ";" to ";",
    "\"" to "\"",
    "'" to "'",
    "/" to "/",
    "<" to "<",
    ">" to ">",
    "_" to "_",
    "->" to " -> ",
    ":" to ":"
)

/**
 * Редактор кода IDE:
 * - подсветка синтаксиса (Kotlin, Python, JS/TS, HTML, CSS, JSON, SQL, Bash, C/C++, Rust, Go и др.);
 * - синхронизированная колонка номеров строк;
 * - панель поиска и замены по файлу;
 * - мобильная панель быстрых символов кода.
 */
@Composable
fun IdeCodeEditor(
    tab: IdeTab,
    fontSizeSp: Int,
    wordWrap: Boolean,
    showLineNumbers: Boolean,
    showFindBar: Boolean,
    findQuery: String,
    replaceQuery: String,
    findMatches: List<IntRange>,
    currentMatchIndex: Int,
    onContentChange: (newContent: String, cursorOffset: Int) -> Unit,
    onCursorChange: (cursorOffset: Int) -> Unit,
    onFindQueryChange: (String) -> Unit,
    onReplaceQueryChange: (String) -> Unit,
    onNextMatch: () -> Unit,
    onPrevMatch: () -> Unit,
    onReplaceAll: () -> Unit,
    onCloseFind: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (tab.loadError != null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp)
                )
                Text(
                    text = tab.name,
                    fontSize = TypeScale.title,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = tab.loadError,
                    fontSize = TypeScale.body,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val verticalScroll = rememberScrollState()
    val horizontalScroll = rememberScrollState()

    var fieldValue by remember(tab.path) {
        mutableStateOf(
            TextFieldValue(
                text = tab.content,
                selection = TextRange(tab.cursorOffset.coerceIn(0, tab.content.length))
            )
        )
    }

    // Синхронизация при внешних изменениях (Undo/Redo, Replace All, переход к строке, Reload)
    LaunchedEffect(tab.content, tab.cursorOffset) {
        val safeCursor = tab.cursorOffset.coerceIn(0, tab.content.length)
        if (fieldValue.text != tab.content) {
            fieldValue = TextFieldValue(
                text = tab.content,
                selection = TextRange(safeCursor)
            )
        } else if (fieldValue.selection.collapsed && fieldValue.selection.start != safeCursor) {
            fieldValue = fieldValue.copy(selection = TextRange(safeCursor))
        }
    }

    val matchBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    val activeMatchBg = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
    val visualTransformation = remember(
        tab.language,
        isDark,
        findMatches,
        currentMatchIndex,
        matchBg,
        activeMatchBg
    ) {
        SyntaxHighlightTransformation(
            language = tab.language,
            isDarkTheme = isDark,
            findMatches = findMatches,
            activeMatchIndex = currentMatchIndex,
            matchBg = matchBg,
            activeMatchBg = activeMatchBg
        )
    }

    val lineHeightSp = (fontSizeSp * 1.48f).sp
    val lineCount = remember(fieldValue.text) {
        maxOf(1, fieldValue.text.count { it == '\n' } + 1)
    }
    val gutterWidth = remember(lineCount) {
        val digits = lineCount.toString().length.coerceAtLeast(2)
        (digits * 9 + 18).dp
    }
    val lineNumbersText = remember(lineCount) {
        buildString(lineCount * 4) {
            for (i in 1..lineCount) {
                if (i > 1) append('\n')
                append(i)
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (showFindBar) {
            FindAndReplaceBar(
                findQuery = findQuery,
                replaceQuery = replaceQuery,
                matchCount = findMatches.size,
                currentMatchIndex = currentMatchIndex,
                onFindQueryChange = onFindQueryChange,
                onReplaceQueryChange = onReplaceQueryChange,
                onNextMatch = onNextMatch,
                onPrevMatch = onPrevMatch,
                onReplaceAll = onReplaceAll,
                onClose = onCloseFind
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(verticalScroll)
            ) {
                if (showLineNumbers) {
                    Box(
                        modifier = Modifier
                            .width(gutterWidth)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(top = 12.dp, bottom = 32.dp, start = 6.dp, end = 8.dp)
                    ) {
                        Text(
                            text = lineNumbersText,
                            style = TextStyle(
                                fontFamily = RobotoMono,
                                fontSize = fontSizeSp.sp,
                                lineHeight = lineHeightSp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                                textAlign = TextAlign.End
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    VerticalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                }

                val editorModifier = if (wordWrap) {
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 32.dp)
                } else {
                    Modifier
                        .weight(1f)
                        .horizontalScroll(horizontalScroll)
                        .widthIn(min = 600.dp)
                        .padding(start = 12.dp, end = 24.dp, top = 12.dp, bottom = 32.dp)
                }

                BasicTextField(
                    value = fieldValue,
                    onValueChange = { updated ->
                        fieldValue = updated
                        val cursor = updated.selection.end
                        if (updated.text != tab.content) {
                            onContentChange(updated.text, cursor)
                        } else {
                            onCursorChange(cursor)
                        }
                    },
                    readOnly = tab.isReadOnly,
                    textStyle = TextStyle(
                        fontFamily = RobotoMono,
                        fontSize = fontSizeSp.sp,
                        lineHeight = lineHeightSp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    visualTransformation = visualTransformation,
                    modifier = editorModifier
                )
            }
        }

        // Мобильная панель быстрых символов программирования
        if (!tab.isReadOnly) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            CodingSymbolAccessoryBar(
                onInsertSymbol = { snippet ->
                    val start = fieldValue.selection.min.coerceIn(0, fieldValue.text.length)
                    val end = fieldValue.selection.max.coerceIn(start, fieldValue.text.length)
                    val nextText = fieldValue.text.substring(0, start) +
                        snippet +
                        fieldValue.text.substring(end)
                    val nextCursor = start + snippet.length
                    fieldValue = TextFieldValue(
                        text = nextText,
                        selection = TextRange(nextCursor)
                    )
                    onContentChange(nextText, nextCursor)
                }
            )
        }
    }
}

@Composable
private fun FindAndReplaceBar(
    findQuery: String,
    replaceQuery: String,
    matchCount: Int,
    currentMatchIndex: Int,
    onFindQueryChange: (String) -> Unit,
    onReplaceQueryChange: (String) -> Unit,
    onNextMatch: () -> Unit,
    onPrevMatch: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(1f)
                ) {
                    BasicTextField(
                        value = findQuery,
                        onValueChange = onFindQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = RobotoMono,
                            fontSize = TypeScale.label,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { inner ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                if (findQuery.isEmpty()) {
                                    Text(
                                        text = "Найти в файле...",
                                        fontSize = TypeScale.caption,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                inner()
                            }
                        }
                    )
                }

                Text(
                    text = if (matchCount == 0) "0/0" else "${currentMatchIndex + 1}/$matchCount",
                    fontSize = TypeScale.caption,
                    fontFamily = RobotoMono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                IconButton(onClick = onPrevMatch, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = RunnerIcons.ArrowUpward,
                        contentDescription = "Предыдущее совпадение",
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = onNextMatch, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = RunnerIcons.ArrowDownward,
                        contentDescription = "Следующее совпадение",
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = RunnerIcons.Close,
                        contentDescription = "Закрыть поиск",
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.weight(1f)
                ) {
                    BasicTextField(
                        value = replaceQuery,
                        onValueChange = onReplaceQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            fontFamily = RobotoMono,
                            fontSize = TypeScale.label,
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        decorationBox = { inner ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                if (replaceQuery.isEmpty()) {
                                    Text(
                                        text = "Заменить на...",
                                        fontSize = TypeScale.caption,
                                        color = MaterialTheme.colorScheme.outline
                                    )
                                }
                                inner()
                            }
                        }
                    )
                }

                Surface(
                    onClick = onReplaceAll,
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "Заменить все",
                        fontSize = TypeScale.caption,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    )
}

@Composable
private fun CodingSymbolAccessoryBar(
    onInsertSymbol: (String) -> Unit
) {
    val scroll = rememberScrollState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .horizontalScroll(scroll)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QUICK_CODING_SYMBOLS.forEach { (label, snippet) ->
            Surface(
                shape = RunnerShapes.tiny,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier.clickable { onInsertSymbol(snippet) }
            ) {
                Text(
                    text = label,
                    fontFamily = RobotoMono,
                    fontSize = TypeScale.caption,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}
