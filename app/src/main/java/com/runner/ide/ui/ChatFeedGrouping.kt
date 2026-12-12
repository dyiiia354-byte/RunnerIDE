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
import androidx.compose.foundation.lazy.LazyListState
import com.runner.ide.ui.components.ChatInputState


/**
 * Элемент ленты чата: одиночное сообщение либо лента хода задачи
 * (план, реплики модели и вызовы инструментов).
 */
internal sealed interface ChatListItem {
    data class Single(val message: ChatMessage) : ChatListItem

    /**
     * [turnId] — id сообщения пользователя, к которому относится ход.
     * Ключ ленты не должен меняться, пока ход живёт: иначе LazyColumn
     * пересоздаёт карточку и лента дёргается.
     */
    data class TaskActivity(
        val messages: List<ChatMessage>,
        val turnId: String = ""
    ) : ChatListItem
}

/**
 * Находит ID последнего сообщения пользователя в диалоге,
 * чтобы показывать быстрые действия только для него.
 */
internal fun findLastUserMessageId(messages: List<ChatMessage>): String? =
    messages.findLast { it.role == MessageRole.USER }?.id

/**
 * Собирает ленту по ходам пользователя.
 *
 * Всё, что произошло между двумя сообщениями пользователя, показывается
 * одной карточкой «Ход задачи»: план, комментарии модели, вызовы инструментов
 * и промежуточные ответы. Отдельным сообщением остаётся только последний
 * содержательный ответ ассистента, у которого есть кнопки копирования,
 * озвучки и повторной генерации.
 *
 * Раньше любой ASSISTANT разрывал группу, поэтому один длинный ход
 * рассыпался на десяток карточек с независимыми «Итог · N действий».
 */
internal fun groupChatItems(
    messages: List<ChatMessage>,
    activeTurn: Boolean = false
): List<ChatListItem> {
    val out = mutableListOf<ChatListItem>()
    var index = 0
    var turnId = "start"
    while (index < messages.size) {
        val message = messages[index]
        if (message.role == MessageRole.USER) {
            turnId = message.id
            out += ChatListItem.Single(message)
            index++
            continue
        }

        val turn = mutableListOf<ChatMessage>()
        while (index < messages.size && messages[index].role != MessageRole.USER) {
            turn += messages[index]
            index++
        }
        // Пока ход выполняется, не вынимаем из него «финальный ответ».
        // Иначе реплика живёт отдельным сообщением, а потом переезжает
        // в карточку хода: кнопки копирования появляются и исчезают,
        // а лента прыгает на ровном месте.
        val isLastTurn = index >= messages.size
        if (isLastTurn && activeTurn) {
            appendActiveTurn(turn, turnId, out)
        } else {
            appendTurn(turn, turnId, out)
        }
    }
    return out
}

/**
 * Раскладывает один ход на карточку активности и финальный ответ.
 * SYSTEM_INFO остаётся отдельной плашкой и не попадает в карточку хода.
 */
internal fun appendTurn(
    turn: List<ChatMessage>,
    turnId: String,
    out: MutableList<ChatListItem>
) {
    if (turn.isEmpty()) return
    var segment = mutableListOf<ChatMessage>()
    for (message in turn) {
        if (message.role == MessageRole.SYSTEM_INFO) {
            appendSegment(segment, turnId, out)
            segment = mutableListOf()
            out += ChatListItem.Single(message)
        } else {
            segment += message
        }
    }
    appendSegment(segment, turnId, out)
}

/**
 * Активный ход целиком остаётся карточкой: финальный ответ ещё не наступил,
 * даже если модель уже написала текст и собирается вызвать инструмент.
 */
internal fun appendActiveTurn(
    turn: List<ChatMessage>,
    turnId: String,
    out: MutableList<ChatListItem>
) {
    if (turn.isEmpty()) return
    var segment = mutableListOf<ChatMessage>()
    for (message in turn) {
        if (message.role == MessageRole.SYSTEM_INFO) {
            if (segment.isNotEmpty()) {
                out += ChatListItem.TaskActivity(segment.toList(), turnId)
                segment = mutableListOf()
            }
            out += ChatListItem.Single(message)
        } else {
            segment += message
        }
    }
    if (segment.isNotEmpty()) {
        out += ChatListItem.TaskActivity(segment, turnId)
    }
}

/**
 * Внутри сегмента ищем последний содержательный ответ ассистента, после
 * которого уже не было действий. Это и есть финальный ответ хода.
 */
internal fun appendSegment(
    segment: List<ChatMessage>,
    turnId: String,
    out: MutableList<ChatListItem>
) {
    val meaningful = segment.filterNot {
        it.role == MessageRole.ASSISTANT && it.content.isBlank() && it.reasoningText.isNullOrBlank()
    }
    if (meaningful.isEmpty()) return

    val lastActivityIndex = meaningful.indexOfLast {
        it.role == MessageRole.PLAN ||
                it.role == MessageRole.NARRATION ||
                it.role == MessageRole.TOOL_EXECUTION
    }
    var finalIndex = -1
    for (index in meaningful.indices.reversed()) {
        val message = meaningful[index]
        if (message.role == MessageRole.ASSISTANT &&
            message.content.isNotBlank() &&
            !PrefatoryText.isPrefatory(message.content) &&
            index > lastActivityIndex
        ) {
            finalIndex = index
            break
        }
    }

    if (finalIndex < 0) {
        out += ChatListItem.TaskActivity(meaningful, turnId)
        return
    }

    val activity = meaningful.subList(0, finalIndex)
    if (activity.isNotEmpty()) {
        out += ChatListItem.TaskActivity(activity.toList(), turnId)
    }
    out += ChatListItem.Single(meaningful[finalIndex])

    val trailing = meaningful.subList(finalIndex + 1, meaningful.size)
    if (trailing.isNotEmpty()) {
        appendSegment(trailing, turnId, out)
    }
}

