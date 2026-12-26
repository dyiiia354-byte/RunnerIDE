package com.runner.ide.ui.components

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import com.runner.ide.ui.theme.bounceOnPress
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.runner.ide.data.SelectedFile
import com.runner.ide.ui.commands.SlashCommand
import com.runner.ide.ui.commands.SlashCommandParser
import com.runner.ide.ui.commands.SlashCommands
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.ui.theme.accessibleMinHeight
import com.runner.ide.ui.theme.accessibleTouchSize
import com.runner.ide.ui.theme.bounceClick
import com.runner.ide.util.DocumentExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.runner.ide.ui.components.RunnerIcons

/**
 * Два режима ввода: принудительный поиск и размышления.
 * Это не настройки навсегда, а переключатели на текущий диалог.
 */
@Composable
internal fun InputModeChips(
    webSearch: Boolean,
    think: Boolean,
    enabled: Boolean,
    onToggleSearch: () -> Unit,
    onToggleThink: () -> Unit,
    onLongClickThink: (() -> Unit)? = null,
    thinkMenu: (@Composable () -> Unit)? = null
) {
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 1.dp, bottom = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        InputModeChip(
            label = "Поиск",
            icon = RunnerIcons.Search,
            active = webSearch,
            enabled = enabled,
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggleSearch()
            }
        )
        Box {
            InputModeChip(
                label = "Думать",
                icon = RunnerIcons.Lightbulb,
                active = think,
                enabled = enabled,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleThink()
                },
                onLongClick = onLongClickThink?.let { handler ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        handler()
                    }
                }
            )
            thinkMenu?.invoke()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun InputModeChip(
    label: String,
    icon: ImageVector,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    // Material 3 Expressive: активный переключатель мягко меняет радиус с пилюли на скруглённый чип
    val cornerRadius by animateDpAsState(
        targetValue = if (active) 11.dp else 20.dp,
        animationSpec = MotionTokens.spatialFast(),
        label = "mode_chip_radius"
    )
    val shape = RoundedCornerShape(cornerRadius)
    val background by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.25f)
            active -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
            else -> MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.45f)
        },
        animationSpec = MotionTokens.effectsFast(),
        label = "mode_chip_background"
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            !enabled -> MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            active -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = MotionTokens.effectsFast(),
        label = "mode_chip_content"
    )
    val chipInteractionSource = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .heightIn(min = accessibleMinHeight())
            .bounceOnPress(chipInteractionSource, enabled = enabled, scaleDown = 0.94f)
            .clip(shape)
            .background(background)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        interactionSource = chipInteractionSource,
                        indication = LocalIndication.current,
                        enabled = enabled,
                        onClick = onClick,
                        onLongClick = onLongClick
                    )
                } else {
                    Modifier.clickable(
                        interactionSource = chipInteractionSource,
                        indication = LocalIndication.current,
                        enabled = enabled,
                        onClick = onClick
                    )
                }
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = TypeScale.caption,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

