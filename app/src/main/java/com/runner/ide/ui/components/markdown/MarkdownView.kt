package com.runner.ide.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.MotionSettings
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.components.RunnerIcons

const val CURSOR_INLINE_ID = "streaming_cursor"

/**
 * Деликатный пульсирующий курсор генерации (streaming cursor).
 * Выполняется аппаратно через graphicsLayer (нулевой оверхед на рекомпозицию).
 */
@Composable
fun StreamingCursor(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    width: Dp = 6.5.dp,
    height: Dp = 15.dp,
    exitAlpha: () -> Float = { 1f }
) {
    val alphaState: State<Float>? = if (MotionSettings.enabled) {
        val infiniteTransition = rememberInfiniteTransition(label = "streaming_cursor")
        infiniteTransition.animateFloat(
            initialValue = 0.2f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = 550,
                    easing = MotionTokens.FluidCurve
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "cursor_alpha"
        )
    } else {
        null
    }

    Box(
        modifier = modifier
            .padding(start = 2.dp, end = 1.dp)
            .width(width)
            .height(height)
            .graphicsLayer { this.alpha = (alphaState?.value ?: 1f) * exitAlpha() }
            .clip(RoundedCornerShape(1.5.dp))
            .background(color)
    )
}

fun cursorInlineContent(
    color: Color,
    cursorWidth: Dp = 6.5.dp,
    cursorHeight: Dp = 15.dp,
    exitAlpha: () -> Float = { 1f }
): Map<String, InlineTextContent> = mapOf(
    CURSOR_INLINE_ID to InlineTextContent(
        Placeholder(
            width = 9.sp,
            height = 16.sp,
            placeholderVerticalAlign = PlaceholderVerticalAlign.Center
        )
    ) {
        StreamingCursor(
            color = color,
            width = cursorWidth,
            height = cursorHeight,
            exitAlpha = exitAlpha
        )
    }
)

@Composable
fun MarkdownView(
    text: String,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false
) {
    val streamingCache = remember { StreamingMarkdownCache() }
    val elements = remember(text, isStreaming) {
        if (isStreaming) streamingCache.parse(text) else parseMarkdown(text)
    }

    var showCursor by remember { mutableStateOf(isStreaming) }
    val cursorExitAlpha = remember { Animatable(if (isStreaming) 1f else 0f) }

    LaunchedEffect(isStreaming) {
        if (isStreaming) {
            showCursor = true
            cursorExitAlpha.snapTo(1f)
        } else if (showCursor) {
            cursorExitAlpha.animateTo(
                targetValue = 0f,
                animationSpec = MotionTokens.fluidTween(MotionTokens.DurationFast)
            )
            showCursor = false
        }
    }

    val content: @Composable () -> Unit = {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (elements.isEmpty() && showCursor) {
                StreamingCursor(exitAlpha = { cursorExitAlpha.value })
            } else {
                elements.forEachIndexed { index, element ->
                    val isLast = index == elements.lastIndex
                    val elementStreaming = showCursor && isLast
                    val exitAlpha = { cursorExitAlpha.value }
                    when (element) {
                        is MarkdownElement.Header -> HeaderElement(element, isStreaming = elementStreaming, exitAlpha = exitAlpha)
                        is MarkdownElement.CodeBlock -> {
                            val lang = element.language.trim().lowercase()
                            val richChart = if (!elementStreaming && (lang == "chart" || lang == "json-chart" || lang == "chart-json")) {
                                parseRichChartSpec(element.code)
                            } else null
                            val isInlineSvg = !elementStreaming && lang == "svg" && element.code.trimStart().startsWith("<svg", ignoreCase = true)
                            when {
                                richChart != null -> RichChartBlockCard(spec = richChart, rawJson = element.code)
                                isInlineSvg -> InlineSvgBlockCard(svgMarkup = element.code)
                                else -> CodeBlockElement(element, isStreaming = elementStreaming, exitAlpha = exitAlpha)
                            }
                        }
                        is MarkdownElement.MathBlock -> MathBlockElement(element, isStreaming = elementStreaming, exitAlpha = exitAlpha)
                        is MarkdownElement.ListBlock -> ListBlockElement(element, isStreaming = elementStreaming, exitAlpha = exitAlpha)
                        is MarkdownElement.BulletItem -> BulletElement(element, isStreaming = elementStreaming, exitAlpha = exitAlpha)
                        is MarkdownElement.NumberedItem -> NumberedElement(element, isStreaming = elementStreaming, exitAlpha = exitAlpha)
                        is MarkdownElement.Table -> TableElement(element, isStreaming = elementStreaming, exitAlpha = exitAlpha)
                        is MarkdownElement.Blockquote -> BlockquoteElement(element, isStreaming = elementStreaming, exitAlpha = exitAlpha)
                        is MarkdownElement.HorizontalRule -> HorizontalRuleElement()
                        is MarkdownElement.Paragraph -> ParagraphElement(element, isStreaming = elementStreaming, exitAlpha = exitAlpha)
                        is MarkdownElement.LinkCard -> LinkCardElement(element)
                    }
                }
            }
        }
    }

    // Пока текст течёт, выделение только мешает: SelectionContainer
    // пересобирает оверлеи на каждом обновлении. Включаем его после стрима.
    if (isStreaming) {
        content()
    } else {
        SelectionContainer { content() }
    }
}

/**
 * Text с кликабельными аннотациями URL. Не перехватывает обычные нажатия:
 * выделение текста и скролл работают как раньше, открывается только ссылка.
 */
