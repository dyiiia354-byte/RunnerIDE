package com.runner.ide.ui.ide

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.runner.ide.ide.IdeBottomPanel
import com.runner.ide.ide.IdeViewModel
import com.runner.ide.ui.MainViewModel
import com.runner.ide.ui.components.WebPreviewDialog
import com.runner.ide.ui.components.WorkspaceFolderSheet
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.TypeScale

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
            if (ideState.activeBottomPanel == IdeBottomPanel.GIT) {
                ideViewModel.refreshGitStatus()
            } else if (ideState.activeBottomPanel == IdeBottomPanel.ARTIFACTS) {
                ideViewModel.refreshArtifacts()
            }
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
    val screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    BackHandler(enabled = !isSplitView) {
        when {
            ideState.showQuickOpen -> ideViewModel.dismissQuickOpen()
            ideState.showFindInFile -> ideViewModel.toggleFindInFile()
            ideState.showExplorer && screenWidthDp < 700 -> ideViewModel.setExplorerVisible(false)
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
                if (event.type == KeyEventType.KeyDown && event.isCtrlPressed) {
                    when (event.key) {
                        Key.P -> {
                            ideViewModel.openQuickOpen()
                            true
                        }
                        Key.S -> {
                            ideViewModel.saveActiveFile()
                            true
                        }
                        Key.Y -> {
                            ideViewModel.redoActiveTab()
                            true
                        }
                        Key.F -> {
                            if (ideState.activeTab != null) {
                                ideViewModel.toggleFindInFile()
                                true
                            } else false
                        }
                        else -> false
                    }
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
            showLineNumbers = ideState.showLineNumbers,
            onToggleExplorer = { ideViewModel.toggleExplorer() },
            onOpenWorkspaceSheet = { showFolderSheet = true },
            onOpenQuickOpen = { ideViewModel.openQuickOpen() },
            onOpenLocalhostPreview = { showLocalhostDialog = true },
            onRun = { ideViewModel.runActiveFile(appSettings) },
            onSave = { ideViewModel.saveActiveFile() },
            onUndo = { ideViewModel.undoActiveTab() },
            onRedo = { ideViewModel.redoActiveTab() },
            onToggleFind = { ideViewModel.toggleFindInFile() },
            onToggleLineNumbers = { ideViewModel.toggleLineNumbers() },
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
                            onCloseTab = { ideViewModel.requestCloseTab(it) }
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
                ideViewModel.openGitRelativeFile(relPath, closeExplorerOnMobile = true)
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

    // Подтверждение закрытия вкладки с несохранёнными правками
    ideState.pendingCloseDirtyTabPath?.let { dirtyPath ->
        val dirtyTab = ideState.openTabs.firstOrNull { it.path == dirtyPath }
        if (dirtyTab != null) {
            AlertDialog(
                onDismissRequest = { ideViewModel.dismissCloseDirtyTab() },
                title = { Text("Несохранённые изменения") },
                text = {
                    Text("Сохранить изменения в «${dirtyTab.name}» перед закрытием вкладки?")
                },
                confirmButton = {
                    TextButton(onClick = { ideViewModel.confirmCloseDirtyTab(saveFirst = true) }) {
                        Text("Сохранить")
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { ideViewModel.dismissCloseDirtyTab() }) {
                            Text("Отмена")
                        }
                        TextButton(onClick = { ideViewModel.confirmCloseDirtyTab(saveFirst = false) }) {
                            Text("Не сохранять", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            )
        }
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
