package com.runner.ide.ui.components

import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusError
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.content.Intent
import android.webkit.WebViewClient
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI
import java.util.concurrent.atomic.AtomicLong
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
private const val CONSOLE_BRIDGE_NAME = "__RunnerPreviewConsole"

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

/** Компактная кнопка «Открыть превью» под сообщением. */
@Composable
fun PreviewButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RunnerShapes.small
    Row(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
            .border(
                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = RunnerIcons.PlayCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            color = MaterialTheme.colorScheme.primary,
            fontSize = TypeScale.label,
            fontWeight = FontWeight.Medium
        )
    }
}

private class PreviewConsoleBridge(
    private val mainHandler: Handler,
    private val onEntry: (WebPreviewConsoleLevel, String, String?, Int?, String?) -> Unit
) {
    @JavascriptInterface
    fun report(
        level: String?,
        message: String?,
        source: String?,
        lineNumber: Int,
        stack: String?
    ) {
        val parsedLevel = if (level.equals("WARN", ignoreCase = true)) {
            WebPreviewConsoleLevel.WARN
        } else {
            WebPreviewConsoleLevel.ERROR
        }
        val text = message?.trim().orEmpty()
        if (text.isEmpty()) return
        mainHandler.post {
            onEntry(
                parsedLevel,
                text,
                source?.takeIf { it.isNotBlank() },
                lineNumber.takeIf { it > 0 },
                stack?.takeIf { it.isNotBlank() }
            )
        }
    }
}

