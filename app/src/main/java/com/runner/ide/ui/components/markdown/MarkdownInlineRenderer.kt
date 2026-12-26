package com.runner.ide.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.TypeScale

internal const val INLINE_CODE_TAG = "INLINE_CODE"
private const val MAX_INLINE_DEPTH = 6
private val HTML_BR_REGEX = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
private const val ESCAPABLE_MD_PUNCT = "\\`*_{}[]()#+-.!~$|"

private data class ParsedBracketLink(
    val label: String,
    val url: String,
    val endExclusive: Int
)

private fun findInlineCodeEnd(text: String, openIdx: Int, tickCount: Int): Int {
    val len = text.length
    var pos = openIdx + tickCount
    while (pos < len) {
        if (text[pos] == '`') {
            var run = 0
            while (pos + run < len && text[pos + run] == '`') run++
            if (run == tickCount) return pos
            pos += run
        } else {
            pos++
        }
    }
    return -1
}

private fun parseBracketLink(text: String, openBracketIdx: Int): ParsedBracketLink? {
    val len = text.length
    if (openBracketIdx >= len || text[openBracketIdx] != '[') return null
    var pos = openBracketIdx + 1
    var bracketDepth = 1
    while (pos < len && bracketDepth > 0) {
        val ch = text[pos]
        when {
            ch == '\\' && pos + 1 < len -> pos += 2
            ch == '`' -> {
                var ticks = 0
                while (pos + ticks < len && text[pos + ticks] == '`') ticks++
                val closeCode = findInlineCodeEnd(text, pos, ticks)
                pos = if (closeCode >= 0) closeCode + ticks else pos + ticks
            }
            ch == '[' -> {
                bracketDepth++
                pos++
            }
            ch == ']' -> {
                bracketDepth--
                if (bracketDepth == 0) break
                pos++
            }
            else -> pos++
        }
    }
    if (bracketDepth != 0 || pos >= len) return null
    val closeBracketIdx = pos
    if (closeBracketIdx + 1 >= len || text[closeBracketIdx + 1] != '(') return null

    var urlPos = closeBracketIdx + 2
    while (urlPos < len && text[urlPos].isWhitespace()) urlPos++
    val urlStart = urlPos
    var urlEnd = -1
    var parenDepth = 0
    var closeParenIdx = -1
    var inTitleQuote: Char? = null

    while (urlPos < len) {
        val ch = text[urlPos]
        if (inTitleQuote != null) {
            if (ch == '\\' && urlPos + 1 < len) {
                urlPos += 2
                continue
            }
            if (ch == inTitleQuote) inTitleQuote = null
            urlPos++
            continue
        }
        when {
            ch == '\\' && urlPos + 1 < len -> urlPos += 2
            ch == '(' -> {
                parenDepth++
                urlPos++
            }
            ch == ')' -> {
                if (parenDepth == 0) {
                    if (urlEnd < 0) urlEnd = urlPos
                    closeParenIdx = urlPos
                    break
                }
                parenDepth--
                urlPos++
            }
            ch.isWhitespace() && urlEnd < 0 -> {
                urlEnd = urlPos
                urlPos++
                while (urlPos < len && text[urlPos].isWhitespace()) urlPos++
                if (urlPos < len && (text[urlPos] == '"' || text[urlPos] == '\'')) {
                    inTitleQuote = text[urlPos]
                    urlPos++
                }
            }
            else -> urlPos++
        }
    }
    if (closeParenIdx < 0) return null
    val rawUrl = text.substring(urlStart, if (urlEnd >= urlStart) urlEnd else closeParenIdx)
        .trim()
        .removePrefix("<")
        .removeSuffix(">")
    if (rawUrl.isEmpty()) return null
    return ParsedBracketLink(
        label = text.substring(openBracketIdx + 1, closeBracketIdx),
        url = rawUrl,
        endExclusive = closeParenIdx + 1
    )
}

