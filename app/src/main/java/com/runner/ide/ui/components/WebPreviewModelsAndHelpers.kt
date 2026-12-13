package com.runner.ide.ui.components

import android.webkit.WebChromeClient
import android.webkit.WebView
import java.net.URI
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import org.json.JSONObject

/**
 * Источник превью: разметка прямо из сообщения, файл на диске (HTML/SVG)
 * или локальный сервер разработки (`http://localhost:...` / `http://127.0.0.1:...`).
 */
data class WebPreviewSource(
    val title: String,
    val html: String? = null,
    val filePath: String? = null,
    val url: String? = null
)

/** Уровень записи мини-консоли Live Web Preview. */
enum class WebPreviewConsoleLevel(val label: String) {
    ERROR("ERROR"),
    WARN("WARN")
}

/** Перехваченная ошибка или предупреждение из WebView (`console.error`, `console.warn`, `window.onerror`). */
data class WebPreviewConsoleEntry(
    val id: Long,
    val level: WebPreviewConsoleLevel,
    val message: String,
    val source: String? = null,
    val lineNumber: Int? = null,
    val stack: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

private val FENCED_BLOCK = Regex("```([A-Za-z0-9+#.-]*)[ \\t]*\\r?\\n([\\s\\S]*?)```")

private val WEB_EXTENSIONS = listOf(".html", ".htm", ".svg")

private val LOCAL_PREVIEW_URL_REGEX = Regex(
    """https?://(?:localhost|127\.0\.0\.1)(?::\d{1,5})?(?:/[^\s"'<>)\]]*)?""",
    RegexOption.IGNORE_CASE
)

private const val MAX_WEB_PREVIEW_CONSOLE_ENTRIES = 100
private const val CONSOLE_DEDUP_WINDOW_MS = 450L
private const val MAX_WEB_PREVIEW_ERROR_CHARS = 3000
private const val MAX_WEB_PREVIEW_CODE_CHARS = 3500
internal const val CONSOLE_BRIDGE_NAME = "__RunnerPreviewConsole"

internal const val WEB_PREVIEW_CONSOLE_HOOK_JS = """
(function() {
  if (window.__runnerConsoleHooked) return;
  window.__runnerConsoleHooked = true;
  var bridge = window.__RunnerPreviewConsole;
  if (!bridge || typeof bridge.report !== 'function') return;
  function formatArg(arg) {
    if (arg === null) return 'null';
    if (arg === undefined) return 'undefined';
    if (arg instanceof Error) {
      return (arg.name ? arg.name + ': ' : '') + (arg.message || '');
    }
    if (typeof arg === 'string') return arg;
    try { return JSON.stringify(arg); } catch (e) { return String(arg); }
  }
  function extractStack(args) {
    for (var i = 0; i < args.length; i++) {
      if (args[i] && typeof args[i].stack === 'string' && args[i].stack.length > 0) {
        return args[i].stack;
      }
    }
    return '';
  }
  var origError = console.error;
  console.error = function() {
    try {
      var msg = Array.prototype.slice.call(arguments).map(formatArg).join(' ');
      bridge.report('ERROR', msg, window.location ? window.location.href : '', 0, extractStack(arguments));
    } catch (e) { /* Ошибка моста не должна прерывать console.error страницы */ }
    if (origError) return origError.apply(console, arguments);
  };
  var origWarn = console.warn;
  console.warn = function() {
    try {
      var msg = Array.prototype.slice.call(arguments).map(formatArg).join(' ');
      bridge.report('WARN', msg, window.location ? window.location.href : '', 0, extractStack(arguments));
    } catch (e) { /* Ошибка моста не должна прерывать console.warn страницы */ }
    if (origWarn) return origWarn.apply(console, arguments);
  };
  var prevOnError = window.onerror;
  window.onerror = function(message, source, lineno, colno, error) {
    try {
      var stack = (error && error.stack) ? String(error.stack) : '';
      var msg = String(message || 'Uncaught error');
      if (colno && colno > 0) msg += ' (col ' + colno + ')';
      bridge.report('ERROR', msg, source ? String(source) : '', lineno || 0, stack);
    } catch (e) { /* Изолируем сбой моста внутри window.onerror */ }
    if (typeof prevOnError === 'function') {
      return prevOnError.apply(this, arguments);
    }
    return false;
  };
  window.addEventListener('unhandledrejection', function(event) {
    try {
      var reason = event ? event.reason : null;
      var msg = 'Unhandled Promise Rejection: ' + formatArg(reason);
      var stack = (reason && reason.stack) ? String(reason.stack) : '';
      bridge.report('ERROR', msg, window.location ? window.location.href : '', 0, stack);
    } catch (e) { /* Изолируем сбой моста внутри unhandledrejection */ }
  });
})();
"""

private fun isSvgMarkup(body: String): Boolean =
    body.trimStart().startsWith("<svg", ignoreCase = true)

private fun isHtmlMarkup(body: String): Boolean {
    val head = body.trimStart()
    return head.startsWith("<!doctype", ignoreCase = true) ||
            head.startsWith("<html", ignoreCase = true)
}

/**
 * Ищет в ответе модели блок с HTML или SVG. Отдельно ловит случай, когда модель
 * выдала разметку вообще без ограждения — тогда смотрим на начало текста.
 */
fun findWebPreviewInMarkdown(text: String): WebPreviewSource? {
    for (match in FENCED_BLOCK.findAll(text)) {
        val language = match.groupValues[1].lowercase()
        val body = match.groupValues[2].trim()
        if (body.isEmpty()) continue

        val svg = language == "svg" || isSvgMarkup(body)
        val html = language == "html" || language == "htm" || isHtmlMarkup(body)
        if (svg || html) {
            return WebPreviewSource(
                title = if (svg) "SVG" else "HTML",
                html = buildPreviewHtml(body, svg)
            )
        }
    }

    val trimmed = text.trimStart()
    if (trimmed.length > 120 && (isHtmlMarkup(trimmed) || isSvgMarkup(trimmed))) {
        val svg = isSvgMarkup(trimmed)
        return WebPreviewSource(
            title = if (svg) "SVG" else "HTML",
            html = buildPreviewHtml(trimmed, svg)
        )
    }
    return null
}

/** Превью для файла, который агент записал через write_file. */
fun findWebPreviewInToolCall(
    toolName: String,
    args: String?,
    output: String?
): WebPreviewSource? {
    if (toolName != "write_file") return null

    val declared = try {
        if (args.isNullOrBlank()) null else JSONObject(args).optString("path").takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        null
    } ?: return null

    if (WEB_EXTENSIONS.none { declared.endsWith(it, ignoreCase = true) }) return null

    // Абсолютный путь надёжнее брать из resolved_path: в аргументах он может быть относительным
    val resolved = output
        ?.lineSequence()
        ?.map { it.trim() }
        ?.firstOrNull { it.startsWith("resolved_path") }
        ?.substringAfter(':', "")
        ?.trim()
        ?.takeIf { it.isNotBlank() }

    val absolute = resolved ?: declared
    if (!absolute.startsWith("/")) return null

    return WebPreviewSource(
        title = absolute.substringAfterLast('/'),
        filePath = absolute
    )
}

/**
 * Оборачивает разметку в каркас под мобильный экран: без viewport страница
 * рендерится в десктопной ширине и выглядит как уменьшенная простыня.
 */
private fun buildPreviewHtml(body: String, svg: Boolean): String {
    if (svg) {
        return """
            <!DOCTYPE html>
            <html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <style>
              html, body { margin: 0; padding: 0; height: 100%; background: #0A0A0C; }
              body { display: flex; align-items: center; justify-content: center; }
              svg { max-width: 94vw; max-height: 94vh; width: auto; height: auto; }
            </style>
            </head><body>$body</body></html>
        """.trimIndent()
    }

    if (isHtmlMarkup(body)) {
        // Своя разметка есть — добавляем только viewport, если его не поставили
        if (body.contains("name=\"viewport\"", ignoreCase = true)) return body
        val headOpen = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(body)
        return if (headOpen != null) {
            body.substring(0, headOpen.range.last + 1) +
                    "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">" +
                    body.substring(headOpen.range.last + 1)
        } else {
            body
        }
    }

    return """
        <!DOCTYPE html>
        <html><head>
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <style>
          body { background: #0A0A0C; color: #EDEDEF; font-family: sans-serif;
                 margin: 12px; font-size: 15px; }
        </style>
        </head><body>$body</body></html>
    """.trimIndent()
}

/**
 * Вставляет перехватчик консоли в начало `<head>` для inline HTML,
 * чтобы ловить даже синхронные ошибки в первых `<script>` страницы.
 */
internal fun injectConsoleHookIntoHtml(html: String): String {
    val scriptTag = "<script>$WEB_PREVIEW_CONSOLE_HOOK_JS</script>"
    val headOpen = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
    if (headOpen != null) {
        return html.substring(0, headOpen.range.last + 1) +
                scriptTag +
                html.substring(headOpen.range.last + 1)
    }
    val htmlOpen = Regex("<html[^>]*>", RegexOption.IGNORE_CASE).find(html)
    if (htmlOpen != null) {
        return html.substring(0, htmlOpen.range.last + 1) +
                "<head>$scriptTag</head>" +
                html.substring(htmlOpen.range.last + 1)
    }
    return "$scriptTag$html"
}

/**
 * Проверяет, что URL указывает строго на локальный сервер разработки (`localhost` или `127.0.0.1`).
 * Защищает от обходов вида `http://localhost@evil.com`, `http://localhost.evil.com` и не-HTTP схем.
 */
internal fun isAllowedWebPreviewLocalUrl(rawUrl: String?): Boolean {
    val trimmed = rawUrl?.trim().orEmpty()
    if (trimmed.isEmpty()) return false
    if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) return false
    return try {
        val uri = URI(trimmed)
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        if (!uri.rawUserInfo.isNullOrEmpty()) return false
        val host = uri.host?.lowercase() ?: return false
        if (host != "localhost" && host != "127.0.0.1") return false
        val port = uri.port
        port == -1 || port in 1..65535
    } catch (_: Exception) {
        false
    }
}