/**
 * Плавающее окно Live Web Preview:
 * - поддерживает локальные HTML/SVG-файлы, разметку из сообщений и локальные серверы (`http://localhost:...`, `http://127.0.0.1:...`);
 * - перехватывает `console.error`, `console.warn`, `window.onerror` и `unhandledrejection`;
 * - показывает мини-консоль ошибок под превью с кнопкой «Отправить ошибку в AI».
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun WebPreviewDialog(
    source: WebPreviewSource,
    codeSnippetProvider: (() -> String?)? = null,
    onSendErrorToAi: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var activeSource by remember(source) { mutableStateOf(source) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var reloadToken by remember { mutableStateOf(0) }
    var isFullscreen by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // Автоперезагрузка превью при каждом изменении файла на диске
    LaunchedEffect(activeSource.filePath) {
        val path = activeSource.filePath ?: return@LaunchedEffect
        val file = File(path)
        var lastStamp = if (file.isFile) file.lastModified() to file.length() else 0L to 0L
        while (true) {
            delay(1200L)
            if (file.isFile) {
                val stamp = file.lastModified() to file.length()
                if (stamp != lastStamp) {
                    lastStamp = stamp
                    reloadToken++
                }
            }
        }
    }
    var showUrlBar by remember(source) { mutableStateOf(source.url != null) }
    var urlInput by remember(source) { mutableStateOf(source.url ?: "http://localhost:3000") }
    var urlInputError by remember(source) { mutableStateOf<String?>(null) }
    var currentLoadedUrl by remember(source) { mutableStateOf(source.url) }

    var consoleEntries by remember(source) { mutableStateOf<List<WebPreviewConsoleEntry>>(emptyList()) }
    var consoleExpanded by remember(source) { mutableStateOf(false) }
    val consoleIdCounter = remember { AtomicLong(1L) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun appendConsoleEntry(
        level: WebPreviewConsoleLevel,
        message: String,
        src: String? = null,
        line: Int? = null,
        stack: String? = null
    ) {
        val next = mergeWebPreviewConsoleEntry(
            existing = consoleEntries,
            incoming = WebPreviewConsoleEntry(
                id = consoleIdCounter.getAndIncrement(),
                level = level,
                message = message,
                source = src,
                lineNumber = line,
                stack = stack
            )
        )
        val grew = next.size > consoleEntries.size
        consoleEntries = next
        if (grew && !consoleExpanded) {
            consoleExpanded = true
        }
    }

    fun openLocalUrlFromInput() {
        val normalized = normalizeLocalPreviewUrl(urlInput)
        if (normalized == null) {
            urlInputError = "Разрешены только http://localhost:... и http://127.0.0.1:..."
            return
        }
        urlInputError = null
        urlInput = normalized
        currentLoadedUrl = normalized
        consoleEntries = emptyList()
        activeSource = WebPreviewSource(
            title = normalized.removePrefix("http://").removePrefix("https://"),
            url = normalized
        )
        reloadToken++
    }

    fun resolveCodeForPrompt(): String? {
        val fromProvider = codeSnippetProvider?.invoke()?.takeIf { it.isNotBlank() }
        if (fromProvider != null) return fromProvider
        activeSource.html?.takeIf { it.isNotBlank() }?.let { return it }
        val path = activeSource.filePath
        if (!path.isNullOrBlank()) {
            return runCatching {
                val file = File(path)
                if (file.isFile && file.length() <= 256 * 1024L) {
                    file.readText(Charsets.UTF_8)
                } else {
                    null
                }
            }.getOrNull()
        }
        return null
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.removeJavascriptInterface(CONSOLE_BRIDGE_NAME)
            webView?.stopLoading()
            webView?.loadUrl("about:blank")
            webView?.destroy()
            webView = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            shape = RunnerShapes.large,
            modifier = Modifier
                .fillMaxWidth(if (isFullscreen) 1f else 0.96f)
                .fillMaxHeight(if (isFullscreen) 1f else 0.90f)
        ) {
            Column {
                // Шапка превью
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (activeSource.url != null) RunnerIcons.Public else RunnerIcons.PlayCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = activeSource.title,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = TypeScale.body,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                activeSource.url != null -> currentLoadedUrl ?: activeSource.url!!
                                activeSource.filePath != null -> "файл на устройстве"
                                else -> "из сообщения"
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = TypeScale.caption,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { showUrlBar = !showUrlBar },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Public,
                            contentDescription = "Локальный URL (localhost)",
                            tint = if (showUrlBar || activeSource.url != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = { isFullscreen = !isFullscreen },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.OpenInNew,
                            contentDescription = if (isFullscreen) "Обычный размер" else "На весь экран",
                            tint = if (isFullscreen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            runCatching {
                                val path = activeSource.filePath
                                val shareIntent = if (!path.isNullOrBlank() && File(path).isFile) {
                                    val file = File(path)
                                    val uri = FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        file
                                    )
                                    Intent(Intent.ACTION_SEND).apply {
                                        type = when (file.extension.lowercase()) {
                                            "html", "htm" -> "text/html"
                                            "svg" -> "image/svg+xml"
                                            "png" -> "image/png"
                                            "jpg", "jpeg" -> "image/jpeg"
                                            else -> "*/*"
                                        }
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                } else {
                                    Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, activeSource.html ?: activeSource.url ?: activeSource.title)
                                    }
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Поделиться артефактом"))
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.ContentCopy,
                            contentDescription = "Поделиться / Сохранить",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            consoleEntries = emptyList()
                            reloadToken++
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Refresh,
                            contentDescription = "Перезагрузить",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Close,
                            contentDescription = "Закрыть",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                // Панель ввода локального URL (http://localhost:... / http://127.0.0.1:...)
                if (showUrlBar) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        thickness = 0.5.dp
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                shape = RunnerShapes.small,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                border = BorderStroke(
                                    0.5.dp,
                                    if (urlInputError != null) {
                                        MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    }
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                BasicTextField(
                                    value = urlInput,
                                    onValueChange = {
                                        urlInput = it
                                        if (urlInputError != null) urlInputError = null
                                    },
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        fontFamily = RobotoMono,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        imeAction = ImeAction.Go
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onGo = { openLocalUrlFromInput() }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    decorationBox = { innerTextField ->
                                        if (urlInput.isEmpty()) {
                                            Text(
                                                text = "http://localhost:3000 или 127.0.0.1:8080",
                                                fontFamily = RobotoMono,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                        innerTextField()
                                    }
                                )
                            }
                            Surface(
                                onClick = { openLocalUrlFromInput() },
                                shape = RunnerShapes.small,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = "Открыть",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                        if (urlInputError != null) {
                            Text(
                                text = urlInputError!!,
                                fontSize = TypeScale.caption,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    thickness = 0.5.dp
                )

                // Область WebView
                Box(modifier = Modifier.weight(1f)) {
                    val allowedDirCanonicalPath = remember(activeSource.filePath) {
                        activeSource.filePath?.let { path ->
                            runCatching { File(path).canonicalFile.parentFile?.canonicalPath }.getOrNull()
                        }
                    }
                    val currentAllowedDir by rememberUpdatedState(allowedDirCanonicalPath)
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                // Доступ к файлам нужен только когда грузим файл с диска;
                                // для разметки из сообщения и localhost он выключен, а межфайловый
                                // доступ из file:// заблокирован всегда.
                                settings.allowFileAccess = activeSource.filePath != null
                                settings.allowContentAccess = false
                                @Suppress("DEPRECATION")
                                settings.allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                settings.allowUniversalAccessFromFileURLs = false
                                setBackgroundColor(0xFF0A0A0C.toInt())

                                addJavascriptInterface(
                                    PreviewConsoleBridge(mainHandler) { level, msg, src, line, stack ->
                                        appendConsoleEntry(level, msg, src, line, stack)
                                    },
                                    CONSOLE_BRIDGE_NAME
                                )

                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        loading = true
                                        if (url != null && isAllowedWebPreviewLocalUrl(url)) {
                                            currentLoadedUrl = url
                                            urlInput = url
                                        }
                                        view?.evaluateJavascript(WEB_PREVIEW_CONSOLE_HOOK_JS, null)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        loading = false
                                        if (url != null && isAllowedWebPreviewLocalUrl(url)) {
                                            currentLoadedUrl = url
                                        }
                                        view?.evaluateJavascript(WEB_PREVIEW_CONSOLE_HOOK_JS, null)
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            loading = false
                                            val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                                                ?: "ошибка загрузки страницы"
                                            val failedUrl = request.url?.toString()
                                            appendConsoleEntry(
                                                level = WebPreviewConsoleLevel.ERROR,
                                                message = "Ошибка загрузки ${failedUrl ?: ""}: $desc".trim(),
                                                src = failedUrl
                                            )
                                        }
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val uri = request?.url ?: return true
                                        val scheme = uri.scheme?.lowercase().orEmpty()
                                        if (scheme == "file" &&
                                            isAllowedWebPreviewFilePath(uri.path, currentAllowedDir)
                                        ) {
                                            return false
                                        }
                                        if ((scheme == "http" || scheme == "https") &&
                                            isAllowedWebPreviewLocalUrl(uri.toString())
                                        ) {
                                            return false
                                        }
                                        // Блокируем все внешние URL, intent://, javascript:, content://
                                        // и file:// за пределами папки просматриваемого файла.
                                        return true
                                    }

                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): WebResourceResponse? {
                                        val uri = request?.url ?: return blockedWebPreviewResponse()
                                        val scheme = uri.scheme?.lowercase().orEmpty()
                                        return when (scheme) {
                                            "file" -> {
                                                if (isAllowedWebPreviewFilePath(uri.path, currentAllowedDir)) {
                                                    null
                                                } else {
                                                    blockedWebPreviewResponse()
                                                }
                                            }
                                            "http", "https" -> {
                                                if (isAllowedWebPreviewLocalUrl(uri.toString())) {
                                                    null
                                                } else {
                                                    blockedWebPreviewResponse()
                                                }
                                            }
                                            "about", "data", "blob" -> null
                                            else -> blockedWebPreviewResponse()
                                        }
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                        val msg = consoleMessage ?: return false
                                        val level = when (msg.messageLevel()) {
                                            ConsoleMessage.MessageLevel.ERROR -> WebPreviewConsoleLevel.ERROR
                                            ConsoleMessage.MessageLevel.WARNING -> WebPreviewConsoleLevel.WARN
                                            else -> return false
                                        }
                                        val text = msg.message().orEmpty().trim()
                                        if (text.isNotEmpty()) {
                                            mainHandler.post {
                                                appendConsoleEntry(
                                                    level = level,
                                                    message = text,
                                                    src = msg.sourceId()?.takeIf { it.isNotBlank() },
                                                    line = msg.lineNumber().takeIf { it > 0 }
                                                )
                                            }
                                        }
                                        return false
                                    }
                                }
                                load(activeSource)
                                // 0 совпадает со стартовым reloadToken, чтобы первый
                                // update не перезагружал страницу второй раз
                                tag = 0
                                webView = this
                            }
                        },
                        update = { view ->
                            // Перезагрузка по кнопке или смене URL: обычная перерисовка не должна
                            // заново дёргать страницу
                            if (view.tag != reloadToken) {
                                view.tag = reloadToken
                                view.settings.allowFileAccess = activeSource.filePath != null
                                loading = true
                                view.load(activeSource)
                            }
                        }
                    )

                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(28.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Мини-консоль ошибок под превью
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    thickness = 0.5.dp
                )
                WebPreviewConsolePanel(
                    entries = consoleEntries,
                    expanded = consoleExpanded,
                    canSendToAi = onSendErrorToAi != null,
                    onToggleExpanded = { consoleExpanded = !consoleExpanded },
                    onClear = { consoleEntries = emptyList() },
                    onSendEntryToAi = { entry ->
                        val handler = onSendErrorToAi ?: return@WebPreviewConsolePanel
                        val prompt = buildWebPreviewErrorFixPrompt(
                            source = activeSource,
                            activeUrl = currentLoadedUrl,
                            entry = entry,
                            codeSnippet = resolveCodeForPrompt()
                        )
                        handler(prompt)
                    }
                )
            }
        }
    }
}

