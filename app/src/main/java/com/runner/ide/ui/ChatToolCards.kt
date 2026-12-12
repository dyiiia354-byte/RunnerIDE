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
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.WorkspaceModeSwitcher
import com.runner.ide.ui.components.WorkspaceTab


/**
 * Свёрнутая строка вызова инструмента: «Сканирую Download · 143 файла».
 * Технические детали — только по нажатию.
 */
@Composable
internal fun ToolCard(
    message: ChatMessage,
    showDetails: Boolean,
    showStats: Boolean,
    classicLook: Boolean = false,
    onUndoTrash: (String) -> Unit,
    onOpenPreview: (WebPreviewSource) -> Unit,
    onOpenSources: (List<WebSource>) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "chevron_rotation"
    )
    val hasDetails = showDetails && (
            !message.toolArgs.isNullOrBlank() || !message.toolOutput.isNullOrBlank()
            )

    // Лёгкая плашка-аккордеон: едва заметный фон, волосяная рамка,
    // свернутый текст 12.5sp. Раскрытие — по тапу на всю строку.
    val compactShape = RunnerShapes.small
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(compactShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.45f))
            .then(
                if (classicLook) {
                    Modifier.border(
                        BorderStroke(
                            0.5.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                        ),
                        compactShape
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
            .clickable(enabled = hasDetails && !message.isRunning) { expanded = !expanded }
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ToolStatusIcon(message)
                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = message.content,
                    color = if (message.isDeclined) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )

                if (!message.toolSummary.isNullOrBlank()) {
                    Text(
                        text = "· ${message.toolSummary}",
                        color = MaterialTheme.colorScheme.outline,
                        fontSize = TypeScale.caption,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }

                // Время самой операции: сразу видно, что было узким местом — диск или сеть
                if (showStats && !message.isRunning && message.toolDurationMs != null) {
                    Text(
                        text = "· ${formatDuration(message.toolDurationMs)}",
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.8f),
                        fontSize = TypeScale.micro,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }

                // Раньше здесь стоял Spacer с weight(1f), а второй weight висел на заголовке —
                // ширина делилась пополам, и статус обрезался на пустом месте.
                Spacer(modifier = Modifier.width(6.dp))

                if (hasDetails && !message.isRunning) {
                    Icon(
                        imageVector = RunnerIcons.KeyboardArrowDown,
                        contentDescription = if (expanded) "Свернуть" else "Развернуть",
                        tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                        modifier = Modifier
                            .size(14.dp)
                            .graphicsLayer { rotationZ = rotation }
                    )
                }
            }

            // Возврат из корзины виден прямо в свёрнутой карточке. Прятать
            // исправление ошибки за лишний тап — ровно то, чего не хватало
            // безвозвратному удалению.
            val undoRef = remember(message.toolOutput) {
                TrashStore.undoRefFromOutput(message.toolOutput)
            }
            if (undoRef != null) {
                Spacer(modifier = Modifier.height(7.dp))
                UndoTrashButton(
                    label = undoLabel(undoRef),
                    onClick = { onUndoTrash(undoRef.entryId) }
                )
            }

            // Источники веб-поиска: строка на виду, без раскрытия карточки.
            if (message.sources.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                WebSourcesRow(
                    sources = message.sources,
                    onClick = { onOpenSources(message.sources) }
                )
            }

            if (expanded && hasDetails) {
                Spacer(modifier = Modifier.height(9.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
                Spacer(modifier = Modifier.height(8.dp))

                if (!message.toolArgs.isNullOrBlank() && message.toolArgs != "{}") {
                    Text(
                        text = "Аргументы",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.caption,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = message.toolArgs,
                        fontFamily = FontFamily.Monospace,
                        fontSize = TypeScale.caption,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.outline
                    )
                    Spacer(modifier = Modifier.height(9.dp))
                }

                if (!message.toolOutput.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Результат",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = TypeScale.caption,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                manager.setPrimaryClip(
                                    ClipData.newPlainText("Результат инструмента", message.toolOutput)
                                )
                                Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(24.dp)
                        ) {
                            Icon(
                                imageVector = RunnerIcons.ContentCopy,
                                contentDescription = "Копировать",
                                tint = MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(3.dp))
                    ToolOutputView(output = message.toolOutput)
                }
            }

            // Превью показываем и в свёрнутой карточке: агент только что создал
            // страницу, и лишний тап для её открытия ни к чему
            val preview = remember(message.toolArgs, message.toolOutput) {
                findWebPreviewInToolCall(
                    toolName = message.toolName.orEmpty(),
                    args = message.toolArgs,
                    output = message.toolOutput
                )
            }
            if (preview != null) {
                Spacer(modifier = Modifier.height(8.dp))
                PreviewButton(
                    label = "Открыть превью ${preview.title}",
                    onClick = { onOpenPreview(preview) }
                )
            }
        }
    }
}