@Composable
internal fun LinkAwareText(
    text: AnnotatedString,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    inlineContent: Map<String, InlineTextContent> = emptyMap()
) {
    val context = LocalContext.current
    // Держим результат раскладки в обычном массиве, а не в state: запись
    // в state из onTextLayout запускала бы лишний цикл рекомпозиции.
    val layoutHolder = remember { arrayOfNulls<TextLayoutResult>(1) }
    Text(
        text = text,
        style = style,
        color = color,
        inlineContent = inlineContent,
        onTextLayout = { layoutHolder[0] = it },
        modifier = modifier.pointerInput(text) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                val release = waitForUpOrCancellation() ?: return@awaitEachGesture
                val offset = layoutHolder[0]
                    ?.getOffsetForPosition(release.position)
                    ?: return@awaitEachGesture
                val url = text.getStringAnnotations("URL", offset, offset)
                    .firstOrNull()
                    ?.item
                    ?: return@awaitEachGesture
                release.consume()
                openLink(context, url)
            }
        }
    )
}

/**
 * Текст с инлайн-кодом. Если код есть и строка короткая — код рендерится
 * скруглёнными чипсами, иначе всё идёт единым потоком с акцентной подсветкой.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MarkdownText(
    text: String,
    style: TextStyle,
    color: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val segments = remember(text) { splitInline(text) }

    if (!shouldUseChips(text, segments)) {
        val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.72f)
        val codeFg = MaterialTheme.colorScheme.onSurface
        val annotated = remember(text, primaryColor, secondaryColor, codeBg, codeFg, isStreaming) {
            renderInlineMarkdown(
                text = text,
                primaryColor = primaryColor,
                secondaryColor = secondaryColor,
                showCursor = isStreaming,
                codeBackgroundColor = codeBg,
                codeTextColor = codeFg
            )
        }
        LinkAwareText(
            text = annotated,
            style = style,
            color = color,
            inlineContent = if (isStreaming) cursorInlineContent(primaryColor, exitAlpha = exitAlpha) else emptyMap(),
            modifier = modifier
        )
        return
    }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        segments.forEach { segment ->
            when (segment) {
                is InlineSegment.Plain -> {
                    val chunk = segment.value.trim()
                    if (chunk.isNotEmpty()) {
                        Text(text = chunk, style = style, color = color)
                    }
                }

                is InlineSegment.Code -> InlineChip(text = segment.value)
            }
        }
        if (isStreaming) {
            StreamingCursor(
                color = primaryColor,
                exitAlpha = exitAlpha,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }
    }
}

/** Скруглённый чип для слова в бэктиках. */
@Composable
internal fun InlineChip(text: String) {
    val shape = RunnerShapes.tiny
    Box(
        modifier = Modifier
            .clip(shape)
            // Нейтральная подложка вместо тонированной акцентом: при тёплом seed-цвете
            // акцентная заливка давала коричневую плашку с бледным текстом, и пути
            // читались плохо. Контраст здесь важнее цветности.
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(
                BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                shape
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = TypeScale.label,
            fontFamily = RobotoMono,
            maxLines = 1
        )
    }
}

@Composable
internal fun ParagraphElement(
    element: MarkdownElement.Paragraph,
    isStreaming: Boolean = false,
    exitAlpha: () -> Float = { 1f }
) {
    MarkdownText(
        text = element.text,
        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
        isStreaming = isStreaming,
        exitAlpha = exitAlpha
    )
}

/**
 * Ссылка как отдельная плашка в стиле Material You: без голого длинного URL,
 * с доменом, путём и понятной зоной нажатия. Открывается системным браузером,
 * который выбран по умолчанию.
 */
@Composable
internal fun LinkCardElement(element: MarkdownElement.LinkCard) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val primary = MaterialTheme.colorScheme.primary
    val host = remember(element.url) { linkHost(element.url) }
    val detail = remember(element.url) { linkDetail(element.url) }
    val title = element.title?.takeIf { it.isNotBlank() } ?: host.ifBlank { element.url }

    Surface(
        onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            openLink(context, element.url)
        },
        shape = RunnerShapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            0.6.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RunnerShapes.medium)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (element.isImage) RunnerIcons.Image else RunnerIcons.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                if (detail.isNotBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = detail,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = RunnerIcons.OpenInNew,
                contentDescription = "Открыть в браузере",
                tint = primary.copy(alpha = 0.75f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

internal fun openLink(context: Context, url: String) {
    if (!isWebUrl(url)) return
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        Toast.makeText(context, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
    }
}

internal fun isWebUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) ||
            url.startsWith("https://", ignoreCase = true)

internal fun linkHost(url: String): String {
    val host = try {
        java.net.URI(url).host.orEmpty()
    } catch (_: Exception) {
        ""
    }.ifBlank {
        url.substringAfter("://", url).substringBefore('/').substringBefore(':')
    }
    return host.removePrefix("www.")
}

internal fun linkDetail(url: String): String {
    val uri = try {
        java.net.URI(url)
    } catch (_: Exception) {
        return ""
    }
    val path = uri.rawPath.orEmpty().trimEnd('/')
    val query = uri.rawQuery.orEmpty()
    val detail = buildString {
        if (path.isNotBlank()) append(path)
        if (query.isNotBlank()) {
            if (path.isNotBlank()) append('?') else append("/?")
            append(query)
        }
    }
    return if (detail.length <= 64) detail else detail.take(61).trimEnd('/', '?', '&') + "…"
}

/** Короткая подпись для ссылки внутри абзаца, чтобы не рвать строку URL-ом. */
internal fun prettyLinkLabel(url: String): String {
    val host = linkHost(url)
    if (host.isBlank()) return url
    val path = linkDetail(url)
    val label = if (path.isBlank()) host else "$host$path"
    return if (label.length <= 46) label else label.take(43).trimEnd('/', '?', '&', '.') + "…"
}

