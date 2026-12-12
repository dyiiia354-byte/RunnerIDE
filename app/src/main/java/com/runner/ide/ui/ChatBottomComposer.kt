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
import com.runner.ide.ui.components.ChatInputState



@Composable
internal fun ChatBottomComposerSection(
    viewModel: MainViewModel,
    appSettings: AppSettings,
    chatItems: List<ChatListItem>,
    isRunning: Boolean,
    streamingText: String,
    streamingReasoning: String,
    currentStatus: String?,
    streamStartedAt: Long?,
    interruptedRun: com.runner.ide.data.db.ActiveAgentRunEntity?,
    pendingAskUser: AskUserRequest?,
    pendingConfirmation: ConfirmationRequest?,
    confirmationCollapsed: Boolean,
    onExpandConfirmation: () -> Unit,
    onOpenFolderSheet: () -> Unit,
    inputState: ChatInputState,
    isListening: Boolean,
    rmsLevel: Float,
    effortState: ResolvedReasoningEffort,
    showInputEffortMenu: Boolean,
    onShowInputEffortMenu: (Boolean) -> Unit,
    allCommands: List<SlashCommand>,
    onCommand: (SlashCommand, String) -> Boolean,
    onRequestMicPermission: () -> Unit
) {
    val context = LocalContext.current
    val hasActiveToolInFeed = !appSettings.chatClassicLook &&
        (chatItems.lastOrNull { it is ChatListItem.TaskActivity } as? ChatListItem.TaskActivity)
            ?.messages
            ?.any { it.role == MessageRole.TOOL_EXECUTION && it.isRunning } == true
    val showBottomStatus = if (appSettings.chatClassicLook) {
        isRunning
    } else {
        shouldShowBottomStatusIndicator(
            isRunning = isRunning,
            hasActiveToolInFeed = hasActiveToolInFeed,
            streamingText = streamingText
        )
    }
    AnimatedVisibility(
        visible = showBottomStatus,
        enter = MotionTokens.expandSectionEnter(),
        exit = MotionTokens.expandSectionExit()
    ) {
        Column {
            AgentStatusIndicator(
                status = currentStatus,
                startedAt = streamStartedAt
            )
            if (streamingText.isBlank() && streamingReasoning.isNotBlank()) {
                LiveReasoningBlock(
                    reasoning = streamingReasoning,
                    classicLook = appSettings.chatClassicLook
                )
            }
        }
    }

    WorkspaceFolderBar(
        workingDir = appSettings.defaultWorkingDir,
        autoApprove = appSettings.autoApproveInWorkingDir,
        onOpenFolderSheet = onOpenFolderSheet
    )

    interruptedRun?.takeIf { !isRunning }?.let { run ->
        InterruptedTaskBanner(
            run = run,
            onResume = { viewModel.resumeInterruptedRun() },
            onDismiss = { viewModel.dismissInterruptedRun() }
        )
    }

    pendingAskUser?.let { askReq ->
        AskUserCard(
            request = askReq,
            isListening = isListening,
            onVoiceClick = {
                if (isListening) viewModel.stopVoiceInput()
                else viewModel.startVoiceInput(
                    onFinalResult = { recognized ->
                        if (recognized.isNotBlank()) {
                            viewModel.resolveAskUser(recognized, skipped = false)
                        }
                    }
                )
            },
            onAnswer = { ans, skipped ->
                viewModel.resolveAskUser(ans, skipped)
            }
        )
    }

    var lastPendingConfirmation by remember { mutableStateOf(pendingConfirmation) }
    if (pendingConfirmation != null) {
        lastPendingConfirmation = pendingConfirmation
    }
    AnimatedVisibility(
        visible = confirmationCollapsed && pendingConfirmation != null,
        enter = MotionTokens.expandSectionEnter(),
        exit = MotionTokens.expandSectionExit()
    ) {
        lastPendingConfirmation?.let { request ->
            PendingConfirmationBar(
                request = request,
                onExpand = onExpandConfirmation,
                onConfirm = { viewModel.resolveConfirmation(true, null, false) },
                onReject = { viewModel.resolveConfirmation(false) }
            )
        }
    }

    ChatInputBar(
        inputState = inputState,
        isRunning = isRunning,
        isListening = isListening,
        rmsLevel = rmsLevel,
        sendOnEnter = appSettings.sendOnEnter,
        placeholder = "Задать задачу, описать правку кода или сказать голосом…",
        isLiveMode = false,
        onSend = { text, images, files ->
            viewModel.sendMessage(
                text,
                images,
                forceSearch = inputState.webSearch,
                forceThinking = if (effortState.isSupported) false else inputState.think,
                files = files
            )
        },
        onStop = { viewModel.stopGeneration() },
        thinkActiveOverride = if (effortState.isSupported) effortState.showPill else null,
        onToggleThinkOverride = if (effortState.isSupported) {
            {
                when {
                    !effortState.showPill -> viewModel.enableReasoningEffort()
                    effortState.canDisable -> viewModel.setReasoningEffort(ReasoningEffort.NONE)
                    else -> onShowInputEffortMenu(true)
                }
            }
        } else {
            null
        },
        onLongClickThink = if (effortState.isSupported) {
            { onShowInputEffortMenu(true) }
        } else {
            null
        },
        thinkMenu = if (effortState.isSupported) {
            {
                ReasoningEffortMenu(
                    expanded = showInputEffortMenu,
                    supportedEfforts = effortState.supportedEfforts,
                    activeEffort = effortState.activeEffort,
                    isMandatory = effortState.isMandatory,
                    onSelect = { selected ->
                        onShowInputEffortMenu(false)
                        viewModel.setReasoningEffort(selected)
                    },
                    onDismiss = { onShowInputEffortMenu(false) }
                )
            }
        } else {
            null
        },
        commands = allCommands,
        onCommand = onCommand,
        onStartListening = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                viewModel.startVoiceInput(
                    onPartialResult = { partial -> inputState.setText(partial) },
                    onFinalResult = { final -> inputState.setText(final) },
                    onError = { error -> Toast.makeText(context, error, Toast.LENGTH_SHORT).show() }
                )
            } else {
                onRequestMicPermission()
            }
        },
        onStopListening = { viewModel.stopVoiceInput() }
    )
}