/** Компактная плашка выбранного документа с крестиком. */
@Composable
internal fun SelectedFileChip(
    file: SelectedFile,
    onRemove: () -> Unit
) {
    val extension = file.name.substringAfterLast('.', "").lowercase()
    Row(
        modifier = Modifier
            .clip(RunnerShapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(
                BorderStroke(
                    0.6.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                ),
                RunnerShapes.medium
            )
            .padding(start = 7.dp, end = 3.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AttachmentBadge(name = file.name, size = 32.dp)
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(
                text = file.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.label,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 150.dp)
            )
            Text(
                text = attachmentTypeName(extension) + " · " +
                        DocumentExtractor.formatSize(file.sizeBytes),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = TypeScale.micro,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.width(3.dp))
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .semantics(mergeDescendants = true) { role = Role.Button }
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = RunnerIcons.Close,
                contentDescription = "Убрать файл",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

private sealed interface SelectedImageLoadState {
    data object Loading : SelectedImageLoadState
    data class Ready(val bitmap: ImageBitmap) : SelectedImageLoadState
    data object Failed : SelectedImageLoadState
}

/**
 * Превью прикреплённого изображения с кнопкой удаления.
 */
@Composable
internal fun SelectedImageThumbnail(
    uri: Uri,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val imageState = produceState<SelectedImageLoadState>(
        initialValue = SelectedImageLoadState.Loading,
        key1 = uri
    ) {
        value = withContext(Dispatchers.IO) {
            try {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)
                }
                if (options.outWidth <= 0 || options.outHeight <= 0) {
                    return@withContext SelectedImageLoadState.Failed
                }
                var sampleSize = 1
                while (options.outWidth / sampleSize > 250 || options.outHeight / sampleSize > 250) {
                    sampleSize *= 2
                }
                options.inJustDecodeBounds = false
                options.inSampleSize = sampleSize
                val decoded = context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)?.asImageBitmap()
                }
                if (decoded != null) {
                    SelectedImageLoadState.Ready(decoded)
                } else {
                    SelectedImageLoadState.Failed
                }
            } catch (_: Exception) {
                SelectedImageLoadState.Failed
            }
        }
    }

    Box(
        modifier = Modifier
            .size(58.dp)
            .clip(RunnerShapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        when (val state = imageState.value) {
            is SelectedImageLoadState.Ready -> {
                Image(
                    bitmap = state.bitmap,
                    contentDescription = "Прикрепленное фото",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            SelectedImageLoadState.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            SelectedImageLoadState.Failed -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = RunnerIcons.BrokenImage,
                        contentDescription = "Изображение недоступно",
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(3.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.65f))
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    onClick(label = "Удалить изображение") {
                        onRemove()
                        true
                    }
                }
                .bounceClick(scaleDown = 0.85f) { onRemove() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = RunnerIcons.Close,
                contentDescription = "Удалить",
                tint = Color.White,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

/**
 * Многофункциональная кнопка действия:
 * - Выполняется задача: красный StopSquare.
 * - Есть текст или фото: акцентный синий ArrowUp (Отправить).
 * - Поле пустое и не выполняется: микрофон (Голосовой ввод), пульсирующий во время записи.
 */
internal enum class ActionButtonMode {
    STOP,
    RECORDING,
    SEND,
    MIC
}

internal fun canSendMessage(hasContent: Boolean, isRunning: Boolean, isListening: Boolean): Boolean =
    hasContent && !isRunning && !isListening

/**
 * Определяет, можно ли выполнить действие по нажатию Enter / IME Send.
 * Во время работы агента разрешаем slash-команды с [SlashCommand.availableWhileRunning]
 * (например, `/stop` и `/help`), не разблокируя отправку обычных сообщений.
 */
internal fun canSubmitOnEnter(
    rawText: String,
    hasContent: Boolean,
    isRunning: Boolean,
    isListening: Boolean,
    hasCommandHandler: Boolean,
    commands: List<SlashCommand> = SlashCommands.all
): Boolean {
    if (canSendMessage(hasContent = hasContent, isRunning = isRunning, isListening = isListening)) {
        return true
    }
    if (!isRunning || isListening || !hasCommandHandler) return false
    val trimmed = rawText.trim()
    if (!trimmed.startsWith("/")) return false
    val parsed = SlashCommandParser.parse(trimmed, commands)
    if (parsed != null) return parsed.command.availableWhileRunning
    if (trimmed.none { it.isWhitespace() }) {
        val matches = SlashCommandParser.paletteMatches(trimmed, commands)
        return matches.size == 1 && matches.first().availableWhileRunning
    }
    return false
}

internal fun resolveActionButtonMode(
    isRunning: Boolean,
    isListening: Boolean,
    canSend: Boolean
): ActionButtonMode = when {
    isRunning -> ActionButtonMode.STOP
    isListening -> ActionButtonMode.RECORDING
    canSend -> ActionButtonMode.SEND
    else -> ActionButtonMode.MIC
}

@Composable
internal fun SendMicStopButton(
    isRunning: Boolean,
    canSend: Boolean,
    isListening: Boolean,
    rmsLevel: Float,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onMicClick: () -> Unit
) {
    val enabled = true
    val mode = resolveActionButtonMode(isRunning = isRunning, isListening = isListening, canSend = canSend)

    val background by animateColorAsState(
        targetValue = when (mode) {
            ActionButtonMode.STOP -> MaterialTheme.colorScheme.error.copy(alpha = 0.18f)
            ActionButtonMode.RECORDING -> MaterialTheme.colorScheme.error.copy(alpha = 0.25f)
            ActionButtonMode.SEND -> MaterialTheme.colorScheme.primary
            ActionButtonMode.MIC -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)
        },
        animationSpec = MotionTokens.effectsFast(),
        label = "send_background"
    )

    val iconTint by animateColorAsState(
        targetValue = when (mode) {
            ActionButtonMode.STOP, ActionButtonMode.RECORDING -> MaterialTheme.colorScheme.error
            ActionButtonMode.SEND -> MaterialTheme.colorScheme.onPrimary
            ActionButtonMode.MIC -> MaterialTheme.colorScheme.primary
        },
        animationSpec = MotionTokens.effectsFast(),
        label = "send_tint"
    )

    val baseScale = when (mode) {
        ActionButtonMode.RECORDING -> 1f + (rmsLevel / 10f).coerceIn(0f, 1f) * 0.15f
        ActionButtonMode.SEND, ActionButtonMode.STOP -> 1f
        ActionButtonMode.MIC -> 0.94f
    }

    val buttonScale by animateFloatAsState(
        targetValue = baseScale,
        animationSpec = MotionTokens.spatialFast(),
        label = "send_scale"
    )

    val actionLabel = when (mode) {
        ActionButtonMode.STOP -> "Остановить"
        ActionButtonMode.RECORDING -> "Остановить запись"
        ActionButtonMode.SEND -> "Отправить"
        ActionButtonMode.MIC -> "Голосовой ввод"
    }
    fun activate() {
        when (mode) {
            ActionButtonMode.STOP -> onStop()
            ActionButtonMode.RECORDING, ActionButtonMode.MIC -> onMicClick()
            ActionButtonMode.SEND -> onSend()
        }
    }

    Box(
        modifier = Modifier
            .size(accessibleTouchSize(38.dp))
            .graphicsLayer {
                scaleX = buttonScale
                scaleY = buttonScale
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick(label = actionLabel) {
                    activate()
                    true
                }
            }
            .clip(CircleShape)
            .background(background)
            .bounceClick(enabled = enabled, scaleDown = 0.90f) {
                activate()
            },
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = mode,
            transitionSpec = { MotionTokens.iconSwapTransition() },
            label = "send_action_icon"
        ) { targetMode ->
            val icon = when (targetMode) {
                ActionButtonMode.STOP -> RunnerIcons.StopFilled
                ActionButtonMode.RECORDING, ActionButtonMode.MIC -> RunnerIcons.Mic
                ActionButtonMode.SEND -> RunnerIcons.ArrowUpward
            }
            Icon(
                imageVector = icon,
                contentDescription = actionLabel,
                tint = iconTint,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}


/** Короткая подпись рабочей папки для нижнего дока композера. */
internal fun formatComposerFolderLabel(workingDir: String): String {
    if (workingDir.isBlank()) return "Память"
    val display = com.runner.ide.util.StoragePathUtils.getFolderDisplayName(workingDir)
    return if (display == "Вся память" || display == "All storage") "Память" else display
}
