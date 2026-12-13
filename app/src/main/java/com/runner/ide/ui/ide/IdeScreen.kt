package com.runner.ide.ui.ide

import android.util.Log

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.ide.IdeBottomPanel
import com.runner.ide.ide.IdeDeleteConfirmation
import com.runner.ide.ide.IdePendingAiSubmission
import com.runner.ide.ide.IdeQuickOpenItem
import com.runner.ide.ide.IdeTab
import com.runner.ide.ide.IdeViewModel
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.ui.MainViewModel
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.WebPreviewDialog
import com.runner.ide.ui.components.normalizeLocalPreviewUrl
import com.runner.ide.ui.components.WorkspaceFolderSheet
import com.runner.ide.ui.components.WorkspaceModeSwitcher
import com.runner.ide.ui.components.WorkspaceTab
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.util.StoragePathUtils

/**
 * Полноценный экран Runner IDE:
 * - Проводник проекта с Git-веткой, CRUD файлов, корзиной и защитой тяжёлых папок;
 * - Многовкладочный редактор кода с подсветкой синтаксиса, нумерацией строк, Undo/Redo и Find/Replace;
 * - Гибкий встроенный терминал (Авто | sh | Termux) с потоковым выводом и остановкой процесса;
 * - Встроенный AI-ассистент с контекстом открытого файла и автосинхронизацией правок агента.
 */
