package com.runner.ide.ide

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.runner.ide.tools.TrashStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Контроллер открытых вкладок IDE: чтение, сохранение, Undo/Redo, dirty-флаги и откат.
 */
internal class IdeTabsController(private val vm: IdeViewModel) {

    private val _uiState get() = vm._uiState
    private val viewModelScope get() = vm.viewModelScope
    private fun <T : Application> getApplication(): T = vm.getApplication()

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
            vm.refreshTree()
        }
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
            vm.recomputeFindMatches()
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
            vm.recomputeFindMatches()
        }
    }

    fun selectTab(path: String) {
        _uiState.update { it.copy(activeTabPath = path) }
        vm.recomputeFindMatches()
    }

    fun requestCloseTab(path: String) {
        val tab = _uiState.value.openTabs.firstOrNull { it.path == path } ?: return
        if (tab.isDirty && !tab.isReadOnly) {
            _uiState.update { it.copy(pendingCloseDirtyTabPath = path) }
        } else {
            closeTab(path)
        }
    }

    fun dismissCloseDirtyTab() {
        _uiState.update { it.copy(pendingCloseDirtyTabPath = null) }
    }

    fun confirmCloseDirtyTab(saveFirst: Boolean) {
        val path = _uiState.value.pendingCloseDirtyTabPath ?: return
        _uiState.update { it.copy(pendingCloseDirtyTabPath = null) }
        if (saveFirst) {
            saveTab(path) { closeTab(path) }
        } else {
            closeTab(path)
        }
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
            state.copy(
                openTabs = remaining,
                activeTabPath = nextActive,
                pendingCloseDirtyTabPath = if (state.pendingCloseDirtyTabPath == path) null else state.pendingCloseDirtyTabPath
            )
        }
        vm.recomputeFindMatches()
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
            vm.recomputeFindMatches()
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
        vm.recomputeFindMatches()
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
        vm.recomputeFindMatches()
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
        vm.recomputeFindMatches()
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
                    vm.refreshTree()
                    if (_uiState.value.activeBottomPanel == IdeBottomPanel.GIT) {
                        vm.refreshGitStatus()
                    }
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
            vm.refreshTree()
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
            vm.refreshTree()
        }
    }

    // --- Self-Healing Run Loop и AI-панель ---

    companion object {
        private const val MAX_UNDO_HISTORY = 50
        private const val MAX_LARGE_FILE_UNDO_HISTORY = 15
        private const val LARGE_FILE_UNDO_THRESHOLD_CHARS = 100_000
        internal const val MAX_RECENT_FILE_CHANGES = 50
    }
}
