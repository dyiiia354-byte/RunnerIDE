package com.runner.ide.ui.components

import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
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
import java.io.File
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
                        onClick = {
                            val wv = webView ?: return@IconButton
                            val autoTestJs = """
                                (function(){
                                  try {
                                    var bodyText = (document.body && document.body.innerText || '').trim();
                                    var elCount = document.body ? document.body.querySelectorAll('*').length : 0;
                                    var brokenImgs = 0;
                                    document.querySelectorAll('img').forEach(function(img){
                                      if (img.complete && img.naturalWidth === 0) brokenImgs++;
                                    });
                                    var clicked = 0;
                                    var btns = Array.prototype.slice.call(document.querySelectorAll('button, [role="button"]'));
                                    for (var i = 0; i < btns.length && clicked < 6; i++) {
                                      var b = btns[i];
                                      if (!b.disabled && b.offsetParent !== null) {
                                        var txt = (b.innerText || '').toLowerCase();
                                        if (txt.indexOf('delete') === -1 && txt.indexOf('удал') === -1 && txt.indexOf('reset') === -1) {
                                          try { b.click(); clicked++; } catch (e) { console.error('AutoTest click error: ' + e.message); }
                                        }
                                      }
                                    }
                                    if (elCount === 0 && !bodyText) {
                                      console.error('AutoTest: пустой DOM (страница не отрендерилась)');
                                    }
                                    if (brokenImgs > 0) {
                                      console.warn('AutoTest: битых изображений: ' + brokenImgs);
                                    }
                                    return JSON.stringify({ elCount: elCount, clicked: clicked, brokenImgs: brokenImgs });
                                  } catch (e) {
                                    console.error('AutoTest exception: ' + e.message);
                                    return 'error';
                                  }
                                })();
                            """.trimIndent()
                            wv.evaluateJavascript(autoTestJs) { raw ->
                                mainHandler.post {
                                    val clean = raw?.trim()?.trim('"') ?: ""
                                    appendConsoleEntry(
                                        level = WebPreviewConsoleLevel.WARN,
                                        message = "Автотест выполнен: $clean",
                                        src = "AutoTest"
                                    )
                                    consoleExpanded = true
                                }
                            }
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.BugReport,
                            contentDescription = "Автотест страницы",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(17.dp)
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
