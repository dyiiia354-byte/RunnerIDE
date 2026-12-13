package com.runner.ide.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.*

private val INLINE_CODE = Regex("`([^`]+)`")

internal fun splitInline(text: String): List<InlineSegment> {
    val segments = mutableListOf<InlineSegment>()
    var cursor = 0
    INLINE_CODE.findAll(text).forEach { match ->
        if (match.range.first > cursor) {
            segments.add(InlineSegment.Plain(text.substring(cursor, match.range.first)))
        }
        segments.add(InlineSegment.Code(match.groupValues[1]))
        cursor = match.range.last + 1
    }
    if (cursor < text.length) {
        segments.add(InlineSegment.Plain(text.substring(cursor)))
    }
    return segments
}

private val PLAIN_MARKDOWN_OR_LINK = Regex(
    """(\*\*|__|~~|\*[^*\s]|(?:^|[^A-Za-zА-Яа-яЁё0-9])_[^_\s]|!?\[[^\]]*\]\(|https?://|\\text\{|\$)""",
    RegexOption.IGNORE_CASE
)

/**
 * Чипсы уместны только в коротких однострочных перечислениях вида
 * «`Download` `DCIM` `Pictures`». В обычном абзаце с переносами строк
 * либо если в текстовой части есть Markdown-разметка или ссылки,
 * разбивать поток на чипсы нельзя — там остаётся цельный [LinkAwareText].
 */
internal fun shouldUseChips(text: String, segments: List<InlineSegment>): Boolean {
    if (text.contains('\n') || text.contains("``")) return false
    if (segments.none { it is InlineSegment.Code }) return false
    if (segments.size > 9) return false
    return segments.filterIsInstance<InlineSegment.Plain>()
        .all { plain ->
            val trimmed = plain.value.trim()
            trimmed.length <= 28 && !PLAIN_MARKDOWN_OR_LINK.containsMatchIn(trimmed)
        }
}

internal fun shouldUseInlineChips(text: String): Boolean = shouldUseChips(text, splitInline(text))

private fun parseTableRow(line: String): List<String> {
    val escaped = line.replace("""\|""", "\u0000PIPE\u0000").trim()
    val clean = if (escaped.startsWith("|") && escaped.endsWith("|") && escaped.length >= 2) {
        escaped.substring(1, escaped.length - 1)
    } else {
        escaped.removePrefix("|").removeSuffix("|")
    }
    return clean.split("|").map { cell ->
        cell.replace("\u0000PIPE\u0000", "|").trim()
    }
}

private fun parseAlignments(delimiterLine: String): List<TableAlignment> {
    val cells = parseTableRow(delimiterLine)
    return cells.map { cell ->
        val trimmed = cell.trim()
        when {
            trimmed.startsWith(":") && trimmed.endsWith(":") -> TableAlignment.CENTER
            trimmed.endsWith(":") -> TableAlignment.END
            else -> TableAlignment.START
        }
    }
}

/**
 * Sanitizes LaTeX numbers, units, and escapes from LLM responses:
 * - \text{X} -> X
 * - \% -> %
 * - Strips $...$ around numbers, units, and percentages (e.g. $51.6 GB$ -> 51.6 GB, $89%$ -> 89%)
 *
 * Preserves verbatim regions untouched: fenced code blocks (```...```),
 * inline code spans (`...`), and block LaTeX math ($$...$$ and \[...\]).
 */
