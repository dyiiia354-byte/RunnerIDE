package com.runner.ide.ui.components

import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusError
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale
import android.net.Uri
import android.webkit.WebResourceResponse
import android.webkit.WebView
import java.io.ByteArrayInputStream
import java.io.File
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun WebPreviewConsolePanel(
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

internal fun blockedWebPreviewResponse(): WebResourceResponse =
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

internal fun WebView.load(source: WebPreviewSource) {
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
