package com.runner.ide.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.AppSettings
import com.runner.ide.data.FileChange
import com.runner.ide.data.FileChangeKind
import com.runner.ide.data.ReasoningEffort
import com.runner.ide.data.ReasoningEffortPolicy
import com.runner.ide.data.ResolvedReasoningEffort
import com.runner.ide.data.WebSource
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.commands.CommandStatusInfo
import com.runner.ide.ui.commands.CommandToolsInfo
import com.runner.ide.ui.commands.SlashCommand
import com.runner.ide.ui.commands.SlashCommandAgentRequest
import com.runner.ide.ui.commands.SlashCommandRequests
import com.runner.ide.ui.commands.SlashCommands
import com.runner.ide.ui.commands.toSlashCommand
import com.runner.ide.util.CrashReportManager
import com.runner.ide.data.ChatAttachment
import com.runner.ide.ui.components.AgentStatusIndicator
import com.runner.ide.ui.components.AttachmentBadge
import com.runner.ide.ui.components.AudioPreviewPlayer
import com.runner.ide.ui.components.ChatInputBar
import com.runner.ide.ui.components.CommandStatusSheet
import com.runner.ide.ui.components.CommandToolsSheet
import com.runner.ide.ui.components.ConnectionCheckDialog
import com.runner.ide.ui.components.MarkdownView
import com.runner.ide.ui.components.RunnerGeneratingMark
import com.runner.ide.ui.components.ModelPickerSheet
import com.runner.ide.ui.components.PreviewButton
import com.runner.ide.ui.components.BrandLogoOrMonogram
import com.runner.ide.ui.components.EffortLevelBars
import com.runner.ide.ui.components.ProviderLogos
import com.runner.ide.ui.components.ReasoningEffortMenu
import com.runner.ide.ui.components.effortTintColor
import com.runner.ide.ui.components.SlashCommandHelpSheet
import com.runner.ide.ui.components.StatusPulsingDot
import com.runner.ide.ui.components.ToolOutputView
import com.runner.ide.ui.components.WebPreviewDialog
import com.runner.ide.ui.components.WebPreviewSource
import com.runner.ide.ui.components.attachmentTypeName
import com.runner.ide.ui.components.findWebPreviewInMarkdown
import com.runner.ide.ui.components.findWebPreviewInToolCall
import com.runner.ide.ui.components.rememberChatInputState
import androidx.compose.ui.graphics.Brush
import com.runner.ide.ui.components.TerminalAmbientBackground
import com.runner.ide.ui.components.WorkspaceFolderBar
import com.runner.ide.ui.components.WorkspaceFolderSheet
import com.runner.ide.ui.theme.GoogleSans
import com.runner.ide.ui.theme.GoogleSansDisplay
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.MotionSettings
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.SecondaryMint
import com.runner.ide.ui.theme.Spacing
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.theme.accessibleMinHeight
import com.runner.ide.ui.theme.accessibleTouchSize
import com.runner.ide.util.DocumentExtractor
import com.runner.ide.util.PrefatoryText
import com.runner.ide.ui.theme.bounceClick
import com.runner.ide.ui.theme.bounceOnPress
import com.runner.ide.ui.theme.scrollToItemRespectingMotion
import com.runner.ide.util.PluralUtils
import com.runner.ide.ui.components.ImageLightboxDialog
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.util.ImageUtils
import com.runner.ide.ui.components.WorkspaceModeSwitcher
import com.runner.ide.ui.components.WorkspaceTab


internal fun computeMediaPreviewSizeDp(
    imageWidth: Int,
    imageHeight: Int,
    maxWidthDp: Float = 224f,
    maxHeightDp: Float = 224f,
    minSideDp: Float = 120f
): Pair<Float, Float> {
    if (imageWidth <= 0 || imageHeight <= 0) {
        return 180f to 180f
    }
    val rawRatio = imageWidth.toFloat() / imageHeight.toFloat()
    val ratio = rawRatio.coerceIn(0.62f, 1.65f)
    return if (ratio >= 1f) {
        val w = maxWidthDp
        val h = (w / ratio).coerceIn(minSideDp, maxHeightDp)
        w to h
    } else {
        val h = maxHeightDp
        val w = (h * ratio).coerceIn(minSideDp, maxWidthDp)
        w to h
    }
}

