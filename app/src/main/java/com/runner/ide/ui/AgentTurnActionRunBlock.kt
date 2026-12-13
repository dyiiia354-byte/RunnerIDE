package com.runner.ide.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.FileChange
import com.runner.ide.data.FileChangeKind
import com.runner.ide.data.WebSource
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.components.PreviewButton
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.StatusPulsingDot
import com.runner.ide.ui.components.ToolOutputView
import com.runner.ide.ui.components.WebPreviewSource
import com.runner.ide.ui.components.findWebPreviewInToolCall
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.StatusWarning
import com.runner.ide.ui.theme.TypeScale

/**
 * Компактная безрамная группа инструментов в стиле Antigravity + Codex + Dev.
 *
 * - Пока выполняется: показывает живой заголовок + тонкую рельсу активных шагов.
 * - После завершения: сворачивается в 1 смысловую строку (`✓ Прочитал 3 файла · 1.4 с ▸`).
 * - Ошибки, изменённые файлы (+N −M), Undo, веб-источники и HTML-превью остаются
 *   на поверхности сразу под строкой, без лишних кликов.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActionRunBlock(
    segment: TurnSegment.ActionRun,
    isRunActive: Boolean,
    showDetails: Boolean,
    showStats: Boolean,
    onUndoTrash: (String) -> Unit,
    onOpenPreview: (WebPreviewSource) -> Unit,
    onOpenSources: (List<WebSource>) -> Unit,
    onOpenChanges: (List<FileChange>) -> Unit,
    onOpenFileInCode: (String) -> Unit = {}
) {
    val tools = segment.tools
    val anyToolRunning = tools.any { it.isRunning }
    val hasError = tools.any { it.isError }
    val hasDeclined = tools.any { it.isDeclined }
    val failedTools = remember(tools) { tools.filter { it.isError } }
    val allChanges = remember(tools) { tools.flatMap { it.fileChanges } }
    val allSources = remember(tools) { tools.flatMap { it.sources }.distinctBy { it.url } }
    val undoRefs = remember(tools) {
        tools.mapNotNull { TrashStore.undoRefFromOutput(it.toolOutput) }.distinctBy { it.entryId }
    }
    val previews = remember(tools) {
        tools.mapNotNull { msg ->
            findWebPreviewInToolCall(
                toolName = msg.toolName?.substringAfterLast(':')?.trim().orEmpty(),
                args = msg.toolArgs,
                output = msg.toolOutput
            )
        }.distinctBy { it.title }
    }
    val headlineParts = remember(tools) { formatActionRunHeadlineParts(tools) }

    // Пока серия активна — раскрыто без мигания между шагами; как только
    // начинается пояснение/стриминг ответа или ход завершён — схлопывается в 1 строку,
    // если пользователь сам не раскрыл блок вручную.
    var userToggled by remember(segment.id) { mutableStateOf(false) }
    var expanded by remember(segment.id) { mutableStateOf(anyToolRunning || isRunActive) }
    LaunchedEffect(anyToolRunning, isRunActive) {
        if (!userToggled) {
            expanded = anyToolRunning || isRunActive
        }
    }

    val startedAt = remember(tools) { tools.firstOrNull()?.timestamp ?: 0L }
    var elapsedMs by remember(segment.id) {
        mutableStateOf(computeActionRunElapsedMs(tools, startedAt, anyToolRunning))
    }
    LaunchedEffect(tools, anyToolRunning) {
        if (anyToolRunning && startedAt > 0L) {
            while (true) {
                elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
                kotlinx.coroutines.delay(1000L)
            }
        } else {
            elapsedMs = computeActionRunElapsedMs(tools, startedAt, false)
        }
    }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "action_run_chevron"
    )

    val showThought = !segment.reasoningText.isNullOrBlank() && (
        showStats ||
            (segment.reasoningMs ?: 0L) >= MIN_VISIBLE_REASONING_MS ||
            segment.reasoningText.length > 200
        )

    Column(modifier = Modifier.fillMaxWidth()) {
        // 1. Главная безрамная строка сводки
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 30.dp)
                .clip(RunnerShapes.small)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто"
                }
                .clickable {
                    userToggled = true
                    expanded = !expanded
                }
                .padding(horizontal = 2.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (anyToolRunning) {
                StatusPulsingDot(dotSize = 5.dp)
            } else {
                val dotColor = when {
                    hasError -> MaterialTheme.colorScheme.error
                    hasDeclined -> StatusWarning
                    else -> StatusSuccess
                }
                Box(
                    modifier = Modifier.size(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.5.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            val baseColor = when {
                hasError -> MaterialTheme.colorScheme.error
                anyToolRunning -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val codeColor = if (hasError) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val errorColor = MaterialTheme.colorScheme.error
            Text(
                text = buildAnnotatedString {
                    headlineParts.forEach { part ->
                        when {
                            part.isError -> withStyle(
                                SpanStyle(
                                    color = errorColor,
                                    fontWeight = FontWeight.Medium
                                )
                            ) {
                                append(part.text)
                            }
                            part.isCode -> withStyle(
                                SpanStyle(
                                    color = codeColor,
                                    fontFamily = RobotoMono,
                                    fontWeight = FontWeight.Medium
                                )
                            ) {
                                append(part.text)
                            }
                            else -> withStyle(SpanStyle(color = baseColor)) {
                                append(part.text)
                            }
                        }
                    }
                },
                fontSize = TypeScale.label,
                fontWeight = if (anyToolRunning) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (elapsedMs >= 1_000L || anyToolRunning || (showStats && elapsedMs > 0L)) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (elapsedMs >= 60_000L) formatTimelineElapsed(elapsedMs) else formatDuration(elapsedMs),
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.micro,
                    fontFamily = RobotoMono,
                    maxLines = 1
                )
            }
            Spacer(modifier = Modifier.width(3.dp))
            Icon(
                imageVector = RunnerIcons.KeyboardArrowRight,
                contentDescription = if (expanded) "Свернуть" else "Развернуть",
                tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f),
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = chevronRotation }
            )
        }

        // 2. Раскрытая вертикальная рельса шагов (без вложенных коробок)
        AnimatedVisibility(
            visible = expanded,
            enter = MotionTokens.expandSectionEnter(),
            exit = MotionTokens.expandSectionExit()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(start = 7.dp, top = 2.dp, bottom = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (showThought) {
                        InlineThoughtDisclosure(
                            reasoning = segment.reasoningText!!,
                            reasoningMs = segment.reasoningMs
                        )
                    }
                    tools.forEach { toolMsg ->
                        DevTimelineStepRow(
                            message = toolMsg,
                            showDetails = showDetails,
                            showStats = showStats,
                            onOpenChanges = onOpenChanges
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = !expanded && failedTools.isNotEmpty(),
            enter = MotionTokens.expandSectionEnter(),
            exit = MotionTokens.expandSectionExit()
        ) {
            // При свёрнутом блоке причина ошибки всё равно видна сразу (1 строка), без лишнего клика
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, top = 1.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                failedTools.take(2).forEach { failed ->
                    val display = formatToolStepDisplay(failed)
                    val preview = display.errorPreview
                    if (!preview.isNullOrBlank()) {
                        Text(
                            text = if (display.target != null) {
                                "${display.target}: $preview"
                            } else {
                                preview
                            },
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.9f),
                            fontSize = TypeScale.caption,
                            fontFamily = RobotoMono,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RunnerShapes.tiny)
                                .clickable {
                                    userToggled = true
                                    expanded = true
                                }
                        )
                    }
                }
            }
        }

        // 3. Поверхностные артефакты (чипы файлов с +N −M, Undo, источники, превью) — всегда в 1 тап
        if (allChanges.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                allChanges.forEach { change ->
                    val canOpenInCode = change.kind != FileChangeKind.DELETED &&
                            change.kind != FileChangeKind.DIR_CREATED &&
                            change.path.isNotBlank()
                    DevFileChangePill(
                        change = change,
                        onClick = when {
                            canOpenInCode -> ({ onOpenFileInCode(change.path) })
                            !change.diff.isNullOrBlank() -> ({ onOpenChanges(allChanges) })
                            else -> null
                        }
                    )
                }
            }
        }

        if (allSources.isNotEmpty()) {
            Spacer(modifier = Modifier.height(6.dp))
            Box(modifier = Modifier.padding(start = 22.dp)) {
                WebSourcesRow(
                    sources = allSources,
                    onClick = { onOpenSources(allSources) }
                )
            }
        }

        undoRefs.forEach { ref ->
            Spacer(modifier = Modifier.height(6.dp))
            Box(modifier = Modifier.padding(start = 22.dp)) {
                UndoTrashButton(
                    label = undoLabel(ref),
                    onClick = { onUndoTrash(ref.entryId) }
                )
            }
        }

        previews.forEach { preview ->
            Spacer(modifier = Modifier.height(6.dp))
            Box(modifier = Modifier.padding(start = 22.dp)) {
                PreviewButton(
                    label = "Открыть превью ${preview.title}",
                    onClick = { onOpenPreview(preview) }
                )
            }
        }
    }
}

private fun computeActionRunElapsedMs(
    tools: List<ChatMessage>,
    startedAt: Long,
    anyRunning: Boolean
): Long {
    val summed = tools.mapNotNull { it.toolDurationMs }.sum()
    if (!anyRunning && summed > 0L) return summed
    if (startedAt <= 0L) return summed
    val end = if (anyRunning) {
        System.currentTimeMillis()
    } else {
        val last = tools.lastOrNull() ?: return summed
        last.timestamp + (last.toolDurationMs ?: 0L)
    }
    return (end - startedAt).coerceAtLeast(summed)
}

/** Компактный dev-чип изменённого файла: `[✎ SettingsScreen.kt +18 −4]`. */
@Composable
private fun DevFileChangePill(
    change: FileChange,
    onClick: (() -> Unit)?
) {
    val shape = RunnerShapes.small
    val displayName = remember(change.displayPath, change.itemCount) {
        val base = change.displayPath.trimEnd('/').substringAfterLast('/').ifBlank { change.displayPath }
        if (change.itemCount > 1) "$base (+${change.itemCount - 1})" else base
    }
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .clip(shape)
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = changeIcon(change.kind),
                contentDescription = null,
                tint = changeColor(change.kind),
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = displayName,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = TypeScale.caption,
                fontFamily = RobotoMono,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (change.linesAdded > 0 || change.linesRemoved > 0) {
                Text(
                    text = buildAnnotatedString {
                        if (change.linesAdded > 0) {
                            withStyle(SpanStyle(color = StatusSuccess, fontWeight = FontWeight.Medium)) {
                                append("+${change.linesAdded}")
                            }
                        }
                        if (change.linesAdded > 0 && change.linesRemoved > 0) append(" ")
                        if (change.linesRemoved > 0) {
                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Medium)) {
                                append("−${change.linesRemoved}")
                            }
                        }
                    },
                    fontSize = TypeScale.micro,
                    fontFamily = RobotoMono
                )
            }
        }
    }
}

