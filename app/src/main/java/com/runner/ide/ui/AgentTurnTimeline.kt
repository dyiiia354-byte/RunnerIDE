package com.runner.ide.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import com.runner.ide.data.db.ActiveAgentRunEntity
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.FileChange
import com.runner.ide.data.WebSource
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.components.MarkdownView
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.WebPreviewSource
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

/**
 * Современный вид хода агента (Вариант A + dev/консольный стиль):
 * - никаких «матрёшек» из коробок и заголовков «Ход задачи» / «Итог»;
 * - промежуточные реплики модели идут обычным читаемым текстом;
 * - серии вызовов инструментов схлопываются в 1 спокойную смысловую строку с таймером;
 * - изменения файлов (+N −M), ошибки, Undo, источники и превью всегда доступны в 1 тап.
 */
@Composable
internal fun AgentTurnView(
    messages: List<ChatMessage>,
    showDetails: Boolean,
    showStats: Boolean,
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
    val segments = remember(messages) { buildTurnSegments(messages) }
    val toolMessages = remember(messages) { messages.filter { it.role == MessageRole.TOOL_EXECUTION } }
    val turnUndoIds = remember(toolMessages) {
        toolMessages.mapNotNull { TrashStore.undoRefFromOutput(it.toolOutput)?.entryId }.distinct()
    }
    val planMessage = remember(messages) { messages.firstOrNull { it.role == MessageRole.PLAN } }
    val planTools = remember(planMessage?.content) {
        planMessage?.let { parsePlanStepTools(it.content) }.orEmpty()
    }
    val stepStates = remember(planTools, toolMessages) {
        computePlanStepStates(planTools, toolMessages)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        segments.forEachIndexed { index, segment ->
            when (segment) {
                is TurnSegment.Plan -> {
                    PlanCard(
                        message = segment.message,
                        awaitingDecision = segment.message.id == planAwaitingId,
                        stepStates = stepStates,
                        onApprove = onApprovePlan,
                        onReject = onRejectPlan
                    )
                }

                is TurnSegment.Thought -> {
                    val showThought = showStats ||
                        (segment.durationMs ?: 0L) >= MIN_VISIBLE_REASONING_MS ||
                        segment.text.length > 200
                    if (showThought) {
                        InlineThoughtDisclosure(
                            reasoning = segment.text,
                            reasoningMs = segment.durationMs
                        )
                    }
                }

                is TurnSegment.Commentary -> {
                    val showThought = !segment.reasoningText.isNullOrBlank() && (
                        showStats ||
                            (segment.reasoningMs ?: 0L) >= MIN_VISIBLE_REASONING_MS ||
                            segment.reasoningText.length > 200
                        )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (showThought) {
                            InlineThoughtDisclosure(
                                reasoning = segment.reasoningText!!,
                                reasoningMs = segment.reasoningMs
                            )
                        }
                        MarkdownView(text = segment.message.content)
                    }
                }

                is TurnSegment.ActionRun -> {
                    val isLastSegment = index == segments.lastIndex
                    val isRunActive = isActiveTurn && isRunning && (
                        segment.tools.any { it.isRunning } || (isLastSegment && !isStreamingAnswer)
                        )
                    ActionRunBlock(
                        segment = segment,
                        isRunActive = isRunActive,
                        showDetails = showDetails,
                        showStats = showStats,
                        onUndoTrash = onUndoTrash,
                        onOpenPreview = onOpenPreview,
                        onOpenSources = onOpenSources,
                        onOpenChanges = onOpenChanges,
                        onOpenFileInCode = onOpenFileInCode
                    )
                }
            }
        }

        val turnFileChanges = remember(messages) {
            messages.flatMap { it.fileChanges }
        }
        val distinctFiles = remember(turnFileChanges) {
            turnFileChanges.map { it.path.substringAfterLast('/').ifBlank { it.displayPath } }.distinct()
        }
        val totalAdded = remember(turnFileChanges) { turnFileChanges.sumOf { it.linesAdded } }
        val totalRemoved = remember(turnFileChanges) { turnFileChanges.sumOf { it.linesRemoved } }

        if (turnUndoIds.isNotEmpty() && onRollbackTurn != null && !isRunning) {
            Surface(
                shape = RunnerShapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, top = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val filesSummary = if (distinctFiles.isNotEmpty()) {
                        val head = distinctFiles.take(3).joinToString(", ")
                        val extra = distinctFiles.size - 3
                        if (extra > 0) "$head +$extra" else head
                    } else {
                        "Операций: ${turnUndoIds.size}"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = filesSummary,
                            fontSize = TypeScale.caption,
                            fontFamily = RobotoMono,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (totalAdded > 0 || totalRemoved > 0) {
                            Text(
                                text = "+$totalAdded / −$totalRemoved",
                                fontSize = 11.sp,
                                fontFamily = RobotoMono,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                    UndoTrashButton(
                        label = "Откатить задачу",
                        onClick = { onRollbackTurn(turnUndoIds) }
                    )
                }
            }
        }
    }
}

/** Лёгкая однострочная раскрывашка размышлений без коробки («Думал 2.4 с ▸»). */
@Composable
internal fun InlineThoughtDisclosure(
    reasoning: String,
    reasoningMs: Long?,
    modifier: Modifier = Modifier
) {
    if (reasoning.isBlank()) return
    var expanded by remember(reasoning) { mutableStateOf(false) }
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "inline_thought_chevron"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .clip(RunnerShapes.small)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто"
                }
                .clickable { expanded = !expanded }
                .padding(vertical = 3.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (reasoningMs != null && reasoningMs > 0L) {
                    RunnerIcons.Schedule
                } else {
                    RunnerIcons.Lightbulb
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (reasoningMs != null && reasoningMs > 0L) {
                    "Думал ${formatDuration(reasoningMs)}"
                } else {
                    "Размышления"
                },
                color = MaterialTheme.colorScheme.outline,
                fontSize = TypeScale.caption,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.width(3.dp))
            Icon(
                imageVector = RunnerIcons.KeyboardArrowRight,
                contentDescription = if (expanded) "Свернуть" else "Развернуть",
                tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = rotation }
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = MotionTokens.expandSectionEnter(),
            exit = MotionTokens.expandSectionExit()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(start = 6.dp, top = 4.dp, bottom = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = reasoning.trim(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                    fontSize = TypeScale.caption,
                    lineHeight = 17.sp,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Компактная интерактивная карточка вопроса агента (`ask_user`):
 * пронумерованные кнопки вариантов, поле для своего ответа (текст/голос) и кнопка «Пропустить».
 */
@Composable
fun AskUserCard(
    request: AskUserRequest,
    isListening: Boolean = false,
    onVoiceClick: (() -> Unit)? = null,
    onAnswer: (answer: String?, skipped: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var customText by remember(request.id) { mutableStateOf("") }

    Surface(
        shape = RunnerShapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = RunnerIcons.Lightbulb,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Вопрос агента",
                    fontSize = TypeScale.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                if (request.allowSkip) {
                    TextButton(onClick = { onAnswer(null, true) }) {
                        Text("Пропустить", fontSize = TypeScale.caption)
                    }
                }
            }

            Text(
                text = request.question,
                fontSize = TypeScale.body,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )

            if (request.options.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    request.options.forEachIndexed { idx, option ->
                        OutlinedButton(
                            onClick = { onAnswer(option, false) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${idx + 1}. $option",
                                modifier = Modifier.fillMaxWidth(),
                                fontSize = TypeScale.label
                            )
                        }
                    }
                }
            }

            if (request.allowCustom) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = customText,
                        onValueChange = { customText = it },
                        placeholder = { Text("Свой ответ…", fontSize = TypeScale.caption) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (onVoiceClick != null) {
                        IconButton(onClick = onVoiceClick) {
                            Icon(
                                imageVector = RunnerIcons.Mic,
                                contentDescription = "Голосовой ввод",
                                tint = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Button(
                        enabled = customText.isNotBlank(),
                        onClick = { onAnswer(customText.trim(), false) }
                    ) {
                        Text("ОК")
                    }
                }
            }
        }
    }
}

/**
 * Баннер восстановления прерванной задачи после убийства процесса Android.
 */
@Composable
fun InterruptedTaskBanner(
    run: ActiveAgentRunEntity,
    onResume: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val completedCount = remember(run.completedToolCallsJson) {
        AgentRunCheckpointHelper.parseCompletedToolCalls(run.completedToolCallsJson).size
    }
    Surface(
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.RestartAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    val stepInfo = if (completedCount > 0) {
                        "шаг ${run.stepIndex}, выполнено операций: $completedCount"
                    } else {
                        "шаг ${run.stepIndex}"
                    }
                    Text(
                        text = "Задача прервана системой ($stepInfo)",
                        fontSize = TypeScale.caption,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = run.currentPlanStep.ifBlank { run.userPrompt }.take(100)
                    if (subtitle.isNotBlank()) {
                        Text(
                            text = subtitle,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Отменить", fontSize = TypeScale.caption)
                }
                Spacer(modifier = Modifier.width(4.dp))
                Button(onClick = onResume) {
                    Text("Продолжить", fontSize = TypeScale.caption)
                }
            }
        }
    }
}


/**
 * Диалог предупреждения о конфликте актуальности перед откатом задачи,
 * если пользователь редактировал один или несколько файлов вручную после агента.
 */
@Composable
fun RollbackConflictDialog(
    confirmation: PendingRollbackConfirmation,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = confirmation.title,
                fontSize = TypeScale.title,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Следующие файлы были изменены после хода агента. Откат перезапишет или удалит ручные правки:",
                    fontSize = TypeScale.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                confirmation.conflicts.take(8).forEach { conflict ->
                    Text(
                        text = "• ${conflict.name} — ${conflict.reason}",
                        fontSize = TypeScale.caption,
                        fontFamily = RobotoMono,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (confirmation.conflicts.size > 8) {
                    Text(
                        text = "…и ещё ${confirmation.conflicts.size - 8}",
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Откатить всё равно")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}