internal fun shareChatMarkdownFile(context: Context, sessionTitle: String, markdown: String) {
    val title = sessionTitle.ifBlank { "Чат Runner" }
    val safeName = title
        .replace(Regex("[^\\p{L}\\p{N}_-]+"), "_")
        .trim('_')
        .take(40)
        .ifBlank { "chat" }
    try {
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(exportsDir, "${safeName}_${System.currentTimeMillis()}.md")
        file.writeText(markdown)
        // В кэше держим только свежие выгрузки, чтобы он не рос годами.
        exportsDir.listFiles()
            ?.sortedByDescending { it.lastModified() }
            ?.drop(10)
            ?.forEach { it.delete() }

        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val send = Intent(Intent.ACTION_SEND).apply {
            // text/plain понимают почти все приложения, а расширение .md
            // сохраняет формат файла.
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newUri(context.contentResolver, title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "Экспорт чата")
        if (context !is android.app.Activity) {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    } catch (e: Exception) {
        Toast.makeText(
            context,
            "Не удалось открыть экспорт: ${e.message ?: "нет приложения"}",
            Toast.LENGTH_SHORT
        ).show()
    }
}

/**
 * Умный генератор контекстных подсказок следующих шагов (Smart Follow-up Pills) под финальным ответом ассистента.
 * Анализирует структуру ответа (код, таблицы, пути, ошибки, сравнения) и выдает 2-3 релевантных действия.
 */
object SmartFollowUpGenerator {
    fun generate(content: String): List<String> {
        val trimmed = content.trim()
        if (trimmed.length < 15) return emptyList()

        val suggestions = mutableListOf<String>()

        val hasCode = trimmed.contains("```")
        val hasTable = trimmed.contains("|") && trimmed.contains("---")
        val hasPaths = trimmed.contains("/storage/") || trimmed.contains("/sdcard/") ||
            Regex("""\.(kt|py|sh|json|txt|md|zip|tar|apk|png|jpg)\b""").containsMatchIn(trimmed)
        val lastLines = trimmed.lines().takeLast(3).map { it.trim() }
        val endsWithQuestion = lastLines.any { it.endsWith("?") }
        val hasError = trimmed.contains("ошибк", ignoreCase = true) ||
            trimmed.contains("error", ignoreCase = true) ||
            trimmed.contains("exception", ignoreCase = true) ||
            trimmed.contains("failed", ignoreCase = true) ||
            trimmed.contains("исправ", ignoreCase = true)
        val isComparison = trimmed.contains("сравнен", ignoreCase = true) ||
            trimmed.contains("преимуществ", ignoreCase = true) ||
            trimmed.contains("отличи", ignoreCase = true) ||
            trimmed.contains("vs", ignoreCase = true)
        val isGuide = trimmed.contains("шаг 1", ignoreCase = true) ||
            trimmed.contains("инструкци", ignoreCase = true) ||
            Regex("""^\d+\.\s+""", RegexOption.MULTILINE).containsMatchIn(trimmed)

        when {
            hasCode -> {
                suggestions.add("Объяснить код пошагово")
                suggestions.add("Оптимизировать код")
                suggestions.add("Добавить обработку ошибок")
            }
            hasTable -> {
                suggestions.add("Сравнить подробнее")
                suggestions.add("Какой вариант лучше?")
                suggestions.add("Сохранить в файл")
            }
            hasError -> {
                suggestions.add("Как это исправить?")
                suggestions.add("Показать рабочий пример")
                suggestions.add("В чём причина ошибки?")
            }
            hasPaths -> {
                suggestions.add("Показать подробности о файлах")
                suggestions.add("Что ещё здесь можно сделать?")
                suggestions.add("Сохранить результат")
            }
            isComparison -> {
                suggestions.add("Какой вариант выбрать?")
                suggestions.add("Сравнить по скорости и ресурсам")
                suggestions.add("Показать пример использования")
            }
            isGuide -> {
                suggestions.add("Что делать дальше?")
                suggestions.add("Показать пример реализации")
                suggestions.add("Какие могут быть сложности?")
            }
            endsWithQuestion -> {
                suggestions.add("Да, продолжи")
                suggestions.add("Расскажи подробнее")
                suggestions.add("Предложи другой вариант")
            }
        }

        return suggestions.distinct().take(3)
    }
}

@Composable
internal fun SmartFollowUpRow(
    suggestions: List<String>,
    onSelect: (String) -> Unit
) {
    if (suggestions.isEmpty()) return

    val haptic = LocalHapticFeedback.current

    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(suggestions) { suggestion ->
            Surface(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelect(suggestion)
                },
                shape = RunnerShapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.35f),
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            ) {
                Text(
                    text = suggestion,
                    fontSize = TypeScale.caption,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}