fun sanitizeMarkdown(text: String): String {
    if (text.isEmpty() || (!text.contains("\\text") && !text.contains("\\%") && !text.contains("$"))) {
        return text
    }

    val out = StringBuilder(text.length)
    var i = 0
    var plainStart = 0
    val len = text.length

    fun flushPlain(endExclusive: Int) {
        if (endExclusive > plainStart) {
            out.append(sanitizeTextChunk(text.substring(plainStart, endExclusive)))
        }
    }

    while (i < len) {
        // 1. Fenced code block: ``` / ```` / ~~~ (только в начале строки)
        if (i == 0 || text[i - 1] == '\n') {
            val lineEnd = text.indexOf('\n', i).let { if (it < 0) len else it }
            val fence = parseFenceOpen(text.substring(i, lineEnd).trim())
            if (fence != null) {
                flushPlain(i)
                var scan = if (lineEnd < len) lineEnd + 1 else len
                var blockEnd = len
                while (scan < len) {
                    val nextEnd = text.indexOf('\n', scan).let { if (it < 0) len else it }
                    if (isFenceClose(text.substring(scan, nextEnd).trim(), fence)) {
                        blockEnd = if (nextEnd < len) nextEnd + 1 else len
                        break
                    }
                    scan = if (nextEnd < len) nextEnd + 1 else len
                }
                out.append(text, i, blockEnd)
                i = blockEnd
                plainStart = blockEnd
                continue
            }
        }

        // 2. Inline code span: `...` (matched backtick run within paragraph)
        if (text[i] == '`') {
            var tickCount = 0
            while (i + tickCount < len && text[i + tickCount] == '`') {
                tickCount++
            }
            val delimiter = "`".repeat(tickCount)
            var searchPos = i + tickCount
            var matchedEnd = -1
            while (searchPos < len) {
                val candidate = text.indexOf(delimiter, searchPos)
                if (candidate < 0) break
                // Ensure exact backtick count (not a longer run)
                val beforeOk = candidate == 0 || text[candidate - 1] != '`'
                val afterOk = candidate + tickCount >= len || text[candidate + tickCount] != '`'
                if (beforeOk && afterOk) {
                    val inside = text.substring(i + tickCount, candidate)
                    if (!inside.contains("\n\n")) {
                        matchedEnd = candidate + tickCount
                    }
                    break
                }
                searchPos = candidate + 1
            }
            if (matchedEnd > 0) {
                flushPlain(i)
                out.append(text, i, matchedEnd)
                i = matchedEnd
                plainStart = matchedEnd
                continue
            }
            i += tickCount
            continue
        }

        // 3. Block LaTeX formula: $$...$$
        if (text.startsWith("$$", i)) {
            flushPlain(i)
            val closeIdx = text.indexOf("$$", i + 2)
            val end = if (closeIdx >= 0) closeIdx + 2 else len
            out.append(text, i, end)
            i = end
            plainStart = end
            continue
        }

        // 4. Block LaTeX formula: \[...\]
        if (text.startsWith("\\[", i)) {
            flushPlain(i)
            val closeIdx = text.indexOf("\\]", i + 2)
            val end = if (closeIdx >= 0) closeIdx + 2 else len
            out.append(text, i, end)
            i = end
            plainStart = end
            continue
        }

        i++
    }

    flushPlain(len)
    return out.toString()
}

private fun sanitizeTextChunk(chunk: String): String {
    // 1. \text{X} -> X
    var result = Regex("""\\text\{([^}]*)\}""").replace(chunk) { it.groupValues[1] }
    // 2. \% -> %
    result = result.replace("""\%""", "%")
    // 3. Remove $...$ around numbers and units (e.g. $51.6 GB$, $89%$, $100$),
    //    without touching prose currency like "$5 и $10, формула $x^2$".
    result = Regex("""(?<!\$)\$\s*([~≈±+\-–—]?\s*\d+(?:[.,]\d+)*(?:\s*[a-zA-Zа-яА-ЯёЁ%°²³/-]+)?)\$(?!\$|[A-Za-zА-Яа-яЁё0-9\\])""").replace(result) {
        it.groupValues[1].trim()
    }
    // Also remove $...$ around standalone percentage e.g. $%$
    result = Regex("""(?<!\$)\$\s*([~≈±+\-–—]?\s*%)\s*\$(?!\$)""").replace(result) {
        it.groupValues[1].trim()
    }
    return result
}

private data class FenceSpec(
    val char: Char,
    val length: Int,
    val info: String
)

private fun parseFenceOpen(trimmed: String): FenceSpec? {
    if (trimmed.length < 3) return null
    val ch = trimmed[0]
    if (ch != '`' && ch != '~') return null
    var count = 0
    while (count < trimmed.length && trimmed[count] == ch) count++
    if (count < 3) return null
    val info = trimmed.substring(count).trim()
    // По CommonMark info-строка бэктик-фенса не может содержать бэктики
    // (иначе ```code``` в одну строку — это инлайн-код, а не блок).
    if (ch == '`' && info.contains('`')) return null
    return FenceSpec(char = ch, length = count, info = info)
}

