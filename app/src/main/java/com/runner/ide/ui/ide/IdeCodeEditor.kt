package com.runner.ide.ui.ide

import android.util.Log

import android.graphics.Typeface
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.runner.ide.ide.IdeTab
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.event.SelectionChangeEvent
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher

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

private class SoraEditorSyncState {
    var editor: CodeEditor? = null
    var lastPath: String? = null
    var lastLanguage: String? = null
    var lastText: String = ""
    var lastCursorOffset: Int = -1
    var lastFontSizeSp: Int = -1
    var lastWordWrap: Boolean? = null
    var lastShowLineNumbers: Boolean? = null
    var lastReadOnly: Boolean? = null
    var lastSearchActive: Boolean = false
    var lastSearchQuery: String = ""
    var isSyncingFromCompose: Boolean = false
}

/**
 * Редактор кода IDE на базе Sora Editor (`CodeEditor` в `AndroidView`):
 * - плавная работа с файлами на тысячи строк;
 * - палитра под текущую тему Runner (Dark/Light + Material 3);
 * - автоотступы, сворачивание блоков и подсветка парных скобок;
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

    val colorScheme = MaterialTheme.colorScheme
    val isDark = colorScheme.surface.luminance() < 0.5f
    val editorColorScheme = remember(colorScheme, isDark) {
        RunnerEditorColorScheme(colorScheme, isDark)
    }

    val latestOnContentChange by rememberUpdatedState(onContentChange)
    val latestOnCursorChange by rememberUpdatedState(onCursorChange)
    val syncState = remember { SoraEditorSyncState() }

    DisposableEffect(Unit) {
        onDispose {
            syncState.editor?.let { editor ->
                try {
                    editor.searcher.stopSearch()
                } catch (e: Exception) {
                    Log.d("IdeCodeEditor", "Поиск в Sora Editor уже остановлен при освобождении", e)
                }
                try {
                    editor.setEditorLanguage(EmptyLanguage())
                } catch (e: Exception) {
                    Log.d("IdeCodeEditor", "Не удалось сбросить язык Sora Editor при освобождении", e)
                }
                editor.release()
            }
            syncState.editor = null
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
                .background(colorScheme.surfaceContainerLowest)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    CodeEditor(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        typefaceText = Typeface.MONOSPACE
                        typefaceLineNumber = Typeface.MONOSPACE
                        setTabWidth(4)
                        isHighlightBracketPair = true
                        isScalable = false
                        isBlockLineEnabled = true
                        props.drawSideBlockLine = true
                        props.autoIndent = true
                        setColorScheme(editorColorScheme)
                        setEditorLanguage(RunnerSoraLanguage(tab.language))
                        setTextSize(fontSizeSp.toFloat())
                        isWordwrap = wordWrap
                        isLineNumberEnabled = showLineNumbers
                        isEditable = !tab.isReadOnly

                        syncState.editor = this
                        syncState.isSyncingFromCompose = true
                        setText(tab.content)
                        val (initLine, initCol) = IdeWorkspaceManager.computeLineAndColumn(
                            text.toString(),
                            tab.cursorOffset
                        )
                        val safeInitLine = (initLine - 1).coerceIn(0, (lineCount - 1).coerceAtLeast(0))
                        val safeInitCol = (initCol - 1).coerceIn(0, text.getColumnCount(safeInitLine))
                        setSelection(safeInitLine, safeInitCol)
                        syncState.lastPath = tab.path
                        syncState.lastLanguage = tab.language
                        syncState.lastText = tab.content
                        syncState.lastCursorOffset = tab.cursorOffset
                        syncState.lastFontSizeSp = fontSizeSp
                        syncState.lastWordWrap = wordWrap
                        syncState.lastShowLineNumbers = showLineNumbers
                        syncState.lastReadOnly = tab.isReadOnly
                        syncState.isSyncingFromCompose = false

                        subscribeAlways(ContentChangeEvent::class.java) { _ ->
                            if (syncState.isSyncingFromCompose) return@subscribeAlways
                            val currentText = text.toString()
                            val offset = cursor.left.coerceIn(0, currentText.length)
                            syncState.lastText = currentText
                            syncState.lastCursorOffset = offset
                            latestOnContentChange(currentText, offset)
                        }

                        subscribeAlways(SelectionChangeEvent::class.java) { _ ->
                            if (syncState.isSyncingFromCompose) return@subscribeAlways
                            val offset = cursor.left
                            if (offset != syncState.lastCursorOffset) {
                                syncState.lastCursorOffset = offset
                                latestOnCursorChange(offset)
                            }
                        }
                    }
                },
                update = { editor ->
                    syncState.editor = editor
                    if (editor.colorScheme !== editorColorScheme) {
                        editor.setColorScheme(editorColorScheme)
                    }
                    if (syncState.lastFontSizeSp != fontSizeSp) {
                        syncState.lastFontSizeSp = fontSizeSp
                        editor.setTextSize(fontSizeSp.toFloat())
                    }
                    if (syncState.lastWordWrap != wordWrap) {
                        syncState.lastWordWrap = wordWrap
                        editor.isWordwrap = wordWrap
                    }
                    if (syncState.lastShowLineNumbers != showLineNumbers) {
                        syncState.lastShowLineNumbers = showLineNumbers
                        editor.isLineNumberEnabled = showLineNumbers
                    }
                    if (syncState.lastReadOnly != tab.isReadOnly) {
                        syncState.lastReadOnly = tab.isReadOnly
                        editor.isEditable = !tab.isReadOnly
                    }

                    if (syncState.lastLanguage != tab.language) {
                        syncState.lastLanguage = tab.language
                        editor.setEditorLanguage(RunnerSoraLanguage(tab.language))
                    }

                    val pathChanged = syncState.lastPath != tab.path
                    val textChangedExternally = syncState.lastText != tab.content
                    if (pathChanged || textChangedExternally) {
                        syncState.isSyncingFromCompose = true
                        editor.setText(tab.content)
                        val (line, col) = IdeWorkspaceManager.computeLineAndColumn(
                            editor.text.toString(),
                            tab.cursorOffset
                        )
                        val safeLine = (line - 1).coerceIn(0, (editor.lineCount - 1).coerceAtLeast(0))
                        val maxCol = editor.text.getColumnCount(safeLine)
                        val safeCol = (col - 1).coerceIn(0, maxCol)
                        editor.setSelection(safeLine, safeCol)
                        editor.ensureSelectionVisible()
                        syncState.lastPath = tab.path
                        syncState.lastText = tab.content
                        syncState.lastCursorOffset = tab.cursorOffset
                        syncState.isSyncingFromCompose = false
                    } else if (syncState.lastCursorOffset != tab.cursorOffset) {
                        syncState.isSyncingFromCompose = true
                        val (line, col) = IdeWorkspaceManager.computeLineAndColumn(
                            editor.text.toString(),
                            tab.cursorOffset
                        )
                        val safeLine = (line - 1).coerceIn(0, (editor.lineCount - 1).coerceAtLeast(0))
                        val maxCol = editor.text.getColumnCount(safeLine)
                        val safeCol = (col - 1).coerceIn(0, maxCol)
                        editor.setSelection(safeLine, safeCol)
                        editor.ensureSelectionVisible()
                        syncState.lastCursorOffset = tab.cursorOffset
                        syncState.isSyncingFromCompose = false
                    }

                    // Синхронизируем подсветку поиска после возможного setText при смене вкладки
                    val searchShouldBeActive = showFindBar && findQuery.isNotEmpty()
                    val searchChanged = pathChanged ||
                        syncState.lastSearchActive != searchShouldBeActive ||
                        syncState.lastSearchQuery != findQuery
                    if (searchChanged) {
                        syncState.lastSearchActive = searchShouldBeActive
                        syncState.lastSearchQuery = findQuery
                        try {
                            if (searchShouldBeActive) {
                                editor.searcher.search(
                                    findQuery,
                                    EditorSearcher.SearchOptions(true, false)
                                )
                            } else {
                                editor.searcher.stopSearch()
                            }
                        } catch (e: Exception) {
                            Log.d("IdeCodeEditor", "Ошибка обновления поиска в Sora Editor", e)
                        }
                    }
                }
            )
        }

        // Мобильная панель быстрых символов программирования (показываем только при открытой клавиатуре)
        val isImeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (!tab.isReadOnly && isImeVisible) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            CodingSymbolAccessoryBar(
                onInsertSymbol = { snippet ->
                    val editor = syncState.editor
                    if (editor != null) {
                        editor.insertText(snippet, snippet.length)
                    } else {
                        val safeOffset = tab.cursorOffset.coerceIn(0, tab.content.length)
                        val nextText = tab.content.substring(0, safeOffset) +
                            snippet +
                            tab.content.substring(safeOffset)
                        onContentChange(nextText, safeOffset + snippet.length)
                    }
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
