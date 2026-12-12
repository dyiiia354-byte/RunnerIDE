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


/** Абсолютные пути из результата тула (строки resolved_path[:_src|_dst]: ...). */
/**
 * Карточка плана шагов: нумерованные шаги + кнопки утверждения.
 * После решения кнопки гаснут (awaitingDecision=false), карточка остаётся историей.
 */
@Composable
internal fun PlanCard(
    message: ChatMessage,
    awaitingDecision: Boolean,
    stepStates: List<PlanStepState> = emptyList(),
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val steps = remember(message.content) { parsePlanStepsUi(message.content) }
    val successCriteria = remember(message.content) {
        message.content.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.contains("Критерий успеха", ignoreCase = true) }
            ?.substringAfter(':', "")
            ?.trim()
            .orEmpty()
    }

    // Пока план ждёт решения — раскрыт, иначе его нельзя осознанно утвердить.
    // После решения сворачивается в одну строку, чтобы не занимать пол-экрана.
    var expanded by remember(message.id) { mutableStateOf(awaitingDecision) }
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "plan_chevron"
    )
    LaunchedEffect(awaitingDecision) {
        if (!awaitingDecision) expanded = false
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        shape = RunnerShapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        stateDescription = if (expanded) "Развёрнуто" else "Свёрнуто"
                    }
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = RunnerIcons.Layers,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "План действий",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = TypeScale.label,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = PluralUtils.steps(steps.size),
                    color = MaterialTheme.colorScheme.outline,
                    fontSize = TypeScale.caption,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = RunnerIcons.KeyboardArrowDown,
                    contentDescription = if (expanded) "Свернуть" else "Показать шаги",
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
                Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
                Spacer(modifier = Modifier.height(8.dp))

                if (steps.isEmpty()) {
                    Text(
                        text = message.content,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = TypeScale.label,
                        lineHeight = 18.sp
                    )
                } else {
                    steps.forEachIndexed { i, step ->
                        val state = stepStates.getOrNull(i)
                        val numberColor = when (state) {
                            PlanStepState.DONE -> StatusSuccess
                            PlanStepState.FAILED -> MaterialTheme.colorScheme.error
                            PlanStepState.RUNNING -> StatusWarning
                            else -> MaterialTheme.colorScheme.primary
                        }
                        val textColor = when (state) {
                            PlanStepState.DONE -> MaterialTheme.colorScheme.onSurfaceVariant
                            PlanStepState.FAILED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = when (state) {
                                    PlanStepState.DONE -> "✓"
                                    PlanStepState.FAILED -> "!"
                                    else -> "${i + 1}."
                                },
                                color = numberColor,
                                fontSize = TypeScale.caption,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(22.dp)
                            )
                            Text(
                                text = step,
                                color = textColor,
                                fontSize = TypeScale.label,
                                lineHeight = 18.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                if (successCriteria.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Критерий успеха: $successCriteria",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = TypeScale.caption,
                        lineHeight = 17.sp
                    )
                }
                }
            }

            AnimatedVisibility(
                visible = awaitingDecision,
                enter = MotionTokens.expandSectionEnter(),
                exit = MotionTokens.expandSectionExit()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onApprove()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        shape = RunnerShapes.medium
                    ) {
                        Text("Утвердить", fontSize = TypeScale.label)
                    }
                    OutlinedButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onReject()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp),
                        shape = RunnerShapes.medium
                    ) {
                        Text("Отклонить", fontSize = TypeScale.label)
                    }
                }
                }
            }
        }
    }
}

/** Те же правила, что у парсера модели: строки "N. ..." / "N) ...". */
internal fun parsePlanStepsUi(text: String): List<String> {
    val stepRegex = Regex("""^\s*\d+[.)]\s*(.+?)\s*$""")
    return text.lines()
        .mapNotNull { line -> stepRegex.find(line)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() } }
}

/** Имя инструмента из строки плана: "1. write_file - записать скрипт". */
internal fun parsePlanStepTools(text: String): List<String> {
    val stepRegex = Regex("""^\s*\d+[.)]\s*([A-Za-z_][A-Za-z0-9_]*)\s*(?:[-—:]|$)""")
    return text.lines().mapNotNull { line ->
        stepRegex.find(line)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
    }
}

internal enum class PlanStepState { PENDING, RUNNING, DONE, FAILED }

/**
 * Сопоставляет шаги плана с реальными вызовами по порядку. Это приближение,
 * но оно честно показывает, где агент находится, вместо безликого «Ход задачи».
 */
internal fun computePlanStepStates(
    planTools: List<String>,
    toolMessages: List<ChatMessage>
): List<PlanStepState> {
    if (planTools.isEmpty()) return emptyList()
    var cursor = 0
    return planTools.map { tool ->
        var matchIndex = -1
        for (index in cursor until toolMessages.size) {
            val name = toolMessages[index].toolName?.substringAfterLast(':')
            if (name == tool) {
                matchIndex = index
                break
            }
        }
        if (matchIndex < 0) {
            PlanStepState.PENDING
        } else {
            cursor = matchIndex + 1
            val message = toolMessages[matchIndex]
            when {
                message.isRunning -> PlanStepState.RUNNING
                message.isError || message.isDeclined -> PlanStepState.FAILED
                else -> PlanStepState.DONE
            }
        }
    }
}

internal fun formatPlanHeaderSubtitle(
    planStepsCount: Int,
    stepStates: List<PlanStepState>,
    planAwaiting: Boolean,
    isActiveTurn: Boolean
): String? {
    if (planStepsCount <= 0) return null
    if (planAwaiting) {
        return "Ожидает утверждения · ${PluralUtils.steps(planStepsCount)}"
    }
    if (stepStates.isEmpty()) {
        return if (isActiveTurn) {
            "Выполняется план · ${PluralUtils.steps(planStepsCount)}"
        } else {
            "План · ${PluralUtils.steps(planStepsCount)}"
        }
    }
    val current = stepStates.indexOfFirst { it != PlanStepState.DONE }
    return if (current < 0) {
        "План выполнен"
    } else {
        "Шаг ${current + 1} из $planStepsCount"
    }
}

/** Ниже этого порога «Думал N мс» считаем шумом и не показываем. */
internal const val MIN_VISIBLE_REASONING_MS = 1_000L