@Composable
fun IdeScreen(
    mainViewModel: MainViewModel,
    ideViewModel: IdeViewModel,
    onOpenChat: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    showModeSwitcher: Boolean = false,
    isSplitView: Boolean = false
) {
    val context = LocalContext.current
    val ideState by ideViewModel.uiState.collectAsState()
    val appSettings by mainViewModel.settings.collectAsState()
    val hasStoragePermission by mainViewModel.hasStoragePermission.collectAsState()
    val aiMessages by mainViewModel.messages.collectAsState()
    val aiStreamingText by mainViewModel.streamingText.collectAsState()
    val isAiRunning by mainViewModel.isRunning.collectAsState()
    val aiStatus by mainViewModel.currentStatus.collectAsState()
    val activeAiCheckpoint by mainViewModel.activeAiCheckpoint.collectAsState()
    val pendingRollbackConfirmation by mainViewModel.pendingRollbackConfirmation.collectAsState()
    pendingRollbackConfirmation?.let { pending ->
        com.runner.ide.ui.RollbackConflictDialog(
            confirmation = pending,
            onConfirm = { mainViewModel.confirmPendingRollback() },
            onDismiss = { mainViewModel.dismissPendingRollback() }
        )
    }

    var showFolderSheet by remember { mutableStateOf(false) }
    var showLocalhostDialog by remember { mutableStateOf(false) }

    // Синхронизация рабочей папки
    LaunchedEffect(appSettings.defaultWorkingDir) {
        ideViewModel.syncWorkspace(appSettings.defaultWorkingDir)
    }

    // Когда AI-агент заканчивает работу, обновляем дерево файлов и чистые вкладки
    var wasAiRunning by remember { mutableStateOf(false) }
    LaunchedEffect(isAiRunning) {
        if (wasAiRunning && !isAiRunning) {
            ideViewModel.reloadCleanTabsFromDisk()
        }
        wasAiRunning = isAiRunning
    }

    // Короткие статусные уведомления
    LaunchedEffect(ideState.statusMessage) {
        val msg = ideState.statusMessage
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            ideViewModel.clearStatusMessage()
        }
    }

    // Умный BackHandler: сначала закрываем поиск/панель, потом возвращаемся в чат
    BackHandler(enabled = !isSplitView) {
        when {
            ideState.showQuickOpen -> ideViewModel.dismissQuickOpen()
            ideState.showFindInFile -> ideViewModel.toggleFindInFile()
            ideState.activeBottomPanel != IdeBottomPanel.NONE ->
                ideViewModel.selectBottomPanel(ideState.activeBottomPanel)
            else -> onOpenChat()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown &&
                    event.isCtrlPressed &&
                    event.key == Key.P
                ) {
                    ideViewModel.openQuickOpen()
                    true
                } else {
                    false
                }
            }
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Верхняя панель инструментов IDE
        IdeTopToolbar(
            workspaceRoot = ideState.workspaceRoot,
            activeTab = ideState.activeTab,
            showExplorer = ideState.showExplorer,
            dirtyCount = ideState.dirtyTabCount,
            onToggleExplorer = { ideViewModel.toggleExplorer() },
            onOpenWorkspaceSheet = { showFolderSheet = true },
            onOpenQuickOpen = { ideViewModel.openQuickOpen() },
            onOpenLocalhostPreview = { showLocalhostDialog = true },
            onRun = { ideViewModel.runActiveFile(appSettings) },
            onSave = { ideViewModel.saveActiveFile() },
            onUndo = { ideViewModel.undoActiveTab() },
            onToggleFind = { ideViewModel.toggleFindInFile() },
            onOpenChat = onOpenChat,
            onOpenSettings = onOpenSettings,
            showModeSwitcher = showModeSwitcher
        )

        if (!hasStoragePermission) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Нужен доступ ко всем файлам для редактирования проектов",
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        onClick = onOpenStorageSettings,
                        shape = RunnerShapes.small,
                        color = MaterialTheme.colorScheme.error
                    ) {
                        Text(
                            text = "Выдать",
                            fontSize = TypeScale.caption,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )

        // Основная рабочая область (адаптивная: планшет/альбом = split, телефон = переключаемый проводник)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val isWideScreen = maxWidth >= 700.dp
            val dirtyPaths = remember(ideState.openTabs) {
                ideState.openTabs.filter { it.isDirty }.map { it.path }.toSet()
            }

            Row(modifier = Modifier.fillMaxSize()) {
                if (ideState.showExplorer && isWideScreen) {
                    IdeFileExplorer(
                        workspaceRoot = ideState.workspaceRoot,
                        gitBranch = ideState.gitBranch,
                        fileTree = ideState.fileTree,
                        activeTabPath = ideState.activeTabPath,
                        dirtyPaths = dirtyPaths,
                        showHiddenFiles = ideState.showHiddenFiles,
                        onToggleDirectory = { ideViewModel.toggleDirectory(it) },
                        onOpenFile = { ideViewModel.openFile(it, closeExplorerOnMobile = false) },
                        onCreateFile = { parent, name -> ideViewModel.createNewFile(parent, name) },
                        onCreateFolder = { parent, name -> ideViewModel.createNewFolder(parent, name) },
                        onRenameNode = { path, newName -> ideViewModel.renameNode(path, newName) },
                        onRequestDeleteNode = { ideViewModel.requestDeleteNode(it) },
                        onAskAiAboutFile = { filePath ->
                            ideViewModel.openFile(filePath, closeExplorerOnMobile = false)
                            ideViewModel.openBottomPanel(IdeBottomPanel.AI_ASSISTANT)
                        },
                        onRefresh = { ideViewModel.refreshTree() },
                        onToggleHidden = { ideViewModel.toggleHiddenFiles() },
                        onChangeWorkspace = { showFolderSheet = true },
                        onOpenQuickOpen = { ideViewModel.openQuickOpen() },
                        modifier = Modifier.width(250.dp)
                    )
                    VerticalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }

                // Область вкладок и редактора
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (ideState.openTabs.isNotEmpty()) {
                        IdeTabStrip(
                            tabs = ideState.openTabs,
                            activePath = ideState.activeTabPath,
                            onSelectTab = { ideViewModel.selectTab(it) },
                            onCloseTab = { ideViewModel.closeTab(it) }
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                        )
                    }

                    val activeTab = ideState.activeTab
                    if (activeTab != null) {
                        IdeCodeEditor(
                            tab = activeTab,
                            fontSizeSp = ideState.editorFontSizeSp,
                            wordWrap = ideState.wordWrap,
                            showLineNumbers = ideState.showLineNumbers,
                            showFindBar = ideState.showFindInFile,
                            findQuery = ideState.findInFileQuery,
                            replaceQuery = ideState.replaceInFileQuery,
                            findMatches = ideState.findMatchRanges,
                            currentMatchIndex = ideState.currentFindMatchIndex,
                            onContentChange = { text, cursor ->
                                ideViewModel.updateActiveContent(text, cursor)
                            },
                            onCursorChange = { cursor ->
                                ideViewModel.updateCursorPosition(cursor)
                            },
                            onFindQueryChange = { ideViewModel.setFindInFileQuery(it) },
                            onReplaceQueryChange = { ideViewModel.setReplaceInFileQuery(it) },
                            onNextMatch = { ideViewModel.nextFindMatch() },
                            onPrevMatch = { ideViewModel.previousFindMatch() },
                            onReplaceAll = { ideViewModel.replaceAllInActiveFile() },
                            onCloseFind = { ideViewModel.toggleFindInFile() },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        IdeEmptyWorkspaceState(
                            workspaceRoot = ideState.workspaceRoot,
                            onOpenExplorer = { ideViewModel.setExplorerVisible(true) },
                            onChooseFolder = { showFolderSheet = true },
                            onOpenTerminal = { ideViewModel.openBottomPanel(IdeBottomPanel.TERMINAL) },
                            onOpenAi = { ideViewModel.openBottomPanel(IdeBottomPanel.AI_ASSISTANT) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // На узких экранах проводник открывается поверх редактора с затемнением
            if (ideState.showExplorer && !isWideScreen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { ideViewModel.setExplorerVisible(false) }
                ) {
                    Surface(
                        tonalElevation = 6.dp,
                        modifier = Modifier
                            .width(275.dp)
                            .fillMaxHeight()
                            .clickable(enabled = false) {}
                    ) {
                        IdeFileExplorer(
                            workspaceRoot = ideState.workspaceRoot,
                            gitBranch = ideState.gitBranch,
                            fileTree = ideState.fileTree,
                            activeTabPath = ideState.activeTabPath,
                            dirtyPaths = dirtyPaths,
                            showHiddenFiles = ideState.showHiddenFiles,
                            onToggleDirectory = { ideViewModel.toggleDirectory(it) },
                            onOpenFile = { ideViewModel.openFile(it, closeExplorerOnMobile = true) },
                            onCreateFile = { parent, name -> ideViewModel.createNewFile(parent, name) },
                            onCreateFolder = { parent, name -> ideViewModel.createNewFolder(parent, name) },
                            onRenameNode = { path, newName -> ideViewModel.renameNode(path, newName) },
                            onRequestDeleteNode = { ideViewModel.requestDeleteNode(it) },
                            onAskAiAboutFile = { filePath ->
                                ideViewModel.openFile(filePath, closeExplorerOnMobile = true)
                                ideViewModel.openBottomPanel(IdeBottomPanel.AI_ASSISTANT)
                            },
                            onRefresh = { ideViewModel.refreshTree() },
                            onToggleHidden = { ideViewModel.toggleHiddenFiles() },
                            onChangeWorkspace = { showFolderSheet = true },
                            onOpenQuickOpen = { ideViewModel.openQuickOpen() }
                        )
                    }
                }
            }
        }

        // Нижняя док-панель (Терминал / AI / Поиск / Diff)
        IdeBottomDock(
            activePanel = ideState.activeBottomPanel,
            terminalMode = ideState.terminalMode,
            terminalEntries = ideState.terminalEntries,
            terminalCwd = ideState.terminalCwd,
            isRunningCommand = ideState.isRunningCommand,
            termuxEnabled = appSettings.termuxEnabled,
            searchQuery = ideState.projectSearchQuery,
            searchResults = ideState.projectSearchResults,
            isSearching = ideState.isSearchingProject,
            openTabs = ideState.openTabs,
            activeTab = ideState.activeTab,
            aiMessages = aiMessages,
            aiStreamingText = aiStreamingText,
            isAiRunning = isAiRunning,
            aiStatus = aiStatus.orEmpty(),
            aiPromptDraft = ideState.aiPromptDraft,
            aiPromptFocusRequestId = ideState.aiPromptFocusRequestId,
            reviewCheckpoint = activeAiCheckpoint,
            lastFailedCommand = ideState.lastFailedTerminalCommand,
            awaitingFixRerun = ideState.awaitingFixRerun,
            onSelectPanel = { ideViewModel.selectBottomPanel(it) },
            onSelectTerminalMode = { ideViewModel.setTerminalMode(it) },
            onRunCommand = { ideViewModel.runTerminalCommand(it, appSettings) },
            onStopCommand = { ideViewModel.stopTerminalCommand() },
            onClearTerminal = { ideViewModel.clearTerminal() },
            onFixErrorInAi = { entry -> ideViewModel.prepareFixErrorInAi(entry) },
            onOpenLocalhostPreview = { url -> ideViewModel.openLocalhostPreview(url) },
            onSearchQueryChange = { ideViewModel.updateProjectSearchQuery(it) },
            onOpenSearchResult = { result ->
                ideViewModel.openFile(result.filePath, targetLine = result.lineNumber, closeExplorerOnMobile = true)
            },
            onSaveTab = { ideViewModel.saveTab(it) },
            onRevertTab = { ideViewModel.revertTab(it) },
            onAiPromptDraftChange = { ideViewModel.updateAiPromptDraft(it) },
            onSendAiPrompt = { prompt, clearDraft ->
                ideViewModel.requestSendAiPrompt(prompt, clearDraftOnSend = clearDraft) { readyPrompt ->
                    mainViewModel.sendMessage(readyPrompt)
                }
            },
            onStopAi = { mainViewModel.stopGeneration() },
            onOpenFullChat = onOpenChat,
            onAcceptAiChanges = {
                mainViewModel.acceptAiCheckpoint()
                ideViewModel.dismissFixRerunBanner()
                ideViewModel.showStatus("Правки AI приняты")
            },
            onRollbackAiChanges = {
                mainViewModel.rollbackAiCheckpoint { outcome ->
                    ideViewModel.reloadTabsAfterRollback(outcome)
                }
            },
            onRerunFailedCommand = {
                ideViewModel.rerunLastFailedCommand(appSettings)
            },
            onDismissRerunBanner = {
                ideViewModel.dismissFixRerunBanner()
            },
            gitStatus = ideState.gitStatus,
            gitBranches = ideState.gitBranches,
            gitDiffText = ideState.gitDiffText,
            gitDiffTitle = ideState.gitDiffTitle,
            isGitBusy = ideState.isGitBusy,
            gitCommitMessage = ideState.gitCommitMessage,
            onRefreshGit = { ideViewModel.refreshGitStatus() },
            onStageGitFile = { filePath -> ideViewModel.stageGitFile(filePath) },
            onUnstageGitFile = { filePath -> ideViewModel.unstageGitFile(filePath) },
            onShowGitDiff = { filePath, staged -> ideViewModel.showGitDiff(filePath, staged) },
            onClearGitDiff = { ideViewModel.clearGitDiff() },
            onGitCommitMessageChange = { ideViewModel.updateGitCommitMessage(it) },
            onCommitGit = { ideViewModel.commitGitChanges() },
            onCheckoutGitBranch = { branch, createNew -> ideViewModel.checkoutGitBranch(branch, createNew) },
            onOpenGitFile = { relPath ->
                val workspaceDir = java.io.File(ideState.workspaceRoot)
                val gitRoot = com.runner.ide.ide.IdeGitManager.findGitRoot(workspaceDir) ?: workspaceDir
                val candidate = java.io.File(gitRoot, relPath)
                val target = if (candidate.exists()) candidate else java.io.File(workspaceDir, relPath)
                ideViewModel.openFile(target.absolutePath, closeExplorerOnMobile = true)
            },
            gitCommits = ideState.gitCommits,
            githubProfile = ideState.githubProfile,
            githubDeviceSession = ideState.githubDeviceSession,
            isGitHubAuthBusy = ideState.isGitHubAuthBusy,
            onStartGitHubLogin = { clientId -> ideViewModel.startGitHubDeviceLogin(clientId) },
            onCancelGitHubLogin = { ideViewModel.cancelGitHubDeviceLogin() },
            onSignOutGitHub = { ideViewModel.signOutGitHub() },
            onApplyGitHubIdentity = { ideViewModel.applyGitHubIdentityToGit() },
            onGitPull = { ideViewModel.gitPull() },
            onGitPush = { ideViewModel.gitPush() },
            onGitClone = { url, folder -> ideViewModel.gitClone(url, folder) },
            onCreatePullRequest = { title, body, base -> ideViewModel.createGitHubPullRequest(title, body, base) },
            artifacts = ideState.artifacts,
            onRefreshArtifacts = { ideViewModel.refreshArtifacts() },
            onOpenArtifact = { item -> ideViewModel.openArtifactPreview(item) }
        )

        // Нижняя строка состояния IDE
        IdeStatusBar(
            activeTab = ideState.activeTab,
            gitBranch = ideState.gitBranch,
            fontSizeSp = ideState.editorFontSizeSp,
            wordWrap = ideState.wordWrap,
            onClickGitBranch = { ideViewModel.selectBottomPanel(IdeBottomPanel.GIT) },
            onDecreaseFont = { ideViewModel.changeFontSize(-1) },
            onIncreaseFont = { ideViewModel.changeFontSize(1) },
            onToggleWrap = { ideViewModel.toggleWordWrap() }
        )
    }

    // Предложение сохранить несохранённые вкладки перед запуском AI-правки
    ideState.pendingAiSubmission?.let { pending ->
        IdeUnsavedTabsBeforeAiDialog(
            submission = pending,
            onSaveAndSend = {
                ideViewModel.confirmPendingAiSubmission(saveFirst = true) { readyPrompt ->
                    mainViewModel.sendMessage(readyPrompt)
                }
            },
            onSendWithoutSaving = {
                ideViewModel.confirmPendingAiSubmission(saveFirst = false) { readyPrompt ->
                    mainViewModel.sendMessage(readyPrompt)
                }
            },
            onDismiss = { ideViewModel.dismissPendingAiSubmission() }
        )
    }

    // Подтверждение удаления (локальная корзина + выбор для тяжёлых папок > 50 МБ)
    ideState.pendingDeleteConfirmation?.let { confirmation ->
        IdeDeleteConfirmationDialog(
            confirmation = confirmation,
            onMoveToTrash = { ideViewModel.confirmDeleteNode(moveToTrash = true) },
            onDeletePermanently = { ideViewModel.confirmDeleteNode(moveToTrash = false) },
            onDismiss = { ideViewModel.dismissDeleteConfirmation() }
        )
    }

    // Шторка выбора рабочей папки (переиспользуем существующий WorkspaceFolderSheet)
    if (showFolderSheet) {
        WorkspaceFolderSheet(
            workingDir = appSettings.defaultWorkingDir,
            autoApprove = appSettings.autoApproveInWorkingDir,
            onWorkingDirChange = { newDir ->
                mainViewModel.updateAppSettings { copy(defaultWorkingDir = newDir) }
                ideViewModel.syncWorkspace(newDir)
            },
            onAutoApproveChange = { enabled ->
                mainViewModel.updateAppSettings { copy(autoApproveInWorkingDir = enabled) }
            },
            onDismiss = { showFolderSheet = false }
        )
    }

    // Быстрый переход к файлу (Ctrl+P)
    if (ideState.showQuickOpen) {
        IdeQuickOpenDialog(
            query = ideState.quickOpenQuery,
            results = ideState.quickOpenResults,
            onQueryChange = { ideViewModel.updateQuickOpenQuery(it) },
            onSelectItem = { ideViewModel.openQuickOpenItem(it) },
            onDismiss = { ideViewModel.dismissQuickOpen() }
        )
    }

    // Диалог открытия локального сервера (http://localhost:... / http://127.0.0.1:...)
    if (showLocalhostDialog) {
        IdeLocalhostPreviewDialog(
            onOpenUrl = { rawUrl ->
                if (ideViewModel.openLocalhostPreview(rawUrl)) {
                    showLocalhostDialog = false
                }
            },
            onDismiss = { showLocalhostDialog = false }
        )
    }

    // Живой предпросмотр HTML/SVG и localhost-серверов с перехватом консоли
    ideState.previewSource?.let { source ->
        WebPreviewDialog(
            source = source,
            codeSnippetProvider = {
                ideState.activeTab?.takeIf { it.loadError == null }?.content
            },
            onSendErrorToAi = { prompt ->
                ideViewModel.prepareFixWebPreviewErrorInAi(prompt)
            },
            onDismiss = { ideViewModel.dismissPreview() }
        )
    }
}

@Composable
private fun IdeLocalhostPreviewDialog(
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("http://localhost:3000") }
    var errorText by remember { mutableStateOf<String?>(null) }
    val quickPorts = remember { listOf("3000", "5173", "8000", "8080") }

    fun submit() {
        val normalized = normalizeLocalPreviewUrl(input)
        if (normalized == null) {
            errorText = "Укажите адрес вида http://localhost:3000 или http://127.0.0.1:8080"
        } else {
            errorText = null
            onOpenUrl(normalized)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Live Web Preview (localhost)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Откройте локальный сервер разработки из Termux (поддерживаются http://localhost:... и http://127.0.0.1:...).",
                    fontSize = TypeScale.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        if (errorText != null) errorText = null
                    },
                    singleLine = true,
                    isError = errorText != null,
                    label = { Text("Локальный URL или порт") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickPorts.forEach { port ->
                        Surface(
                            onClick = {
                                input = "http://localhost:$port"
                                errorText = null
                            },
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = ":$port",
                                fontFamily = RobotoMono,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) {
                Text("Открыть", color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

@Composable
private fun IdeUnsavedTabsBeforeAiDialog(
    submission: IdePendingAiSubmission,
    onSaveAndSend: () -> Unit,
    onSendWithoutSaving: () -> Unit,
    onDismiss: () -> Unit
) {
    val filesList = submission.dirtyTabNames.take(5).joinToString(", ") +
        if (submission.dirtyTabNames.size > 5) " и ещё ${submission.dirtyTabNames.size - 5}" else ""

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Сохранить несохранённые вкладки?") },
        text = {
            Text(
                text = "В редакторе есть несохранённые изменения ($filesList). " +
                    "Рекомендуется сохранить их перед запуском AI-правки, чтобы чекпоинт и правки агента опирались на актуальные файлы на диске.",
                fontSize = TypeScale.body
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onSendWithoutSaving) {
                    Text("Без сохранения")
                }
                TextButton(onClick = onSaveAndSend) {
                    Text("Сохранить и отправить", color = MaterialTheme.colorScheme.primary)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

@Composable
private fun IdeDeleteConfirmationDialog(
    confirmation: IdeDeleteConfirmation,
    onMoveToTrash: () -> Unit,
    onDeletePermanently: () -> Unit,
    onDismiss: () -> Unit
) {
    val node = confirmation.node
    if (confirmation.isHeavyDirectory) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Удалить тяжёлую папку «${node.name}»?") },
            text = {
                Text(
                    text = "Папка занимает более 50 МБ (обнаружено ${IdeWorkspaceManager.formatByteSize(confirmation.sizeBytes)}). " +
                        "Можно переместить её в локальную корзину с возможностью восстановления или удалить с диска навсегда.",
                    fontSize = TypeScale.body
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onMoveToTrash) {
                        Text("В корзину")
                    }
                    TextButton(onClick = onDeletePermanently) {
                        Text("Удалить навсегда", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text("Отмена")
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Переместить «${node.name}» в корзину?") },
            text = {
                Text(
                    text = if (node.isDirectory) {
                        "Папка и всё её содержимое будут перемещены в локальную корзину — их можно будет восстановить."
                    } else {
                        "Файл будет перемещён в локальную корзину — его можно будет восстановить."
                    },
                    fontSize = TypeScale.body
                )
            },
            confirmButton = {
                TextButton(onClick = onMoveToTrash) {
                    Text("В корзину", color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun IdeTopToolbar(
    workspaceRoot: String,
    activeTab: IdeTab?,
    showExplorer: Boolean,
    dirtyCount: Int,
    onToggleExplorer: () -> Unit,
    onOpenWorkspaceSheet: () -> Unit,
    onOpenQuickOpen: () -> Unit,
    onOpenLocalhostPreview: () -> Unit,
    onRun: () -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onToggleFind: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenSettings: () -> Unit,
    showModeSwitcher: Boolean = false
) {
    val canPreview = activeTab != null && IdeWorkspaceManager.isWebPreviewable(activeTab.name)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        IconButton(onClick = onToggleExplorer, modifier = Modifier.size(36.dp)) {
            Icon(
                imageVector = if (showExplorer) RunnerIcons.FolderOpen else RunnerIcons.Folder,
                contentDescription = "Проводник файлов",
                tint = if (showExplorer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(20.dp)
            )
        }

        // Название проекта (клик открывает выбор рабочей папки)
        Column(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpenWorkspaceSheet)
                .padding(horizontal = 4.dp)
        ) {
            Text(
                text = "Runner IDE",
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = StoragePathUtils.getFolderDisplayName(workspaceRoot),
                fontSize = TypeScale.label,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Кнопка быстрого перехода к файлу (Ctrl+P)
        IconButton(onClick = onOpenQuickOpen, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = RunnerIcons.FolderSpecial,
                contentDescription = "Быстрый переход к файлу (Ctrl+P)",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        // Кнопка Live Web Preview для локальных серверов (localhost / 127.0.0.1)
        IconButton(onClick = onOpenLocalhostPreview, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = RunnerIcons.Public,
                contentDescription = "Live Web Preview (localhost)",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }

        // Кнопка запуска файла / превью HTML
        if (activeTab != null && activeTab.loadError == null) {
            IconButton(onClick = onRun, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (canPreview) RunnerIcons.Visibility else RunnerIcons.PlayArrow,
                    contentDescription = if (canPreview) "Предпросмотр" else "Запустить файл",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }

            IconButton(
                enabled = activeTab.canUndo,
                onClick = onUndo,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.Undo,
                    contentDescription = "Отменить",
                    tint = if (activeTab.canUndo) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(onClick = onToggleFind, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = RunnerIcons.Search,
                    contentDescription = "Поиск в файле",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(
                enabled = activeTab.isDirty && !activeTab.isReadOnly,
                onClick = onSave,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.Check,
                    contentDescription = "Сохранить",
                    tint = if (activeTab.isDirty) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    },
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Переключатель «Чат | Код» в компактном (портретном) режиме
        if (showModeSwitcher) {
            WorkspaceModeSwitcher(
                selectedTab = WorkspaceTab.CODE,
                onSelectChat = onOpenChat,
                onSelectCode = {}
            )
        }

        IconButton(onClick = onOpenSettings, modifier = Modifier.size(34.dp)) {
            Icon(
                imageVector = RunnerIcons.Settings,
                contentDescription = "Настройки",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun IdeTabStrip(
    tabs: List<IdeTab>,
    activePath: String?,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tabs.forEach { tab ->
            val selected = tab.path == activePath
            Surface(
                onClick = { onSelectTab(tab.path) },
                shape = RunnerShapes.small,
                color = if (selected) {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                } else {
                    Color.Transparent
                },
                border = if (selected) {
                    BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                } else null
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    FileTypeBadge(fileName = tab.name)
                    Text(
                        text = if (tab.isDirty) "${tab.name} •" else tab.name,
                        fontSize = TypeScale.caption,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1
                    )
                    IconButton(
                        onClick = { onCloseTab(tab.path) },
                        modifier = Modifier.size(18.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Close,
                            contentDescription = "Закрыть вкладку",
                            tint = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IdeEmptyWorkspaceState(
    workspaceRoot: String,
    onOpenExplorer: () -> Unit,
    onChooseFolder: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenAi: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = RunnerIcons.Code,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp)
            )
            Text(
                text = "Runner IDE",
                fontSize = TypeScale.headline,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Проект: ${StoragePathUtils.getFolderDisplayName(workspaceRoot)}",
                fontSize = TypeScale.caption,
                fontFamily = RobotoMono,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickWelcomeChip("Файлы", RunnerIcons.FolderOpen, onOpenExplorer)
                QuickWelcomeChip("Папка", RunnerIcons.Folder, onChooseFolder)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickWelcomeChip("Терминал", RunnerIcons.Terminal, onOpenTerminal)
                QuickWelcomeChip("AI Ассистент", RunnerIcons.SmartToy, onOpenAi)
            }
        }
    }
}

@Composable
private fun QuickWelcomeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RunnerShapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                fontSize = TypeScale.caption,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun IdeStatusBar(
    activeTab: IdeTab?,
    gitBranch: String?,
    fontSizeSp: Int,
    wordWrap: Boolean,
    onClickGitBranch: () -> Unit,
    onDecreaseFont: () -> Unit,
    onIncreaseFont: () -> Unit,
    onToggleWrap: () -> Unit
) {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (!gitBranch.isNullOrBlank()) {
            Text(
                text = "⎇ $gitBranch",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier
                    .clickable(onClick = onClickGitBranch)
                    .padding(horizontal = 3.dp, vertical = 1.dp)
            )
        }

        if (activeTab != null) {
            Text(
                text = "Ln ${activeTab.cursorLine}, Col ${activeTab.cursorColumn}",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = activeTab.language.uppercase(),
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "UTF-8",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
        } else {
            Text(
                text = "Готово",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        Text(
            text = if (wordWrap) "Wrap: ON" else "Wrap: OFF",
            fontFamily = RobotoMono,
            fontSize = 10.sp,
            color = if (wordWrap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier
                .clickable(onClick = onToggleWrap)
                .padding(horizontal = 4.dp, vertical = 1.dp)
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "A−",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clickable(onClick = onDecreaseFont)
                    .padding(horizontal = 3.dp)
            )
            Text(
                text = "${fontSizeSp}sp",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.outline
            )
            Text(
                text = "A+",
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .clickable(onClick = onIncreaseFont)
                    .padding(horizontal = 3.dp)
            )
        }
    }
}


@Composable
private fun IdeQuickOpenDialog(
    query: String,
    results: List<IdeQuickOpenItem>,
    onQueryChange: (String) -> Unit,
    onSelectItem: (IdeQuickOpenItem) -> Unit,
    onDismiss: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (e: Exception) {
            // Поле поиска могло быть закрыто до завершения композиции
            Log.d("IdeScreen", "Не удалось запросить фокус для поля поиска", e)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RunnerShapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 6.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            modifier = Modifier
                .fillMaxWidth()
                .height(420.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        placeholder = { Text("Перейти к файлу (Ctrl+P)...") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                results.firstOrNull()?.let(onSelectItem)
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = RunnerIcons.Close,
                            contentDescription = "Закрыть",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )

                if (results.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (query.isBlank()) "Файлы проекта не найдены" else "Ничего не найдено по запросу «$query»",
                            fontSize = TypeScale.caption,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        items(results, key = { it.filePath }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectItem(item) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FileTypeBadge(fileName = item.fileName)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.fileName,
                                        fontSize = TypeScale.caption,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (item.relativePath != item.fileName) {
                                        Text(
                                            text = item.relativePath,
                                            fontFamily = RobotoMono,
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.outline,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
