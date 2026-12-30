package com.runner.ide.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.withContext
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.FileChange
import com.runner.ide.data.ReasoningEffortPolicy
import com.runner.ide.data.WebSource
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.commands.CommandStatusInfo
import com.runner.ide.ui.commands.CommandToolsInfo
import com.runner.ide.ui.commands.SlashCommand
import com.runner.ide.ui.commands.SlashCommandAgentRequest
import com.runner.ide.ui.commands.SlashCommandRequests
import com.runner.ide.ui.commands.SlashCommands
import com.runner.ide.ui.commands.toSlashCommand
import com.runner.ide.util.CrashReportManager
import com.runner.ide.ui.components.AudioPreviewPlayer
import com.runner.ide.ui.components.effortTintColor
import com.runner.ide.ui.components.WebPreviewSource
import com.runner.ide.ui.components.attachmentTypeName
import com.runner.ide.ui.components.findWebPreviewInMarkdown
import com.runner.ide.ui.components.findWebPreviewInToolCall
import com.runner.ide.ui.components.rememberChatInputState
import com.runner.ide.ui.components.TerminalAmbientBackground
import com.runner.ide.ui.theme.MotionTokens
import com.runner.ide.ui.theme.accessibleMinHeight
import com.runner.ide.ui.theme.accessibleTouchSize
import com.runner.ide.ui.theme.bounceClick
import com.runner.ide.ui.theme.bounceOnPress
import com.runner.ide.ui.theme.scrollToItemRespectingMotion


