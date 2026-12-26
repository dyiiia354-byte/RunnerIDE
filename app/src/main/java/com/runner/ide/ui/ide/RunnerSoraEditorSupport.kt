package com.runner.ide.ui.ide

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.ui.components.SyntaxFamily
import com.runner.ide.ui.components.SyntaxPalette
import com.runner.ide.ui.components.classifySyntaxFamily
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandleResult
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler
import io.github.rosemoe.sora.lang.styling.CodeBlock
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.ContentReference
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme

/**
 * Цветовая схема Sora Editor, адаптированная под текущую Material 3 тему Runner IDE
 * и контрастную палитру подсветки синтаксиса [SyntaxPalette].
 *
 * Цвета применяются в `init` (после завершения конструктора суперкласса [EditorColorScheme]),
 * чтобы не обращаться к неинициализированным полям подкласса во время `super.applyDefault()`.
 */
class RunnerEditorColorScheme(
    materialScheme: ColorScheme,
    isDark: Boolean
) : EditorColorScheme(isDark) {

    init {
        applyRunnerColors(materialScheme, isDark)
    }

    private fun applyRunnerColors(materialScheme: ColorScheme, isDark: Boolean) {
        val syntax = if (isDark) SyntaxPalette.Dark else SyntaxPalette.Light
        val bg = materialScheme.surfaceContainerLowest.toArgb()
        val gutterBg = materialScheme.surfaceContainerLow.toArgb()
        val divider = materialScheme.outlineVariant.copy(alpha = 0.45f).toArgb()
        val fg = materialScheme.onSurface.toArgb()
        val primary = materialScheme.primary.toArgb()
        val outline = materialScheme.outline.toArgb()
        val currentLineBg = materialScheme.primary.copy(alpha = if (isDark) 0.08f else 0.06f).toArgb()
        val selectionBg = materialScheme.primary.copy(alpha = if (isDark) 0.28f else 0.22f).toArgb()
        val matchBg = materialScheme.tertiary.copy(alpha = if (isDark) 0.42f else 0.35f).toArgb()
        val delimiterBg = materialScheme.primary.copy(alpha = if (isDark) 0.24f else 0.18f).toArgb()
        val blockLine = materialScheme.outlineVariant.copy(alpha = 0.55f).toArgb()
        val blockLineCurrent = materialScheme.primary.copy(alpha = 0.75f).toArgb()

        setColor(WHOLE_BACKGROUND, bg)
        setColor(TEXT_NORMAL, fg)
        setColor(LINE_NUMBER_BACKGROUND, gutterBg)
        setColor(LINE_NUMBER, outline)
        setColor(LINE_NUMBER_CURRENT, primary)
        setColor(LINE_DIVIDER, divider)
        setColor(CURRENT_LINE, currentLineBg)
        setColor(SELECTION_INSERT, primary)
        setColor(SELECTION_HANDLE, primary)
        setColor(SELECTED_TEXT_BACKGROUND, selectionBg)
        setColor(MATCHED_TEXT_BACKGROUND, matchBg)
        setColor(BLOCK_LINE, blockLine)
        setColor(BLOCK_LINE_CURRENT, blockLineCurrent)
        setColor(HIGHLIGHTED_DELIMITERS_BACKGROUND, delimiterBg)
        setColor(HIGHLIGHTED_DELIMITERS_FOREGROUND, primary)
        setColor(HIGHLIGHTED_DELIMITERS_UNDERLINE, primary)
        setColor(SCROLL_BAR_THUMB, materialScheme.outline.copy(alpha = 0.45f).toArgb())
        setColor(SCROLL_BAR_THUMB_PRESSED, primary)
        setColor(SCROLL_BAR_TRACK, gutterBg)

        // Токены синтаксиса из единой палитры Runner
        setColor(KEYWORD, syntax.keyword.toArgb())
        setColor(COMMENT, syntax.comment.toArgb())
        setColor(LITERAL, syntax.string.toArgb())
        setColor(OPERATOR, syntax.number.toArgb())
        setColor(FUNCTION_NAME, syntax.function.toArgb())
        setColor(IDENTIFIER_NAME, fg)
        setColor(IDENTIFIER_VAR, syntax.property.toArgb())
        setColor(ANNOTATION, syntax.preprocessor.toArgb())
        setColor(ATTRIBUTE_NAME, syntax.property.toArgb())
        setColor(ATTRIBUTE_VALUE, syntax.string.toArgb())
    }
}

