package com.runner.ide.ide

import com.runner.ide.data.FileChange
import com.runner.ide.data.GitHubAccountProfile
import com.runner.ide.data.GitHubDeviceCodeSession
import com.runner.ide.ui.components.WebPreviewSource

/**
 * Узел дерева файлов рабочей папки IDE.
 */
data class IdeFileNode(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val depth: Int,
    val isExpanded: Boolean = false,
    val sizeBytes: Long = 0L,
    val extension: String = "",
    val lastModified: Long = 0L
)

/**
 * Открытая вкладка файла в редакторе IDE.
 */
data class IdeTab(
    val path: String,
    val name: String,
    val content: String,
    val savedContent: String,
    val language: String,
    val cursorOffset: Int = 0,
    val cursorLine: Int = 1,
    val cursorColumn: Int = 1,
    val undoStack: List<String> = emptyList(),
    val redoStack: List<String> = emptyList(),
    val isReadOnly: Boolean = false,
    val loadError: String? = null
) {
    val isDirty: Boolean get() = content != savedContent
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
}

/**
 * Совпадение глобального поиска по проекту.
 */
data class IdeSearchResult(
    val filePath: String,
    val relativePath: String,
    val lineNumber: Int,
    val lineText: String,
    val matchStart: Int,
    val matchEnd: Int
)

/**
 * Режим маршрутизации встроенного терминала IDE.
 */
enum class IdeTerminalMode(val label: String) {
    AUTO("Авто"),
    SH("sh"),
    TERMUX("Termux")
}

/**
 * Фактический исполнитель команды в терминале IDE.
 */
enum class IdeTerminalBackend(val label: String) {
    SH("sh"),
    TERMUX("Termux")
}

/**
 * Результат выбора исполнителя для команды терминала.
 */
data class IdeTerminalRoute(
    val backend: IdeTerminalBackend,
    val reason: String
)

/**
 * Состояние диалога подтверждения удаления в проводнике.
 */
data class IdeDeleteConfirmation(
    val node: IdeFileNode,
    val sizeBytes: Long,
    val isHeavyDirectory: Boolean
)

/**
 * Результат файловой операции IDE (запись/удаление) с привязкой к корзине и трекеру изменений.
 */
data class IdeWorkspaceOperationResult(
    val trashEntryId: String? = null,
    val fileChange: FileChange? = null,
    val movedToTrash: Boolean = false
)

/**
 * Ссылка на упавшую команду терминала для повторного прогона («Перезапустить») после правки AI.
 */
data class IdeTerminalCommandRef(
    val command: String,
    val workingDir: String,
    val usedTermux: Boolean = false
)

/**
 * Ожидающий отправки AI-запрос при наличии несохранённых вкладок (isDirty) в редакторе.
 */
data class IdePendingAiSubmission(
    val prompt: String,
    val dirtyTabNames: List<String>,
    val clearDraftOnSend: Boolean = false
)

/**
 * Запись вывода встроенного терминала IDE.
 */
data class IdeTerminalEntry(
    val id: Long,
    val command: String,
    val output: String,
    val workingDir: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isError: Boolean = false,
    val usedTermux: Boolean = false,
    val isStreaming: Boolean = false
)

/**
 * Нижняя панель IDE.
 */
/**
 * Элемент быстрого перехода к файлу (Ctrl+P).
 */
data class IdeQuickOpenItem(
    val filePath: String,
    val fileName: String,
    val relativePath: String,
    val extension: String = ""
)

/**
 * Запись изменённого файла в `git status --porcelain=v1`.
 */
data class IdeGitFileEntry(
    val path: String,
    val indexStatus: Char,
    val workTreeStatus: Char,
    val originalPath: String? = null
) {
    val isUntracked: Boolean get() = indexStatus == '?' && workTreeStatus == '?'
    val isStaged: Boolean get() = !isUntracked && indexStatus != ' '
    val hasUnstaged: Boolean get() = !isUntracked && workTreeStatus != ' '
    val isConflict: Boolean get() =
        indexStatus == 'U' || workTreeStatus == 'U' ||
            (indexStatus == 'A' && workTreeStatus == 'A') ||
            (indexStatus == 'D' && workTreeStatus == 'D')

    val displayBadge: String
        get() = when {
            isUntracked -> "?"
            isConflict -> "!"
            isStaged && hasUnstaged -> "${indexStatus}${workTreeStatus}"
            isStaged -> indexStatus.toString()
            else -> workTreeStatus.toString()
        }
}

/**
 * Ветка Git из `git branch`.
 */
data class IdeGitBranch(
    val name: String,
    val isCurrent: Boolean,
    val isRemote: Boolean = false
)

