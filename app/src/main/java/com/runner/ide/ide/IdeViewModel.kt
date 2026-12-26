package com.runner.ide.ide

import android.app.Application
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.runner.ide.data.AppSettings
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
import java.util.concurrent.atomic.AtomicLong

/**
 * ViewModel экрана Runner IDE.
 *
 * Координирует [StateFlow] состояния и делегирует управление вкладками ([IdeTabsController]),
 * терминалом ([IdeTerminalController]), поиском ([IdeSearchController]) и Git ([IdeGitController]).
 */
class IdeViewModel(application: Application) : AndroidViewModel(application) {

    internal val _uiState = MutableStateFlow(IdeUiState())
    val uiState: StateFlow<IdeUiState> = _uiState.asStateFlow()

    private val aiFocusCounter = AtomicLong(1L)
    private var deleteMeasureJob: Job? = null

    private val tabsController = IdeTabsController(this)
    private val searchController = IdeSearchController(this)
    private val terminalController = IdeTerminalController(this)
    private val gitController = IdeGitController(this)

    /**
     * Синхронизирует корень рабочей папки IDE с выбранной рабочей папкой приложения.
     */
    fun syncWorkspace(workingDir: String) {
        val resolvedRoot = resolveRootPath(workingDir)
        val currentRoot = _uiState.value.workspaceRoot
        if (resolvedRoot == currentRoot && _uiState.value.fileTree.isNotEmpty()) return

        val rootChanged = currentRoot.isNotBlank() && resolvedRoot != currentRoot
        _uiState.update {
            it.copy(
                workspaceRoot = resolvedRoot,
                terminalCwd = if (rootChanged || it.terminalCwd.isBlank()) resolvedRoot else it.terminalCwd,
                expandedDirs = if (rootChanged) emptySet() else it.expandedDirs,
                projectSearchResults = if (rootChanged) emptyList() else it.projectSearchResults,
                gitDiffText = if (rootChanged) "" else it.gitDiffText,
                gitDiffTitle = if (rootChanged) "" else it.gitDiffTitle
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

    // --- Делегирование вкладок (IdeTabsController) ---

    fun reloadCleanTabsFromDisk() = tabsController.reloadCleanTabsFromDisk()
    fun openGitRelativeFile(relPath: String, closeExplorerOnMobile: Boolean = true) {
        viewModelScope.launch {
            val root = _uiState.value.workspaceRoot
            val targetPath = withContext(Dispatchers.IO) {
                val workspaceDir = java.io.File(root)
                val gitRoot = IdeGitManager.findGitRoot(workspaceDir) ?: workspaceDir
                val candidate = java.io.File(gitRoot, relPath)
                if (candidate.exists()) candidate.absolutePath else java.io.File(workspaceDir, relPath).absolutePath
            }
            openFile(targetPath, closeExplorerOnMobile = closeExplorerOnMobile)
        }
    }

    fun openFile(path: String, targetLine: Int? = null, closeExplorerOnMobile: Boolean = false) =
        tabsController.openFile(path, targetLine, closeExplorerOnMobile)
    fun selectTab(path: String) = tabsController.selectTab(path)
    fun closeTab(path: String) = tabsController.closeTab(path)

    fun requestCloseTab(path: String) = tabsController.requestCloseTab(path)

    fun dismissCloseDirtyTab() = tabsController.dismissCloseDirtyTab()

    fun confirmCloseDirtyTab(saveFirst: Boolean) = tabsController.confirmCloseDirtyTab(saveFirst)
    fun updateActiveContent(newContent: String, cursorOffset: Int) =
        tabsController.updateActiveContent(newContent, cursorOffset)
    fun updateCursorPosition(cursorOffset: Int) = tabsController.updateCursorPosition(cursorOffset)
    fun undoActiveTab() = tabsController.undoActiveTab()
    fun redoActiveTab() = tabsController.redoActiveTab()
    fun revertTab(path: String) = tabsController.revertTab(path)
    fun saveActiveFile(onSaved: (() -> Unit)? = null) = tabsController.saveActiveFile(onSaved)
    fun saveTab(path: String, onSaved: (() -> Unit)? = null) = tabsController.saveTab(path, onSaved)
    fun saveAllFiles(onCompleted: (() -> Unit)? = null) = tabsController.saveAllFiles(onCompleted)
    fun reloadTabsAfterRollback(outcome: TrashStore.RestoreOutcome) =
        tabsController.reloadTabsAfterRollback(outcome)

    // --- Делегирование поиска и Quick Open (IdeSearchController) ---

    fun updateProjectSearchQuery(query: String) = searchController.updateProjectSearchQuery(query)
    fun toggleFindInFile() = searchController.toggleFindInFile()
    fun setFindInFileQuery(query: String) = searchController.setFindInFileQuery(query)
    fun setReplaceInFileQuery(query: String) = searchController.setReplaceInFileQuery(query)
    fun nextFindMatch() = searchController.nextFindMatch()
    fun previousFindMatch() = searchController.previousFindMatch()
    fun replaceAllInActiveFile() = searchController.replaceAllInActiveFile()
    internal fun recomputeFindMatches() = searchController.recomputeFindMatches()
    fun openQuickOpen() = searchController.openQuickOpen()
    fun dismissQuickOpen() = searchController.dismissQuickOpen()
    fun updateQuickOpenQuery(query: String) = searchController.updateQuickOpenQuery(query)
    fun openQuickOpenItem(item: IdeQuickOpenItem) = searchController.openQuickOpenItem(item)

    // --- Делегирование терминала (IdeTerminalController) ---

    fun runActiveFile(settings: AppSettings) = terminalController.runActiveFile(settings)
    fun stopTerminalCommand() = terminalController.stopTerminalCommand()
    fun runTerminalCommand(rawCommand: String, settings: AppSettings) =
        terminalController.runTerminalCommand(rawCommand, settings)
    fun clearTerminal() = terminalController.clearTerminal()

    // --- Делегирование Git и GitHub (IdeGitController) ---

    fun refreshGitStatus() = gitController.refreshGitStatus()
    fun showGitDiff(filePath: String? = null, staged: Boolean = false) =
        gitController.showGitDiff(filePath, staged)
    fun clearGitDiff() = gitController.clearGitDiff()
    fun stageGitFile(filePath: String? = null) = gitController.stageGitFile(filePath)
    fun unstageGitFile(filePath: String) = gitController.unstageGitFile(filePath)
    fun updateGitCommitMessage(message: String) = gitController.updateGitCommitMessage(message)
    fun commitGitChanges() = gitController.commitGitChanges()
    fun checkoutGitBranch(branchName: String, createNew: Boolean = false) =
        gitController.checkoutGitBranch(branchName, createNew)
    fun refreshGitHubProfile() = gitController.refreshGitHubProfile()
    fun startGitHubDeviceLogin(customClientId: String? = null) =
        gitController.startGitHubDeviceLogin(customClientId)
    fun cancelGitHubDeviceLogin() = gitController.cancelGitHubDeviceLogin()
    fun signOutGitHub() = gitController.signOutGitHub()
    fun applyGitHubIdentityToGit() = gitController.applyGitHubIdentityToGit()
    fun gitPull() = gitController.gitPull()
    fun gitPush() = gitController.gitPush()
    fun gitClone(remoteUrl: String, folderName: String) = gitController.gitClone(remoteUrl, folderName)
    fun createGitHubPullRequest(title: String, body: String, baseBranch: String) =
        gitController.createGitHubPullRequest(title, body, baseBranch)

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
                        val oldPrefix = "$targetPath/"
                        val newPath = renamed.absolutePath
                        fun remapPath(p: String): String = when {
                            p == targetPath -> newPath
                            p.startsWith(oldPrefix) -> "$newPath/${p.removePrefix(oldPrefix)}"
                            else -> p
                        }
                        val updatedTabs = state.openTabs.map { tab ->
                            val mapped = remapPath(tab.path)
                            if (mapped != tab.path) {
                                val mappedFile = File(mapped)
                                tab.copy(
                                    path = mapped,
                                    name = mappedFile.name,
                                    language = IdeWorkspaceManager.detectLanguage(mappedFile.name)
                                )
                            } else tab
                        }
                        val nextActive = state.activeTabPath?.let(::remapPath)
                        val nextExpanded = state.expandedDirs.map(::remapPath).toSet()
                        val nextCwd = if (state.terminalCwd.isNotBlank()) remapPath(state.terminalCwd) else state.terminalCwd
                        state.copy(
                            openTabs = updatedTabs,
                            activeTabPath = nextActive,
                            expandedDirs = nextExpanded,
                            terminalCwd = nextCwd,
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
                            (state.recentFileChanges + change).takeLast(IdeTabsController.MAX_RECENT_FILE_CHANGES)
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
                val safeUri = android.net.Uri.fromFile(File(item.path)).toString()
                val safeAlt = item.name
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("'", "&#39;")
                    .replace("\"", "&quot;")
                val html = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1.0'>" +
                    "<style>html,body{margin:0;height:100%;background:#0A0A0C;display:flex;align-items:center;justify-content:center;}" +
                    "img{max-width:96vw;max-height:96vh;object-fit:contain;border-radius:8px;}</style></head>" +
                    "<body><img src='$safeUri' alt='$safeAlt'/></body></html>"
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

    internal fun resolveRootPath(workingDir: String): String {
        if (workingDir.isNotBlank()) return workingDir
        return try {
            Environment.getExternalStorageDirectory().canonicalPath
        } catch (_: Exception) {
            "/storage/emulated/0"
        }
    }
}