private fun isFenceClose(trimmed: String, fence: FenceSpec): Boolean {
    if (trimmed.length < fence.length || trimmed[0] != fence.char) return false
    var count = 0
    while (count < trimmed.length && trimmed[count] == fence.char) count++
    return count >= fence.length && trimmed.substring(count).isBlank()
}

private val ATX_HEADER_REGEX = Regex("""^(#{1,6})\s+(.+?)\s*$""")
private val ATX_CLOSING_HASHES = Regex("""\s+#+$""")
private val HORIZONTAL_RULE_REGEX = Regex("""^(?:-\s*){3,}$|^(?:\*\s*){3,}$|^(?:_\s*){3,}$""")
private val TABLE_DELIMITER_REGEX = Regex("""^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)+\|?\s*$""")
private val NUMBERED_ITEM_REGEX = Regex("""^([0-9]+)\.\s+(.*)$""")
private val TASK_CHECKBOX_REGEX = Regex("""^\[([ xX])]\s+(.*)$""")

private fun leadingIndentWidth(line: String): Int {
    var width = 0
    for (ch in line) {
        when (ch) {
            ' ' -> width += 1
            '\t' -> width += 4
            else -> break
        }
    }
    return width
}

private fun isBulletMarker(trimmed: String): Boolean =
    trimmed.startsWith("* ") || trimmed.startsWith("- ") || trimmed.startsWith("+ ")

private fun isTableStart(lines: List<String>, index: Int): Boolean {
    if (index + 1 >= lines.size) return false
    val trimmed = lines[index].trim()
    return trimmed.contains("|") && TABLE_DELIMITER_REGEX.matches(lines[index + 1].trim())
}

private fun isBlockBoundary(lines: List<String>, index: Int): Boolean {
    val trimmed = lines[index].trim()
    if (trimmed.isEmpty()) return true
    if (parseFenceOpen(trimmed) != null) return true
    if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) return true
    if (ATX_HEADER_REGEX.find(trimmed) != null) return true
    if (HORIZONTAL_RULE_REGEX.matches(trimmed)) return true
    if (trimmed.startsWith(">")) return true
    if (isTableStart(lines, index)) return true
    if (isBulletMarker(trimmed) || NUMBERED_ITEM_REGEX.matches(trimmed)) return true
    if (parseStandaloneLinkCard(trimmed) != null) return true
    return false
}

/**
 * Parses raw text into high-level Markdown elements.
 */