@Composable
internal fun MessageImageGrid(imagePaths: List<String>) {
    var lightboxIndex by remember(imagePaths) { mutableStateOf<Int?>(null) }

    if (imagePaths.size == 1) {
        MessageImageItem(
            path = imagePaths.first(),
            singlePreview = true,
            onClick = { lightboxIndex = 0 }
        )
    } else {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(imagePaths.size) { index ->
                MessageImageItem(
                    path = imagePaths[index],
                    singlePreview = false,
                    onClick = { lightboxIndex = index }
                )
            }
        }
    }

    lightboxIndex?.let { index ->
        ImageLightboxDialog(
            imagePaths = imagePaths,
            initialIndex = index,
            onDismiss = { lightboxIndex = null }
        )
    }
}

@Composable
internal fun MessageImageItem(
    path: String,
    singlePreview: Boolean = false,
    onClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val imageState = produceState<ChatImageLoadState>(
        initialValue = ChatImageLoadState.Loading,
        key1 = path
    ) {
        value = withContext(Dispatchers.IO) {
            val decoded = ImageUtils.decodeOrientedBitmap(
                context = context,
                uriOrPath = path,
                maxDimension = if (singlePreview) 720 else 400
            )
            if (decoded != null) {
                ChatImageLoadState.Ready(decoded.asImageBitmap())
            } else {
                ChatImageLoadState.Failed
            }
        }
    }

    when (val state = imageState.value) {
        is ChatImageLoadState.Ready -> {
            val sizeModifier = if (singlePreview) {
                val (wDp, hDp) = computeMediaPreviewSizeDp(state.bitmap.width, state.bitmap.height)
                Modifier.size(width = wDp.dp, height = hDp.dp)
            } else {
                Modifier.size(116.dp)
            }
            Image(
                bitmap = state.bitmap,
                contentDescription = "Прикрепленное фото",
                contentScale = ContentScale.Crop,
                modifier = sizeModifier
                    .clip(RunnerShapes.medium)
                    .clickable(onClick = onClick)
            )
        }
        ChatImageLoadState.Loading -> {
            Box(
                modifier = Modifier
                    .size(if (singlePreview) 160.dp else 116.dp)
                    .clip(RunnerShapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
        ChatImageLoadState.Failed -> {
            Box(
                modifier = Modifier
                    .size(if (singlePreview) 140.dp else 116.dp)
                    .clip(RunnerShapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = RunnerIcons.BrokenImage,
                    contentDescription = "Изображение недоступно",
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

internal sealed interface ChatImageLoadState {
    data object Loading : ChatImageLoadState
    data class Ready(val bitmap: ImageBitmap) : ChatImageLoadState
    data object Failed : ChatImageLoadState
}

/**
 * Вложение в сообщении пользователя: имя, тип и размер. Нажатие открывает
 * файл в приложении, которое выбрано по умолчанию для этого типа.
 */
@Composable
internal fun UserAttachmentCard(attachment: ChatAttachment) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val extension = attachment.extension
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RunnerShapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f))
            .border(
                BorderStroke(
                    0.5.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                ),
                RunnerShapes.medium
            )
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                openAttachment(context, attachment)
            }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AttachmentBadge(name = attachment.name, size = 30.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = attachment.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.label,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Text(
                text = attachmentTypeName(extension) + " · " +
                        DocumentExtractor.formatSize(attachment.sizeBytes),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.micro,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Icon(
            imageVector = RunnerIcons.OpenInNew,
            contentDescription = "Открыть файл",
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
            modifier = Modifier.size(14.dp)
        )
    }
}

internal fun openAttachment(context: Context, attachment: ChatAttachment) {
    try {
        val file = File(attachment.path)
        val uri = when {
            file.isFile -> FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )

            attachment.path.startsWith("content://") -> Uri.parse(attachment.path)
            else -> Uri.parse(attachment.path)
        }
        val mime = attachment.mime.ifBlank { "*/*" }
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        Toast.makeText(
            context,
            "Не удалось найти приложение для этого файла",
            Toast.LENGTH_SHORT
        ).show()
    }
}

/** Форматирует компактную телеметрию ответа без лишних символов и шума. */
internal fun formatResponseStatsParts(message: ChatMessage): List<String> = buildList {
    message.durationMs?.let { add(formatDuration(it)) }
    // Провайдеры иногда отдают usage, который не сходится с реальным
    // ответом: 17k completion-токенов на пару строк и 9000 т/с.
    // Такие цифры не показываем, иначе статистика выглядит как бред.
    val prompt = message.promptTokens?.takeIf { it in 1..2_000_000 }
    val completion = message.completionTokens?.takeIf { tokens ->
        tokens in 1..100_000 && tokens <= maxOf(512, message.content.length)
    }
    if (prompt != null && completion != null) {
        add("${formatGroupedInt(prompt)}→${formatGroupedInt(completion)} ток.")
    }
    message.tokensPerSecond
        ?.takeIf { it in 0.1..300.0 }
        ?.let { add("%.0f т/с".format(java.util.Locale.US, it)) }
}

/** Спокойная строка телеметрии под ответом: время, токены и скорость генерации. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResponseStats(
    message: ChatMessage,
    modifier: Modifier = Modifier
) {
    val parts = remember(
        message.durationMs,
        message.promptTokens,
        message.completionTokens,
        message.tokensPerSecond,
        message.content.length
    ) { formatResponseStatsParts(message) }

    if (parts.isEmpty()) return

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        parts.forEach { part ->
            Text(
                text = part,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.8f),
                fontSize = TypeScale.micro,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

/**
 * Живой хвост размышлений, пока модель думает.
 *
 * Не раскрывается и не копит историю: это индикатор прогресса, а не архив.
 * Показываем последние строки, чтобы было видно, что работа идёт.
 */
@Composable
internal fun LiveReasoningBlock(reasoning: String, classicLook: Boolean = false) {
    val tail = remember(reasoning) { reasoning.takeLast(700).trim() }
    if (tail.isEmpty()) return
    if (!classicLook) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .padding(horizontal = 24.dp, vertical = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = tail,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                fontSize = TypeScale.caption,
                lineHeight = 16.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        return
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RunnerShapes.medium,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = RunnerIcons.Lightbulb,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Размышления",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = tail,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                fontSize = TypeScale.caption,
                lineHeight = 16.sp,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Размышления thinking-модели: счётчик на виду, процесс — под катом. */
@Composable
internal fun ReasoningBlock(
    reasoning: String?,
    reasoningMs: Long?,
    classicLook: Boolean = false
) {
    if (reasoning.isNullOrBlank()) return
    if (!classicLook) {
        InlineThoughtDisclosure(
            reasoning = reasoning,
            reasoningMs = reasoningMs,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        return
    }

    var expanded by remember { mutableStateOf(false) }
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "reasoning_chevron"
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .clip(RunnerShapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(
                if (classicLook) {
                    Modifier.border(
                        BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                        RunnerShapes.medium
                    )
                } else {
                    Modifier
                }
            )
            .animateContentSize(animationSpec = MotionTokens.fluidSpring())
            .semantics(mergeDescendants = true) {
                role = Role.Button
                stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто"
            }
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = if (reasoningMs != null && reasoningMs > 0) {
                    RunnerIcons.Schedule
                } else {
                    RunnerIcons.Lightbulb
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (reasoningMs != null && reasoningMs > 0) {
                    "Думал ${formatDuration(reasoningMs)}"
                } else {
                    "Размышления"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.caption,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = RunnerIcons.KeyboardArrowDown,
                contentDescription = if (expanded) "Свернуть" else "Развернуть",
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = rotation }
            )
        }

        if (expanded) {
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = reasoning,
                color = MaterialTheme.colorScheme.outline,
                fontSize = TypeScale.caption,
                lineHeight = 17.sp
            )
        }
    }
}

/** Компактная длительность: 480 мс, 2.4 с, 1 мин 12 с. */
internal fun formatDuration(millis: Long): String = when {
    millis < 1000L -> "$millis мс"
    millis < 60_000L -> "%.1f с".format(millis / 1000.0)
    else -> {
        val totalSeconds = millis / 1000
        "${totalSeconds / 60} мин ${totalSeconds % 60} с"
    }
}

@Composable
internal fun StreamingBubble(text: String, classicLook: Boolean = false) {
    Column(
        modifier = Modifier
            .then(
                if (classicLook) Modifier.fillMaxWidth(0.96f)
                else Modifier.fillMaxWidth()
            )
            .padding(vertical = 2.dp)
    ) {
        if (!classicLook) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                RunnerGeneratingMark(size = 24.dp)
            }
        }
        MarkdownView(text = text, isStreaming = true)
    }
}
