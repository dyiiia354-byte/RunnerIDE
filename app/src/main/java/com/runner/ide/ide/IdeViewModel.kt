package com.runner.ide.ide

import android.app.Application
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.runner.ide.data.AppSettings
import com.runner.ide.data.GitHubAuthManager
import com.runner.ide.tools.ShellLog
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.components.WebPreviewSource
import com.runner.ide.ui.components.normalizeLocalPreviewUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * ViewModel экрана Runner IDE.
 *
 * Управляет деревом файлов, открытыми вкладками с Undo/Redo, глобальным и локальным поиском,
 * корзиной и трекингом изменений, гибким встроенным терминалом (Авто | sh | Termux с
 * потоковым выводом и остановкой процесса) и предпросмотром HTML/SVG.
 */
class IdeViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(IdeUiState())
    val uiState: StateFlow<IdeUiState> = _uiState.asStateFlow()

    private val terminalEntryCounter = AtomicLong(1L)
    private val aiFocusCounter = AtomicLong(1L)
    private var searchJob: Job? = null
    private var quickOpenJob: Job? = null
    private var gitJob: Job? = null
    private var githubAuthJob: Job? = null
    private var commandJob: Job? = null
    private var deleteMeasureJob: Job? = null

    @Volatile
    private var activeProcess: Process? = null
    private val stopRequested = AtomicBoolean(false)

    /**
     * Синхронизирует корень рабочей папки IDE с выбранной рабочей папкой приложения.
     */
    fun syncWorkspace(workingDir: String) {
        val resolvedRoot = resolveRootPath(workingDir)
        val currentRoot = _uiState.value.workspaceRoot
        if (resolvedRoot == currentRoot && _uiState.value.fileTree.isNotEmpty()) return

        _uiState.update {
            it.copy(
                workspaceRoot = resolvedRoot,
                terminalCwd = it.terminalCwd.ifBlank { resolvedRoot }
            )
        }
        refreshTree(resolvedRoot)
    }

    fun refreshTree(rootOverride: String? = null) {
        val rootPath = rootOverride ?: _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        viewModelScope.launch {
            val expanded = _uiState.value.expandedDirs
            val showHidden = _uiState.value.showHiddenFiles
            val (nodes, branch) = withContext(Dispatchers.IO) {
                val rootDir = File(rootPath)
                val tree = IdeWorkspaceManager.buildFileTree(
                    root = rootDir,
                    expandedDirs = expanded,
                    showHidden = showHidden
                )
                val gitBranch = IdeWorkspaceManager.detectGitBranch(rootDir)
                tree to gitBranch
            }
            _uiState.update {
                it.copy(
                    workspaceRoot = rootPath,
                    fileTree = nodes,
                    gitBranch = branch,
                    terminalCwd = it.terminalCwd.ifBlank { rootPath }
                )
            }
        }
    }

    /**
     * Перезагружает с диска все открытые вкладки без несохранённых правок
     * (полезно сразу после того, как AI-агент изменил файлы проекта).
     */
    fun reloadCleanTabsFromDisk() {
        val tabs = _uiState.value.openTabs
        if (tabs.isEmpty()) return
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                tabs.mapNotNull { tab ->
                    val file = File(tab.path)
                    if (!file.exists()) {
                        if (tab.isDirty) tab else null
                    } else if (!tab.isDirty) {
                        val reloaded = IdeWorkspaceManager.readFileSafe(file).getOrNull()
                        if (reloaded != null && reloaded != tab.content) {
                            tab.copy(
                                content = reloaded,
                                savedContent = reloaded,
                                loadError = null
                            )
                        } else {
                            tab
                        }
                    } else {
                        tab
                    }
                }
            }
            _uiState.update { state ->
                val activeStillExists = updated.any { it.path == state.activeTabPath }
                state.copy(
                    openTabs = updated,
                    activeTabPath = if (activeStillExists) state.activeTabPath else updated.firstOrNull()?.path
                )
            }
            refreshTree()
        }
    }

    fun toggleDirectory(path: String) {
        _uiState.update { state ->
            val next = if (path in state.expandedDirs) {
                state.expandedDirs - path
            } else {
                state.expandedDirs + path
            }
            state.copy(expandedDirs = next)
        }
        refreshTree()
    }

    fun toggleHiddenFiles() {
        _uiState.update { it.copy(showHiddenFiles = !it.showHiddenFiles) }
        refreshTree()
    }

    fun toggleExplorer() {
        _uiState.update { it.copy(showExplorer = !it.showExplorer) }
    }

    fun setExplorerVisible(visible: Boolean) {
        _uiState.update { it.copy(showExplorer = visible) }
    }

    fun selectBottomPanel(panel: IdeBottomPanel) {
        var openedGit = false
        _uiState.update { state ->
            val next = if (state.activeBottomPanel == panel) IdeBottomPanel.NONE else panel
            openedGit = next == IdeBottomPanel.GIT
            state.copy(activeBottomPanel = next)
        }
        if (openedGit) {
            refreshGitHubProfile()
            refreshGitStatus()
        }
        if (_uiState.value.activeBottomPanel == IdeBottomPanel.ARTIFACTS) {
            refreshArtifacts()
        }
    }

    fun openBottomPanel(panel: IdeBottomPanel) {
        _uiState.update { it.copy(activeBottomPanel = panel) }
        if (panel == IdeBottomPanel.GIT) {
            refreshGitHubProfile()
            refreshGitStatus()
        } else if (panel == IdeBottomPanel.ARTIFACTS) {
            refreshArtifacts()
        }
    }

    fun setTerminalMode(mode: IdeTerminalMode) {
        _uiState.update { it.copy(terminalMode = mode) }
    }

    fun openFile(path: String, targetLine: Int? = null, closeExplorerOnMobile: Boolean = false) {
        val existing = _uiState.value.openTabs.firstOrNull { it.path == path }
        if (existing != null) {
            val nextCursor = if (targetLine != null) {
                IdeWorkspaceManager.lineStartOffset(existing.content, targetLine)
            } else {
                existing.cursorOffset
            }
            val (line, col) = IdeWorkspaceManager.computeLineAndColumn(existing.content, nextCursor)
            _uiState.update { state ->
                state.copy(
                    activeTabPath = path,
                    openTabs = state.openTabs.map {
                        if (it.path == path) it.copy(cursorOffset = nextCursor, cursorLine = line, cursorColumn = col)
                        else it
                    },
                    showExplorer = if (closeExplorerOnMobile) false else state.showExplorer
                )
            }
            recomputeFindMatches()
            return
        }

        viewModelScope.launch {
            val file = File(path)
            val readResult = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.readFileSafe(file)
            }
            val language = IdeWorkspaceManager.detectLanguage(file.name)
            val newTab = readResult.fold(
                onSuccess = { text ->
                    val offset = if (targetLine != null) {
                        IdeWorkspaceManager.lineStartOffset(text, targetLine)
                    } else 0
                    val (line, col) = IdeWorkspaceManager.computeLineAndColumn(text, offset)
                    IdeTab(
                        path = file.absolutePath,
                        name = file.name,
                        content = text,
                        savedContent = text,
                        language = language,
                        cursorOffset = offset,
                        cursorLine = line,
                        cursorColumn = col
                    )
                },
                onFailure = { err ->
                    IdeTab(
                        path = file.absolutePath,
                        name = file.name,
                        content = "",
                        savedContent = "",
                        language = "plain",
                        isReadOnly = true,
                        loadError = err.message ?: "Не удалось открыть файл"
                    )
                }
            )
            _uiState.update { state ->
                val tabs = if (state.openTabs.any { it.path == newTab.path }) {
                    state.openTabs.map { if (it.path == newTab.path) newTab else it }
                } else {
                    state.openTabs + newTab
                }
                state.copy(
                    openTabs = tabs,
                    activeTabPath = newTab.path,
                    showExplorer = if (closeExplorerOnMobile) false else state.showExplorer
                )
            }
            recomputeFindMatches()
        }
    }

    fun selectTab(path: String) {
        _uiState.update { it.copy(activeTabPath = path) }
        recomputeFindMatches()
    }

    fun closeTab(path: String) {
        _uiState.update { state ->
            val index = state.openTabs.indexOfFirst { it.path == path }
            if (index < 0) return@update state
            val remaining = state.openTabs.filterNot { it.path == path }
            val nextActive = when {
                state.activeTabPath != path -> state.activeTabPath
                remaining.isEmpty() -> null
                index < remaining.size -> remaining[index].path
                else -> remaining.last().path
            }
            state.copy(openTabs = remaining, activeTabPath = nextActive)
        }
        recomputeFindMatches()
    }

    fun updateActiveContent(newContent: String, cursorOffset: Int) {
        val activePath = _uiState.value.activeTabPath ?: return
        _uiState.update { state ->
            val updatedTabs = state.openTabs.map { tab ->
                if (tab.path != activePath || tab.isReadOnly) {
                    tab
                } else {
                    val (line, col) = IdeWorkspaceManager.computeLineAndColumn(newContent, cursorOffset)
                    val maxUndo = if (newContent.length > LARGE_FILE_UNDO_THRESHOLD_CHARS) {
                        MAX_LARGE_FILE_UNDO_HISTORY
                    } else {
                        MAX_UNDO_HISTORY
                    }
                    val nextUndo = if (newContent != tab.content) {
                        (tab.undoStack + tab.content).takeLast(maxUndo)
                    } else {
                        tab.undoStack
                    }
                    val nextRedo = if (newContent != tab.content) emptyList() else tab.redoStack
                    tab.copy(
                        content = newContent,
                        cursorOffset = cursorOffset.coerceIn(0, newContent.length),
                        cursorLine = line,
                        cursorColumn = col,
                        undoStack = nextUndo,
                        redoStack = nextRedo
                    )
                }
            }
            state.copy(openTabs = updatedTabs)
        }
        if (_uiState.value.showFindInFile && _uiState.value.findInFileQuery.isNotEmpty()) {
            recomputeFindMatches()
        }
    }

    fun updateCursorPosition(cursorOffset: Int) {
        val activePath = _uiState.value.activeTabPath ?: return
        _uiState.update { state ->
            state.copy(
                openTabs = state.openTabs.map { tab ->
                    if (tab.path != activePath) tab
                    else {
                        val safeOffset = cursorOffset.coerceIn(0, tab.content.length)
                        val (line, col) = IdeWorkspaceManager.computeLineAndColumn(tab.content, safeOffset)
                        tab.copy(cursorOffset = safeOffset, cursorLine = line, cursorColumn = col)
                    }
                }
            )
        }
    }

    fun undoActiveTab() {
        val activePath = _uiState.value.activeTabPath ?: return
        _uiState.update { state ->
            state.copy(
                openTabs = state.openTabs.map { tab ->
                    if (tab.path != activePath || tab.undoStack.isEmpty()) tab
                    else {
                        val previous = tab.undoStack.last()
                        val offset = tab.cursorOffset.coerceIn(0, previous.length)
                        val (line, col) = IdeWorkspaceManager.computeLineAndColumn(previous, offset)
                        tab.copy(
                            content = previous,
                            cursorOffset = offset,
                            cursorLine = line,
                            cursorColumn = col,
                            undoStack = tab.undoStack.dropLast(1),
                            redoStack = (tab.redoStack + tab.content).takeLast(MAX_UNDO_HISTORY)
                        )
                    }
                }
            )
        }
        recomputeFindMatches()
    }

    fun redoActiveTab() {
        val activePath = _uiState.value.activeTabPath ?: return
        _uiState.update { state ->
            state.copy(
                openTabs = state.openTabs.map { tab ->
                    if (tab.path != activePath || tab.redoStack.isEmpty()) tab
                    else {
                        val next = tab.redoStack.last()
                        val offset = tab.cursorOffset.coerceIn(0, next.length)
                        val (line, col) = IdeWorkspaceManager.computeLineAndColumn(next, offset)
                        tab.copy(
                            content = next,
                            cursorOffset = offset,
                            cursorLine = line,
                            cursorColumn = col,
                            undoStack = (tab.undoStack + tab.content).takeLast(MAX_UNDO_HISTORY),
                            redoStack = tab.redoStack.dropLast(1)
                        )
                    }
                }
            )
        }
        recomputeFindMatches()
    }

    fun revertTab(path: String) {
        _uiState.update { state ->
            state.copy(
                openTabs = state.openTabs.map { tab ->
                    if (tab.path != path) tab
                    else tab.copy(
                        content = tab.savedContent,
                        undoStack = (tab.undoStack + tab.content).takeLast(MAX_UNDO_HISTORY),
                        redoStack = emptyList()
                    )
                },
                statusMessage = "Изменения отменены"
            )
        }
        recomputeFindMatches()
    }

    fun saveActiveFile(onSaved: (() -> Unit)? = null) {
        val tab = _uiState.value.activeTab ?: return
        if (tab.isReadOnly) return
        saveTab(tab.path, onSaved)
    }

    fun saveTab(path: String, onSaved: (() -> Unit)? = null) {
        val tab = _uiState.value.openTabs.firstOrNull { it.path == path } ?: return
        if (tab.isReadOnly) return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.writeFileWithTracking(File(tab.path), tab.content)
            }
            result.fold(
                onSuccess = { op ->
                    _uiState.update { state ->
                        val nextChanges = op.fileChange?.let { change ->
                            (state.recentFileChanges + change).takeLast(MAX_RECENT_FILE_CHANGES)
                        } ?: state.recentFileChanges
                        state.copy(
                            openTabs = state.openTabs.map {
                                if (it.path == path) it.copy(savedContent = tab.content) else it
                            },
                            recentFileChanges = nextChanges,
                            statusMessage = "Сохранено: ${tab.name}"
                        )
                    }
                    refreshTree()
                    onSaved?.invoke()
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(statusMessage = "Ошибка сохранения: ${err.message}")
                    }
                }
            )
        }
    }

    fun saveAllFiles(onCompleted: (() -> Unit)? = null) {
        val dirtyTabs = _uiState.value.openTabs.filter { it.isDirty && !it.isReadOnly }
        if (dirtyTabs.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Все файлы уже сохранены") }
            onCompleted?.invoke()
            return
        }
        viewModelScope.launch {
            var savedCount = 0
            var firstError: String? = null
            val savedPaths = mutableMapOf<String, String>()
            val trackedChanges = mutableListOf<com.runner.ide.data.FileChange>()
            withContext(Dispatchers.IO) {
                for (tab in dirtyTabs) {
                    val res = IdeWorkspaceManager.writeFileWithTracking(File(tab.path), tab.content)
                    if (res.isSuccess) {
                        savedCount++
                        savedPaths[tab.path] = tab.content
                        res.getOrNull()?.fileChange?.let { trackedChanges.add(it) }
                    } else if (firstError == null) {
                        firstError = res.exceptionOrNull()?.message
                    }
                }
            }
            _uiState.update { state ->
                state.copy(
                    openTabs = state.openTabs.map { tab ->
                        val saved = savedPaths[tab.path]
                        if (saved != null) tab.copy(savedContent = saved) else tab
                    },
                    recentFileChanges = (state.recentFileChanges + trackedChanges).takeLast(MAX_RECENT_FILE_CHANGES),
                    statusMessage = firstError?.let { "Ошибка: $it" }
                        ?: "Сохранено файлов: $savedCount"
                )
            }
            refreshTree()
            onCompleted?.invoke()
        }
    }

    /**
     * Перезагружает все открытые вкладки с диска после отката AI-чекпоинта
     * (включая закрытие вкладок для удалённых при откате новых файлов).
     */
    fun reloadTabsAfterRollback(outcome: TrashStore.RestoreOutcome) {
        val tabs = _uiState.value.openTabs
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                tabs.mapNotNull { tab ->
                    val file = File(tab.path)
                    if (!file.exists()) {
                        null
                    } else {
                        val reloaded = IdeWorkspaceManager.readFileSafe(file).getOrNull()
                        if (reloaded != null) {
                            tab.copy(
                                content = reloaded,
                                savedContent = reloaded,
                                undoStack = emptyList(),
                                redoStack = emptyList(),
                                loadError = null
                            )
                        } else {
                            tab
                        }
                    }
                }
            }
            _uiState.update { state ->
                val activeStillExists = updated.any { it.path == state.activeTabPath }
                val message = when {
                    outcome.restored > 0 && outcome.failed == 0 ->
                        "Правки AI откачены (${outcome.restored})"
                    outcome.restored > 0 ->
                        "Откачено: ${outcome.restored}, с ошибками: ${outcome.failed}"
                    else ->
                        "Изменения уже были откачены"
                }
                state.copy(
                    openTabs = updated,
                    activeTabPath = if (activeStillExists) state.activeTabPath else updated.firstOrNull()?.path,
                    awaitingFixRerun = false,
                    statusMessage = message
                )
            }
            refreshTree()
        }
    }

    // --- Self-Healing Run Loop и AI-панель ---

    fun updateAiPromptDraft(draft: String) {
        _uiState.update { it.copy(aiPromptDraft = draft) }
    }

    /**
     * Подготавливает структурированный контекст ошибки терминала в поле ввода AI-панели
     * и переводит на него фокус без автоматической отправки.
     */
    fun prepareFixErrorInAi(entry: IdeTerminalEntry) {
        val prompt = IdeWorkspaceManager.buildTerminalFixPrompt(
            entry = entry,
            activeTab = _uiState.value.activeTab
        )
        _uiState.update {
            it.copy(
                activeBottomPanel = IdeBottomPanel.AI_ASSISTANT,
                aiPromptDraft = prompt,
                aiPromptFocusRequestId = aiFocusCounter.getAndIncrement(),
                lastFailedTerminalCommand = IdeTerminalCommandRef(
                    command = entry.command,
                    workingDir = entry.workingDir,
                    usedTermux = entry.usedTermux
                ),
                awaitingFixRerun = true
            )
        }
    }

    /**
     * Проверяет несохранённые вкладки (isDirty) перед запуском AI-правки:
     * если они есть — показывает диалог с предложением сохранить их.
     */
    fun requestSendAiPrompt(
        prompt: String,
        clearDraftOnSend: Boolean = false,
        onDispatch: (String) -> Unit
    ) {
        val trimmed = prompt.trim()
        if (trimmed.isEmpty()) return

        val dirtyTabs = _uiState.value.openTabs.filter { it.isDirty && !it.isReadOnly }
        if (dirtyTabs.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    pendingAiSubmission = IdePendingAiSubmission(
                        prompt = trimmed,
                        dirtyTabNames = dirtyTabs.map { tab -> tab.name },
                        clearDraftOnSend = clearDraftOnSend
                    )
                )
            }
            return
        }

        if (clearDraftOnSend) {
            _uiState.update { it.copy(aiPromptDraft = "") }
        }
        onDispatch(trimmed)
    }

    fun dismissPendingAiSubmission() {
        _uiState.update { it.copy(pendingAiSubmission = null) }
    }

    fun confirmPendingAiSubmission(
        saveFirst: Boolean,
        onDispatch: (String) -> Unit
    ) {
        val pending = _uiState.value.pendingAiSubmission ?: return
        _uiState.update { it.copy(pendingAiSubmission = null) }

        val dispatch = {
            if (pending.clearDraftOnSend) {
                _uiState.update { it.copy(aiPromptDraft = "") }
            }
            onDispatch(pending.prompt)
        }

        if (saveFirst) {
            saveAllFiles(onCompleted = dispatch)
        } else {
            dispatch()
        }
    }

    fun rerunLastFailedCommand(settings: AppSettings) {
        val failed = _uiState.value.lastFailedTerminalCommand ?: return
        if (failed.workingDir.isNotBlank() && File(failed.workingDir).isDirectory) {
            _uiState.update { it.copy(terminalCwd = failed.workingDir) }
        }
        runTerminalCommand(failed.command, settings)
    }

    fun dismissFixRerunBanner() {
        _uiState.update { it.copy(awaitingFixRerun = false) }
    }

    fun showStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun createNewFile(parentDirPath: String, fileName: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.createFile(File(parentDirPath), fileName)
            }
            res.fold(
                onSuccess = { created ->
                    _uiState.update { state ->
                        state.copy(
                            expandedDirs = state.expandedDirs + parentDirPath,
                            statusMessage = "Создан файл: ${created.name}"
                        )
                    }
                    refreshTree()
                    openFile(created.absolutePath)
                },
                onFailure = { err ->
                    _uiState.update { it.copy(statusMessage = err.message ?: "Не удалось создать файл") }
                }
            )
        }
    }

    fun createNewFolder(parentDirPath: String, folderName: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.createDirectory(File(parentDirPath), folderName)
            }
            res.fold(
                onSuccess = { created ->
                    _uiState.update { state ->
                        state.copy(
                            expandedDirs = state.expandedDirs + parentDirPath + created.absolutePath,
                            statusMessage = "Создана папка: ${created.name}"
                        )
                    }
                    refreshTree()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(statusMessage = err.message ?: "Не удалось создать папку") }
                }
            )
        }
    }

    fun renameNode(targetPath: String, newName: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.renameNode(File(targetPath), newName)
            }
            res.fold(
                onSuccess = { renamed ->
                    _uiState.update { state ->
                        val updatedTabs = state.openTabs.map { tab ->
                            if (tab.path == targetPath) {
                                tab.copy(
                                    path = renamed.absolutePath,
                                    name = renamed.name,
                                    language = IdeWorkspaceManager.detectLanguage(renamed.name)
                                )
                            } else tab
                        }
                        val nextActive = if (state.activeTabPath == targetPath) {
                            renamed.absolutePath
                        } else {
                            state.activeTabPath
                        }
                        state.copy(
                            openTabs = updatedTabs,
                            activeTabPath = nextActive,
                            statusMessage = "Переименовано в ${renamed.name}"
                        )
                    }
                    refreshTree()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(statusMessage = err.message ?: "Не удалось переименовать") }
                }
            )
        }
    }

    /**
     * Подготавливает диалог подтверждения удаления.
     * Для папок асинхронно оценивает размер с порогом ~50 МБ, чтобы при превышении
     * предложить пользователю выбор: «Переместить в корзину» или «Удалить навсегда».
     */
    fun requestDeleteNode(node: IdeFileNode) {
        deleteMeasureJob?.cancel()
        deleteMeasureJob = viewModelScope.launch {
            val (sizeBytes, isHeavy) = withContext(Dispatchers.IO) {
                val target = File(node.path)
                val threshold = IdeWorkspaceManager.HEAVY_DIRECTORY_THRESHOLD_BYTES
                val measured = IdeWorkspaceManager.measureNodeSizeBytes(
                    target = target,
                    stopAfterBytes = threshold + 1L
                )
                measured to (target.isDirectory && measured > threshold)
            }
            _uiState.update {
                it.copy(
                    pendingDeleteConfirmation = IdeDeleteConfirmation(
                        node = node,
                        sizeBytes = sizeBytes,
                        isHeavyDirectory = isHeavy
                    )
                )
            }
        }
    }

    fun dismissDeleteConfirmation() {
        deleteMeasureJob?.cancel()
        _uiState.update { it.copy(pendingDeleteConfirmation = null) }
    }

    fun confirmDeleteNode(moveToTrash: Boolean) {
        val pending = _uiState.value.pendingDeleteConfirmation ?: return
        _uiState.update { it.copy(pendingDeleteConfirmation = null) }
        deleteNode(pending.node.path, moveToTrash = moveToTrash)
    }

    fun deleteNode(targetPath: String, moveToTrash: Boolean = true) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.deleteNode(File(targetPath), moveToTrash = moveToTrash)
            }
            res.fold(
                onSuccess = { op ->
                    _uiState.update { state ->
                        val remaining = state.openTabs.filterNot {
                            it.path == targetPath || it.path.startsWith("$targetPath/")
                        }
                        val nextActive = if (remaining.any { it.path == state.activeTabPath }) {
                            state.activeTabPath
                        } else {
                            remaining.firstOrNull()?.path
                        }
                        val nextChanges = op.fileChange?.let { change ->
                            (state.recentFileChanges + change).takeLast(MAX_RECENT_FILE_CHANGES)
                        } ?: state.recentFileChanges
                        val actionLabel = if (op.movedToTrash) "Перемещено в корзину" else "Удалено навсегда"
                        state.copy(
                            openTabs = remaining,
                            activeTabPath = nextActive,
                            recentFileChanges = nextChanges,
                            statusMessage = "$actionLabel: ${File(targetPath).name}"
                        )
                    }
                    refreshTree()
                },
                onFailure = { err ->
                    _uiState.update { it.copy(statusMessage = err.message ?: "Не удалось удалить") }
                }
            )
        }
    }

    // --- Поиск по проекту ---

    fun updateProjectSearchQuery(query: String) {
        _uiState.update { it.copy(projectSearchQuery = query) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _uiState.update { it.copy(projectSearchResults = emptyList(), isSearchingProject = false) }
            return
        }
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearchingProject = true) }
            val results = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.searchInProject(File(rootPath), query)
            }
            _uiState.update {
                it.copy(
                    projectSearchResults = results,
                    isSearchingProject = false
                )
            }
        }
    }

    // --- Поиск и замена в текущем файле ---

    fun toggleFindInFile() {
        _uiState.update { state ->
            val next = !state.showFindInFile
            state.copy(
                showFindInFile = next,
                findMatchRanges = if (next) state.findMatchRanges else emptyList()
            )
        }
        if (_uiState.value.showFindInFile) {
            recomputeFindMatches()
        }
    }

    fun setFindInFileQuery(query: String) {
        _uiState.update { it.copy(findInFileQuery = query, currentFindMatchIndex = 0) }
        recomputeFindMatches()
    }

    fun setReplaceInFileQuery(query: String) {
        _uiState.update { it.copy(replaceInFileQuery = query) }
    }

    fun nextFindMatch() {
        val ranges = _uiState.value.findMatchRanges
        if (ranges.isEmpty()) return
        val nextIndex = (_uiState.value.currentFindMatchIndex + 1) % ranges.size
        _uiState.update { it.copy(currentFindMatchIndex = nextIndex) }
        updateCursorPosition(ranges[nextIndex].first)
    }

    fun previousFindMatch() {
        val ranges = _uiState.value.findMatchRanges
        if (ranges.isEmpty()) return
        val prevIndex = (_uiState.value.currentFindMatchIndex - 1 + ranges.size) % ranges.size
        _uiState.update { it.copy(currentFindMatchIndex = prevIndex) }
        updateCursorPosition(ranges[prevIndex].first)
    }

    fun replaceAllInActiveFile() {
        val tab = _uiState.value.activeTab ?: return
        val query = _uiState.value.findInFileQuery
        if (query.isEmpty() || tab.isReadOnly) return
        val (replaced, count) = IdeWorkspaceManager.replaceAllInText(
            content = tab.content,
            query = query,
            replacement = _uiState.value.replaceInFileQuery
        )
        if (count > 0) {
            updateActiveContent(replaced, tab.cursorOffset.coerceIn(0, replaced.length))
            _uiState.update { it.copy(statusMessage = "Заменено вхождений: $count") }
        } else {
            _uiState.update { it.copy(statusMessage = "Совпадений не найдено") }
        }
        recomputeFindMatches()
    }

    private fun recomputeFindMatches() {
        val state = _uiState.value
        val tab = state.activeTab
        val query = state.findInFileQuery
        val matches = if (tab != null && query.isNotEmpty()) {
            IdeWorkspaceManager.findMatchesInText(tab.content, query)
        } else {
            emptyList()
        }
        _uiState.update {
            it.copy(
                findMatchRanges = matches,
                currentFindMatchIndex = if (matches.isEmpty()) 0 else it.currentFindMatchIndex.coerceIn(0, matches.lastIndex)
            )
        }
    }

    // --- Настройки отображения редактора ---

    fun changeFontSize(delta: Int) {
        _uiState.update {
            it.copy(editorFontSizeSp = (it.editorFontSizeSp + delta).coerceIn(10, 22))
        }
    }

    fun toggleWordWrap() {
        _uiState.update { it.copy(wordWrap = !it.wordWrap) }
    }

    fun toggleLineNumbers() {
        _uiState.update { it.copy(showLineNumbers = !it.showLineNumbers) }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun dismissPreview() {
        _uiState.update { it.copy(previewSource = null) }
    }

    /**
     * Открывает Live Web Preview для локального сервера разработки (`http://localhost:...` или `http://127.0.0.1:...`).
     */
    fun openLocalhostPreview(rawUrl: String): Boolean {
        val normalized = normalizeLocalPreviewUrl(rawUrl)
        if (normalized == null) {
            _uiState.update {
                it.copy(statusMessage = "Разрешены только http://localhost:... и http://127.0.0.1:...")
            }
            return false
        }
        _uiState.update {
            it.copy(
                previewSource = WebPreviewSource(
                    title = normalized.removePrefix("http://").removePrefix("https://"),
                    url = normalized
                )
            )
        }
        return true
    }

    /**
     * Подставляет ошибку консоли Live Web Preview (и фрагмент кода) в поле ввода AI-панели
     * и переводит фокус без автоматической отправки.
     */
    fun prepareFixWebPreviewErrorInAi(prompt: String) {
        _uiState.update {
            it.copy(
                previewSource = null,
                activeBottomPanel = IdeBottomPanel.AI_ASSISTANT,
                aiPromptDraft = prompt,
                aiPromptFocusRequestId = aiFocusCounter.getAndIncrement()
            )
        }
    }

    // --- Запуск файла и встроенный терминал ---

    fun runActiveFile(settings: AppSettings) {
        val tab = _uiState.value.activeTab
        if (tab == null) {
            _uiState.update { it.copy(statusMessage = "Откройте файл для запуска") }
            return
        }

        if (IdeWorkspaceManager.isWebPreviewable(tab.name)) {
            _uiState.update {
                it.copy(
                    previewSource = WebPreviewSource(
                        title = tab.name,
                        html = tab.content,
                        filePath = tab.path
                    )
                )
            }
            return
        }

        val workspaceRoot = _uiState.value.workspaceRoot.ifBlank { resolveRootPath(settings.defaultWorkingDir) }
        val command = IdeWorkspaceManager.buildRunCommandForFile(
            file = File(tab.path),
            workingDir = File(workspaceRoot)
        )
        if (command == null) {
            _uiState.update {
                it.copy(
                    activeBottomPanel = IdeBottomPanel.TERMINAL,
                    statusMessage = "Для ${tab.name} нет автозапуска — введите команду в терминале"
                )
            }
            return
        }

        if (tab.isDirty && !tab.isReadOnly) {
            saveTab(tab.path) {
                runTerminalCommand(command, settings)
            }
        } else {
            runTerminalCommand(command, settings)
        }
    }

    /**
     * Останавливает текущий запущенный процесс в терминале IDE.
     */
    fun stopTerminalCommand() {
        stopRequested.set(true)
        activeProcess?.let { proc ->
            try {
                proc.destroy()
                if (proc.isAlive) {
                    proc.destroyForcibly()
                }
            } catch (_: Exception) {
                // Процесс уже завершён
            }
        }
    }

    fun runTerminalCommand(rawCommand: String, settings: AppSettings) {
        val cmd = rawCommand.trim()
        if (cmd.isEmpty()) return

        if (cmd == "clear" || cmd == "cls") {
            _uiState.update { it.copy(terminalEntries = emptyList()) }
            return
        }

        val cwd = _uiState.value.terminalCwd.ifBlank {
            _uiState.value.workspaceRoot.ifBlank { resolveRootPath(settings.defaultWorkingDir) }
        }

        // Локальная обработка `cd <dir>` для удобной навигации в терминале IDE
        if (cmd == "cd" || cmd.startsWith("cd ")) {
            val arg = cmd.removePrefix("cd").trim()
            val target = when {
                arg.isEmpty() || arg == "~" -> _uiState.value.workspaceRoot.ifBlank { resolveRootPath(settings.defaultWorkingDir) }
                arg.startsWith("/") -> File(arg).canonicalPath
                else -> File(cwd, arg).canonicalPath
            }
            val dir = File(target)
            val entry = if (dir.exists() && dir.isDirectory) {
                _uiState.update { it.copy(terminalCwd = dir.absolutePath) }
                IdeTerminalEntry(
                    id = terminalEntryCounter.getAndIncrement(),
                    command = cmd,
                    output = dir.absolutePath,
                    workingDir = dir.absolutePath
                )
            } else {
                IdeTerminalEntry(
                    id = terminalEntryCounter.getAndIncrement(),
                    command = cmd,
                    output = "cd: каталог не найден: $arg",
                    workingDir = cwd,
                    isError = true
                )
            }
            _uiState.update { state ->
                state.copy(
                    activeBottomPanel = IdeBottomPanel.TERMINAL,
                    terminalEntries = (state.terminalEntries + entry).takeLast(MAX_TERMINAL_ENTRIES),
                    terminalHistory = (listOf(cmd) + state.terminalHistory.filterNot { it == cmd }).take(25)
                )
            }
            return
        }

        // Останавливаем предыдущую запущенную команду перед стартом новой
        stopTerminalCommand()
        githubAuthJob?.cancel()
        commandJob?.cancel()
        stopRequested.set(false)

        val termuxAvailable = settings.termuxEnabled &&
            TermuxBridge.isInstalled(getApplication()) &&
            TermuxBridge.hasRunCommandPermission(getApplication())

        val route = IdeWorkspaceManager.resolveTerminalBackend(
            command = cmd,
            mode = _uiState.value.terminalMode,
            termuxAvailable = termuxAvailable
        )
        val useTermux = route.backend == IdeTerminalBackend.TERMUX

        if (!useTermux) {
            val refusal = ToolDispatcher.shellRefusal(
                command = cmd,
                allowOutsideStorage = settings.shellOutsideStorage,
                allowRootShell = settings.allowRootShell
            )
            if (refusal != null) {
                ShellLog.append(getApplication(), "ОТКАЗ (IDE)", cmd)
                val refusedEntry = IdeTerminalEntry(
                    id = terminalEntryCounter.getAndIncrement(),
                    command = cmd,
                    output = refusal,
                    workingDir = cwd,
                    isError = true,
                    usedTermux = false
                )
                _uiState.update { state ->
                    state.copy(
                        activeBottomPanel = IdeBottomPanel.TERMINAL,
                        isRunningCommand = false,
                        terminalEntries = (state.terminalEntries + refusedEntry).takeLast(MAX_TERMINAL_ENTRIES),
                        terminalHistory = (listOf(cmd) + state.terminalHistory.filterNot { it == cmd }).take(25),
                        lastFailedTerminalCommand = IdeTerminalCommandRef(
                            command = cmd,
                            workingDir = cwd,
                            usedTermux = false
                        )
                    )
                }
                return
            }
        }

        val entryId = terminalEntryCounter.getAndIncrement()
        val initialEntry = IdeTerminalEntry(
            id = entryId,
            command = cmd,
            output = if (useTermux) "Выполняется в Termux…" else "",
            workingDir = cwd,
            isError = false,
            usedTermux = useTermux,
            isStreaming = true
        )

        _uiState.update { state ->
            state.copy(
                activeBottomPanel = IdeBottomPanel.TERMINAL,
                isRunningCommand = true,
                terminalEntries = (state.terminalEntries + initialEntry).takeLast(MAX_TERMINAL_ENTRIES),
                terminalHistory = (listOf(cmd) + state.terminalHistory.filterNot { it == cmd }).take(25)
            )
        }

        commandJob = viewModelScope.launch {
            if (useTermux) {
                val output = withContext(Dispatchers.IO) {
                    val escapedCwd = "'" + cwd.replace("'", "'\\''") + "'"
                    TermuxBridge.run(
                        context = getApplication(),
                        command = "cd $escapedCwd && $cmd",
                        timeoutSeconds = 60,
                        label = "Runner IDE",
                        shouldStop = { stopRequested.get() }
                    )
                }
                val isError = output.startsWith("Ошибка") ||
                    output.startsWith("Отказано") ||
                    output.startsWith("Termux не установлен") ||
                    output.startsWith("Нет разрешения") ||
                    (output.contains("код выхода:", ignoreCase = true) && !output.contains("код выхода: 0")) ||
                    (output.contains("Код выполнения:", ignoreCase = true) && !output.contains("Код выполнения: 0")) ||
                    (output.contains("Выполнено (код ", ignoreCase = true) && !output.contains("Выполнено (код 0)"))

                updateTerminalEntry(
                    entryId = entryId,
                    output = output.ifBlank { "(без вывода)" },
                    isError = isError,
                    isStreaming = false
                )
                _uiState.update { state ->
                    state.copy(
                        isRunningCommand = false,
                        lastFailedTerminalCommand = if (isError) {
                            IdeTerminalCommandRef(command = cmd, workingDir = cwd, usedTermux = true)
                        } else {
                            state.lastFailedTerminalCommand
                        }
                    )
                }
                refreshTree()
            } else {
                executeStreamingLocalShell(
                    entryId = entryId,
                    cmd = cmd,
                    cwd = cwd,
                    settings = settings
                )
            }
        }
    }

    private suspend fun executeStreamingLocalShell(
        entryId: Long,
        cmd: String,
        cwd: String,
        settings: AppSettings
    ) {
        val result = withContext(Dispatchers.IO) {
            val captured = StringBuilder()
            var truncated = false
            var process: Process? = null

            try {
                val builder = ProcessBuilder("/system/bin/sh", "-c", cmd)
                    .redirectErrorStream(true)

                val effectiveDir = resolveSafeShellDir(cwd, settings.shellOutsideStorage)
                if (effectiveDir != null && effectiveDir.isDirectory) {
                    builder.directory(effectiveDir)
                }

                process = builder.start()
                activeProcess = process

                var lastEmitAt = 0L
                val chunk = CharArray(1024)
                process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        val read = reader.read(chunk)
                        if (read <= 0) break
                        val remaining = MAX_STREAM_CAPTURE_CHARS - captured.length
                        if (remaining > 0) {
                            captured.append(chunk, 0, minOf(read, remaining))
                            if (read > remaining) truncated = true
                        } else {
                            truncated = true
                        }

                        val now = System.currentTimeMillis()
                        val hasNewline = chunk.take(read).any { it == '\n' }
                        if (hasNewline || now - lastEmitAt >= STREAM_FLUSH_INTERVAL_MS) {
                            lastEmitAt = now
                            updateTerminalEntry(
                                entryId = entryId,
                                output = captured.toString(),
                                isError = false,
                                isStreaming = true
                            )
                        }
                    }
                }

                val finished = process.waitFor(LOCAL_SHELL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroy()
                    if (!process.waitFor(2, TimeUnit.SECONDS)) {
                        process.destroyForcibly()
                    }
                    ShellLog.append(getApplication(), "ТАЙМАУТ (IDE)", cmd)
                    val text = buildString {
                        val body = captured.toString().trimEnd()
                        if (body.isNotBlank()) appendLine(body)
                        append("[Остановлено по таймауту ${LOCAL_SHELL_TIMEOUT_SECONDS}с]")
                    }
                    return@withContext text to true
                }

                val exitCode = process.exitValue()
                val stopped = stopRequested.get()
                val statusTag = when {
                    stopped -> "ОСТАНОВЛЕНО (IDE)"
                    exitCode == 0 -> "OK (IDE)"
                    else -> "КОД $exitCode (IDE)"
                }
                ShellLog.append(getApplication(), statusTag, cmd)

                val finalOutput = buildString {
                    val body = captured.toString().trimEnd()
                    if (body.isNotBlank()) {
                        append(body)
                    } else if (!stopped && exitCode == 0) {
                        append("(без вывода)")
                    }
                    if (truncated) {
                        if (isNotEmpty()) append("\n")
                        append("[Вывод обрезан по лимиту ${MAX_STREAM_CAPTURE_CHARS / 1024} КБ]")
                    }
                    if (stopped) {
                        if (isNotEmpty()) append("\n")
                        append("[Остановлено пользователем]")
                    } else if (exitCode != 0) {
                        if (isNotEmpty()) append("\n")
                        append("[Код выхода: $exitCode]")
                    }
                }
                finalOutput to (exitCode != 0 && !stopped)
            } catch (e: Exception) {
                val stopped = stopRequested.get()
                if (stopped) {
                    val partial = captured.toString().trimEnd()
                    val text = if (partial.isNotBlank()) {
                        "$partial\n[Остановлено пользователем]"
                    } else {
                        "[Остановлено пользователем]"
                    }
                    text to false
                } else {
                    ShellLog.append(getApplication(), "ОШИБКА (IDE)", cmd)
                    ("Ошибка запуска sh: ${e.localizedMessage ?: e.message ?: "неизвестная ошибка"}") to true
                }
            } finally {
                if (activeProcess === process) {
                    activeProcess = null
                }
            }
        }

        updateTerminalEntry(
            entryId = entryId,
            output = result.first,
            isError = result.second,
            isStreaming = false
        )
        _uiState.update { state ->
            state.copy(
                isRunningCommand = false,
                lastFailedTerminalCommand = if (result.second) {
                    IdeTerminalCommandRef(command = cmd, workingDir = cwd, usedTermux = false)
                } else {
                    state.lastFailedTerminalCommand
                }
            )
        }
        refreshTree()
    }

    private fun resolveSafeShellDir(cwd: String, allowOutsideStorage: Boolean): File? {
        return try {
            val candidate = File(cwd).canonicalFile
            if (allowOutsideStorage) {
                if (candidate.isDirectory) candidate else null
            } else {
                val root = Environment.getExternalStorageDirectory().canonicalFile
                if (candidate.isDirectory &&
                    (candidate.canonicalPath == root.canonicalPath ||
                        candidate.canonicalPath.startsWith("${root.canonicalPath}/"))
                ) {
                    candidate
                } else {
                    root
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun updateTerminalEntry(
        entryId: Long,
        output: String,
        isError: Boolean,
        isStreaming: Boolean
    ) {
        _uiState.update { state ->
            state.copy(
                terminalEntries = state.terminalEntries.map { entry ->
                    if (entry.id == entryId) {
                        entry.copy(
                            output = output,
                            isError = isError,
                            isStreaming = isStreaming
                        )
                    } else {
                        entry
                    }
                }
            )
        }
    }

    fun clearTerminal() {
        _uiState.update { it.copy(terminalEntries = emptyList()) }
    }

    // --- Быстрый переход к файлу (Ctrl+P) ---

    fun openQuickOpen() {
        _uiState.update { it.copy(showQuickOpen = true, quickOpenQuery = "") }
        updateQuickOpenQuery("")
    }

    fun dismissQuickOpen() {
        quickOpenJob?.cancel()
        _uiState.update { it.copy(showQuickOpen = false) }
    }

    fun updateQuickOpenQuery(query: String) {
        _uiState.update { it.copy(quickOpenQuery = query) }
        quickOpenJob?.cancel()
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        quickOpenJob = viewModelScope.launch {
            val results = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.searchFilesByName(File(rootPath), query)
            }
            _uiState.update { it.copy(quickOpenResults = results) }
        }
    }

    fun openQuickOpenItem(item: IdeQuickOpenItem) {
        dismissQuickOpen()
        openFile(item.filePath, closeExplorerOnMobile = true)
    }

    // --- Базовая Git-панель поверх TermuxBridge ---

    fun refreshGitStatus() {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        gitJob?.cancel()
        gitJob = viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true) }
            val status = IdeGitManager.fetchStatus(getApplication(), rootPath)
            val branches = if (status.isGitRepo && status.errorMessage == null) {
                IdeGitManager.fetchBranches(getApplication(), rootPath).getOrDefault(emptyList())
            } else {
                emptyList()
            }
            val commits = if (status.isGitRepo && status.errorMessage == null) {
                IdeGitManager.fetchLog(getApplication(), rootPath, 20).getOrDefault(emptyList())
            } else {
                emptyList()
            }
            _uiState.update { state ->
                state.copy(
                    gitStatus = status,
                    gitBranches = branches,
                    gitCommits = commits,
                    gitBranch = status.branch ?: state.gitBranch,
                    isGitBusy = false
                )
            }
        }
    }

    fun showGitDiff(filePath: String? = null, staged: Boolean = false) {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true) }
            val res = IdeGitManager.fetchDiff(getApplication(), rootPath, filePath, staged)
            res.fold(
                onSuccess = { diff ->
                    val label = filePath ?: if (staged) "Staged изменения" else "Все изменения"
                    _uiState.update {
                        it.copy(
                            isGitBusy = false,
                            gitDiffTitle = label,
                            gitDiffText = diff.ifBlank { "Нет отличий (diff пуст)" }
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isGitBusy = false,
                            statusMessage = err.message ?: "Не удалось получить git diff"
                        )
                    }
                }
            )
        }
    }

    fun clearGitDiff() {
        _uiState.update { it.copy(gitDiffText = "", gitDiffTitle = "") }
    }

    fun stageGitFile(filePath: String? = null) {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true) }
            val res = IdeGitManager.stageFile(getApplication(), rootPath, filePath)
            if (res.success) {
                _uiState.update {
                    it.copy(statusMessage = if (filePath != null) "Staged: $filePath" else "Все файлы добавлены в stage")
                }
                refreshGitStatus()
            } else {
                _uiState.update {
                    it.copy(isGitBusy = false, statusMessage = res.errorMessage ?: "Ошибка git add")
                }
            }
        }
    }

    fun unstageGitFile(filePath: String) {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true) }
            val res = IdeGitManager.unstageFile(getApplication(), rootPath, filePath)
            if (res.success) {
                _uiState.update { it.copy(statusMessage = "Unstaged: $filePath") }
                refreshGitStatus()
            } else {
                _uiState.update {
                    it.copy(isGitBusy = false, statusMessage = res.errorMessage ?: "Ошибка git reset")
                }
            }
        }
    }

    fun updateGitCommitMessage(message: String) {
        _uiState.update { it.copy(gitCommitMessage = message) }
    }

    fun commitGitChanges() {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        val message = _uiState.value.gitCommitMessage
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true) }
            val res = IdeGitManager.commit(getApplication(), rootPath, message)
            if (res.success) {
                _uiState.update {
                    it.copy(
                        gitCommitMessage = "",
                        gitDiffText = "",
                        gitDiffTitle = "",
                        statusMessage = "Коммит создан"
                    )
                }
                refreshGitStatus()
            } else {
                _uiState.update {
                    it.copy(isGitBusy = false, statusMessage = res.errorMessage ?: "Ошибка git commit")
                }
            }
        }
    }

    fun checkoutGitBranch(branchName: String, createNew: Boolean = false) {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true) }
            val res = IdeGitManager.checkoutBranch(getApplication(), rootPath, branchName, createNew)
            if (res.success) {
                _uiState.update {
                    it.copy(
                        gitDiffText = "",
                        gitDiffTitle = "",
                        statusMessage = "Ветка: $branchName"
                    )
                }
                reloadCleanTabsFromDisk()
                refreshGitStatus()
            } else {
                _uiState.update {
                    it.copy(isGitBusy = false, statusMessage = res.errorMessage ?: "Ошибка git checkout")
                }
            }
        }
    }

    // --- GitHub Device Flow OAuth + полный Git-цикл (Этап 2.3) ---

    fun refreshGitHubProfile() {
        val profile = GitHubAuthManager.getSavedProfile(getApplication())
        _uiState.update { it.copy(githubProfile = profile) }
    }

    fun startGitHubDeviceLogin(customClientId: String? = null) {
        val app = getApplication<Application>()
        val clientId = customClientId?.trim()?.takeIf { it.isNotBlank() }
            ?.also { GitHubAuthManager.setClientId(app, it) }
            ?: GitHubAuthManager.getClientId(app)
        githubAuthJob?.cancel()
        githubAuthJob = viewModelScope.launch {
            _uiState.update { it.copy(isGitHubAuthBusy = true, statusMessage = "Запрашиваю код устройства GitHub…") }
            val sessionRes = GitHubAuthManager.requestDeviceCode(clientId)
            val session = sessionRes.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        isGitHubAuthBusy = false,
                        statusMessage = err.message ?: "Не удалось начать GitHub Device Flow"
                    )
                }
                return@launch
            }
            _uiState.update {
                it.copy(
                    githubDeviceSession = session,
                    statusMessage = "Введите код ${session.userCode} на ${session.verificationUri}"
                )
            }
            val tokenRes = GitHubAuthManager.pollForAccessToken(
                session = session,
                clientId = clientId,
                shouldCancel = { githubAuthJob?.isActive != true }
            )
            val token = tokenRes.getOrElse { err ->
                _uiState.update {
                    it.copy(
                        githubDeviceSession = null,
                        isGitHubAuthBusy = false,
                        statusMessage = err.message ?: "Авторизация GitHub не завершена"
                    )
                }
                return@launch
            }
            GitHubAuthManager.saveAccessToken(app, token)
            val profile = GitHubAuthManager.fetchUserProfile(token).getOrNull()
            if (profile != null) {
                GitHubAuthManager.saveProfile(app, profile)
                val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
                IdeGitManager.configureUserIdentity(
                    context = app,
                    repoRoot = rootPath,
                    name = profile.effectiveGitName,
                    email = profile.effectiveGitEmail,
                    global = true
                )
            }
            _uiState.update {
                it.copy(
                    githubProfile = profile,
                    githubDeviceSession = null,
                    isGitHubAuthBusy = false,
                    statusMessage = if (profile != null) {
                        "GitHub подключён: @${profile.login}"
                    } else {
                        "Токен GitHub сохранён"
                    }
                )
            }
        }
    }

    fun cancelGitHubDeviceLogin() {
        githubAuthJob?.cancel()
        githubAuthJob = null
        _uiState.update { it.copy(githubDeviceSession = null, isGitHubAuthBusy = false) }
    }

    fun signOutGitHub() {
        githubAuthJob?.cancel()
        GitHubAuthManager.signOut(getApplication())
        _uiState.update {
            it.copy(
                githubProfile = null,
                githubDeviceSession = null,
                isGitHubAuthBusy = false,
                statusMessage = "Аккаунт GitHub отключён"
            )
        }
    }

    fun applyGitHubIdentityToGit() {
        val profile = _uiState.value.githubProfile ?: return
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true) }
            val res = IdeGitManager.configureUserIdentity(
                context = getApplication(),
                repoRoot = rootPath,
                name = profile.effectiveGitName,
                email = profile.effectiveGitEmail,
                global = true
            )
            _uiState.update {
                it.copy(
                    isGitBusy = false,
                    statusMessage = if (res.success) {
                        "git config обновлён: ${profile.effectiveGitName} <${profile.effectiveGitEmail}>"
                    } else {
                        res.errorMessage ?: "Не удалось обновить git config"
                    }
                )
            }
        }
    }

    fun gitPull() {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true, statusMessage = "Выполняю git pull…") }
            val res = IdeGitManager.pull(getApplication(), rootPath)
            if (res.success) {
                _uiState.update { it.copy(statusMessage = "git pull выполнен") }
                reloadCleanTabsFromDisk()
                refreshGitStatus()
            } else {
                _uiState.update {
                    it.copy(isGitBusy = false, statusMessage = res.errorMessage ?: "Ошибка git pull")
                }
            }
        }
    }

    fun gitPush() {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        val branch = _uiState.value.gitStatus.branch
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true, statusMessage = "Выполняю git push…") }
            val res = IdeGitManager.push(getApplication(), rootPath, branch)
            if (res.success) {
                _uiState.update { it.copy(statusMessage = "Изменения отправлены (git push)") }
                refreshGitStatus()
            } else {
                _uiState.update {
                    it.copy(isGitBusy = false, statusMessage = res.errorMessage ?: "Ошибка git push")
                }
            }
        }
    }

    fun gitClone(remoteUrl: String, folderName: String) {
        val baseDir = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        val cleanName = folderName.trim().ifBlank {
            remoteUrl.trim().substringAfterLast('/').removeSuffix(".git").ifBlank { "cloned-repo" }
        }
        val targetPath = File(baseDir, cleanName).absolutePath
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true, statusMessage = "Клонирую $cleanName…") }
            val res = IdeGitManager.cloneRepository(getApplication(), remoteUrl.trim(), targetPath)
            if (res.success) {
                _uiState.update { it.copy(isGitBusy = false, statusMessage = "Клонировано в $cleanName") }
                syncWorkspace(targetPath)
                refreshGitStatus()
            } else {
                _uiState.update {
                    it.copy(isGitBusy = false, statusMessage = res.errorMessage ?: "Ошибка git clone")
                }
            }
        }
    }

    fun createGitHubPullRequest(title: String, body: String, baseBranch: String) {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        val headBranch = _uiState.value.gitStatus.branch.orEmpty()
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true, statusMessage = "Создаю Pull Request…") }
            val res = IdeGitManager.createPullRequest(
                context = getApplication(),
                repoRoot = rootPath,
                title = title,
                body = body,
                head = headBranch,
                base = baseBranch.ifBlank { "main" }
            )
            res.fold(
                onSuccess = { pr ->
                    _uiState.update {
                        it.copy(
                            isGitBusy = false,
                            statusMessage = "PR #${pr.number} создан: ${pr.htmlUrl}"
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isGitBusy = false,
                            statusMessage = err.message ?: "Не удалось создать Pull Request"
                        )
                    }
                }
            )
        }
    }

    // --- Шторка «Артефакты» (Этап 2.4) ---

    fun refreshArtifacts() {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { resolveRootPath("") }
        viewModelScope.launch(Dispatchers.IO) {
            val root = File(rootPath)
            if (!root.isDirectory) return@launch
            val items = ArrayList<IdeArtifactItem>()
            val skippedDirs = setOf(".git", "node_modules", "build", ".gradle", ".runner-trash")
            root.walkTopDown()
                .maxDepth(5)
                .onEnter { dir -> dir.name !in skippedDirs }
                .filter { it.isFile }
                .forEach { file ->
                    val type = when (file.extension.lowercase()) {
                        "html", "htm" -> IdeArtifactType.HTML
                        "svg" -> IdeArtifactType.SVG
                        "png", "jpg", "jpeg", "webp" -> IdeArtifactType.IMAGE
                        else -> null
                    } ?: return@forEach
                    val rel = file.absolutePath.removePrefix(root.absolutePath).trimStart('/')
                    items.add(
                        IdeArtifactItem(
                            path = file.absolutePath,
                            name = file.name,
                            relativePath = rel.ifBlank { file.name },
                            type = type,
                            lastModified = file.lastModified(),
                            sizeBytes = file.length()
                        )
                    )
                }
            val sorted = items.sortedByDescending { it.lastModified }.take(60)
            _uiState.update { it.copy(artifacts = sorted) }
        }
    }

    fun openArtifactPreview(item: IdeArtifactItem) {
        val source = when (item.type) {
            IdeArtifactType.HTML, IdeArtifactType.SVG -> WebPreviewSource(
                title = item.name,
                filePath = item.path
            )
            IdeArtifactType.IMAGE -> {
                val safeUri = "file://${item.path}"
                val html = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1.0'>" +
                    "<style>html,body{margin:0;height:100%;background:#0A0A0C;display:flex;align-items:center;justify-content:center;}" +
                    "img{max-width:96vw;max-height:96vh;object-fit:contain;border-radius:8px;}</style></head>" +
                    "<body><img src='$safeUri' alt='${item.name}'/></body></html>"
                WebPreviewSource(
                    title = item.name,
                    html = html,
                    filePath = item.path
                )
            }
        }
        _uiState.update { it.copy(previewSource = source) }
    }

    override fun onCleared() {
        stopTerminalCommand()
        super.onCleared()
    }

    private fun resolveRootPath(workingDir: String): String {
        if (workingDir.isNotBlank()) return workingDir
        return try {
            Environment.getExternalStorageDirectory().canonicalPath
        } catch (_: Exception) {
            "/storage/emulated/0"
        }
    }

    companion object {
        private const val MAX_UNDO_HISTORY = 50
        private const val MAX_LARGE_FILE_UNDO_HISTORY = 15
        private const val LARGE_FILE_UNDO_THRESHOLD_CHARS = 100_000
        private const val MAX_TERMINAL_ENTRIES = 100
        private const val MAX_RECENT_FILE_CHANGES = 50
        private const val MAX_STREAM_CAPTURE_CHARS = 64 * 1024
        private const val STREAM_FLUSH_INTERVAL_MS = 60L
        private const val LOCAL_SHELL_TIMEOUT_SECONDS = 300L
    }
}