private fun findClosingDelimiter(
    text: String,
    openIdx: Int,
    delimiter: String,
    requireWordBoundary: Boolean
): Int {
    val len = text.length
    val dLen = delimiter.length
    val startIdx = openIdx + dLen
    if (startIdx >= len) return -1
    if (text[startIdx].isWhitespace()) return -1
    val dChar = delimiter[0]
    if (dLen == 1 && text[startIdx] == dChar) return -1
    if (requireWordBoundary && openIdx > 0 && text[openIdx - 1].isLetterOrDigit()) return -1

    var pos = startIdx
    while (pos <= len - dLen) {
        val ch = text[pos]
        if (ch == '\\' && pos + 1 < len) {
            pos += 2
            continue
        }
        if (ch == '`') {
            var ticks = 0
            while (pos + ticks < len && text[pos + ticks] == '`') ticks++
            val closeCode = findInlineCodeEnd(text, pos, ticks)
            pos = if (closeCode >= 0) closeCode + ticks else pos + ticks
            continue
        }
        if (ch == dChar && text.startsWith(delimiter, pos)) {
            var runEnd = pos
            while (runEnd < len && text[runEnd] == dChar) runEnd++
            val runLen = runEnd - pos
            // Для «**bold *italic***» внешний «**» закрывается на правом краю тройки «***»,
            // чтобы внутренний «*italic*» сохранил свою закрывающую звёздочку.
            val candidatePos = when {
                dLen == 1 && runLen > 1 -> -1
                dLen > 1 && runLen > dLen -> runEnd - dLen
                else -> pos
            }
            if (candidatePos > startIdx && !text[candidatePos - 1].isWhitespace()) {
                val afterIdx = candidatePos + dLen
                val boundaryOk = !requireWordBoundary || afterIdx >= len || !text[afterIdx].isLetterOrDigit()
                if (boundaryOk) return candidatePos
            }
            pos = runEnd
            continue
        }
        pos++
    }
    return -1
}