@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    viewModel: MainViewModel,
    onOpenDrawer: () -> Unit,
    onOpenIde: () -> Unit = {},
    onOpenFileInCode: (String) -> Unit = {},
    showModeSwitcher: Boolean = false,
    onOpenSettings: () -> Unit,
    onOpenStorageSettings: () -> Unit
) {
    val messages by viewModel.messages.collectAsState()
    val streamingText by viewModel.streamingText.collectAsState()
    val streamingReasoning by viewModel.streamingReasoning.collectAsState()
    val streamStartedAt by viewModel.streamStartedAt.collectAsState()
    val isRunning by viewModel.isRunning.collectAsState()
    val hasStreaming = streamingText.isNotBlank()
    val chatItems = remember(messages, isRunning, hasStreaming) {
        groupChatItems(
            messages,
            activeTurn = isRunning || hasStreaming
        )
    }
    val currentStatus by viewModel.currentStatus.collectAsState()
    val provider by viewModel.activeProvider.collectAsState()
    val providers by viewModel.providers.collectAsState()
    val activeProviderId by viewModel.activeProviderId.collectAsState()
    val modelsLoadingFor by viewModel.modelsLoadingFor.collectAsState()
    val pendingConfirmation by viewModel.pendingConfirmation.collectAsState()
    // Тап мимо шторки или «назад» сворачивает подтверждение в компактную
    // плашку, а не отклоняет операцию. Новый запрос снова раскрывает шторку.
    var confirmationCollapsed by remember(pendingConfirmation?.id) {
        mutableStateOf(false)
    }
    val pendingPlan by viewModel.pendingPlan.collectAsState()
    val connectionState by viewModel.connectionTestState.collectAsState()
    val hasStoragePermission by viewModel.hasStoragePermission.collectAsState()
    val appSettings by viewModel.settings.collectAsState()
    val currentSessionId by viewModel.currentSessionId.collectAsState()
    val currentSessionTitle by viewModel.currentSessionTitle.collectAsState()
    val customCommands by viewModel.customCommands.collectAsState()
    val skills by viewModel.skills.collectAsState()
    val pendingAskUser by viewModel.pendingAskUser.collectAsState()
    val interruptedRun by viewModel.interruptedRun.collectAsState()
    val pendingRollbackConfirmation by viewModel.pendingRollbackConfirmation.collectAsState()
    val pendingSharedDraft by viewModel.pendingSharedDraft.collectAsState()
    val isListening by viewModel.isListening.collectAsState()
    val rmsLevel by viewModel.rmsLevel.collectAsState()
    val isSpeaking by viewModel.isSpeaking.collectAsState()
    val activeUtteranceId by viewModel.activeUtteranceId.collectAsState()
    val context = LocalContext.current
    // Журнал нужен в шапке: кнопка «Отменить последнее» показывает самую свежую
    // обратимую операцию, и она же — самая заметная.
    val trashState by viewModel.trashState.collectAsState()
    val lastUndoable = trashState.entries.firstOrNull()
    var undoCandidate by remember { mutableStateOf<TrashStore.TrashEntry?>(null) }

    val inputState = rememberChatInputState()
    val allCommands = remember(customCommands, skills) {
        // Своя команда и скилл не должны перекрывать встроенную команду.
        val reserved = SlashCommands.all
            .flatMap { listOf(it.name) + it.aliases }
            .toSet()
        val customSlash = customCommands
            .filter { it.name.lowercase() !in reserved }
            .map { it.toSlashCommand() }
        val occupied = reserved + customSlash.map { it.name.lowercase() }
        val skillSlash = SlashCommands.fromSkills(skills, occupied)
        SlashCommands.all + customSlash + skillSlash
    }
    LaunchedEffect(pendingSharedDraft) {
        val draft = viewModel.consumeSharedDraft()
        if (!draft.isNullOrBlank()) {
            val existing = inputState.text.trim()
            inputState.setText(if (existing.isEmpty()) draft else "$existing\n\n$draft")
        }
    }
    var showModelPicker by remember { mutableStateOf(false) }
    var showFolderSheet by remember { mutableStateOf(false) }
    var showUsageSheet by remember { mutableStateOf(false) }
    val contextChars by viewModel.contextChars.collectAsState()
    val listState = rememberLazyListState()

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            viewModel.checkAllPermissions()
            viewModel.startVoiceInput(
                onPartialResult = { partial -> inputState.setText(partial) },
                onFinalResult = { final -> inputState.setText(final) },
                onError = { error -> Toast.makeText(context, error, Toast.LENGTH_SHORT).show() }
            )
        } else {
            Toast.makeText(context, "Для голосового ввода нужен доступ к микрофону", Toast.LENGTH_SHORT).show()
        }
    }

    // Живое превью HTML/SVG: источник появляется из ответа модели или из write_file
    var previewSource by remember { mutableStateOf<WebPreviewSource?>(null) }
    // Шторка источников веб-поиска: null — закрыта.
    var sourcesSheet by remember { mutableStateOf<List<WebSource>?>(null) }
    // Шторка файловых изменений с диффами.
    var changesSheet by remember { mutableStateOf<List<FileChange>?>(null) }
    var showCommandHelp by remember { mutableStateOf(false) }
    var statusSheet by remember { mutableStateOf<CommandStatusInfo?>(null) }
    var toolsSheet by remember { mutableStateOf<CommandToolsInfo?>(null) }
    var showConnectionCheck by remember { mutableStateOf(false) }
    var showInputEffortMenu by remember { mutableStateOf(false) }
    val effortState = remember(provider, appSettings.reasoningEffort) {
        ReasoningEffortPolicy.resolve(
            provider = provider,
            savedEffort = appSettings.reasoningEffort
        )
    }

    val isEmptyChat = messages.none { it.role != MessageRole.SYSTEM_INFO }
    val scope = rememberCoroutineScope()

    fun buildStatusInfo(): CommandStatusInfo {
        val modelId = provider?.activeModel.orEmpty()
        val modelLabel = provider?.models
            ?.firstOrNull { it.id == modelId }
            ?.label
            ?.takeIf { it.isNotBlank() }
        val modes = buildList {
            if (appSettings.readOnlyMode) add("Только чтение")
            if (appSettings.dryRunFirst) add("Сухой прогон")
            if (inputState.webSearch) add("Поиск")
            if (effortState.isSupported) {
                effortState.activeEffort?.takeIf { it.isActive }?.let {
                    add("Думать (${it.shortLabel})")
                }
            } else if (inputState.think) {
                add("Думать")
            }
        }.ifEmpty { listOf("Обычный") }.joinToString(", ")
        val lastStats = messages.lastOrNull {
            it.role == MessageRole.ASSISTANT &&
                    ((it.promptTokens ?: 0) > 0 || (it.completionTokens ?: 0) > 0)
        }
        val tools = viewModel.currentToolSummaries()
        return CommandStatusInfo(
            sessionTitle = currentSessionTitle.ifBlank { "Новый чат" },
            providerName = provider?.name?.takeIf { it.isNotBlank() } ?: "не выбран",
            modelName = modelLabel ?: modelId.ifBlank { "не выбрана" },
            modes = modes,
            workingDir = appSettings.defaultWorkingDir.ifBlank { "не задана" },
            contextChars = viewModel.currentContextChars(),
            contextBudgetChars = appSettings.contextBudgetChars,
            activeTools = tools.size,
            totalTools = viewModel.availableToolCount(),
            promptTokens = lastStats?.promptTokens?.takeIf { it > 0 },
            completionTokens = lastStats?.completionTokens?.takeIf { it > 0 }
        )
    }

    fun buildToolsInfo(): CommandToolsInfo {
        val tools = viewModel.currentToolSummaries()
        return CommandToolsInfo(
            tools = tools,
            total = viewModel.availableToolCount()
        )
    }

    fun sendAgentRequest(request: SlashCommandAgentRequest) {
        viewModel.sendMessage(
            prompt = request.prompt,
            images = inputState.selectedImages,
            forceSearch = request.forceSearch || inputState.webSearch,
            forceThinking = if (effortState.isSupported) false else inputState.think,
            forcePlan = request.forcePlan,
            files = inputState.selectedFiles
        )
        // Вложения уже ушли в запрос, в поле им делать нечего.
        inputState.clear()
    }

    fun shareMarkdown(markdown: String) = shareChatMarkdownFile(context, currentSessionTitle, markdown)

    /**
     * Локальные команды не уходят в модель: они меняют состояние приложения
     * и показывают короткий результат тостом. Неизвестный слэш сюда не
     * попадает, его отправляет обычный путь сообщения.
     */
    fun runSlashCommand(command: SlashCommand, args: String): Boolean {
        if (isRunning && !command.availableWhileRunning) {
            Toast.makeText(
                context,
                "Дождитесь завершения задачи или нажмите /stop",
                Toast.LENGTH_SHORT
            ).show()
            return true
        }

        return when (command.name) {
            "help" -> {
                showCommandHelp = true
                true
            }
            "new" -> {
                if (messages.none { it.role != MessageRole.SYSTEM_INFO }) {
                    Toast.makeText(context, "Текущий чат уже пуст", Toast.LENGTH_SHORT).show()
                } else {
                    // Новый чат не должен тянуть за собой вложения из старого.
                    inputState.clear()
                    viewModel.startNewChat()
                }
                true
            }
            "incognito" -> {
                inputState.clear()
                viewModel.startIncognitoChat()
                true
            }
            "plan", "search" -> {
                val request = SlashCommandRequests.from(command, args)
                if (request == null) {
                    val usage = buildString {
                        append(command.invocation)
                        command.argsHint?.takeIf { it.isNotBlank() }?.let {
                            append(' ').append(it)
                        }
                    }
                    Toast.makeText(
                        context,
                        "Использование: $usage",
                        Toast.LENGTH_SHORT
                    ).show()
                    false
                } else {
                    sendAgentRequest(request)
                    true
                }
            }
            "ide" -> {
                onOpenIde()
                true
            }
            "sessions" -> {
                onOpenDrawer()
                true
            }
            "compact" -> {
                viewModel.compactContext(args)
                true
            }
            "export" -> {
                val markdown = viewModel.buildChatMarkdown()
                if (markdown.isBlank()) {
                    Toast.makeText(context, "В чате пока нечего экспортировать", Toast.LENGTH_SHORT).show()
                    false
                } else {
                    shareMarkdown(markdown)
                    true
                }
            }
            "diff" -> {
                val changes = messages.flatMap { it.fileChanges }
                if (changes.isEmpty()) {
                    Toast.makeText(context, "В этом чате не было изменений файлов", Toast.LENGTH_SHORT).show()
                    false
                } else {
                    changesSheet = changes
                    true
                }
            }
            "fork" -> {
                viewModel.forkCurrentChat()
                true
            }
            "init" -> {
                when {
                    appSettings.defaultWorkingDir.isBlank() -> {
                        Toast.makeText(
                            context,
                            "Сначала выбери рабочую папку проекта",
                            Toast.LENGTH_SHORT
                        ).show()
                        false
                    }
                    appSettings.readOnlyMode -> {
                        Toast.makeText(context, "Режим только чтения включён", Toast.LENGTH_SHORT).show()
                        false
                    }
                    else -> {
                        viewModel.createProjectInstructions()
                        true
                    }
                }
            }
            "status" -> {
                statusSheet = buildStatusInfo()
                true
            }
            "tools" -> {
                toolsSheet = buildToolsInfo()
                true
            }
            "rename" -> {
                val cleanArgs = args.trim()
                val sessionId = currentSessionId
                when {
                    cleanArgs.isEmpty() -> {
                        Toast.makeText(
                            context,
                            "Использование: /rename новое имя",
                            Toast.LENGTH_SHORT
                        ).show()
                        false
                    }
                    sessionId == null -> {
                        Toast.makeText(context, "Нет активного чата", Toast.LENGTH_SHORT).show()
                        true
                    }
                    else -> {
                        viewModel.renameSession(sessionId, cleanArgs)
                        Toast.makeText(context, "Чат переименован", Toast.LENGTH_SHORT).show()
                        true
                    }
                }
            }
            "model" -> {
                if (pendingConfirmation != null || pendingPlan != null) {
                    Toast.makeText(
                        context,
                        "Сначала ответь на план или подтверждение",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    showModelPicker = true
                }
                true
            }
            "readonly" -> {
                val enabled = !appSettings.readOnlyMode
                viewModel.updateAppSettings { copy(readOnlyMode = enabled) }
                Toast.makeText(
                    context,
                    if (enabled) "Только чтение включено" else "Только чтение выключено",
                    Toast.LENGTH_SHORT
                ).show()
                true
            }
            "dryrun" -> {
                val enabled = !appSettings.dryRunFirst
                viewModel.updateAppSettings { copy(dryRunFirst = enabled) }
                Toast.makeText(
                    context,
                    if (enabled) "Сухой прогон включён" else "Сухой прогон выключен",
                    Toast.LENGTH_SHORT
                ).show()
                true
            }
            "think" -> {
                inputState.think = !inputState.think
                Toast.makeText(
                    context,
                    if (inputState.think) "Думать включено" else "Думать выключено",
                    Toast.LENGTH_SHORT
                ).show()
                true
            }
            "stop" -> {
                if (isRunning) {
                    viewModel.stopGeneration()
                } else {
                    Toast.makeText(context, "Сейчас нечего останавливать", Toast.LENGTH_SHORT).show()
                }
                true
            }
            "undo" -> {
                val entry = lastUndoable
                if (entry == null) {
                    Toast.makeText(context, "Нечего отменять", Toast.LENGTH_SHORT).show()
                    false
                } else {
                    undoCandidate = entry
                    true
                }
            }
            else -> {
                val request = SlashCommandRequests.from(command, args)
                if (request == null) {
                    false
                } else {
                    sendAgentRequest(request)
                    true
                }
            }
        }
    }

    var wasRunningForChime by remember { mutableStateOf(false) }
    LaunchedEffect(isRunning) {
        if (wasRunningForChime && !isRunning && appSettings.completionSoundEnabled) {
            runCatching {
                val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 35)
                tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 90)
                kotlinx.coroutines.delay(140)
                tg.release()
            }
        }
        wasRunningForChime = isRunning
    }

    // Плеер и синтез речи глушим при уходе с экрана:
    // иначе они продолжат звучать поверх других экранов
    DisposableEffect(Unit) {
        onDispose {
            AudioPreviewPlayer.stop()
            viewModel.stopSpeaking()
            viewModel.stopVoiceInput()
        }
    }

    // Лента не должна выдёргивать пользователя наверх, если он читает
    // историю. Держим низ только когда он и так был внизу.
    var stickToBottom by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        var previousIndex = -1
        var previousOffset = -1
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset
            )
        }.collect { (scrolling, index, offset) ->
            if (scrolling) {
                // Пользователь ушёл вверх: больше не тащим его вниз.
                val movedBack = index < previousIndex ||
                        (index == previousIndex && offset < previousOffset)
                if (movedBack) stickToBottom = false
            }
            previousIndex = index
            previousOffset = offset
            val info = listState.layoutInfo
            val lastVisibleInfo = info.visibleItemsInfo.lastOrNull()
            val atBottom = info.totalItemsCount > 0 && lastVisibleInfo != null && (
                lastVisibleInfo.index >= info.totalItemsCount - 1 ||
                    (lastVisibleInfo.index == info.totalItemsCount - 2 &&
                        lastVisibleInfo.offset + lastVisibleInfo.size <= info.viewportEndOffset + 48)
            )
            if (!scrolling && atBottom) stickToBottom = true
        }
    }
    val bottomAnchorIndex = chatItems.size + (if (hasStreaming) 1 else 0)
    LaunchedEffect(chatItems.size, hasStreaming) {
        if (stickToBottom && (chatItems.isNotEmpty() || hasStreaming)) {
            listState.scrollToItem(bottomAnchorIndex)
        }
    }
    // Стрим растёт каждые 50 мс. Скроллим к нижнему якорю, чтобы длинный
    // ответ держался у нижней границы экрана, а не прыгал к своему началу.
    LaunchedEffect(streamingText.length) {
        if (stickToBottom && streamingText.isNotEmpty() && (chatItems.isNotEmpty() || hasStreaming)) {
            listState.scrollToItem(bottomAnchorIndex)
        }
    }

    ChatModalSheetsHost(
        viewModel = viewModel,
        providers = providers,
        activeProviderId = activeProviderId,
        provider = provider,
        modelsLoadingFor = modelsLoadingFor,
        appSettings = appSettings,
        connectionState = connectionState,
        allCommands = allCommands,
        inputState = inputState,
        pendingConfirmation = pendingConfirmation,
        confirmationCollapsed = confirmationCollapsed,
        onCollapseConfirmation = { confirmationCollapsed = true },
        showModelPicker = showModelPicker,
        onDismissModelPicker = { showModelPicker = false },
        showFolderSheet = showFolderSheet,
        onDismissFolderSheet = { showFolderSheet = false },
        previewSource = previewSource,
        onDismissPreview = { previewSource = null },
        sourcesSheet = sourcesSheet,
        onDismissSources = { sourcesSheet = null },
        changesSheet = changesSheet,
        onDismissChanges = { changesSheet = null },
        showCommandHelp = showCommandHelp,
        onDismissCommandHelp = { showCommandHelp = false },
        statusSheet = statusSheet,
        onDismissStatus = { statusSheet = null },
        toolsSheet = toolsSheet,
        onDismissTools = { toolsSheet = null },
        showConnectionCheck = showConnectionCheck,
        onDismissConnectionCheck = { showConnectionCheck = false },
        undoCandidate = undoCandidate,
        onDismissUndo = { undoCandidate = null },
        showUsageSheet = showUsageSheet,
        onDismissUsageSheet = { showUsageSheet = false },
        onOpenSettings = onOpenSettings,
        onOpenStorageSettings = onOpenStorageSettings,
        onOpenFileInCode = onOpenFileInCode
    )

    pendingRollbackConfirmation?.let { pending ->
        RollbackConflictDialog(
            confirmation = pending,
            onConfirm = { viewModel.confirmPendingRollback() },
            onDismiss = { viewModel.dismissPendingRollback() }
        )
    }

    Scaffold(
        topBar = {
            ChatTopBar(
                provider = provider,
                modelsLoadingFor = modelsLoadingFor,
                effortState = effortState,
                showModeSwitcher = showModeSwitcher,
                readOnlyMode = appSettings.readOnlyMode,
                contextChars = contextChars,
                contextBudgetChars = appSettings.contextBudgetChars,
                compressionThresholdPercent = appSettings.contextCompressionThresholdPercent,
                lastUndoable = lastUndoable,
                onOpenDrawer = onOpenDrawer,
                onSelectEffort = { viewModel.setReasoningEffort(it) },
                onOpenModelPicker = { showModelPicker = true },
                onOpenIde = onOpenIde,
                onOpenUsageSheet = {
                    viewModel.refreshContextChars()
                    showUsageSheet = true
                },
                onRequestUndo = { undoCandidate = it }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize()) {
            if (appSettings.terminalAmbientEnabled && isEmptyChat) {
                TerminalAmbientBackground(
                    enabled = true,
                    isLiveMode = false,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .consumeWindowInsets(paddingValues)
                    .imePadding()
            ) {
                AnimatedContent(
                    targetState = isEmptyChat,
                    transitionSpec = { MotionTokens.contentSwapTransition() },
                    modifier = Modifier.weight(1f),
                    label = "chat_empty_vs_feed"
                ) { empty ->
                if (empty) {
                    if (appSettings.chatClassicLook) {
                        ClassicEmptyChatState(
                            settings = appSettings,
                            sessionId = currentSessionId,
                            onSuggestion = { inputState.setText(it) },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        EmptyChatState(
                            settings = appSettings,
                            onSuggestion = { inputState.setText(it) },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    CompositionLocalProvider(
                        LocalDensity provides Density(
                            LocalDensity.current.density,
                            LocalDensity.current.fontScale * appSettings.textScale
                        )
                    ) {
                        // Серии одинаковых вызовов схлопываем в один аккордеон,
                        // чтобы «Выполняю команду...» не захламляли экран.
                        val lastUserMessageId = remember(messages) { findLastUserMessageId(messages) }
                        val lastUserTimestamp = remember(messages) {
                            messages.lastOrNull { it.role == MessageRole.USER }?.timestamp ?: 0L
                        }
                        val lastAssistantMessageId = remember(messages) {
                            messages.lastOrNull { it.role == MessageRole.ASSISTANT && it.content.isNotBlank() }?.id
                        }
                        val canShowFollowUps = !isRunning && streamingText.isNullOrBlank() &&
                                pendingPlan == null && pendingConfirmation == null &&
                                appSettings.showFollowUpSuggestions
                        ChatMessageFeed(
                            listState = listState,
                            chatItems = chatItems,
                            lastUserMessageId = lastUserMessageId,
                            lastAssistantMessageId = lastAssistantMessageId,
                            lastUserTimestamp = lastUserTimestamp,
                            canShowFollowUps = canShowFollowUps,
                            isRunning = isRunning,
                            streamingText = streamingText,
                            hasStreaming = hasStreaming,
                            stickToBottom = stickToBottom,
                            bottomAnchorIndex = bottomAnchorIndex,
                            appSettings = appSettings,
                            pendingPlanId = pendingPlan?.id,
                            isSpeaking = isSpeaking,
                            activeUtteranceId = activeUtteranceId,
                            inputState = inputState,
                            effortState = effortState,
                            viewModel = viewModel,
                            onOpenSettings = onOpenSettings,
                            onOpenModelPicker = { showModelPicker = true },
                            onOpenStorageSettings = onOpenStorageSettings,
                            onOpenConnectionCheck = { showConnectionCheck = true },
                            onOpenPreview = { previewSource = it },
                            onOpenSources = { sourcesSheet = it },
                            onOpenChanges = { changesSheet = it },
                            onOpenFileInCode = onOpenFileInCode,
                            onScrollToBottom = {
                                stickToBottom = true
                                scope.launch {
                                    listState.scrollToItemRespectingMotion(bottomAnchorIndex)
                                }
                            }
                        )
                    }
                }
                }
            }

            var pendingCrashReport by remember { mutableStateOf(CrashReportManager.hasPendingCrashReport(context)) }
            AnimatedVisibility(
                visible = pendingCrashReport,
                enter = MotionTokens.expandSectionEnter(),
                exit = MotionTokens.expandSectionExit()
            ) {
                CrashReportBanner(
                    onCopy = {
                        val report = CrashReportManager.getPendingCrashReport(context)
                        if (report != null) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Отчёт о сбое Runner", report))
                            Toast.makeText(context, "Отчёт о сбое скопирован в буфер", Toast.LENGTH_SHORT).show()
                        }
                        CrashReportManager.clearPendingCrashReport(context)
                        pendingCrashReport = false
                    },
                    onDismiss = {
                        CrashReportManager.clearPendingCrashReport(context)
                        pendingCrashReport = false
                    }
                )
            }

            AnimatedVisibility(
                visible = !hasStoragePermission,
                enter = MotionTokens.expandSectionEnter(),
                exit = MotionTokens.expandSectionExit()
            ) {
                PermissionBanner(onOpenSettings = onOpenStorageSettings)
            }

            ChatBottomComposerSection(
                viewModel = viewModel,
                appSettings = appSettings,
                chatItems = chatItems,
                isRunning = isRunning,
                streamingText = streamingText,
                streamingReasoning = streamingReasoning,
                currentStatus = currentStatus,
                streamStartedAt = streamStartedAt,
                interruptedRun = interruptedRun,
                pendingAskUser = pendingAskUser,
                pendingConfirmation = pendingConfirmation,
                confirmationCollapsed = confirmationCollapsed,
                onExpandConfirmation = { confirmationCollapsed = false },
                onOpenFolderSheet = { showFolderSheet = true },
                inputState = inputState,
                isListening = isListening,
                rmsLevel = rmsLevel,
                effortState = effortState,
                showInputEffortMenu = showInputEffortMenu,
                onShowInputEffortMenu = { showInputEffortMenu = it },
                allCommands = allCommands,
                onCommand = { command, args -> runSlashCommand(command, args) },
                onRequestMicPermission = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) }
            )
        }
        }
    }
}