/**
 * Нормализует ввод пользователя для локального превью:
 * - `3000` или `:3000` -> `http://localhost:3000`
 * - `localhost:5173/app` -> `http://localhost:5173/app`
 * - `127.0.0.1:8000` -> `http://127.0.0.1:8000`
 * Возвращает `null`, если адрес не относится к `localhost` или `127.0.0.1`.
 */
fun normalizeLocalPreviewUrl(input: String): String? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null

    val candidate = when {
        trimmed.matches(Regex("^:?\\d{1,5}$")) -> {
            val port = trimmed.removePrefix(":").toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            "http://localhost:$port"
        }
        trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
        trimmed.startsWith("localhost", ignoreCase = true) ||
                trimmed.startsWith("127.0.0.1") -> "http://$trimmed"
        else -> return null
    }
    return candidate.takeIf { isAllowedWebPreviewLocalUrl(it) }
}

/**
 * Извлекает уникальные локальные URL (`http://localhost:...`, `http://127.0.0.1:...`)
 * из вывода терминала или текста сообщения.
 */
fun extractLocalPreviewUrls(text: String): List<String> {
    if (text.isBlank()) return emptyList()
    val seen = LinkedHashSet<String>()
    for (match in LOCAL_PREVIEW_URL_REGEX.findAll(text)) {
        val cleaned = match.value.trimEnd('.', ',', ';', ':', ')', ']', '>', '"', '\'')
        if (isAllowedWebPreviewLocalUrl(cleaned)) {
            seen.add(cleaned)
        }
    }
    return seen.toList()
}