private fun AnnotatedString.Builder.appendInlineMarkdown(
    text: String,
    primaryColor: Color,
    secondaryColor: Color,
    depth: Int,
    codeBackgroundColor: Color = Color.Unspecified,
    codeTextColor: Color = Color.Unspecified
) {
    val len = text.length
    var i = 0
    while (i < len) {
        val ch = text[i]

        // 1. Экранирование ASCII-пунктуации Markdown (\*, \_, \`, \[, \], \\ и т.д.),
        //    не трогает Windows-пути вроде C:\Users\name.
        if (ch == '\\' && i + 1 < len && text[i + 1] in ESCAPABLE_MD_PUNCT) {
            append(text[i + 1])
            i += 2
            continue
        }

        // 2. Инлайн-код (`code`, ``foo `bar` ``) — без искусственных пробелов по краям,
        //    чтобы не рвать пунктуацию и не портить копирование.
        if (ch == '`') {
            var ticks = 0
            while (i + ticks < len && text[i + ticks] == '`') ticks++
            val closeIdx = findInlineCodeEnd(text, i, ticks)
            if (closeIdx >= 0) {
                var code = text.substring(i + ticks, closeIdx)
                if (code.length >= 2 && code.startsWith(' ') && code.endsWith(' ') && code.any { it != ' ' }) {
                    code = code.substring(1, code.length - 1)
                }
                val resolvedBg = when {
                    codeBackgroundColor == Color.Transparent -> Color.Unspecified
                    codeBackgroundColor != Color.Unspecified -> codeBackgroundColor
                    else -> primaryColor.copy(alpha = 0.13f)
                }
                val resolvedFg = if (codeTextColor != Color.Unspecified) codeTextColor else primaryColor
                val spanStart = length
                pushStyle(
                    SpanStyle(
                        fontFamily = RobotoMono,
                        fontWeight = FontWeight.Normal,
                        fontStyle = FontStyle.Normal,
                        background = resolvedBg,
                        color = resolvedFg,
                        fontSize = TypeScale.label
                    )
                )
                append(code)
                pop()
                addStringAnnotation(INLINE_CODE_TAG, code, spanStart, length)
                i = closeIdx + ticks
                continue
            }
            append(text, i, i + ticks)
            i += ticks
            continue
        }

        // 2b. HTML-переносы <br>, <br/>, <BR /> вне бэктиков преобразуем в перенос строки
        if (ch == '<') {
            val brMatch = HTML_BR_REGEX.matchAt(text, i)
            if (brMatch != null) {
                append('\n')
                i = brMatch.range.last + 1
                while (i < len && text[i] == ' ') i++
                continue
            }
        }

        // 3. Встроенное изображение ![alt](url): без висящего «!» и без лишних сетевых загрузок.
        if (ch == '!' && i + 1 < len && text[i + 1] == '[') {
            val parsed = parseBracketLink(text, i + 1)
            if (parsed != null) {
                val label = parsed.label.trim().ifBlank { linkHost(parsed.url).ifBlank { "Изображение" } }
                if (isWebUrl(parsed.url)) {
                    val start = length
                    pushStyle(
                        SpanStyle(
                            color = primaryColor,
                            textDecoration = TextDecoration.Underline
                        )
                    )
                    append(label)
                    pop()
                    addStringAnnotation("URL", parsed.url, start, length)
                } else {
                    pushStyle(SpanStyle(color = secondaryColor, fontStyle = FontStyle.Italic))
                    append(label)
                    pop()
                }
                i = parsed.endExclusive
                continue
            }
        }

        // 4. Markdown-ссылка [label](url) с поддержкой вложенного форматирования внутри label.
        if (ch == '[') {
            val parsed = parseBracketLink(text, i)
            if (parsed != null) {
                if (isWebUrl(parsed.url)) {
                    val start = length
                    pushStyle(
                        SpanStyle(
                            color = primaryColor,
                            textDecoration = TextDecoration.Underline
                        )
                    )
                    if (depth < MAX_INLINE_DEPTH) {
                        appendInlineMarkdown(parsed.label, primaryColor, secondaryColor, depth + 1)
                    } else {
                        append(parsed.label)
                    }
                    pop()
                    addStringAnnotation("URL", parsed.url, start, length)
                } else {
                    // file://, javascript: и прочие схемы не должны становиться кликабельными.
                    if (depth < MAX_INLINE_DEPTH) {
                        appendInlineMarkdown(parsed.label, primaryColor, secondaryColor, depth + 1)
                    } else {
                        append(parsed.label)
                    }
                }
                i = parsed.endExclusive
                continue
            }
        }

        // 5. Автоссылка <https://...> или голый URL https://... / http://...
        if ((ch == '<' && (text.startsWith("<https://", i, ignoreCase = true) || text.startsWith("<http://", i, ignoreCase = true))) ||
            ((ch == 'h' || ch == 'H') &&
                (i == 0 || !text[i - 1].isLetterOrDigit()) &&
                (text.startsWith("https://", i, ignoreCase = true) || text.startsWith("http://", i, ignoreCase = true)))
        ) {
            val isAngle = ch == '<'
            var end = i + (if (isAngle) 1 else 0)
            while (end < len && !text[end].isWhitespace() && text[end] != '<' && text[end] != '>') {
                end++
            }
            val closedAngle = isAngle && end < len && text[end] == '>'
            val rawUrl = text.substring(i + (if (isAngle) 1 else 0), end)
            if (!isAngle || closedAngle) {
                val url = trimUrlTail(rawUrl)
                val tail = rawUrl.substring(url.length)
                if (isWebUrl(url)) {
                    val start = length
                    pushStyle(
                        SpanStyle(
                            color = primaryColor,
                            textDecoration = TextDecoration.Underline
                        )
                    )
                    append(prettyLinkLabel(url))
                    pop()
                    addStringAnnotation("URL", url, start, length)
                    append(tail)
                    i = if (closedAngle) end + 1 else end
                    continue
                }
            }
        }

        // 6. Вложенное форматирование: ***, ___, **, __, ~~, *, _
        if (depth < MAX_INLINE_DEPTH) {
            // Bold + Italic: ***...*** / ___...___
            if ((ch == '*' && text.startsWith("***", i)) || (ch == '_' && text.startsWith("___", i))) {
                val delim = if (ch == '*') "***" else "___"
                val closeIdx = findClosingDelimiter(text, i, delim, requireWordBoundary = ch == '_')
                if (closeIdx >= 0) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic))
                    appendInlineMarkdown(text.substring(i + 3, closeIdx), primaryColor, secondaryColor, depth + 1)
                    pop()
                    i = closeIdx + 3
                    continue
                }
            }

            // Bold: **...** / __...__ (подчёркивания — строго по границам слов, безопасно для snake_case)
            if ((ch == '*' && text.startsWith("**", i)) || (ch == '_' && text.startsWith("__", i))) {
                val delim = if (ch == '*') "**" else "__"
                val closeIdx = findClosingDelimiter(text, i, delim, requireWordBoundary = ch == '_')
                if (closeIdx >= 0) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    appendInlineMarkdown(text.substring(i + 2, closeIdx), primaryColor, secondaryColor, depth + 1)
                    pop()
                    i = closeIdx + 2
                    continue
                }
            }

            // Strikethrough: ~~...~~
            if (ch == '~' && text.startsWith("~~", i)) {
                val closeIdx = findClosingDelimiter(text, i, "~~", requireWordBoundary = false)
                if (closeIdx >= 0) {
                    pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                    appendInlineMarkdown(text.substring(i + 2, closeIdx), primaryColor, secondaryColor, depth + 1)
                    pop()
                    i = closeIdx + 2
                    continue
                }
            }

            // Italic: *...* / _..._ (безопасно для «2 * 3 * 4» и «full_unlock»)
            if (ch == '*' || ch == '_') {
                val delim = ch.toString()
                val closeIdx = findClosingDelimiter(text, i, delim, requireWordBoundary = ch == '_')
                if (closeIdx >= 0) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    appendInlineMarkdown(text.substring(i + 1, closeIdx), primaryColor, secondaryColor, depth + 1)
                    pop()
                    i = closeIdx + 1
                    continue
                }
            }
        }

        // 7. Inline LaTeX ($formula$) — защищён от цен вида «$5 и $10» и незакрытых «$».
        if (ch == '$' && i + 1 < len && text[i + 1] != '$' && !text[i + 1].isWhitespace()) {
            var closeIdx = -1
            var scan = i + 1
            while (scan < len) {
                if (text[scan] == '\\' && scan + 1 < len) {
                    scan += 2
                    continue
                }
                if (text[scan] == '\n') break
                if (text[scan] == '$') {
                    if (scan > i + 1 && !text[scan - 1].isWhitespace() &&
                        (scan + 1 >= len || (text[scan + 1] != '$' && !text[scan + 1].isLetterOrDigit()))
                    ) {
                        closeIdx = scan
                    }
                    break
                }
                scan++
            }
            if (closeIdx >= 0) {
                val rawFormula = text.substring(i + 1, closeIdx)
                pushStyle(
                    SpanStyle(
                        fontFamily = RobotoMono,
                        color = secondaryColor,
                        fontWeight = FontWeight.Medium
                    )
                )
                append(formatMathFallback(rawFormula))
                pop()
                i = closeIdx + 1
                continue
            }
        }

        append(ch)
        i++
    }
}

/**
 * Formats inline Markdown with nesting support: ***bold italic***, **bold**, __bold__,
 * *italic*, _italic_ (safe for snake_case), `code` (including multi-backtick spans without
 * extra padding spaces), ~~strikethrough~~, escapes, links, images, and inline math ($x = y$).
 */
fun renderInlineMarkdown(
    text: String,
    primaryColor: Color = Color(0xFF90CAF9),
    secondaryColor: Color = Color(0xFF80CBC4),
    showCursor: Boolean = false,
    codeBackgroundColor: Color = Color.Unspecified,
    codeTextColor: Color = Color.Unspecified
): AnnotatedString {
    val sanitized = sanitizeMarkdown(text)
    return buildAnnotatedString {
        appendInlineMarkdown(
            text = sanitized,
            primaryColor = primaryColor,
            secondaryColor = secondaryColor,
            depth = 0,
            codeBackgroundColor = codeBackgroundColor,
            codeTextColor = codeTextColor
        )
        if (showCursor) {
            appendInlineContent(CURSOR_INLINE_ID, "▋")
        }
    }
}

