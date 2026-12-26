package com.runner.ide.ide

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.runner.ide.tools.TermuxBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Контроллер поиска по проекту, поиска/замены в файле и Quick Open.
 */
internal class IdeSearchController(private val vm: IdeViewModel) {

    private val _uiState get() = vm._uiState
    private val viewModelScope get() = vm.viewModelScope
    private fun <T : Application> getApplication(): T = vm.getApplication()
    private var searchJob: Job? = null
    private var quickOpenJob: Job? = null

    fun updateProjectSearchQuery(query: String) {
        _uiState.update { it.copy(projectSearchQuery = query) }
        searchJob?.cancel()
        if (query.trim().length < 2) {
            _uiState.update { it.copy(projectSearchResults = emptyList(), isSearchingProject = false) }
            return
        }
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
        searchJob = viewModelScope.launch {
            delay(250)
            _uiState.update { it.copy(isSearchingProject = true) }
            val results = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.searchInProject(File(rootPath), query)
            }
            ensureActive()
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
        vm.updateCursorPosition(ranges[nextIndex].first)
    }

    fun previousFindMatch() {
        val ranges = _uiState.value.findMatchRanges
        if (ranges.isEmpty()) return
        val prevIndex = (_uiState.value.currentFindMatchIndex - 1 + ranges.size) % ranges.size
        _uiState.update { it.copy(currentFindMatchIndex = prevIndex) }
        vm.updateCursorPosition(ranges[prevIndex].first)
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
            vm.updateActiveContent(replaced, tab.cursorOffset.coerceIn(0, replaced.length))
            _uiState.update { it.copy(statusMessage = "Заменено вхождений: $count") }
        } else {
            _uiState.update { it.copy(statusMessage = "Совпадений не найдено") }
        }
        recomputeFindMatches()
    }

    internal fun recomputeFindMatches() {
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
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
        quickOpenJob = viewModelScope.launch {
            val results = withContext(Dispatchers.IO) {
                IdeWorkspaceManager.searchFilesByName(File(rootPath), query)
            }
            _uiState.update { it.copy(quickOpenResults = results) }
        }
    }

    fun openQuickOpenItem(item: IdeQuickOpenItem) {
        dismissQuickOpen()
        vm.openFile(item.filePath, closeExplorerOnMobile = true)
    }

    // --- Базовая Git-панель поверх TermuxBridge ---

}