/**
 * Добавляет новую запись в мини-консоль с дедупликацией дублей между JS-хуком и WebChromeClient.
 */
internal fun mergeWebPreviewConsoleEntry(
    existing: List<WebPreviewConsoleEntry>,
    incoming: WebPreviewConsoleEntry,
    maxEntries: Int = MAX_WEB_PREVIEW_CONSOLE_ENTRIES
): List<WebPreviewConsoleEntry> {
    val normalizedMsg = incoming.message.trim()
    if (normalizedMsg.isEmpty()) return existing

    val cleanIncoming = incoming.copy(
        message = normalizedMsg,
        source = incoming.source?.trim()?.takeIf { it.isNotEmpty() },
        lineNumber = incoming.lineNumber?.takeIf { it > 0 },
        stack = incoming.stack?.trim()?.takeIf { it.isNotEmpty() }
    )

    val last = existing.lastOrNull()
    if (last != null &&
        last.level == cleanIncoming.level &&
        last.message == cleanIncoming.message &&
        kotlin.math.abs(cleanIncoming.timestamp - last.timestamp) <= CONSOLE_DEDUP_WINDOW_MS
    ) {
        val merged = last.copy(
            source = last.source ?: cleanIncoming.source,
            lineNumber = last.lineNumber ?: cleanIncoming.lineNumber,
            stack = last.stack ?: cleanIncoming.stack
        )
        return existing.dropLast(1) + merged
    }

    return (existing + cleanIncoming).takeLast(maxEntries)
}

/**
 * Извлекает релевантный фрагмент кода для контекста ошибки Web Preview
 * (вокруг строки с ошибкой, если она известна, с ограничением по длине).
 */