/** Компактная строка изменения под шагом: «Создан script.py · +42 · 2.1 KB». */
@Composable
internal fun ChangeLine(
    change: FileChange,
    onClick: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RunnerShapes.tiny)
            .then(
                if (onClick != null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = changeIcon(change.kind),
            contentDescription = null,
            tint = changeColor(change.kind),
            modifier = Modifier.size(13.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = changeLabel(change),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (onClick != null) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Показать",
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                fontSize = TypeScale.micro,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

/** Итог хода: «Итог · 7 действий · 16 источников», файлы и замечания. */
@Composable
internal fun TaskTotalsRow(
    changes: List<FileChange>,
    isActiveTurn: Boolean,
    actionCount: Int,
    sourcesCount: Int,
    failedSteps: List<ChatMessage>,
    onOpenChanges: () -> Unit
) {
    val totals = remember(changes) { changeTotals(changes) }
    val hasFailed = failedSteps.isNotEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isActiveTurn) {
                StatusPulsingDot(dotSize = 5.dp)
            } else {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (hasFailed) StatusWarning else StatusSuccess)
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = when {
                        isActiveTurn -> "В работе"
                        hasFailed -> "Итог с замечаниями"
                        else -> "Итог"
                    },
                    color = if (!isActiveTurn && hasFailed) {
                        StatusWarning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium
                )
                val meta = buildList {
                    if (actionCount > 0) add(PluralUtils.actions(actionCount))
                    if (sourcesCount > 0) add(PluralUtils.sources(sourcesCount))
                }
                if (meta.isNotEmpty()) {
                    Text(
                        text = " · ${meta.joinToString(" · ")}",
                        color = MaterialTheme.colorScheme.outline,
                        fontSize = TypeScale.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
            if (changes.any { !it.diff.isNullOrBlank() }) {
                TextButton(
                    onClick = onOpenChanges,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "Изменения",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = TypeScale.caption
                    )
                }
            }
        }

        if (changes.isNotEmpty()) {
            Spacer(modifier = Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    imageVector = RunnerIcons.Edit,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(13.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = fileTotalsText(totals),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = TypeScale.caption,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (hasFailed) {
            Spacer(modifier = Modifier.height(3.dp))
            val errors = failedSteps.filter { it.isError }
            val declined = failedSteps.filter { it.isDeclined }
            val label = when {
                errors.isNotEmpty() && declined.isNotEmpty() -> "Замечания"
                errors.isNotEmpty() -> "Ошибки"
                else -> "Отклонено"
            }
            val names = failedSteps.take(3).joinToString("; ") { failedStepLabel(it) }
            val suffix = if (failedSteps.size > 3) " и ещё ${failedSteps.size - 3}" else ""
            Text(
                text = "$label: $names$suffix",
                color = StatusWarning,
                fontSize = TypeScale.caption,
                lineHeight = 15.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

internal data class ChangeTotals(
    val created: Int,
    val modified: Int,
    val deleted: Int,
    val moved: Int,
    val copied: Int,
    val added: Int,
    val removed: Int
)

/** Сводка по файлам: создание зеленеет, удаление краснеет, правки янтарные. */
@Composable
internal fun fileTotalsText(totals: ChangeTotals): AnnotatedString {
    val createdColor = StatusSuccess
    val modifiedColor = StatusWarning
    val deletedColor = MaterialTheme.colorScheme.error
    val movedColor = MaterialTheme.colorScheme.primary
    return buildAnnotatedString {
        append("Файлы: ")
        var first = true
        fun next() {
            if (!first) append(" · ")
            first = false
        }
        if (totals.created > 0) {
            next()
            withStyle(SpanStyle(color = createdColor)) {
                append("создано ${totals.created}")
            }
        }
        if (totals.modified > 0) {
            next()
            withStyle(SpanStyle(color = modifiedColor)) {
                append("изменено ${totals.modified}")
            }
        }
        if (totals.deleted > 0) {
            next()
            withStyle(SpanStyle(color = deletedColor)) {
                append("удалено ${totals.deleted}")
            }
        }
        if (totals.moved > 0) {
            next()
            withStyle(SpanStyle(color = movedColor)) {
                append("перемещено ${totals.moved}")
            }
        }
        if (totals.copied > 0) {
            next()
            withStyle(SpanStyle(color = movedColor)) {
                append("скопировано ${totals.copied}")
            }
        }
        if (totals.added > 0 || totals.removed > 0) {
            next()
            if (totals.added > 0) {
                withStyle(SpanStyle(color = createdColor)) {
                    append("+${totals.added}")
                }
            }
            if (totals.added > 0 && totals.removed > 0) append(" ")
            if (totals.removed > 0) {
                withStyle(SpanStyle(color = deletedColor)) {
                    append("-${totals.removed}")
                }
            }
        }
    }
}

/** Человеческая подпись упавшего шага вместо безликого «Выполняю команду». */
internal fun failedStepLabel(step: ChatMessage): String {
    val summary = step.toolSummary
        ?.takeIf { it.isNotBlank() && !it.startsWith("Выполнено", ignoreCase = true) }
    if (summary != null) return summary

    val rawName = step.toolName?.substringAfterLast(':')?.takeIf { it.isNotBlank() }
    return when (rawName) {
        "run_shell_command" -> "shell-команда"
        "write_file" -> "запись файла"
        "delete_file" -> "удаление файла"
        "move_file" -> "перемещение файла"
        "copy_file" -> "копирование файла"
        "create_dir" -> "создание папки"
        "web_search" -> "поиск в сети"
        "web_fetch" -> "чтение страницы"
        null -> "действие"
        else -> rawName
    }
}

internal fun changeTotals(changes: List<FileChange>): ChangeTotals {
    var created = 0
    var modified = 0
    var deleted = 0
    var moved = 0
    var copied = 0
    var added = 0
    var removed = 0
    changes.forEach { change ->
        when (change.kind) {
            FileChangeKind.CREATED, FileChangeKind.DIR_CREATED -> created += change.itemCount
            FileChangeKind.MODIFIED -> modified += change.itemCount
            FileChangeKind.DELETED -> deleted += change.itemCount
            FileChangeKind.MOVED -> moved += change.itemCount
            FileChangeKind.COPIED -> copied += change.itemCount
        }
        added += change.linesAdded
        removed += change.linesRemoved
    }
    return ChangeTotals(created, modified, deleted, moved, copied, added, removed)
}

@Composable
internal fun changeIcon(kind: FileChangeKind): ImageVector = when (kind) {
    FileChangeKind.CREATED -> RunnerIcons.Add
    FileChangeKind.MODIFIED -> RunnerIcons.Edit
    FileChangeKind.DELETED -> RunnerIcons.Delete
    FileChangeKind.MOVED -> RunnerIcons.FolderOpen
    FileChangeKind.COPIED -> RunnerIcons.ContentCopy
    FileChangeKind.DIR_CREATED -> RunnerIcons.Folder
}

@Composable
internal fun changeColor(kind: FileChangeKind): Color = when (kind) {
    FileChangeKind.CREATED, FileChangeKind.DIR_CREATED -> StatusSuccess
    FileChangeKind.MODIFIED -> MaterialTheme.colorScheme.primary
    FileChangeKind.DELETED -> StatusWarning
    FileChangeKind.MOVED, FileChangeKind.COPIED -> MaterialTheme.colorScheme.onSurfaceVariant
}

internal fun changeLabel(change: FileChange): String {
    val name = change.displayPath
    val base = when (change.kind) {
        FileChangeKind.CREATED -> if (change.itemCount == 1) {
            "Создан $name"
        } else {
            "Создано ${PluralUtils.files(change.itemCount)}"
        }
        FileChangeKind.MODIFIED -> if (change.itemCount == 1) {
            "Изменён $name"
        } else {
            "Изменено ${PluralUtils.files(change.itemCount)}"
        }
        FileChangeKind.DELETED -> if (change.itemCount == 1) {
            "Удалён $name"
        } else {
            "Удалено ${PluralUtils.files(change.itemCount)}"
        }
        FileChangeKind.MOVED -> if (change.itemCount == 1) {
            "Перемещён $name"
        } else {
            "Перемещено ${PluralUtils.files(change.itemCount)}"
        }
        FileChangeKind.COPIED -> "Скопирован $name"
        FileChangeKind.DIR_CREATED -> "Создана папка $name"
    }
    val numbers = buildList {
        if (change.linesAdded > 0) add("+${change.linesAdded}")
        if (change.linesRemoved > 0) add("−${change.linesRemoved}")
    }
    val size = change.bytes
        ?.takeIf { it > 0 }
        ?.let { ToolDispatcher.formatFileSize(it) }
    return buildString {
        append(base)
        if (numbers.isNotEmpty()) {
            append(" · ")
            append(numbers.joinToString(" "))
        }
        if (size != null) {
            append(" · ")
            append(size)
        }
    }
}