fun parseMarkdown(rawText: String): List<MarkdownElement> {
    val sanitized = sanitizeMarkdown(rawText)
    val lines = sanitized.lines()
    val elements = mutableListOf<MarkdownElement>()
    var i = 0

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        if (trimmed.isEmpty()) {
            i++
            continue
        }

        // 1. Code Block (```lang, ````markdown, ~~~python)
        val fence = parseFenceOpen(trimmed)
        if (fence != null) {
            val codeLines = mutableListOf<String>()
            i++
            while (i < lines.size && !isFenceClose(lines[i].trim(), fence)) {
                codeLines.add(lines[i])
                i++
            }
            if (i < lines.size && isFenceClose(lines[i].trim(), fence)) {
                i++ // consume closing fence
            }
            elements.add(MarkdownElement.CodeBlock(fence.info, codeLines.joinToString("\n")))
            continue
        }

        // 2. Block LaTeX Formula ($$ ... $$ or \[ ... \])
        if (trimmed.startsWith("$$") || trimmed.startsWith("\\[")) {
            val isDoubleDollar = trimmed.startsWith("$$")
            val endDelimiter = if (isDoubleDollar) "$$" else "\\]"
            val contentStart = if (isDoubleDollar) trimmed.removePrefix("$$") else trimmed.removePrefix("\\[")

            if (contentStart.contains(endDelimiter)) {
                val formula = contentStart.substringBefore(endDelimiter).trim()
                elements.add(MarkdownElement.MathBlock(formula))
                i++
                continue
            } else {
                val mathLines = mutableListOf<String>()
                if (contentStart.isNotBlank()) mathLines.add(contentStart)
                i++
                while (i < lines.size && !lines[i].contains(endDelimiter)) {
                    mathLines.add(lines[i])
                    i++
                }
                if (i < lines.size) {
                    val lastLine = lines[i].substringBefore(endDelimiter).trim()
                    if (lastLine.isNotBlank()) mathLines.add(lastLine)
                    i++
                }
                elements.add(MarkdownElement.MathBlock(mathLines.joinToString(" ").trim()))
                continue
            }
        }

        // 3. Headers (# H1 .. ###### H6, requiring whitespace after # so #hashtag stays text)
        val headerMatch = ATX_HEADER_REGEX.find(trimmed)
        if (headerMatch != null) {
            val level = headerMatch.groupValues[1].length.coerceIn(1, 4)
            val text = headerMatch.groupValues[2]
                .replace(ATX_CLOSING_HASHES, "")
                .trim()
            if (text.isNotEmpty()) {
                elements.add(MarkdownElement.Header(level, text))
                i++
                continue
            }
        }

        // 4. Horizontal rule (---, ***, ___) — проверяем ДО списков, чтобы «- - -» и «* * *» не стали пунктами.
        if (HORIZONTAL_RULE_REGEX.matches(trimmed)) {
            elements.add(MarkdownElement.HorizontalRule)
            i++
            continue
        }

        // 5. Blockquotes: подряд идущие строки «>» объединяются в единую цитату.
        if (trimmed.startsWith(">")) {
            val quoteLines = mutableListOf<String>()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                val stripped = lines[i].trimStart().removePrefix(">").let {
                    if (it.startsWith(" ")) it.drop(1) else it
                }
                quoteLines.add(stripped)
                i++
            }
            val mergedQuote = quoteLines.joinToString("\n").trim()
            if (mergedQuote.isNotEmpty()) {
                elements.add(MarkdownElement.Blockquote(mergedQuote))
            }
            continue
        }

        // 6. Table (Markdown pipe table)
        if (isTableStart(lines, i)) {
            val nextTrimmed = lines[i + 1].trim()
            val headers = parseTableRow(line)
            val alignments = parseAlignments(nextTrimmed)
            val rows = mutableListOf<List<String>>()
            i += 2
            while (i < lines.size) {
                val rowLine = lines[i]
                val rowTrimmed = rowLine.trim()
                if (rowTrimmed.isEmpty() || !rowTrimmed.contains("|") || parseFenceOpen(rowTrimmed) != null) {
                    break
                }
                val rowCells = parseTableRow(rowLine)
                val paddedCells = if (rowCells.size < headers.size) {
                    rowCells + List(headers.size - rowCells.size) { "" }
                } else {
                    rowCells.take(headers.size)
                }
                rows.add(paddedCells)
                i++
            }
            elements.add(MarkdownElement.Table(headers, rows, alignments))
            continue
        }

        // 7. Lists: маркеры (-, *, +), нумерация (1.), вложенность по отступу и чекбоксы (- [x] / - [ ]).
        if (isBulletMarker(trimmed) || NUMBERED_ITEM_REGEX.matches(trimmed)) {
            val listItems = mutableListOf<MarkdownElement>()
            val indentStack = mutableListOf<Int>()

            fun resolveIndentLevel(rawIndent: Int): Int {
                while (indentStack.isNotEmpty() && rawIndent < indentStack.last()) {
                    indentStack.removeAt(indentStack.lastIndex)
                }
                if (indentStack.isEmpty()) {
                    if (rawIndent > 0) {
                        indentStack.add(0)
                        indentStack.add(rawIndent)
                        return 1
                    }
                    indentStack.add(0)
                    return 0
                }
                if (rawIndent > indentStack.last()) {
                    indentStack.add(rawIndent)
                }
                return (indentStack.size - 1).coerceIn(0, 4)
            }

            while (i < lines.size) {
                val rawLine = lines[i]
                val currentTrimmed = rawLine.trim()
                if (currentTrimmed.isEmpty() || HORIZONTAL_RULE_REGEX.matches(currentTrimmed)) {
                    break
                }
                val rawIndent = leadingIndentWidth(rawLine)
                if (isBulletMarker(currentTrimmed)) {
                    val indentLevel = resolveIndentLevel(rawIndent)
                    val afterMarker = currentTrimmed.drop(2).trim()
                    val taskMatch = TASK_CHECKBOX_REGEX.matchEntire(afterMarker)
                    if (taskMatch != null) {
                        val checked = taskMatch.groupValues[1] != " "
                        val itemText = taskMatch.groupValues[2].trim()
                        listItems.add(MarkdownElement.BulletItem(itemText, indentLevel = indentLevel, checked = checked))
                    } else {
                        listItems.add(MarkdownElement.BulletItem(afterMarker, indentLevel = indentLevel))
                    }
                    i++
                } else {
                    val numMatch = NUMBERED_ITEM_REGEX.find(currentTrimmed)
                    if (numMatch != null) {
                        val indentLevel = resolveIndentLevel(rawIndent)
                        val number = numMatch.groupValues[1]
                        val itemText = numMatch.groupValues[2].trim()
                        listItems.add(MarkdownElement.NumberedItem(number, itemText, indentLevel = indentLevel))
                        i++
                    } else if (rawIndent >= 2 && listItems.isNotEmpty() && !isBlockBoundary(lines, i)) {
                        // Строка-продолжение с отступом относится к предыдущему пункту списка.
                        val prev = listItems.removeAt(listItems.lastIndex)
                        val updated = when (prev) {
                            is MarkdownElement.BulletItem -> prev.copy(text = prev.text + "\n" + currentTrimmed)
                            is MarkdownElement.NumberedItem -> prev.copy(text = prev.text + "\n" + currentTrimmed)
                            else -> prev
                        }
                        listItems.add(updated)
                        i++
                    } else {
                        break
                    }
                }
            }
            elements.add(MarkdownElement.ListBlock(listItems))
            continue
        }

        // 8. Отдельная ссылка или картинка: превращается в аккуратную карточку.
        val standaloneLink = parseStandaloneLinkCard(trimmed)
        if (standaloneLink != null) {
            elements.add(standaloneLink)
            i++
            continue
        }

        // 9. Обычный абзац: смежные строки без пустой строки объединяются в один блок
        // с сохранением переносов (без лишнего меж-абзацного зазора).
        val paragraphLines = mutableListOf<String>()
        while (i < lines.size) {
            if (paragraphLines.isNotEmpty() && isBlockBoundary(lines, i)) {
                break
            }
            val rawParaLine = lines[i]
            val cleanedLine = when {
                rawParaLine.endsWith("\\") && !rawParaLine.endsWith("\\\\") -> rawParaLine.dropLast(1).trimEnd()
                rawParaLine.endsWith("  ") -> rawParaLine.trimEnd()
                else -> rawParaLine
            }
            paragraphLines.add(cleanedLine)
            i++
        }
        val mergedParagraph = paragraphLines.joinToString("\n")
        if (mergedParagraph.isNotBlank()) {
            elements.add(MarkdownElement.Paragraph(mergedParagraph))
        }
    }

    return elements
}