/**
 * Состояние Git-репозитория текущей рабочей папки.
 */
data class IdeGitStatus(
    val branch: String? = null,
    val upstream: String? = null,
    val ahead: Int = 0,
    val behind: Int = 0,
    val entries: List<IdeGitFileEntry> = emptyList(),
    val isGitRepo: Boolean = false,
    val errorMessage: String? = null
) {
    val stagedEntries: List<IdeGitFileEntry> get() = entries.filter { it.isStaged }
    val unstagedEntries: List<IdeGitFileEntry> get() = entries.filter { it.hasUnstaged || it.isUntracked }
}

/** Запись коммита из `git log`. */
data class IdeGitCommitEntry(
    val hash: String,
    val shortHash: String,
    val author: String,
    val relativeDate: String,
    val subject: String
)

/** Тип визуального артефакта в шторке «Артефакты». */
enum class IdeArtifactType(val label: String) {
    HTML("HTML"),
    SVG("SVG"),
    IMAGE("Изображение")
}

/** Созданный агентом или пользователем артефакт (HTML / SVG / изображение). */
data class IdeArtifactItem(
    val path: String,
    val name: String,
    val relativePath: String,
    val type: IdeArtifactType,
    val lastModified: Long,
    val sizeBytes: Long
)

enum class IdeBottomPanel(val title: String) {
    NONE("Скрыто"),
    TERMINAL("Терминал"),
    AI_ASSISTANT("AI Ассистент"),
    SEARCH("Поиск"),
    DIFF("Diff"),
    GIT("Git"),
    ARTIFACTS("Артефакты")
}

/**
 * Единое состояние экрана Runner IDE.
 */
data class IdeUiState(
    val workspaceRoot: String = "",
    val gitBranch: String? = null,
    val fileTree: List<IdeFileNode> = emptyList(),
    val expandedDirs: Set<String> = emptySet(),
    val showHiddenFiles: Boolean = false,
    val openTabs: List<IdeTab> = emptyList(),
    val activeTabPath: String? = null,
    val showExplorer: Boolean = true,
    val activeBottomPanel: IdeBottomPanel = IdeBottomPanel.NONE,
    val terminalMode: IdeTerminalMode = IdeTerminalMode.AUTO,
    val terminalEntries: List<IdeTerminalEntry> = emptyList(),
    val terminalHistory: List<String> = emptyList(),
    val terminalCwd: String = "",
    val isRunningCommand: Boolean = false,
    val projectSearchQuery: String = "",
    val projectSearchResults: List<IdeSearchResult> = emptyList(),
    val isSearchingProject: Boolean = false,
    val showFindInFile: Boolean = false,
    val findInFileQuery: String = "",
    val replaceInFileQuery: String = "",
    val findMatchRanges: List<IntRange> = emptyList(),
    val currentFindMatchIndex: Int = 0,
    val editorFontSizeSp: Int = 13,
    val wordWrap: Boolean = false,
    val showLineNumbers: Boolean = true,
    val statusMessage: String? = null,
    val previewSource: WebPreviewSource? = null,
    val pendingDeleteConfirmation: IdeDeleteConfirmation? = null,
    val recentFileChanges: List<FileChange> = emptyList(),
    val aiPromptDraft: String = "",
    val aiPromptFocusRequestId: Long = 0L,
    val lastFailedTerminalCommand: IdeTerminalCommandRef? = null,
    val awaitingFixRerun: Boolean = false,
    val pendingAiSubmission: IdePendingAiSubmission? = null,
    val pendingCloseDirtyTabPath: String? = null,
    val showQuickOpen: Boolean = false,
    val quickOpenQuery: String = "",
    val quickOpenResults: List<IdeQuickOpenItem> = emptyList(),
    val gitStatus: IdeGitStatus = IdeGitStatus(),
    val gitBranches: List<IdeGitBranch> = emptyList(),
    val gitDiffText: String = "",
    val gitDiffTitle: String = "",
    val isGitBusy: Boolean = false,
    val gitCommitMessage: String = "",
    val gitCommits: List<IdeGitCommitEntry> = emptyList(),
    val githubProfile: GitHubAccountProfile? = null,
    val githubDeviceSession: GitHubDeviceCodeSession? = null,
    val isGitHubAuthBusy: Boolean = false,
    val artifacts: List<IdeArtifactItem> = emptyList()
) {
    val activeTab: IdeTab?
        get() = openTabs.firstOrNull { it.path == activeTabPath }

    val dirtyTabCount: Int
        get() = openTabs.count { it.isDirty }
}