/**
 * Языковой адаптер Sora Editor для Runner IDE:
 * - фоновый разбор синтаксиса для всех поддерживаемых языков;
 * - построение блоков сворачивания кода (`{ ... }` и отступов Python/YAML);
 * - умные автоотступы при переносе строки.
 */
class RunnerSoraLanguage(
    private val languageId: String
) : EmptyLanguage() {

    private val analyzeManagerInstance by lazy { RunnerSoraAnalyzeManager(languageId) }
    private val newlineHandlersInstance by lazy { arrayOf<NewlineHandler>(RunnerNewlineHandler(languageId)) }

    override fun getAnalyzeManager(): AnalyzeManager = analyzeManagerInstance

    override fun getNewlineHandlers(): Array<NewlineHandler> = newlineHandlersInstance

    override fun getIndentAdvance(content: ContentReference, line: Int, column: Int): Int {
        if (line < 0 || line >= content.lineCount) return 0
        val lineText = content.getLine(line)
        val before = lineText.substring(0, column.coerceIn(0, lineText.length))
        val baseIndent = before.takeWhile { it == ' ' || it == '\t' }.length
        val computed = IdeWorkspaceManager.computeAutoIndentAfterNewline(before, languageId).length
        return (computed - baseIndent).coerceAtLeast(0)
    }

    override fun useTab(): Boolean = false
}

private class RunnerNewlineHandler(
    private val languageId: String
) : NewlineHandler {

    override fun matchesRequirement(
        text: Content,
        position: CharPosition,
        style: Styles?
    ): Boolean = true

    override fun handleNewline(
        text: Content,
        position: CharPosition,
        style: Styles?,
        tabSize: Int
    ): NewlineHandleResult {
        val lineIdx = position.line.coerceIn(0, (text.lineCount - 1).coerceAtLeast(0))
        val lineText = if (text.lineCount > 0) text.getLineString(lineIdx) else ""
        val col = position.column.coerceIn(0, lineText.length)
        val before = lineText.substring(0, col)
        val after = lineText.substring(col).trimStart()

        val baseIndent = before.takeWhile { it == ' ' || it == '\t' }
        val nextIndent = IdeWorkspaceManager.computeAutoIndentAfterNewline(
            lineBeforeCursor = before,
            language = languageId,
            tabSize = tabSize.coerceIn(2, 8)
        )

        // Если Enter нажат между `{` и `}` (или `[` и `]`), аккуратно разносим закрывающую скобку
        val splitsBracePair = (before.trimEnd().endsWith("{") && after.startsWith("}")) ||
            (before.trimEnd().endsWith("[") && after.startsWith("]"))
        if (splitsBracePair) {
            val inserted = "\n$nextIndent\n$baseIndent"
            val shiftLeft = baseIndent.length + 1
            return NewlineHandleResult(inserted, shiftLeft)
        }

        return NewlineHandleResult("\n$nextIndent", 0)
    }
}