@Composable
private fun WebPreviewConsolePanel(
    entries: List<WebPreviewConsoleEntry>,
    expanded: Boolean,
    canSendToAi: Boolean,
    onToggleExpanded: () -> Unit,
    onClear: () -> Unit,
    onSendEntryToAi: (WebPreviewConsoleEntry) -> Unit
) {
    val errorCount = remember(entries) { entries.count { it.level == WebPreviewConsoleLevel.ERROR } }
    val warnCount = remember(entries) { entries.count { it.level == WebPreviewConsoleLevel.WARN } }
    val listState = rememberLazyListState()

    LaunchedEffect(entries.size, expanded) {
        if (expanded && entries.isNotEmpty()) {
            listState.scrollToItem(entries.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        // Заголовок мини-консоли
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (expanded) RunnerIcons.KeyboardArrowDown else RunnerIcons.KeyboardArrowRight,
                contentDescription = if (expanded) "Свернуть консоль" else "Развернуть консоль",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Icon(
                imageVector = RunnerIcons.Terminal,
                contentDescription = null,
                tint = if (errorCount > 0) StatusError else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "Консоль",
                fontSize = TypeScale.caption,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (errorCount > 0) {
                Surface(
                    shape = RunnerShapes.small,
                    color = StatusError.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "$errorCount ош.",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StatusError,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            if (warnCount > 0) {
                Surface(
                    shape = RunnerShapes.small,
                    color = StatusWarning.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "$warnCount пред.",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = StatusWarning,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
            if (entries.isEmpty()) {
                Text(
                    text = "без ошибок",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            if (entries.isNotEmpty()) {
                Surface(
                    onClick = onClear,
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = "Очистить",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }

        if (expanded) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f),
                thickness = 0.5.dp
            )
            if (entries.isEmpty()) {
                Text(
                    text = "Перехватываются console.error, console.warn и window.onerror",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp, max = 185.dp)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(entries, key = { it.id }) { entry ->
                        val isError = entry.level == WebPreviewConsoleLevel.ERROR
                        val accentColor = if (isError) StatusError else StatusWarning
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RunnerShapes.small)
                                .background(accentColor.copy(alpha = 0.08f))
                                .border(
                                    BorderStroke(0.5.dp, accentColor.copy(alpha = 0.3f)),
                                    RunnerShapes.small
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (isError) RunnerIcons.Error else RunnerIcons.Warning,
                                    contentDescription = null,
                                    tint = accentColor,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = entry.level.label,
                                    fontFamily = RobotoMono,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = accentColor
                                )
                                val location = buildString {
                                    if (!entry.source.isNullOrBlank()) {
                                        append(entry.source.substringAfterLast('/').ifBlank { entry.source })
                                        if (entry.lineNumber != null) append(":${entry.lineNumber}")
                                    } else if (entry.lineNumber != null) {
                                        append("line ${entry.lineNumber}")
                                    }
                                }
                                if (location.isNotEmpty()) {
                                    Text(
                                        text = location,
                                        fontFamily = RobotoMono,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Text(
                                text = entry.message,
                                fontFamily = RobotoMono,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (!entry.stack.isNullOrBlank() && entry.stack != entry.message) {
                                Text(
                                    text = entry.stack,
                                    fontFamily = RobotoMono,
                                    fontSize = 10.sp,
                                    lineHeight = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (canSendToAi) {
                                Spacer(modifier = Modifier.height(1.dp))
                                Surface(
                                    onClick = { onSendEntryToAi(entry) },
                                    shape = RunnerShapes.small,
                                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f),
                                    border = BorderStroke(
                                        0.5.dp,
                                        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = RunnerIcons.BugReport,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "Отправить ошибку в AI",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun blockedWebPreviewResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

internal fun isAllowedWebPreviewFilePath(
    uriPath: String?,
    allowedDirCanonicalPath: String?
): Boolean {
    if (uriPath.isNullOrBlank() || allowedDirCanonicalPath.isNullOrBlank()) return false
    return try {
        val root = File(allowedDirCanonicalPath).canonicalPath.replace('\\', '/').trimEnd('/')
        if (root.isBlank() || root == "/") return false
        val target = File(uriPath).canonicalPath.replace('\\', '/').trimEnd('/')
        target == root || target.startsWith("$root/")
    } catch (_: Exception) {
        false
    }
}

private fun WebView.load(source: WebPreviewSource) {
    val localUrl = source.url
    if (!localUrl.isNullOrBlank() && isAllowedWebPreviewLocalUrl(localUrl)) {
        loadUrl(localUrl)
        return
    }
    val path = source.filePath
    if (path != null) {
        loadUrl(Uri.fromFile(File(path)).toString())
    } else {
        // null как baseUrl: страница получает изолированный origin и не тянет
        // относительные ресурсы с диска
        val htmlWithHook = injectConsoleHookIntoHtml(source.html.orEmpty())
        loadDataWithBaseURL(null, htmlWithHook, "text/html", "UTF-8", null)
    }
}