/**
 * Блочный кэш для стрима. Готовые блоки (до последней пустой строки вне
 * code fence и LaTeX) разбираются один раз, на каждом обновлении заново
 * парсится только хвост. Это убирает пересборку всей простыни на каждом токене.
 */
internal class StreamingMarkdownCache {

    private var stablePrefix = ""
    private var stableElements: List<MarkdownElement> = emptyList()

    fun parse(rawText: String): List<MarkdownElement> {
        val text = rawText.replace("\r\n", "\n").replace('\r', '\n')
        if (!text.startsWith(stablePrefix)) {
            stablePrefix = ""
            stableElements = emptyList()
        }

        val boundary = findStableBoundary(text)
        if (boundary > stablePrefix.length) {
            val chunk = text.substring(stablePrefix.length, boundary)
            if (chunk.isNotBlank()) {
                stableElements = stableElements + parseMarkdown(chunk)
            }
            stablePrefix = text.substring(0, boundary)
        }

        val tail = text.substring(stablePrefix.length)
        return if (tail.isBlank()) stableElements else stableElements + parseMarkdown(tail)
    }

    /**
     * Индекс после последней пустой строки, которая находится вне code fence
     * и вне блочной LaTeX-формулы. Всё до него уже не изменится.
     */
    private fun findStableBoundary(text: String): Int {
        var activeFence: FenceSpec? = null
        var mathDelimiter: String? = null
        var lastBoundary = 0
        var lineStart = 0

        while (lineStart <= text.length) {
            val lineEnd = text.indexOf('\n', lineStart).let {
                if (it < 0) text.length else it
            }
            val trimmed = text.substring(lineStart, lineEnd).trim()

            when {
                activeFence != null -> {
                    if (isFenceClose(trimmed, activeFence)) activeFence = null
                }

                mathDelimiter != null -> {
                    if (trimmed.contains(mathDelimiter!!)) mathDelimiter = null
                }

                else -> {
                    val openedFence = parseFenceOpen(trimmed)
                    when {
                        openedFence != null -> activeFence = openedFence

                        trimmed.startsWith("$$") -> {
                            if (!trimmed.removePrefix("$$").contains("$$")) mathDelimiter = "$$"
                        }

                        trimmed.startsWith("\\[") -> {
                            if (!trimmed.contains("\\]")) mathDelimiter = "\\]"
                        }

                        trimmed.isEmpty() -> {
                            lastBoundary = (lineEnd + 1).coerceAtMost(text.length)
                        }
                    }
                }
            }

            if (lineEnd >= text.length) break
            lineStart = lineEnd + 1
        }
        return lastBoundary
    }
}

