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
 * Карточка одного хода задачи: план, комментарии и действия идут одной
 * непрерывной лентой. Счётчик действий один раз показывается в «Итоге»,
 * а не в заголовке и не под каждым шагом.
 */
@Composable
internal fun TaskActivityCard(
    messages: List<ChatMessage>,
    showDetails: Boolean,
    showStats: Boolean,
    classicLook: Boolean = false,
    planAwaitingId: String?,
    isRunning: Boolean,
    isActiveTurn: Boolean,
    isStreamingAnswer: Boolean = false,
    onUndoTrash: (String) -> Unit,
    onRollbackTurn: ((List<String>) -> Unit)? = null,
    onOpenPreview: (WebPreviewSource) -> Unit,
    onOpenSources: (List<WebSource>) -> Unit,
    onOpenChanges: (List<FileChange>) -> Unit,
    onOpenFileInCode: (String) -> Unit = {},
    onApprovePlan: () -> Unit,
    onRejectPlan: () -> Unit
) {
    if (!classicLook) {
        AgentTurnView(
            messages = messages,
            showDetails = showDetails,
            showStats = showStats,
            planAwaitingId = planAwaitingId,
            isRunning = isRunning,
            isActiveTurn = isActiveTurn,
            isStreamingAnswer = isStreamingAnswer,
            onUndoTrash = onUndoTrash,
            onRollbackTurn = onRollbackTurn,
            onOpenPreview = onOpenPreview,
            onOpenSources = onOpenSources,
            onOpenChanges = onOpenChanges,
            onOpenFileInCode = onOpenFileInCode,
            onApprovePlan = onApprovePlan,
            onRejectPlan = onRejectPlan
        )
        return
    }
    val toolMessages = remember(messages) { messages.filter { it.role == MessageRole.TOOL_EXECUTION } }
    val planMessage = remember(messages) { messages.firstOrNull { it.role == MessageRole.PLAN } }
    val planSteps = remember(planMessage?.content) {
        planMessage?.let { parsePlanStepsUi(it.content) }.orEmpty()
    }
    val planTools = remember(planMessage?.content) {
        planMessage?.let { parsePlanStepTools(it.content) }.orEmpty()
    }
    val stepStates = remember(planTools, toolMessages) {
        computePlanStepStates(planTools, toolMessages)
    }
    val allChanges = remember(messages) { messages.flatMap { it.fileChanges } }
    val distinctSources = remember(toolMessages) {
        toolMessages.flatMap { it.sources }.distinctBy { it.url }.size
    }
    val failedSteps = remember(toolMessages) {
        toolMessages.filter { it.isError || it.isDeclined }
    }
    val reasoningText = remember(messages) {
        messages
            .filter { it.role == MessageRole.ASSISTANT }
            .mapNotNull { it.reasoningText?.takeIf { text -> text.isNotBlank() } }
            .joinToString("\n\n")
    }
    val reasoningMs = remember(messages) {
        messages
            .filter { it.role == MessageRole.ASSISTANT }
            .sumOf { it.reasoningMs ?: 0L }
    }
    val showReasoning = reasoningText.isNotBlank() &&
            (showStats ||
                    reasoningMs >= MIN_VISIBLE_REASONING_MS ||
                    reasoningText.length > 200)
    val actionCount = toolMessages.size
    val hasError = toolMessages.any { it.isError }
    val hasDeclined = toolMessages.any { it.isDeclined }
    val anyRunning = toolMessages.any { it.isRunning }
    val planAwaiting = messages.any { it.role == MessageRole.PLAN && it.id == planAwaitingId }
    val showTotals = actionCount > 0 || allChanges.isNotEmpty() ||
            failedSteps.isNotEmpty() || isActiveTurn
    // Ход без инструментов (только план или комментарий) раскрываем сразу:
    // иначе от него останется пустая строка.
    var expanded by remember(messages.first().id) {
        mutableStateOf(isActiveTurn || planAwaiting || toolMessages.isEmpty())
    }
    // Раскрыта весь ход, а не отдельный инструмент. Раньше здесь был
    // anyRunning: между командами он становился false, карточка успевала
    // схлопнуться и снова раскрыться, отсюда были прыжки.
    LaunchedEffect(isActiveTurn, planAwaiting, toolMessages.isEmpty()) {
        expanded = isActiveTurn || planAwaiting || toolMessages.isEmpty()
    }

    val startedAt = remember(messages) { messages.firstOrNull()?.timestamp ?: 0L }
    var elapsedMs by remember(messages.first().id) {
        mutableStateOf(currentActivityElapsed(messages, startedAt, isActiveTurn))
    }
    LaunchedEffect(messages, isActiveTurn, isRunning) {
        // Таймер идёт весь ход, а не только пока крутится конкретный
        // инструмент. Между командами агент думает, и время не должно
        // замирать и снова стартовать.
        if (isActiveTurn && isRunning) {
            while (true) {
                elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0)
                kotlinx.coroutines.delay(1000)
            }
        } else {
            elapsedMs = currentActivityElapsed(messages, startedAt, false)
        }
    }

    val shape = RunnerShapes.medium
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f),
        shape = shape,
        border = if (classicLook) {
            BorderStroke(
                0.6.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RunnerShapes.small)
                    // Пока план ждёт решения, прятать его нельзя: кнопки
                    // утверждения находятся внутри.
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто"
                    }
                    .clickable(enabled = !planAwaiting) { expanded = !expanded }
                    .padding(horizontal = 2.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                hasError -> MaterialTheme.colorScheme.error
                                planAwaiting -> StatusWarning
                                hasDeclined -> StatusWarning
                                isActiveTurn || anyRunning -> MaterialTheme.colorScheme.primary
                                else -> StatusSuccess
                            }
                        )
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Ход задачи",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.label,
                        fontWeight = FontWeight.Medium
                    )
                    val planSubtitle = formatPlanHeaderSubtitle(
                        planStepsCount = planSteps.size,
                        stepStates = stepStates,
                        planAwaiting = planAwaiting,
                        isActiveTurn = isActiveTurn
                    )
                    if (planSubtitle != null) {
                        Text(
                            text = planSubtitle,
                            color = MaterialTheme.colorScheme.outline,
                            fontSize = TypeScale.micro
                        )
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (classicLook || elapsedMs >= 1_000L) {
                    Text(
                        text = formatTimelineElapsed(elapsedMs),
                        color = MaterialTheme.colorScheme.outline,
                        fontSize = TypeScale.micro,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                val classicChevronRotation by animateFloatAsState(
                    targetValue = if (expanded) 180f else 0f,
                    animationSpec = MotionTokens.spatialFast(),
                    label = "classic_activity_chevron"
                )
                Icon(
                    imageVector = RunnerIcons.KeyboardArrowDown,
                    contentDescription = if (expanded) "Свернуть" else "Развернуть",
                    tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                    modifier = Modifier
                        .size(14.dp)
                        .graphicsLayer { rotationZ = classicChevronRotation }
                )
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(4.dp))
                if (showReasoning) {
                    ReasoningBlock(
                        reasoning = reasoningText,
                        reasoningMs = reasoningMs.takeIf { it > 0 },
                        classicLook = classicLook
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                }
                messages.forEach { message ->
                    when (message.role) {
                        MessageRole.PLAN -> PlanCard(
                            message = message,
                            awaitingDecision = message.id == planAwaitingId,
                            stepStates = stepStates,
                            onApprove = onApprovePlan,
                            onReject = onRejectPlan
                        )

                        MessageRole.NARRATION -> NarrationRow(text = message.content)

                        MessageRole.ASSISTANT -> CommentaryBlock(text = message.content)

                        MessageRole.TOOL_EXECUTION -> TimelineStepRow(
                            message = message,
                            showDetails = showDetails,
                            showStats = showStats,
                            onUndoTrash = onUndoTrash,
                            onOpenPreview = onOpenPreview,
                            onOpenSources = onOpenSources,
                            onOpenChanges = onOpenChanges,
                            onOpenFileInCode = onOpenFileInCode
                        )

                        else -> Unit
                    }
                }
            } else if (toolMessages.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                toolMessages.take(3).forEach { message ->
                    CompactActionLine(message = message)
                }
                if (toolMessages.size > 3) {
                    Text(
                        text = "Ещё ${PluralUtils.actions(toolMessages.size - 3)}",
                        color = MaterialTheme.colorScheme.outline,
                        fontSize = TypeScale.micro,
                        modifier = Modifier.padding(start = 15.dp, top = 1.dp, bottom = 2.dp)
                    )
                }
            }

            if (showTotals) {
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    thickness = 0.5.dp
                )
                Spacer(modifier = Modifier.height(4.dp))
                TaskTotalsRow(
                    changes = allChanges,
                    isActiveTurn = isActiveTurn,
                    actionCount = actionCount,
                    sourcesCount = distinctSources,
                    failedSteps = failedSteps,
                    onOpenChanges = { onOpenChanges(allChanges) }
                )
            }
        }
    }
}