internal fun extractCodeContextForPreview(
    rawCode: String?,
    lineNumber: Int?,
    maxChars: Int = MAX_WEB_PREVIEW_CODE_CHARS
): String? {
    val code = rawCode?.trimEnd()
    if (code.isNullOrBlank()) return null
    if (code.length <= maxChars) return code

    val lines = code.lines()
    if (lineNumber != null && lineNumber in 1..lines.size) {
        val targetIdx = lineNumber - 1
        var startIdx = targetIdx
        var endIdx = targetIdx
        var totalLen = "${targetIdx + 1}: ${lines[targetIdx]}".length + 80
        while (startIdx > 0 || endIdx < lines.lastIndex) {
            var expanded = false
            if (startIdx > 0) {
                val prevLen = "${startIdx}: ${lines[startIdx - 1]}".length + 1
                if (totalLen + prevLen <= maxChars) {
                    startIdx--; totalLen += prevLen; expanded = true
                }
            }
            if (endIdx < lines.lastIndex && (endIdx - startIdx) < 50) {
                val nextLen = "${endIdx + 2}: ${lines[endIdx + 1]}".length + 1
                if (totalLen + nextLen <= maxChars) {
                    endIdx++; totalLen += nextLen; expanded = true
                }
            }
            if (!expanded || (endIdx - startIdx) >= 50) break
        }
        val snippet = buildString {
            if (startIdx > 0) appendLine("…(строки 1..$startIdx опущены)")
            for (i in startIdx..endIdx) {
                appendLine("${i + 1}: ${lines[i]}")
            }
            if (endIdx < lines.lastIndex) append("…(строки ${endIdx + 2}..${lines.size} опущены)")
        }.trimEnd()
        return if (snippet.length > maxChars) {
            snippet.take(maxChars) + "\n…(фрагмент обрезан)"
        } else {
            snippet
        }
    }

    return code.take(maxChars) + "\n…(код обрезан)"
}

/**
 * Формирует структурированный контекст ошибки консоли Web Preview для подстановки в поле ввода AI
 * (без автоматической отправки — пользователь может дописать уточнение и отправить сам).
 */
fun buildWebPreviewErrorFixPrompt(
    source: WebPreviewSource,
    activeUrl: String?,
    entry: WebPreviewConsoleEntry,
    codeSnippet: String? = null,
    maxMessageChars: Int = MAX_WEB_PREVIEW_ERROR_CHARS,
    maxCodeChars: Int = MAX_WEB_PREVIEW_CODE_CHARS
): String {
    val header = if (entry.level == WebPreviewConsoleLevel.WARN) {
        "Разберись с предупреждением в Live Web Preview:"
    } else {
        "Почини ошибку в Live Web Preview:"
    }

    val boundedMessage = if (entry.message.length > maxMessageChars) {
        entry.message.take(maxMessageChars) + "\n…(сообщение обрезано)"
    } else {
        entry.message
    }

    val boundedStack = entry.stack?.let { stack ->
        if (stack.length > maxMessageChars) {
            stack.take(maxMessageChars) + "\n…(стек обрезан)"
        } else {
            stack
        }
    }

    val codeContext = extractCodeContextForPreview(
        rawCode = codeSnippet,
        lineNumber = entry.lineNumber,
        maxChars = maxCodeChars
    )

    val effectiveUrl = activeUrl?.takeIf { it.isNotBlank() } ?: source.url

    return buildString {
        appendLine(header)
        when {
            !effectiveUrl.isNullOrBlank() -> appendLine("URL: `$effectiveUrl`")
            !source.filePath.isNullOrBlank() -> appendLine("Файл: `${source.filePath}`")
            else -> appendLine("Источник: ${source.title}")
        }
        val location = buildString {
            if (!entry.source.isNullOrBlank()) {
                append(entry.source)
                if (entry.lineNumber != null) append(":${entry.lineNumber}")
            } else if (entry.lineNumber != null) {
                append("строка ${entry.lineNumber}")
            }
        }
        if (location.isNotEmpty()) {
            appendLine("Источник в консоли: `$location`")
        }
        appendLine("Уровень: ${entry.level.label}")
        appendLine()
        appendLine("Ошибка консоли:")
        appendLine("```")
        appendLine(boundedMessage)
        if (!boundedStack.isNullOrBlank() && boundedStack != boundedMessage) {
            appendLine(boundedStack)
        }
        appendLine("```")
        if (!codeContext.isNullOrBlank()) {
            appendLine()
            appendLine("Код:")
            appendLine("```html")
            appendLine(codeContext)
            appendLine("```")
        }
        append("Уточнение: ")
    }
}