private class RunnerSoraAnalyzeManager(
    private val languageId: String
) : SimpleAnalyzeManager<Unit>() {

    private val family = classifySyntaxFamily(languageId)

    override fun analyze(text: StringBuilder, delegate: Delegate<Unit>): Styles {
        val styles = Styles()
        val spans = MappedSpans.Builder()
        val blocks = ArrayList<CodeBlock>()

        val content = text.toString()
        val lines = content.split('\n')
        val braceStack = ArrayDeque<Pair<Int, Int>>()
        var inBlockComment = false

        val lineRegex = regexForFamily(family)

        for (lineIdx in lines.indices) {
            if (delegate.isCancelled) return styles
            val line = lines[lineIdx].trimEnd('\r')

            if (family == SyntaxFamily.PLAIN || line.isEmpty() || lineRegex == null) {
                spans.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
            } else {
                var pos = 0
                val matches = lineRegex.findAll(line)
                for (m in matches) {
                    val range = m.range
                    if (range.first > pos) {
                        spans.addIfNeeded(lineIdx, pos, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                    }
                    val colorId = resolveGroupColorId(family, m)
                    spans.addIfNeeded(lineIdx, range.first, TextStyle.makeStyle(colorId))
                    pos = range.last + 1
                }
                if (pos < line.length) {
                    spans.addIfNeeded(lineIdx, pos, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                }
                if (pos == 0) {
                    spans.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                }
            }

            // Построение блоков сворачивания для `{ ... }`
            if (family != SyntaxFamily.PLAIN && family != SyntaxFamily.DIFF) {
                var inSingle = false
                var inDouble = false
                var escaped = false
                var col = 0
                while (col < line.length) {
                    val ch = line[col]
                    if (inBlockComment) {
                        if (ch == '*' && col + 1 < line.length && line[col + 1] == '/') {
                            inBlockComment = false
                            col += 2
                            continue
                        }
                        col++
                        continue
                    }
                    if (escaped) {
                        escaped = false
                        col++
                        continue
                    }
                    if (ch == '\\' && (inSingle || inDouble)) {
                        escaped = true
                        col++
                        continue
                    }
                    if (ch == '\'' && !inDouble) {
                        inSingle = !inSingle
                        col++
                        continue
                    }
                    if (ch == '"' && !inSingle) {
                        inDouble = !inDouble
                        col++
                        continue
                    }
                    if (inSingle || inDouble) {
                        col++
                        continue
                    }
                    // Пропускаем однострочные и блочные комментарии
                    if (ch == '/' && col + 1 < line.length && line[col + 1] == '/') break
                    if (ch == '/' && col + 1 < line.length && line[col + 1] == '*') {
                        inBlockComment = true
                        col += 2
                        continue
                    }
                    if (ch == '#' && (family == SyntaxFamily.HASH_SCRIPT || family == SyntaxFamily.CONFIG)) break

                    if (ch == '{') {
                        braceStack.addLast(lineIdx to col)
                    } else if (ch == '}' && braceStack.isNotEmpty()) {
                        val (startLine, startCol) = braceStack.removeLast()
                        if (lineIdx > startLine) {
                            blocks.add(
                                CodeBlock().apply {
                                    this.startLine = startLine
                                    this.startColumn = startCol
                                    this.endLine = lineIdx
                                    this.endColumn = col
                                }
                            )
                        }
                    }
                    col++
                }
            }
        }

        // Для Python/YAML строим блоки сворачивания по отступам
        if (languageId in setOf("python", "yaml", "yml")) {
            buildIndentBlocks(lines, blocks)
        }

        spans.determine(lines.size)
        styles.spans = spans.build()
        for (block in blocks) {
            styles.addCodeBlock(block)
        }
        styles.finishBuilding()
        return styles
    }

    private fun buildIndentBlocks(lines: List<String>, out: MutableList<CodeBlock>) {
        val stack = ArrayDeque<Pair<Int, Int>>() // (lineIdx, indent)
        for (i in lines.indices) {
            val raw = lines[i]
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val indent = raw.takeWhile { it == ' ' || it == '\t' }.length

            while (stack.isNotEmpty() && indent <= stack.last().second) {
                val (startLine, _) = stack.removeLast()
                val endLine = (i - 1).coerceAtLeast(startLine)
                if (endLine > startLine) {
                    out.add(
                        CodeBlock().apply {
                            this.startLine = startLine
                            this.startColumn = 0
                            this.endLine = endLine
                            this.endColumn = lines[endLine].trimEnd('\r').length
                        }
                    )
                }
            }
            if (trimmed.endsWith(":")) {
                stack.addLast(i to indent)
            }
        }
        val lastNonEmpty = lines.indexOfLast { it.isNotBlank() }.coerceAtLeast(0)
        while (stack.isNotEmpty()) {
            val (startLine, _) = stack.removeLast()
            if (lastNonEmpty > startLine) {
                out.add(
                    CodeBlock().apply {
                        this.startLine = startLine
                        this.startColumn = 0
                        this.endLine = lastNonEmpty
                        this.endColumn = lines[lastNonEmpty].trimEnd('\r').length
                    }
                )
            }
        }
    }

    private fun resolveGroupColorId(family: SyntaxFamily, match: MatchResult): Int {
        return when (family) {
            SyntaxFamily.JSON -> when {
                match.groups[1] != null -> EditorColorScheme.COMMENT
                match.groups[2] != null -> EditorColorScheme.IDENTIFIER_VAR
                match.groups[3] != null -> EditorColorScheme.LITERAL
                match.groups[4] != null -> EditorColorScheme.OPERATOR
                else -> EditorColorScheme.KEYWORD
            }
            SyntaxFamily.MARKUP -> when {
                match.groups[1] != null -> EditorColorScheme.COMMENT
                match.groups[2] != null -> EditorColorScheme.KEYWORD
                match.groups[3] != null -> EditorColorScheme.IDENTIFIER_VAR
                else -> EditorColorScheme.LITERAL
            }
            SyntaxFamily.HASH_SCRIPT -> when {
                match.groups[1] != null -> EditorColorScheme.COMMENT
                match.groups[2] != null -> EditorColorScheme.LITERAL
                match.groups[3] != null -> EditorColorScheme.OPERATOR
                match.groups[4] != null -> EditorColorScheme.KEYWORD
                else -> EditorColorScheme.FUNCTION_NAME
            }
            SyntaxFamily.CONFIG -> when {
                match.groups[1] != null -> EditorColorScheme.COMMENT
                match.groups[2] != null -> EditorColorScheme.LITERAL
                match.groups[3] != null -> EditorColorScheme.KEYWORD
                else -> EditorColorScheme.IDENTIFIER_VAR
            }
            else -> when {
                match.groups[1] != null -> EditorColorScheme.COMMENT
                match.groups[2] != null -> EditorColorScheme.ANNOTATION
                match.groups[3] != null -> EditorColorScheme.LITERAL
                match.groups[4] != null -> EditorColorScheme.OPERATOR
                match.groups[5] != null -> EditorColorScheme.KEYWORD
                else -> EditorColorScheme.FUNCTION_NAME
            }
        }
    }

    private fun regexForFamily(family: SyntaxFamily): Regex? = when (family) {
        SyntaxFamily.PLAIN -> null
        SyntaxFamily.JSON -> JSON_LINE_REGEX
        SyntaxFamily.MARKUP -> MARKUP_LINE_REGEX
        SyntaxFamily.HASH_SCRIPT -> HASH_LINE_REGEX
        SyntaxFamily.CONFIG -> CONFIG_LINE_REGEX
        else -> C_LIKE_LINE_REGEX
    }

    companion object {
        private val C_LIKE_LINE_REGEX = Regex(
            """(//.*|/\*.*\*/)""" +
                """|(^\s*#.*|@[A-Za-z_][A-Za-z0-9_]*)""" +
                """|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|`(?:\\.|[^`\\])*`)""" +
                """|(\b(?:0[xX][0-9a-fA-F_]+|0[bB][01_]+|\d+(?:\.\d+)?[fFdDlLuU]*)\b)""" +
                """|(\b(?:val|var|fun|fn|func|function|class|struct|enum|interface|trait|impl|object|type|package|import|export|from|use|pub|public|private|protected|internal|static|final|const|let|mut|override|abstract|sealed|data|companion|suspend|async|await|return|yield|if|else|when|switch|case|default|match|for|while|do|break|continue|try|catch|finally|throw|throws|new|as|is|in|this|self|super|null|nullptr|nil|undefined|true|false|void|int|long|float|double|bool|boolean)\b)""" +
                """|(\b[A-Za-z_][A-Za-z0-9_]*(?=\s*\())"""
        )

        private val HASH_LINE_REGEX = Regex(
            """(#.*)""" +
                """|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')""" +
                """|(\b\d+(?:\.\d+)?\b)""" +
                """|(\b(?:def|class|import|from|as|return|yield|if|elif|else|for|while|break|continue|try|except|finally|raise|with|pass|lambda|async|await|in|not|and|or|is|None|True|False|self|local|export|function|then|fi|do|done|esac|case|in|echo|exit|FROM|RUN|CMD|COPY|WORKDIR|ENV|EXPOSE)\b)""" +
                """|(\b[A-Za-z_][A-Za-z0-9_]*(?=\s*\())"""
        )

        private val JSON_LINE_REGEX = Regex(
            """(//.*)""" +
                """|("(?:\\.|[^"\\])*"(?=\s*:))""" +
                """|("(?:\\.|[^"\\])*")""" +
                """|(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)""" +
                """|(\b(?:true|false|null)\b)"""
        )

        private val MARKUP_LINE_REGEX = Regex(
            """(<!--.*-->)""" +
                """|(</?[A-Za-z][A-Za-z0-9:_-]*|/?>)""" +
                """|(\b[A-Za-z_:][A-Za-z0-9_.:-]*(?=\s*=))""" +
                """|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')"""
        )

        private val CONFIG_LINE_REGEX = Regex(
            """([#;].*)""" +
                """|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')""" +
                """|(\b(?:true|false|null|yes|no|on|off)\b)""" +
                """|(^\s*[A-Za-z0-9_.-]+(?=\s*[:=]))"""
        )
    }
}
