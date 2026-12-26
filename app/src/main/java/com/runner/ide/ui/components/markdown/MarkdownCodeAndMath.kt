package com.runner.ide.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.components.RunnerIcons
import java.io.ByteArrayInputStream

/**
 * Сериализует строку в безопасный JSON/JS-литерал для вставки внутрь `<script>`:
 * экранирует `</script>`, кавычки, обратные слэши, управляющие символы и
 * юникодные разделители строк `\u2028`/`\u2029`.
 */
internal fun safeJsonStringForHtmlScript(value: String): String {
    val sb = StringBuilder(value.length + 16)
    sb.append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            '<' -> sb.append("\\u003c")
            '>' -> sb.append("\\u003e")
            '&' -> sb.append("\\u0026")
            '\u2028' -> sb.append("\\u2028")
            '\u2029' -> sb.append("\\u2029")
            else -> {
                if (ch.code < 0x20) {
                    sb.append(String.format(java.util.Locale.US, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
    }
    sb.append('"')
    return sb.toString()
}

internal const val CODE_COLLAPSE_LINE_THRESHOLD = 26

/**
 * Обрезает длинный листинг кода до [maxLines] строк для свёрнутого показа.
 * Возвращает пару `(превью, числоСкрытыхСтрок)`.
 */
internal fun sliceCodeForCollapse(
    code: String,
    maxLines: Int = CODE_COLLAPSE_LINE_THRESHOLD
): Pair<String, Int> {
    if (maxLines <= 0 || code.isEmpty()) return code to 0
    val lines = code.split('\n')
    if (lines.size <= maxLines) return code to 0
    val preview = lines.take(maxLines).joinToString("\n")
    return preview to (lines.size - maxLines)
}

@Composable
internal fun CodeBlockElement(
    element: MarkdownElement.CodeBlock,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(2000)
            copied = false
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        shape = RunnerShapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column {
            // Header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = RunnerIcons.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = element.language.ifBlank { "код" }.lowercase(),
                        fontSize = TypeScale.caption,
                        fontFamily = RobotoMono,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RunnerShapes.small)
                        .background(
                            if (copied) StatusSuccess.copy(alpha = 0.15f)
                            else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Code", element.code))
                            copied = true
                            Toast.makeText(context, "Код скопирован", Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (copied) RunnerIcons.Check else RunnerIcons.ContentCopy,
                        contentDescription = null,
                        tint = if (copied) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (copied) "Скопировано" else "Копировать",
                        fontSize = TypeScale.caption,
                        fontWeight = FontWeight.Medium,
                        color = if (copied) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Список файлов рендерим строками, а не блоком кода с горизонтальной
            // прокруткой: в прокрутке длинный путь обрезается по правому краю,
            // и в списке остаются одинаковые строки без имён файлов.
            val isFileList = remember(element.code) { looksLikeFileList(element.code) }

            if (isFileList) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    ToolOutputView(output = element.code)
                    if (isStreaming) {
                        Spacer(modifier = Modifier.height(6.dp))
                        StreamingCursor(exitAlpha = exitAlpha)
                    }
                }
            } else {
                var expandedCode by remember(element.code) { mutableStateOf(false) }
                val (collapsedPreview, hiddenLines) = remember(element.code) {
                    sliceCodeForCollapse(element.code)
                }
                val shouldCollapse = !isStreaming && hiddenLines > 0 && !expandedCode
                val displayedCode = if (shouldCollapse) collapsedPreview else element.code

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    val primaryColor = MaterialTheme.colorScheme.primary
                    val isDarkSurface = MaterialTheme.colorScheme.surfaceContainerHigh.luminance() < 0.5f
                    val codeAnnotated = remember(displayedCode, element.language, isDarkSurface, isStreaming) {
                        val highlighted = highlightCodeSyntax(
                            code = displayedCode,
                            language = element.language,
                            isDarkTheme = isDarkSurface
                        )
                        if (isStreaming) {
                            buildAnnotatedString {
                                append(highlighted)
                                appendInlineContent(CURSOR_INLINE_ID, "▋")
                            }
                        } else {
                            highlighted
                        }
                    }
                    Text(
                        text = codeAnnotated,
                        fontFamily = RobotoMono,
                        fontSize = TypeScale.label,
                        lineHeight = 18.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        inlineContent = if (isStreaming) cursorInlineContent(primaryColor, cursorWidth = 5.5.dp, cursorHeight = 13.dp, exitAlpha = exitAlpha) else emptyMap()
                    )
                }

                if (!isStreaming && hiddenLines > 0) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                expandedCode = !expandedCode
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (expandedCode) "Свернуть код" else "Развернуть (+$hiddenLines строк)",
                            fontSize = TypeScale.caption,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MathBlockElement(
    element: MarkdownElement.MathBlock,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(2000)
            copied = false
        }
    }

    val fallbackMath = remember(element.latex) { formatMathFallback(element.latex) }
    var katexFailed by remember(element.latex) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        shape = RunnerShapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Column {
            // Заголовок карточки формулы в едином стиле с CodeBlockElement
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = RunnerIcons.Functions,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Формула",
                        fontSize = TypeScale.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RunnerShapes.small)
                        .background(
                            if (copied) StatusSuccess.copy(alpha = 0.15f)
                            else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)
                        )
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Formula", element.latex))
                            copied = true
                            Toast.makeText(context, "Формула скопирована", Toast.LENGTH_SHORT).show()
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (copied) RunnerIcons.Check else RunnerIcons.ContentCopy,
                        contentDescription = null,
                        tint = if (copied) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (copied) "Скопировано" else "Копировать",
                        fontSize = TypeScale.caption,
                        fontWeight = FontWeight.Medium,
                        color = if (copied) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isStreaming || katexFailed) {
                // Во время стрима не создаём WebView на каждый токен; в офлайне показываем
                // нативный выделяемый Unicode-рендер формулы.
                val primaryColor = MaterialTheme.colorScheme.primary
                val fallbackAnnotated = remember(fallbackMath, isStreaming) {
                    if (isStreaming) {
                        buildAnnotatedString {
                            append(fallbackMath)
                            appendInlineContent(CURSOR_INLINE_ID, "▋")
                        }
                    } else {
                        AnnotatedString(fallbackMath)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = fallbackAnnotated,
                        fontFamily = RobotoMono,
                        fontSize = TypeScale.body,
                        lineHeight = 22.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        inlineContent = if (isStreaming) {
                            cursorInlineContent(
                                primaryColor,
                                cursorWidth = 5.5.dp,
                                cursorHeight = 14.dp,
                                exitAlpha = exitAlpha
                            )
                        } else {
                            emptyMap()
                        }
                    )
                }
            } else {
                // KaTeX WebView Renderer (строго изолированный, с автоматическим фолбэком при ошибке сети)
                val textColorHex = String.format(
                    java.util.Locale.US,
                    "#%06X",
                    0xFFFFFF and MaterialTheme.colorScheme.onSurface.toArgb()
                )
                var mathWebView by remember { mutableStateOf<WebView?>(null) }
                DisposableEffect(Unit) {
                    onDispose {
                        mathWebView?.stopLoading()
                        mathWebView?.loadUrl("about:blank")
                        mathWebView?.destroy()
                        mathWebView = null
                    }
                }
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp, max = 220.dp),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            @Suppress("DEPRECATION")
                            settings.allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            settings.allowUniversalAccessFromFileURLs = false
                            setBackgroundColor(0) // Transparent
                            isVerticalScrollBarEnabled = false
                            isHorizontalScrollBarEnabled = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean = true

                                override fun shouldInterceptRequest(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): WebResourceResponse? {
                                    val url = request?.url?.toString().orEmpty()
                                    val allowed = url.startsWith("https://cdn.jsdelivr.net/npm/katex@0.16.9/")
                                    return if (allowed) {
                                        null
                                    } else {
                                        WebResourceResponse(
                                            "text/plain",
                                            "UTF-8",
                                            ByteArrayInputStream(ByteArray(0))
                                        )
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    val url = request?.url?.toString().orEmpty()
                                    if (url.contains("katex", ignoreCase = true) || request?.isForMainFrame == true) {
                                        view?.post { katexFailed = true }
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: WebResourceResponse?
                                ) {
                                    val url = request?.url?.toString().orEmpty()
                                    val statusCode = errorResponse?.statusCode ?: 0
                                    if (statusCode >= 400 && (url.contains("katex", ignoreCase = true) || request?.isForMainFrame == true)) {
                                        view?.post { katexFailed = true }
                                    }
                                }
                            }
                            mathWebView = this
                        }
                    },
                    update = { webView ->
                        val renderKey = "$textColorHex|${element.latex}"
                        if (webView.tag != renderKey) {
                            webView.tag = renderKey

                            val safeLatexLiteral = safeJsonStringForHtmlScript(element.latex)
                            val safeFallbackLiteral = safeJsonStringForHtmlScript(fallbackMath)

                            val html = """
                                <!DOCTYPE html>
                                <html>
                                <head>
                                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                                <link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/katex@0.16.9/dist/katex.min.css">
                                <script src="https://cdn.jsdelivr.net/npm/katex@0.16.9/dist/katex.min.js"></script>
                                <style>
                                  body {
                                    background-color: transparent;
                                    color: $textColorHex;
                                    margin: 0;
                                    padding: 10px 14px;
                                    display: flex;
                                    justify-content: center;
                                    font-size: 16px;
                                    overflow-x: auto;
                                  }
                                  #math {
                                    max-width: 100%;
                                    overflow-x: auto;
                                  }
                                  .katex { color: $textColorHex; }
                                </style>
                                </head>
                                <body>
                                <div id="math"></div>
                                <script>
                                  const latex = $safeLatexLiteral;
                                  const fallback = $safeFallbackLiteral;
                                  const target = document.getElementById("math");
                                  target.textContent = fallback;
                                  try {
                                    if (typeof katex !== "undefined") {
                                      katex.render(latex, target, {
                                        displayMode: true,
                                        throwOnError: false,
                                        trust: false
                                      });
                                    }
                                  } catch (e) {
                                    target.textContent = fallback;
                                  }
                                </script>
                                </body>
                                </html>
                            """.trimIndent()

                            webView.loadDataWithBaseURL("https://cdn.jsdelivr.net", html, "text/html", "UTF-8", null)
                        }
                    }
                )
            }
        }
    }
}