/** Время хода: от первого сообщения до последнего завершённого действия. */
internal fun currentActivityElapsed(
    messages: List<ChatMessage>,
    startedAt: Long,
    running: Boolean
): Long {
    if (startedAt <= 0L) return 0L
    val end = if (running) {
        System.currentTimeMillis()
    } else {
        val last = messages.lastOrNull() ?: return 0L
        last.timestamp + (last.toolDurationMs ?: 0L)
    }
    return (end - startedAt).coerceAtLeast(0L)
}

internal fun formatTimelineElapsed(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

/** Короткая реплика модели внутри хода задачи. */
@Composable
internal fun NarrationRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = RunnerIcons.ChatBubble,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
            modifier = Modifier
                .padding(top = 1.dp)
                .size(13.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = TypeScale.label,
            lineHeight = 17.sp,
            fontStyle = FontStyle.Italic,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Свёрнутая строка действия внутри хода. Без вложенного раскрытия:
 * раскрывается вся карточка, а не отдельный шаг.
 */
@Composable
internal fun CompactActionLine(message: ChatMessage) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolStatusIcon(message)
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = message.content.ifBlank { message.toolName ?: "Действие" },
                color = if (message.isDeclined) {
                    MaterialTheme.colorScheme.outline
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                fontSize = TypeScale.label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val summary = when {
                message.isRunning -> "выполняется…"
                !message.toolSummary.isNullOrBlank() -> message.toolSummary
                else -> null
            }
            if (summary != null) {
                Text(
                    text = summary,
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Промежуточная реплика модели внутри хода. Это не финальный ответ,
 * поэтому здесь нет копирования и озвучки.
 */
@Composable
internal fun CommentaryBlock(text: String) {
    if (text.isBlank()) return
    val compact = text.length <= 240 && !text.contains("```") && !text.contains("|")
    if (compact) {
        NarrationRow(text = text)
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
        ) {
            MarkdownView(text = text)
        }
    }
}
