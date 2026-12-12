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


/** Мелкая иконка действия под сообщением: копировать, изменить, заново. */
@Composable
internal fun MessageActionIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val handleClick = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onClick()
    }
    Box(
        modifier = Modifier
            .size(accessibleTouchSize(36.dp))
            .clip(CircleShape)
            .bounceClick(scaleDown = 0.88f, onClick = handleClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                onClick {
                    handleClick()
                    true
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.size(17.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageItem(
    message: ChatMessage,
    @Suppress("UNUSED_PARAMETER") isLastUserMessage: Boolean = false,
    isLastAssistantMessage: Boolean = false,
    isFinalAnswer: Boolean = false,
    onFollowUpClick: (String) -> Unit = {},
    showToolDetails: Boolean,
    showStats: Boolean,
    classicLook: Boolean = false,
    planAwaitingId: String?,
    isSpeaking: Boolean = false,
    activeUtteranceId: String? = null,
    onToggleSpeak: (String, String) -> Unit = { _, _ -> },
    onApprovePlan: () -> Unit,
    onRejectPlan: () -> Unit,
    onEditMessage: (String) -> Unit,
    onRetryMessage: (String) -> Unit,
    onUndoTrash: (String) -> Unit,
    onOpenPreview: (WebPreviewSource) -> Unit,
    onOpenSources: (List<WebSource>) -> Unit,
    onAction: (MessageAction) -> Unit
) {
    when (message.role) {
        MessageRole.USER -> {
            val context = LocalContext.current
            val haptic = LocalHapticFeedback.current
            var showContextMenu by remember { mutableStateOf(false) }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End
            ) {
                val bubbleShape = RunnerShapes.userBubble
                val maxBubbleWidth = (LocalConfiguration.current.screenWidthDp * 0.82f).dp

                Box(
                    modifier = Modifier.widthIn(max = maxBubbleWidth)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(bubbleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showContextMenu = true
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showContextMenu = true
                                },
                                onLongClickLabel = "Действия с сообщением"
                            )
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Column {
                            if (message.imageUris.isNotEmpty()) {
                                MessageImageGrid(message.imageUris)
                                if (message.content.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                }
                            }
                            if (message.content.isNotBlank()) {
                                Text(
                                    text = message.content,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                            }
                            if (message.attachments.isNotEmpty()) {
                                if (message.content.isNotBlank() || message.imageUris.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(7.dp))
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    message.attachments.forEach { attachment ->
                                        UserAttachmentCard(attachment)
                                    }
                                }
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = showContextMenu,
                        onDismissRequest = { showContextMenu = false },
                        modifier = Modifier.clip(RunnerShapes.large)
                    ) {
                        if (message.content.isNotBlank()) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Копировать",
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = TypeScale.body
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = RunnerIcons.ContentCopy,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showContextMenu = false
                                    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    manager.setPrimaryClip(ClipData.newPlainText("Сообщение", message.content))
                                    Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "Изменить",
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = TypeScale.body
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = RunnerIcons.Edit,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showContextMenu = false
                                    onEditMessage(message.content)
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Повторить",
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = TypeScale.body
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = RunnerIcons.Refresh,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showContextMenu = false
                                onRetryMessage(message.id)
                            }
                        )
                    }
                }
            }
        }

        MessageRole.ASSISTANT -> {
            val context = LocalContext.current
            Column(
                modifier = Modifier
                    .then(
                        if (classicLook) Modifier.fillMaxWidth(0.96f)
                        else Modifier.fillMaxWidth()
                    )
                    .padding(vertical = 2.dp)
            ) {
                // Если модель вернула размышления, показываем их даже без
                // включённой статистики: режим «Думать» должен быть виден.
                // Совсем короткие «Думал 58 мс» считаем шумом.
                val reasoning = message.reasoningText
                val reasoningMs = message.reasoningMs ?: 0L
                val showReasoning = !reasoning.isNullOrBlank() &&
                        (showStats ||
                                reasoningMs >= MIN_VISIBLE_REASONING_MS ||
                                reasoning.length > 200)
                if (showReasoning) {
                    ReasoningBlock(
                        reasoning = reasoning,
                        reasoningMs = message.reasoningMs,
                        classicLook = classicLook
                    )
                }

                MarkdownView(text = message.content)

                // Если в ответе есть готовая HTML/SVG-разметка — показываем её живьём
                val preview = remember(message.content) {
                    findWebPreviewInMarkdown(message.content)
                }
                if (preview != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    PreviewButton(
                        label = "Открыть превью ${preview.title}",
                        onClick = { onOpenPreview(preview) }
                    )
                }

                val hasContent = message.content.isNotBlank()
                // Кнопки живут только у настоящего финального ответа.
                // Реплики внутри хода и временный текст стрима их не получают.
                val canActOnContent = hasContent &&
                        isFinalAnswer &&
                        !PrefatoryText.isPrefatory(message.content)
                val hasStats = showStats && (message.durationMs != null || message.tokensPerSecond != null || message.promptTokens != null || message.completionTokens != null)

                if (canActOnContent || hasStats) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (canActOnContent) {
                            val isCurrentSpeaking = isSpeaking && activeUtteranceId == message.id
                            @Suppress("DEPRECATION")
                            val volumeIcon = RunnerIcons.VolumeUp
                            MessageActionIcon(
                                icon = if (isCurrentSpeaking) RunnerIcons.Stop else volumeIcon,
                                label = if (isCurrentSpeaking) "Остановить" else "Озвучить",
                                onClick = { onToggleSpeak(message.id, message.content) }
                            )
                            MessageActionIcon(
                                icon = RunnerIcons.ContentCopy,
                                label = "Копировать",
                                onClick = {
                                    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    manager.setPrimaryClip(ClipData.newPlainText("Ответ", message.content))
                                    Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
                                }
                            )
                            if (message.isError) {
                                MessageActionIcon(
                                    icon = RunnerIcons.BugReport,
                                    label = "Отчёт о сбое",
                                    onClick = { CrashReportManager.copyReport(context, "Ответ ассистента с ошибкой: ${message.content}") }
                                )
                            }
                        }

                        if (hasStats) {
                            ResponseStats(
                                message = message,
                                modifier = Modifier.padding(
                                    start = if (hasContent) 2.dp else 0.dp,
                                    top = if (hasContent) 6.dp else 0.dp
                                )
                            )
                        }
                    }
                }

                if (isLastAssistantMessage && canActOnContent) {
                    val followUps = remember(message.content) {
                        SmartFollowUpGenerator.generate(message.content)
                    }
                    if (followUps.isNotEmpty()) {
                        SmartFollowUpRow(
                            suggestions = followUps,
                            onSelect = onFollowUpClick
                        )
                    }
                }
            }
        }

        MessageRole.TOOL_EXECUTION -> ToolCard(
            message = message,
            showDetails = showToolDetails,
            showStats = showStats,
            classicLook = classicLook,
            onUndoTrash = onUndoTrash,
            onOpenPreview = onOpenPreview,
            onOpenSources = onOpenSources
        )

        MessageRole.NARRATION -> NarrationRow(text = message.content)

        MessageRole.PLAN -> PlanCard(
            message = message,
            awaitingDecision = message.id == planAwaitingId,
            onApprove = onApprovePlan,
            onReject = onRejectPlan
        )

        MessageRole.SYSTEM_INFO -> NoticeBanner(
            text = message.content,
            isError = message.isError,
            action = message.action,
            onAction = onAction
        )
    }
}