/** Подпись кнопки отмены: вид операции виден прямо на кнопке. */
internal fun undoLabel(ref: TrashStore.UndoRef): String = when (ref.kind) {
    TrashStore.EntryKind.MOVE -> "Отменить перемещение"
    TrashStore.EntryKind.OVERWRITE -> "Отменить перезапись"
    TrashStore.EntryKind.CREATE -> "Удалить созданное"
    TrashStore.EntryKind.DELETE -> "Отменить удаление"
}

@Composable
internal fun ChatMessageFeed(
    listState: LazyListState,
    chatItems: List<ChatListItem>,
    lastUserMessageId: String?,
    lastAssistantMessageId: String?,
    lastUserTimestamp: Long,
    canShowFollowUps: Boolean,
    isRunning: Boolean,
    streamingText: String,
    hasStreaming: Boolean,
    stickToBottom: Boolean,
    bottomAnchorIndex: Int,
    appSettings: AppSettings,
    pendingPlanId: String?,
    isSpeaking: Boolean,
    activeUtteranceId: String?,
    inputState: ChatInputState,
    effortState: ResolvedReasoningEffort,
    viewModel: MainViewModel,
    onOpenSettings: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    onOpenConnectionCheck: () -> Unit,
    onOpenPreview: (WebPreviewSource) -> Unit,
    onOpenSources: (List<WebSource>) -> Unit,
    onOpenChanges: (List<FileChange>) -> Unit,
    onOpenFileInCode: (String) -> Unit,
    onScrollToBottom: () -> Unit
) {
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            items(
                chatItems,
                key = {
                    when (it) {
                        is ChatListItem.Single -> it.message.id
                        is ChatListItem.TaskActivity ->
                            "turn_${it.turnId.ifBlank { "start" }}_${it.messages.first().id}"
                    }
                }
            ) { item ->
                Box {
                    when (item) {
                        is ChatListItem.Single -> MessageItem(
                            message = item.message,
                            isLastUserMessage = item.message.id == lastUserMessageId,
                            isLastAssistantMessage = (item.message.id == lastAssistantMessageId) && canShowFollowUps,
                            isFinalAnswer = item.message.role == MessageRole.ASSISTANT &&
                                (item.message.timestamp < lastUserTimestamp || (!isRunning && streamingText.isBlank())),
                            onFollowUpClick = { prompt -> viewModel.sendMessage(prompt) },
                            showToolDetails = appSettings.showToolDetails,
                            showStats = appSettings.showStats,
                            classicLook = appSettings.chatClassicLook,
                            planAwaitingId = pendingPlanId,
                            isSpeaking = isSpeaking,
                            activeUtteranceId = activeUtteranceId,
                            onToggleSpeak = { id, text -> viewModel.toggleSpeakMessage(id, text) },
                            onApprovePlan = { viewModel.resolvePlan(true) },
                            onRejectPlan = { viewModel.resolvePlan(false) },
                            onEditMessage = { inputState.setText(it) },
                            onRetryMessage = {
                                viewModel.retryFromUserMessage(
                                    it,
                                    forceSearch = inputState.webSearch,
                                    forceThinking = if (effortState.isSupported) false else inputState.think
                                )
                            },
                            onUndoTrash = { viewModel.restoreFromTrash(it) },
                            onOpenPreview = onOpenPreview,
                            onOpenSources = onOpenSources,
                            onAction = { action ->
                                when (action) {
                                    MessageAction.OPEN_SETTINGS -> onOpenSettings()
                                    MessageAction.OPEN_MODELS -> onOpenModelPicker()
                                    MessageAction.GRANT_STORAGE -> onOpenStorageSettings()
                                    MessageAction.EXECUTE_DRY_RUN -> viewModel.confirmDryRun()
                                    MessageAction.TEST_CONNECTION -> {
                                        onOpenConnectionCheck()
                                        viewModel.testConnection()
                                    }
                                }
                            }
                        )

                        is ChatListItem.TaskActivity -> TaskActivityCard(
                            messages = item.messages,
                            showDetails = appSettings.showToolDetails,
                            showStats = appSettings.showStats,
                            classicLook = appSettings.chatClassicLook,
                            planAwaitingId = pendingPlanId,
                            isRunning = isRunning,
                            isActiveTurn = isRunning && (
                                item.turnId == lastUserMessageId ||
                                    (lastUserMessageId == null && item === chatItems.lastOrNull())
                                ),
                            isStreamingAnswer = hasStreaming,
                            onUndoTrash = { viewModel.restoreFromTrash(it) },
                            onRollbackTurn = { viewModel.rollbackTurnOperations(it) },
                            onOpenPreview = onOpenPreview,
                            onOpenSources = onOpenSources,
                            onOpenChanges = onOpenChanges,
                            onOpenFileInCode = onOpenFileInCode,
                            onApprovePlan = { viewModel.resolvePlan(true) },
                            onRejectPlan = { viewModel.resolvePlan(false) }
                        )
                    }
                }
            }

            if (streamingText.isNotBlank()) {
                item(key = "streaming") {
                    StreamingBubble(
                        text = streamingText,
                        classicLook = appSettings.chatClassicLook
                    )
                }
            }

            item(key = "bottom_anchor") {
                Spacer(modifier = Modifier.height(1.dp))
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = !stickToBottom && chatItems.isNotEmpty() && !appSettings.chatClassicLook,
            enter = MotionTokens.floatingRevealEnter(),
            exit = MotionTokens.floatingRevealExit(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 8.dp, bottom = 8.dp)
        ) {
            ScrollToBottomButton(onClick = onScrollToBottom)
        }
    }
}
