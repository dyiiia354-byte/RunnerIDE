package com.runner.ide.ide

import android.app.Application
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.runner.ide.data.AppSettings
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.ui.components.WebPreviewSource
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
 * Управляет деревом файлов, открытыми вкладками с Undo/Redo, глобальным и локальным поиском,
 * встроенным терминалом (Android sh + Termux) и предпросмотром HTML/SVG.
 */
class IdeViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(IdeUiState())
    val uiState: StateFlow<IdeUiState> = _uiState.asStateFlow()

    private val terminalEntryCounter = AtomicLong(1L)
    private var searchJob: Job? = null
    private var commandJob: Job? = null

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
        _uiState.update { state ->
            val next = if (state.activeBottomPanel == panel) IdeBottomPanel.NONE else panel
            state.copy(activeBottomPanel = next)
        }
    }

    fun openBottomPanel(panel: IdeBottomPanel) {
        _uiState.update { it.copy(activeBottomPanel = panel) }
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
                    val nextUndo = if (newContent != tab.content) {
                        (tab.undoStack + tab.content).takeLast(MAX_UNDO_HISTORY)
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
                IdeWorkspaceManager.writeFileSafe(File(tab.path), tab.content)
            }
            result.fold(
                onSuccess = {
                    _uiState.update { state ->
                        state.copy(
                            openTabs = state.openTabs.map {
                                if (it.path == path) it.copy(savedContent = tab.content) else it
                            },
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

    fun saveAllFiles() {
        val dirtyTabs = _uiState.value.openTabs.filter { it.isDirty && !it.isReadOnly }
        if (dirtyTabs.isEmpty()) {
            _uiState.update { it.copy(statusMessage = "Все файлы уже сохранены") }
            return
        }
        viewModelScope.launch {
            var savedCount = 0
            var firstError: String? = null
            val savedPaths = mutableMapOf<String, String>()
            withContext(Dispatchers.IO) {
                for (tab in dirtyTabs) {
                    val res = IdeWorkspaceManager.writeFileSafe(File(tab.path), tab.content)
                    if (res.isSuccess) {
                        savedCount++
                        savedPaths[tab.path] = tab.content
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
                    statusMessage = firstError?.let { "Ошибка: $it" }
                        ?: "Сохранено файлов: $savedCount"
                )
            }
            refreshTree()
        }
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

    fun deleteNode(targetPath: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.deleteNode(File(targetPath))
            }
            res.fold(
                onSuccess = {
                    _uiState.update { state ->
                        val remaining = state.openTabs.filterNot {
                            it.path == targetPath || it.path.startsWith("$targetPath/")
                        }
                        val nextActive = if (remaining.any { it.path == state.activeTabPath }) {
                            state.activeTabPath
                        } else {
                            remaining.firstOrNull()?.path
                        }
                        state.copy(
                            openTabs = remaining,
                            activeTabPath = nextActive,
                            statusMessage = "Удалено: ${File(targetPath).name}"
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

        commandJob?.cancel()
        _uiState.update { state ->
            state.copy(
                activeBottomPanel = IdeBottomPanel.TERMINAL,
                isRunningCommand = true,
                terminalHistory = (listOf(cmd) + state.terminalHistory.filterNot { it == cmd }).take(25)
            )
        }

        commandJob = viewModelScope.launch {
            val useTermux = settings.termuxEnabled &&
                TermuxBridge.isInstalled(getApplication()) &&
                TermuxBridge.hasRunCommandPermission(getApplication())

            val output = withContext(Dispatchers.IO) {
                if (useTermux) {
                    val escapedCwd = "'" + cwd.replace("'", "'\\''") + "'"
                    TermuxBridge.run(
                        context = getApplication(),
                        command = "cd $escapedCwd && $cmd",
                        timeoutSeconds = 60,
                        label = "Runner IDE"
                    )
                } else {
                    val previousDir = ToolDispatcher.defaultWorkingDir
                    try {
                        ToolDispatcher.defaultWorkingDir = cwd
                        ToolDispatcher.runShellCommand(
                            command = cmd,
                            timeoutSeconds = 45,
                            allowOutsideStorage = settings.shellOutsideStorage,
                            allowRootShell = settings.allowRootShell,
                            context = getApplication()
                        )
                    } finally {
                        ToolDispatcher.defaultWorkingDir = previousDir
                    }
                }
            }

            val isError = output.startsWith("Ошибка") ||
                output.startsWith("Отказано") ||
                output.contains("код выхода:", ignoreCase = true) && !output.contains("код выхода: 0")

            val entry = IdeTerminalEntry(
                id = terminalEntryCounter.getAndIncrement(),
                command = cmd,
                output = output.ifBlank { "(без вывода)" },
                workingDir = cwd,
                isError = isError,
                usedTermux = useTermux
            )

            _uiState.update { state ->
                state.copy(
                    isRunningCommand = false,
                    terminalEntries = (state.terminalEntries + entry).takeLast(MAX_TERMINAL_ENTRIES)
                )
            }
            refreshTree()
        }
    }

    fun clearTerminal() {
        _uiState.update { it.copy(terminalEntries = emptyList()) }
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
        private const val MAX_TERMINAL_ENTRIES = 100
    }
}