/** Один плоский шаг внутри раскрытой рельсы. */
@Composable
private fun DevTimelineStepRow(
    message: ChatMessage,
    showDetails: Boolean,
    showStats: Boolean,
    onOpenChanges: (List<FileChange>) -> Unit
) {
    val context = LocalContext.current
    val display = remember(message) { formatToolStepDisplay(message) }
    var detailsExpanded by remember(message.id) { mutableStateOf(false) }
    val hasDetails = showDetails && (
        !message.toolArgs.isNullOrBlank() || !message.toolOutput.isNullOrBlank()
        )
    val stepChevronRotation by animateFloatAsState(
        targetValue = if (detailsExpanded) 90f else 0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "step_details_chevron"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RunnerShapes.tiny)
                .clickable(enabled = hasDetails && !message.isRunning) {
                    detailsExpanded = !detailsExpanded
                }
                .padding(vertical = 3.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolStatusIcon(message)
            Spacer(modifier = Modifier.width(8.dp))
            val onSurface = MaterialTheme.colorScheme.onSurface
            val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
            val outlineColor = MaterialTheme.colorScheme.outline
            val errorColor = MaterialTheme.colorScheme.error

            Text(
                text = buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = when {
                                message.isDeclined -> outlineColor
                                message.isError -> errorColor
                                else -> onSurfaceVariant
                            }
                        )
                    ) {
                        append(display.verb)
                    }
                    if (!display.target.isNullOrBlank()) {
                        append(" ")
                        withStyle(
                            SpanStyle(
                                color = if (message.isDeclined) outlineColor else onSurface,
                                fontFamily = if (display.isCodeTarget) RobotoMono else null,
                                fontWeight = if (display.isCodeTarget) FontWeight.Medium else FontWeight.Normal
                            )
                        ) {
                            append(display.target)
                        }
                    }
                },
                fontSize = TypeScale.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            val meta = buildString {
                if (!message.isRunning && !message.isError &&
                    message.fileChanges.isEmpty() && !message.toolSummary.isNullOrBlank()
                ) {
                    append(message.toolSummary)
                }
                if ((showStats || (message.toolDurationMs ?: 0L) >= 1_000L) &&
                    !message.isRunning && message.toolDurationMs != null
                ) {
                    if (isNotEmpty()) append(" · ")
                    append(formatDuration(message.toolDurationMs))
                }
            }
            if (meta.isNotBlank()) {
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = meta,
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.micro,
                    fontFamily = RobotoMono,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (hasDetails && !message.isRunning) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = RunnerIcons.KeyboardArrowRight,
                    contentDescription = if (detailsExpanded) "Свернуть" else "Детали",
                    tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                    modifier = Modifier
                        .size(13.dp)
                        .graphicsLayer { rotationZ = stepChevronRotation }
                )
            }
        }

        // Причина ошибки видна прямо под упавшим шагом без раскрытия
        AnimatedVisibility(
            visible = !display.errorPreview.isNullOrBlank() && !detailsExpanded,
            enter = MotionTokens.expandSectionEnter(),
            exit = MotionTokens.expandSectionExit()
        ) {
            Text(
                text = display.errorPreview.orEmpty(),
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.9f),
                fontSize = TypeScale.micro,
                fontFamily = RobotoMono,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, bottom = 2.dp)
            )
        }

        AnimatedVisibility(
            visible = detailsExpanded && hasDetails,
            enter = MotionTokens.expandSectionEnter(),
            exit = MotionTokens.expandSectionExit()
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RunnerShapes.small,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 15.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    if (!message.toolArgs.isNullOrBlank() && message.toolArgs != "{}") {
                        Text(
                            text = "Аргументы",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = TypeScale.micro,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = message.toolArgs,
                            fontFamily = RobotoMono,
                            fontSize = TypeScale.micro,
                            lineHeight = 15.sp,
                            color = MaterialTheme.colorScheme.outline
                        )
                        if (!message.toolOutput.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                thickness = 0.5.dp
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    }
                    if (!message.toolOutput.isNullOrBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Вывод",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = TypeScale.micro,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    manager?.setPrimaryClip(
                                        ClipData.newPlainText("Результат инструмента", message.toolOutput)
                                    )
                                    Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(22.dp)
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.ContentCopy,
                                    contentDescription = "Копировать",
                                    tint = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        ToolOutputView(output = message.toolOutput)
                    }
                    if (message.fileChanges.any { !it.diff.isNullOrBlank() }) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Открыть diff →",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = TypeScale.micro,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RunnerShapes.tiny)
                                .clickable { onOpenChanges(message.fileChanges) }
                                .padding(vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}