private val STANDALONE_MD_IMAGE = Regex("""^!\[([^\]]*)]\((https?://[^)\s]+)\)$""")
private val STANDALONE_MD_LINK = Regex("""^\[([^\]]+)]\((https?://[^)\s]+)\)$""")
private val STANDALONE_BARE_LINK = Regex("""^<?(https?://[^\s<>]+)>?$""")

/**
 * Строка целиком состоит из ссылки или изображения. Markdown-ссылка сохраняет свой текст
 * как заголовок, голая ссылка получает домен.
 */
private fun parseStandaloneLinkCard(line: String): MarkdownElement.LinkCard? {
    // Модель любит оборачивать ссылку в жирный или курсив. Снимаем
    // внешние маркеры, иначе строка не опознается как отдельная ссылка.
    val clean = line
        .removeSurrounding("**")
        .removeSurrounding("__")
        .removeSurrounding("*")
        .removeSurrounding("_")
        .trim()
    STANDALONE_MD_IMAGE.matchEntire(clean)?.let { match ->
        val url = match.groupValues[2].trim()
        if (url.isNotBlank()) {
            return MarkdownElement.LinkCard(
                url = url,
                title = match.groupValues[1].trim().takeIf { it.isNotBlank() },
                isImage = true
            )
        }
    }
    STANDALONE_MD_LINK.matchEntire(clean)?.let { match ->
        val url = match.groupValues[2].trim()
        if (url.isNotBlank()) {
            return MarkdownElement.LinkCard(
                url = url,
                title = match.groupValues[1].trim().takeIf { it.isNotBlank() }
            )
        }
    }
    STANDALONE_BARE_LINK.matchEntire(clean)?.let { match ->
        val url = trimUrlTail(match.groupValues[1])
        if (url.isNotBlank()) {
            return MarkdownElement.LinkCard(url = url)
        }
    }
    return null
}

/**
 * Убирает хвостовую пунктуацию вокруг ссылки, но не трогает закрывающие
 * скобки, которые принадлежат самому адресу (например, Wikipedia).
 */
internal fun trimUrlTail(raw: String): String {
    var end = raw.length
    while (end > 0) {
        val ch = raw[end - 1]
        when {
            ch == '.' || ch == ',' || ch == ';' || ch == ':' -> end--
            ch == ')' && raw.take(end).count { it == '(' } < raw.take(end).count { it == ')' } -> end--
            ch == ']' && raw.take(end).count { it == '[' } < raw.take(end).count { it == ']' } -> end--
            ch == '}' && raw.take(end).count { it == '{' } < raw.take(end).count { it == '}' } -> end--
            else -> break
        }
    }
    return raw.substring(0, end)
}

