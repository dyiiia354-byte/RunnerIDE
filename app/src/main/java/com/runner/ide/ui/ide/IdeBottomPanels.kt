package com.runner.ide.ui.ide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import com.runner.ide.data.GitHubAccountProfile
import com.runner.ide.data.GitHubDeviceCodeSession
import com.runner.ide.ide.IdeArtifactItem
import com.runner.ide.ide.IdeArtifactType
import com.runner.ide.ide.IdeBottomPanel
import com.runner.ide.ide.IdeGitCommitEntry
import com.runner.ide.ide.IdeGitBranch
import com.runner.ide.ide.IdeGitFileEntry
import com.runner.ide.ide.IdeGitStatus
import com.runner.ide.ide.IdeSearchResult
import com.runner.ide.ide.IdeTab
import com.runner.ide.ide.IdeTerminalCommandRef
import com.runner.ide.ide.IdeTerminalEntry
import com.runner.ide.ide.IdeTerminalMode
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.tools.FileChangeTracker
import com.runner.ide.ui.ChatMessage
import com.runner.ide.ui.MessageRole
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.extractLocalPreviewUrls
import com.runner.ide.ui.components.highlightCodeSyntax
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.util.PluralUtils
import com.runner.ide.util.StoragePathUtils

/**
 * Нижняя док-панель IDE: Терминал, AI Ассистент, Поиск по проекту и Diff.
 */
@Composable
fun IdeBottomDock(
    activePanel: IdeBottomPanel,
    terminalMode: IdeTerminalMode,
    terminalEntries: List<IdeTerminalEntry>,
    terminalCwd: String,
    isRunningCommand: Boolean,
    termuxEnabled: Boolean,
    searchQuery: String,
    searchResults: List<IdeSearchResult>,
    isSearching: Boolean,
    openTabs: List<IdeTab>,
    activeTab: IdeTab?,
    aiMessages: List<ChatMessage>,
    aiStreamingText: String,
    isAiRunning: Boolean,
    aiStatus: String,
    aiPromptDraft: String,
    aiPromptFocusRequestId: Long,
    reviewCheckpoint: FileChangeTracker.TaskCheckpoint?,
    lastFailedCommand: IdeTerminalCommandRef?,
    awaitingFixRerun: Boolean,
    onSelectPanel: (IdeBottomPanel) -> Unit,
    onSelectTerminalMode: (IdeTerminalMode) -> Unit,
    onRunCommand: (String) -> Unit,
    onStopCommand: () -> Unit,
    onClearTerminal: () -> Unit,
    onFixErrorInAi: (IdeTerminalEntry) -> Unit,
    onOpenLocalhostPreview: (String) -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onOpenSearchResult: (IdeSearchResult) -> Unit,
    onSaveTab: (String) -> Unit,
    onRevertTab: (String) -> Unit,
    onAiPromptDraftChange: (String) -> Unit,
    onSendAiPrompt: (String, Boolean) -> Unit,
    onStopAi: () -> Unit,
    onOpenFullChat: () -> Unit,
    onAcceptAiChanges: () -> Unit,
    onRollbackAiChanges: () -> Unit,
    onRerunFailedCommand: () -> Unit,
    onDismissRerunBanner: () -> Unit,
    gitStatus: IdeGitStatus = IdeGitStatus(),
    gitBranches: List<IdeGitBranch> = emptyList(),
    gitDiffText: String = "",
    gitDiffTitle: String = "",
    isGitBusy: Boolean = false,
    gitCommitMessage: String = "",
    onRefreshGit: () -> Unit = {},
    onStageGitFile: (String?) -> Unit = {},
    onUnstageGitFile: (String) -> Unit = {},
    onShowGitDiff: (filePath: String?, staged: Boolean) -> Unit = { _, _ -> },
    onClearGitDiff: () -> Unit = {},
    onGitCommitMessageChange: (String) -> Unit = {},
    onCommitGit: () -> Unit = {},
    onCheckoutGitBranch: (branchName: String, createNew: Boolean) -> Unit = { _, _ -> },
    onOpenGitFile: (String) -> Unit = {},
    gitCommits: List<IdeGitCommitEntry> = emptyList(),
    githubProfile: GitHubAccountProfile? = null,
    githubDeviceSession: GitHubDeviceCodeSession? = null,
    isGitHubAuthBusy: Boolean = false,
    onStartGitHubLogin: (String?) -> Unit = {},
    onCancelGitHubLogin: () -> Unit = {},
    onSignOutGitHub: () -> Unit = {},
    onApplyGitHubIdentity: () -> Unit = {},
    onGitPull: () -> Unit = {},
    onGitPush: () -> Unit = {},
    onGitClone: (remoteUrl: String, folderName: String) -> Unit = { _, _ -> },
    onCreatePullRequest: (title: String, body: String, base: String) -> Unit = { _, _, _ -> },
    artifacts: List<IdeArtifactItem> = emptyList(),
    onRefreshArtifacts: () -> Unit = {},
    onOpenArtifact: (IdeArtifactItem) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val dirtyCount = remember(openTabs) { openTabs.count { it.isDirty } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )

        // Панель ревью правок AI («Принять» / «Откатить правки AI» / «Перезапустить»)
        if (!isAiRunning && (reviewCheckpoint != null || (awaitingFixRerun && lastFailedCommand != null))) {
            IdeAiReviewBar(
                checkpoint = reviewCheckpoint,
                lastFailedCommand = lastFailedCommand,
                isRunningCommand = isRunningCommand,
                onAccept = onAcceptAiChanges,
                onRollback = onRollbackAiChanges,
                onRerun = onRerunFailedCommand,
                onDismiss = onDismissRerunBanner
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )
        }

        // Заголовок вкладок нижней панели
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                BottomPanelTab(
                    label = "Терминал",
                    selected = activePanel == IdeBottomPanel.TERMINAL,
                    badge = if (isRunningCommand) "…" else null,
                    onClick = { onSelectPanel(IdeBottomPanel.TERMINAL) }
                )
                BottomPanelTab(
                    label = "AI",
                    selected = activePanel == IdeBottomPanel.AI_ASSISTANT,
                    badge = if (isAiRunning) "…" else null,
                    onClick = { onSelectPanel(IdeBottomPanel.AI_ASSISTANT) }
                )
                BottomPanelTab(
                    label = "Поиск",
                    selected = activePanel == IdeBottomPanel.SEARCH,
                    badge = if (searchResults.isNotEmpty()) searchResults.size.toString() else null,
                    onClick = { onSelectPanel(IdeBottomPanel.SEARCH) }
                )
                BottomPanelTab(
                    label = "Diff",
                    selected = activePanel == IdeBottomPanel.DIFF,
                    badge = if (dirtyCount > 0) dirtyCount.toString() else null,
                    onClick = { onSelectPanel(IdeBottomPanel.DIFF) }
                )
                BottomPanelTab(
                    label = "Git",
                    selected = activePanel == IdeBottomPanel.GIT,
                    badge = if (gitStatus.entries.isNotEmpty()) gitStatus.entries.size.toString() else null,
                    onClick = { onSelectPanel(IdeBottomPanel.GIT) }
                )
                BottomPanelTab(
                    label = "Артефакты",
                    selected = activePanel == IdeBottomPanel.ARTIFACTS,
                    badge = if (artifacts.isNotEmpty()) artifacts.size.toString() else null,
                    onClick = { onSelectPanel(IdeBottomPanel.ARTIFACTS) }
                )
            }

            if (activePanel != IdeBottomPanel.NONE) {
                IconButton(
                    onClick = { onSelectPanel(activePanel) },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.KeyboardArrowDown,
                        contentDescription = "Свернуть панель",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        if (activePanel != IdeBottomPanel.NONE) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp)
            ) {
                when (activePanel) {
                    IdeBottomPanel.TERMINAL -> IdeTerminalPanel(
                        mode = terminalMode,
                        entries = terminalEntries,
                        cwd = terminalCwd,
                        isRunning = isRunningCommand,
                        termuxEnabled = termuxEnabled,
                        onSelectMode = onSelectTerminalMode,
                        onRunCommand = onRunCommand,
                        onStopCommand = onStopCommand,
                        onClear = onClearTerminal,
                        onFixErrorInAi = onFixErrorInAi,
                        onOpenLocalhostPreview = onOpenLocalhostPreview
                    )
                    IdeBottomPanel.AI_ASSISTANT -> IdeAiAssistantPanel(
                        activeTab = activeTab,
                        messages = aiMessages,
                        streamingText = aiStreamingText,
                        isRunning = isAiRunning,
                        status = aiStatus,
                        promptDraft = aiPromptDraft,
                        focusRequestId = aiPromptFocusRequestId,
                        onPromptDraftChange = onAiPromptDraftChange,
                        onSendPrompt = onSendAiPrompt,
                        onStop = onStopAi,
                        onOpenFullChat = onOpenFullChat
                    )
                    IdeBottomPanel.SEARCH -> IdeProjectSearchPanel(
                        query = searchQuery,
                        results = searchResults,
                        isSearching = isSearching,
                        onQueryChange = onSearchQueryChange,
                        onOpenResult = onOpenSearchResult
                    )
                    IdeBottomPanel.DIFF -> IdeDiffPanel(
                        dirtyTabs = openTabs.filter { it.isDirty },
                        onSaveTab = onSaveTab,
                        onRevertTab = onRevertTab
                    )
                    IdeBottomPanel.GIT -> IdeGitPanel(
                        status = gitStatus,
                        branches = gitBranches,
                        commits = gitCommits,
                        githubProfile = githubProfile,
                        githubDeviceSession = githubDeviceSession,
                        isGitHubAuthBusy = isGitHubAuthBusy,
                        diffText = gitDiffText,
                        diffTitle = gitDiffTitle,
                        isBusy = isGitBusy,
                        commitMessage = gitCommitMessage,
                        onRefresh = onRefreshGit,
                        onStageFile = onStageGitFile,
                        onUnstageFile = onUnstageGitFile,
                        onShowDiff = onShowGitDiff,
                        onClearDiff = onClearGitDiff,
                        onCommitMessageChange = onGitCommitMessageChange,
                        onCommit = onCommitGit,
                        onCheckoutBranch = onCheckoutGitBranch,
                        onOpenFile = onOpenGitFile,
                        onStartGitHubLogin = onStartGitHubLogin,
                        onCancelGitHubLogin = onCancelGitHubLogin,
                        onSignOutGitHub = onSignOutGitHub,
                        onApplyGitHubIdentity = onApplyGitHubIdentity,
                        onPull = onGitPull,
                        onPush = onGitPush,
                        onClone = onGitClone,
                        onCreatePr = onCreatePullRequest
                    )
                    IdeBottomPanel.ARTIFACTS -> IdeArtifactsPanel(
                        artifacts = artifacts,
                        onRefresh = onRefreshArtifacts,
                        onOpenArtifact = onOpenArtifact
                    )
                    IdeBottomPanel.NONE -> Unit
                }
            }
        }
    }
}

@Composable
private fun BottomPanelTab(
    label: String,
    selected: Boolean,
    badge: String?,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RunnerShapes.small,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
        } else {
            Color.Transparent
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = label,
                fontSize = TypeScale.caption,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            if (!badge.isNullOrBlank()) {
                Surface(
                    shape = RunnerShapes.pill,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                ) {
                    Text(
                        text = badge,
                        fontSize = 10.sp,
                        fontFamily = RobotoMono,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun IdeAiReviewBar(
    checkpoint: FileChangeTracker.TaskCheckpoint?,
    lastFailedCommand: IdeTerminalCommandRef?,
    isRunningCommand: Boolean,
    onAccept: () -> Unit,
    onRollback: () -> Unit,
    onRerun: () -> Unit,
    onDismiss: () -> Unit
) {
    val summaryText = remember(checkpoint, lastFailedCommand) {
        when {
            checkpoint != null -> {
                val filesCount = checkpoint.distinctFileCount.coerceAtLeast(checkpoint.changeCount)
                val filesLabel = PluralUtils.pluralize(filesCount, "файл", "файла", "файлов")
                val added = checkpoint.totalLinesAdded
                val removed = checkpoint.totalLinesRemoved
                val delta = if (added > 0 || removed > 0) " (+$added −$removed)" else ""
                "Правки AI: $filesLabel$delta"
            }
            lastFailedCommand != null -> "Готово к проверке: ${lastFailedCommand.command}"
            else -> "Правки AI"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.32f))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = RunnerIcons.SmartToy,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = summaryText,
                fontSize = TypeScale.caption,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (checkpoint == null) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(22.dp)) {
                    Icon(
                        imageVector = RunnerIcons.Close,
                        contentDescription = "Скрыть",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (checkpoint != null) {
                Surface(
                    onClick = onAccept,
                    shape = RunnerShapes.small,
                    color = StatusSuccess.copy(alpha = 0.18f),
                    border = BorderStroke(0.5.dp, StatusSuccess.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Check,
                            contentDescription = null,
                            tint = StatusSuccess,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Принять",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = StatusSuccess
                        )
                    }
                }

                Surface(
                    onClick = onRollback,
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Undo,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Откатить правки AI",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }

            if (lastFailedCommand != null) {
                Surface(
                    onClick = { if (!isRunningCommand) onRerun() },
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.RestartAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Перезапустить",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IdeTerminalPanel(
    mode: IdeTerminalMode,
    entries: List<IdeTerminalEntry>,
    cwd: String,
    isRunning: Boolean,
    termuxEnabled: Boolean,
    onSelectMode: (IdeTerminalMode) -> Unit,
    onRunCommand: (String) -> Unit,
    onStopCommand: () -> Unit,
    onClear: () -> Unit,
    onFixErrorInAi: (IdeTerminalEntry) -> Unit,
    onOpenLocalhostPreview: (String) -> Unit = {}
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val quickCommands = remember { listOf("ls -la", "git status", "pwd", "clear") }
    val lastOutputLen = entries.lastOrNull()?.output?.length ?: 0

    LaunchedEffect(entries.size, lastOutputLen) {
        if (entries.isNotEmpty()) {
            listState.scrollToItem(entries.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        // Переключатель режима (Авто | sh | Termux) и быстрые команды
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TerminalModeSegmentedControl(
                selectedMode = mode,
                termuxEnabled = termuxEnabled,
                onSelectMode = onSelectMode
            )

            quickCommands.forEach { cmd ->
                Surface(
                    onClick = {
                        if (cmd == "clear") onClear() else onRunCommand(cmd)
                    },
                    shape = RunnerShapes.tiny,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = cmd,
                        fontSize = 11.sp,
                        fontFamily = RobotoMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // Лента вывода терминала
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
        ) {
            if (entries.isEmpty()) {
                item {
                    Text(
                        text = "Встроенный терминал Runner IDE · ${StoragePathUtils.getFolderDisplayName(cwd)}\nРежим: ${mode.label}. Введите команду ниже или нажмите ▶ в редакторе.",
                        fontFamily = RobotoMono,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            items(entries, key = { it.id }) { entry ->
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "$ ${entry.command}",
                            fontFamily = RobotoMono,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RunnerShapes.tiny,
                            color = if (entry.usedTermux) {
                                StatusSuccess.copy(alpha = 0.14f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ) {
                            Text(
                                text = if (entry.usedTermux) "Termux" else "sh",
                                fontFamily = RobotoMono,
                                fontSize = 9.sp,
                                color = if (entry.usedTermux) StatusSuccess else MaterialTheme.colorScheme.outline,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (entry.output.isNotEmpty() || !entry.isStreaming) {
                        Text(
                            text = entry.output,
                            fontFamily = RobotoMono,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = if (entry.isError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                    val localUrls = remember(entry.output) { extractLocalPreviewUrls(entry.output) }
                    if (localUrls.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            localUrls.take(3).forEach { localUrl ->
                                Surface(
                                    onClick = { onOpenLocalhostPreview(localUrl) },
                                    shape = RunnerShapes.small,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = RunnerIcons.Public,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "Превью ${localUrl.removePrefix("http://").removePrefix("https://")}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (entry.isError && !entry.isStreaming) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            onClick = { onFixErrorInAi(entry) },
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = RunnerIcons.BugReport,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Починить в AI",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        // Строка ввода команды
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${StoragePathUtils.getFolderDisplayName(cwd)} $",
                fontFamily = RobotoMono,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1
            )
            BasicTextField(
                value = input,
                onValueChange = { input = it },
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = RobotoMono,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (input.isNotBlank() && !isRunning) {
                            onRunCommand(input)
                            input = ""
                        }
                    }
                ),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (input.isEmpty()) {
                            Text(
                                text = "Команда (python3, git, ls, sh...)",
                                fontFamily = RobotoMono,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier.weight(1f)
            )

            if (isRunning) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp)
                    )
                    IconButton(
                        onClick = onStopCommand,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = RunnerIcons.Stop,
                            contentDescription = "Остановить процесс",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                IconButton(
                    enabled = input.isNotBlank(),
                    onClick = {
                        onRunCommand(input)
                        input = ""
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.PlayArrow,
                        contentDescription = "Выполнить",
                        tint = if (input.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TerminalModeSegmentedControl(
    selectedMode: IdeTerminalMode,
    termuxEnabled: Boolean,
    onSelectMode: (IdeTerminalMode) -> Unit
) {
    Surface(
        shape = RunnerShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IdeTerminalMode.entries.forEach { option ->
                val selected = option == selectedMode
                val isTermuxAccent = option == IdeTerminalMode.TERMUX && termuxEnabled
                val bg = when {
                    selected && isTermuxAccent -> StatusSuccess.copy(alpha = 0.22f)
                    selected -> MaterialTheme.colorScheme.primaryContainer
                    else -> Color.Transparent
                }
                val fg = when {
                    selected && isTermuxAccent -> StatusSuccess
                    selected -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    onClick = { onSelectMode(option) },
                    shape = RunnerShapes.tiny,
                    color = bg
                ) {
                    Text(
                        text = option.label,
                        fontSize = 10.sp,
                        fontFamily = RobotoMono,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = fg,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun IdeAiAssistantPanel(
    activeTab: IdeTab?,
    messages: List<ChatMessage>,
    streamingText: String,
    isRunning: Boolean,
    status: String,
    promptDraft: String,
    focusRequestId: Long,
    onPromptDraftChange: (String) -> Unit,
    onSendPrompt: (String, Boolean) -> Unit,
    onStop: () -> Unit,
    onOpenFullChat: () -> Unit
) {
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(promptDraft, TextRange(promptDraft.length)))
    }
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(promptDraft) {
        if (fieldValue.text != promptDraft) {
            fieldValue = TextFieldValue(
                text = promptDraft,
                selection = TextRange(promptDraft.length)
            )
        }
    }

    LaunchedEffect(focusRequestId) {
        if (focusRequestId > 0L) {
            fieldValue = TextFieldValue(
                text = promptDraft,
                selection = TextRange(promptDraft.length)
            )
            try {
                focusRequester.requestFocus()
            } catch (_: Exception) {
                // Фокус может быть временно недоступен до первого layout
            }
        }
    }

    val visibleMessages = remember(messages) {
        messages
            .filter { it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT || it.role == MessageRole.SYSTEM_INFO }
            .takeLast(12)
    }
    val listState = rememberLazyListState()

    LaunchedEffect(visibleMessages.size, streamingText.length) {
        val total = visibleMessages.size + if (streamingText.isNotBlank()) 1 else 0
        if (total > 0) {
            listState.animateScrollToItem(total - 1)
        }
    }

    fun sendWithFileContext(instruction: String, clearDraft: Boolean) {
        val tab = activeTab
        val fullPrompt = if (tab != null && tab.loadError == null) {
            val snippet = tab.content.take(12_000)
            buildString {
                appendLine(instruction)
                appendLine()
                appendLine("Открытый файл в IDE: `${tab.path}` (${tab.language})")
                appendLine("```${tab.language}")
                appendLine(snippet)
                append("```")
            }
        } else {
            instruction
        }
        onSendPrompt(fullPrompt, clearDraft)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        // Быстрые AI-действия для активного файла
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val actions = listOf(
                "Объяснить код" to "Объясни подробно, как работает этот файл.",
                "Найти баги" to "Проведи код-ревью этого файла: найди потенциальные баги, утечки и узкие места.",
                "Рефакторинг" to "Предложи и внеси аккуратный рефакторинг этого файла, сохранив поведение.",
                "Тесты" to "Напиши модульные тесты для этого файла."
            )
            actions.forEach { (label, instruction) ->
                Surface(
                    onClick = { if (!isRunning) sendWithFileContext(instruction, clearDraft = false) },
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Surface(
                onClick = onOpenFullChat,
                shape = RunnerShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Полный чат",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Последние сообщения агента и стриминг
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (visibleMessages.isEmpty() && streamingText.isBlank()) {
                item {
                    Text(
                        text = if (activeTab != null) {
                            "AI-агент видит открытый файл ${activeTab.name} и рабочую папку проекта. Выберите быстрое действие выше или напишите задачу."
                        } else {
                            "Напишите задачу AI-агенту — он может создавать, править и анализировать файлы проекта."
                        },
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }

            items(visibleMessages, key = { it.id }) { msg ->
                val isUser = msg.role == MessageRole.USER
                Surface(
                    shape = RunnerShapes.small,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text(
                            text = if (isUser) "Вы" else "Runner AI",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = msg.content.take(900),
                            fontSize = TypeScale.caption,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (streamingText.isNotBlank() || isRunning) {
                item(key = "streaming") {
                    Surface(
                        shape = RunnerShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                text = status.ifBlank { "Runner AI думает..." },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (streamingText.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = streamingText.takeLast(900),
                                    fontSize = TypeScale.caption,
                                    lineHeight = 16.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        // Поле ввода промпта AI
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BasicTextField(
                value = fieldValue,
                onValueChange = { next ->
                    fieldValue = next
                    if (next.text != promptDraft) {
                        onPromptDraftChange(next.text)
                    }
                },
                singleLine = false,
                maxLines = 4,
                textStyle = TextStyle(
                    fontSize = TypeScale.label,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (fieldValue.text.isEmpty()) {
                            Text(
                                text = if (activeTab != null) {
                                    "Задача для AI по ${activeTab.name}..."
                                } else {
                                    "Задача для AI-агента..."
                                },
                                fontSize = TypeScale.caption,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
            )

            if (isRunning) {
                IconButton(onClick = onStop, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = RunnerIcons.Stop,
                        contentDescription = "Остановить AI",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else {
                IconButton(
                    enabled = fieldValue.text.isNotBlank(),
                    onClick = {
                        sendWithFileContext(fieldValue.text.trim(), clearDraft = true)
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = RunnerIcons.ArrowUpward,
                        contentDescription = "Отправить AI",
                        tint = if (fieldValue.text.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun IdeProjectSearchPanel(
    query: String,
    results: List<IdeSearchResult>,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onOpenResult: (IdeSearchResult) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = RunnerIcons.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(16.dp)
            )
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(
                    fontFamily = RobotoMono,
                    fontSize = TypeScale.label,
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Поиск текста по всему проекту (от 2 символов)...",
                                fontSize = TypeScale.caption,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier.weight(1f)
            )
            if (isSearching) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            } else if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(24.dp)) {
                    Icon(RunnerIcons.Close, contentDescription = "Очистить", modifier = Modifier.size(14.dp))
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )

        if (results.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (query.trim().length < 2) {
                        "Введите запрос для поиска по файлам проекта"
                    } else if (isSearching) {
                        "Ищу совпадения..."
                    } else {
                        "Ничего не найдено"
                    },
                    fontSize = TypeScale.caption,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(results, key = { "${it.filePath}:${it.lineNumber}:${it.matchStart}" }) { item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenResult(item) }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = item.relativePath,
                                fontSize = TypeScale.micro,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = ":${item.lineNumber}",
                                fontFamily = RobotoMono,
                                fontSize = TypeScale.micro,
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                        Text(
                            text = item.lineText,
                            fontFamily = RobotoMono,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                    )
                }
            }
        }
    }
}

@Composable
private fun IdeDiffPanel(
    dirtyTabs: List<IdeTab>,
    onSaveTab: (String) -> Unit,
    onRevertTab: (String) -> Unit
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    if (dirtyTabs.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Нет несохранённых изменений в открытых файлах",
                fontSize = TypeScale.caption,
                color = MaterialTheme.colorScheme.outline
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(dirtyTabs, key = { it.path }) { tab ->
            val diffText = remember(tab.savedContent, tab.content, tab.name) {
                IdeWorkspaceManager.computeSimpleDiff(tab.savedContent, tab.content, tab.name)
            }
            val highlightedDiff = remember(diffText, isDark) {
                highlightCodeSyntax(diffText, language = "diff", isDarkTheme = isDark)
            }

            Surface(
                shape = RunnerShapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = tab.name,
                            fontSize = TypeScale.label,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            onClick = { onRevertTab(tab.path) },
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = "Откатить",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Surface(
                            onClick = { onSaveTab(tab.path) },
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Сохранить",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = highlightedDiff,
                            fontFamily = RobotoMono,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun IdeGitPanel(
    status: IdeGitStatus,
    branches: List<IdeGitBranch>,
    commits: List<IdeGitCommitEntry>,
    githubProfile: GitHubAccountProfile?,
    githubDeviceSession: GitHubDeviceCodeSession?,
    isGitHubAuthBusy: Boolean,
    diffText: String,
    diffTitle: String,
    isBusy: Boolean,
    commitMessage: String,
    onRefresh: () -> Unit,
    onStageFile: (String?) -> Unit,
    onUnstageFile: (String) -> Unit,
    onShowDiff: (filePath: String?, staged: Boolean) -> Unit,
    onClearDiff: () -> Unit,
    onCommitMessageChange: (String) -> Unit,
    onCommit: () -> Unit,
    onCheckoutBranch: (branchName: String, createNew: Boolean) -> Unit,
    onOpenFile: (String) -> Unit,
    onStartGitHubLogin: (String?) -> Unit,
    onCancelGitHubLogin: () -> Unit,
    onSignOutGitHub: () -> Unit,
    onApplyGitHubIdentity: () -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onClone: (remoteUrl: String, folderName: String) -> Unit,
    onCreatePr: (title: String, body: String, base: String) -> Unit
) {
    var branchMenuExpanded by remember { mutableStateOf(false) }
    var showNewBranchDialog by remember { mutableStateOf(false) }
    var showGitHubDialog by remember { mutableStateOf(false) }
    var showCloneDialog by remember { mutableStateOf(false) }
    var showLogDialog by remember { mutableStateOf(false) }
    var showPrDialog by remember { mutableStateOf(false) }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        // Шапка Git-панели: ветка, переключение, diff, stage all, обновить
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box {
                Surface(
                    onClick = { if (status.isGitRepo) branchMenuExpanded = true },
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val branchLabel = status.branch ?: "нет ветки"
                        val syncBadge = buildString {
                            if (status.ahead > 0) append(" ↑${status.ahead}")
                            if (status.behind > 0) append(" ↓${status.behind}")
                        }
                        Text(
                            text = "⎇ $branchLabel$syncBadge",
                            fontFamily = RobotoMono,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (status.isGitRepo) {
                            Icon(
                                imageVector = RunnerIcons.KeyboardArrowDown,
                                contentDescription = "Переключить ветку",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }

                DropdownMenu(
                    expanded = branchMenuExpanded,
                    onDismissRequest = { branchMenuExpanded = false }
                ) {
                    branches.forEach { branch ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = if (branch.isCurrent) "✓ ${branch.name}" else branch.name,
                                    fontFamily = RobotoMono,
                                    fontSize = TypeScale.caption,
                                    fontWeight = if (branch.isCurrent) FontWeight.Bold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                branchMenuExpanded = false
                                if (!branch.isCurrent) {
                                    onCheckoutBranch(branch.name, false)
                                }
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("+ Новая ветка…", fontSize = TypeScale.caption) },
                        onClick = {
                            branchMenuExpanded = false
                            showNewBranchDialog = true
                        }
                    )
                }
            }

            if (isBusy) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            if (diffText.isNotEmpty()) {
                Surface(
                    onClick = onClearDiff,
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = "К файлам",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else if (status.isGitRepo) {
                Surface(
                    onClick = { onShowDiff(null, false) },
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        text = "Diff",
                        fontSize = 11.sp,
                        fontFamily = RobotoMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
                if (status.unstagedEntries.isNotEmpty()) {
                    Surface(
                        onClick = { onStageFile(null) },
                        shape = RunnerShapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                    ) {
                        Text(
                            text = "Stage all",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            IconButton(
                onClick = onRefresh,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = RunnerIcons.Refresh,
                    contentDescription = "Обновить Git",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )
        // Панель GitHub OAuth и удалённых операций (Push / Pull / Clone / Log / PR)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                onClick = { showGitHubDialog = true },
                shape = RunnerShapes.small,
                color = if (githubProfile != null) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Text(
                    text = if (githubProfile != null) "GitHub: @${githubProfile.login}" else "Войти в GitHub",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (githubProfile != null) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            if (status.isGitRepo) {
                Surface(
                    onClick = { if (!isBusy) onPull() },
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text("Pull", fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Surface(
                    onClick = { if (!isBusy) onPush() },
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                ) {
                    Text(
                        "Push",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Surface(
                    onClick = { showLogDialog = true },
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text(
                        "Log (${commits.size})",
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Surface(
                    onClick = { showPrDialog = true },
                    shape = RunnerShapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Text("PR", fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
            Surface(
                onClick = { showCloneDialog = true },
                shape = RunnerShapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text("Clone", fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }

        when {
            !status.errorMessage.isNullOrBlank() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = status.errorMessage,
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            diffText.isNotEmpty() -> {
                Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (diffTitle.isNotBlank()) {
                        Text(
                            text = diffTitle,
                            fontFamily = RobotoMono,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    val highlightedDiff = remember(diffText, isDark) {
                        highlightCodeSyntax(diffText, "diff", isDark)
                    }
                    Text(
                        text = highlightedDiff,
                        fontFamily = RobotoMono,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            else -> {
                val staged = status.stagedEntries
                val unstaged = status.unstagedEntries

                if (staged.isEmpty() && unstaged.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Рабочее дерево чистое — изменений нет",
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
                        if (staged.isNotEmpty()) {
                            item(key = "header_staged") {
                                Text(
                                    text = "STAGED (${staged.size})",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StatusSuccess,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            items(staged, key = { "staged_${it.path}" }) { entry ->
                                GitFileRow(
                                    entry = entry,
                                    isStagedRow = true,
                                    onOpenFile = { onOpenFile(entry.path) },
                                    onShowDiff = { onShowDiff(entry.path, true) },
                                    onToggleStage = { onUnstageFile(entry.path) }
                                )
                            }
                        }

                        if (unstaged.isNotEmpty()) {
                            item(key = "header_unstaged") {
                                Text(
                                    text = "ИЗМЕНЕНИЯ (${unstaged.size})",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            items(unstaged, key = { "unstaged_${it.path}" }) { entry ->
                                GitFileRow(
                                    entry = entry,
                                    isStagedRow = false,
                                    onOpenFile = { onOpenFile(entry.path) },
                                    onShowDiff = { onShowDiff(entry.path, false) },
                                    onToggleStage = { onStageFile(entry.path) }
                                )
                            }
                        }
                    }
                }

                // Поле ввода сообщения коммита и кнопка Commit
                if (status.isGitRepo) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.weight(1f)
                        ) {
                            BasicTextField(
                                value = commitMessage,
                                onValueChange = onCommitMessageChange,
                                singleLine = true,
                                textStyle = TextStyle(
                                    fontFamily = RobotoMono,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                decorationBox = { inner ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        if (commitMessage.isEmpty()) {
                                            Text(
                                                text = "Сообщение коммита...",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.outline
                                            )
                                        }
                                        inner()
                                    }
                                }
                            )
                        }

                        val canCommit = commitMessage.isNotBlank() && status.stagedEntries.isNotEmpty() && !isBusy
                        Surface(
                            onClick = { if (canCommit) onCommit() },
                            shape = RunnerShapes.small,
                            color = if (canCommit) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ) {
                            Text(
                                text = "Коммит",
                                fontSize = TypeScale.caption,
                                fontWeight = FontWeight.SemiBold,
                                color = if (canCommit) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.outline
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }


    if (showGitHubDialog) {
        val ctx = LocalContext.current
        var customClientId by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showGitHubDialog = false },
            title = { Text("GitHub (OAuth Device Flow)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (githubProfile != null) {
                        Text(
                            text = "Подключён аккаунт @${githubProfile.login}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = TypeScale.body
                        )
                        Text(
                            text = "${githubProfile.effectiveGitName} <${githubProfile.effectiveGitEmail}>",
                            fontFamily = RobotoMono,
                            fontSize = TypeScale.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onApplyGitHubIdentity,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Записать git user.name и user.email")
                        }
                        TextButton(
                            onClick = onSignOutGitHub,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Выйти из GitHub", color = MaterialTheme.colorScheme.error)
                        }
                    } else if (githubDeviceSession != null) {
                        Text(
                            text = "Введите этот код на GitHub:",
                            fontSize = TypeScale.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Surface(
                            shape = RunnerShapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = githubDeviceSession.userCode,
                                fontFamily = RobotoMono,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val cb = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                        as android.content.ClipboardManager
                                    cb.setPrimaryClip(
                                        android.content.ClipData.newPlainText("GitHub Code", githubDeviceSession.userCode)
                                    )
                                    android.widget.Toast.makeText(ctx, "Код скопирован", android.widget.Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Копировать")
                            }
                            Button(
                                onClick = {
                                    runCatching {
                                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(githubDeviceSession.verificationUri)))
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Открыть")
                            }
                        }
                        Text(
                            text = "Ожидаю подтверждения в браузере…",
                            fontSize = TypeScale.caption,
                            color = MaterialTheme.colorScheme.outline
                        )
                    } else {
                        Text(
                            text = "Авторизация за 2 шага без ручного создания PAT. Токен шифруется в Android Keystore (AES-256-GCM).",
                            fontSize = TypeScale.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = customClientId,
                            onValueChange = { customClientId = it },
                            label = { Text("OAuth Client ID (необязательно)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { onStartGitHubLogin(customClientId.takeIf { it.isNotBlank() }) },
                            enabled = !isGitHubAuthBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (isGitHubAuthBusy) "Запрос кода…" else "Получить код устройства")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGitHubDialog = false }) { Text("Закрыть") }
            },
            dismissButton = if (githubDeviceSession != null) {
                {
                    TextButton(onClick = onCancelGitHubLogin) { Text("Отменить вход") }
                }
            } else null
        )
    }

    if (showCloneDialog) {
        var repoUrl by remember { mutableStateOf("") }
        var folderName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCloneDialog = false },
            title = { Text("Клонировать репозиторий") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repoUrl,
                        onValueChange = { repoUrl = it },
                        label = { Text("URL репозитория") },
                        placeholder = { Text("https://github.com/user/repo.git") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = folderName,
                        onValueChange = { folderName = it },
                        label = { Text("Имя папки (необязательно)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = repoUrl.isNotBlank(),
                    onClick = {
                        onClone(repoUrl, folderName)
                        showCloneDialog = false
                    }
                ) { Text("Клонировать") }
            },
            dismissButton = {
                TextButton(onClick = { showCloneDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (showLogDialog) {
        AlertDialog(
            onDismissRequest = { showLogDialog = false },
            title = { Text("История коммитов (git log)") },
            text = {
                if (commits.isEmpty()) {
                    Text("Коммитов пока нет.", fontSize = TypeScale.caption)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        commits.forEach { commit ->
                            Column {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = commit.shortHash,
                                        fontFamily = RobotoMono,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "${commit.author} · ${commit.relativeDate}",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = commit.subject,
                                    fontSize = TypeScale.caption,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLogDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (showPrDialog) {
        var prTitle by remember { mutableStateOf("") }
        var prBody by remember { mutableStateOf("") }
        var prBase by remember { mutableStateOf("main") }
        AlertDialog(
            onDismissRequest = { showPrDialog = false },
            title = { Text("Создать Pull Request") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Ветка-источник: ${status.branch ?: "неизвестна"}",
                        fontFamily = RobotoMono,
                        fontSize = TypeScale.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = prTitle,
                        onValueChange = { prTitle = it },
                        label = { Text("Заголовок PR") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = prBase,
                        onValueChange = { prBase = it },
                        label = { Text("Целевая ветка (base)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = prBody,
                        onValueChange = { prBody = it },
                        label = { Text("Описание") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = prTitle.isNotBlank(),
                    onClick = {
                        onCreatePr(prTitle, prBody, prBase)
                        showPrDialog = false
                    }
                ) { Text("Создать PR") }
            },
            dismissButton = {
                TextButton(onClick = { showPrDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (showNewBranchDialog) {
        var newBranchName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewBranchDialog = false },
            title = { Text("Новая ветка Git") },
            text = {
                OutlinedTextField(
                    value = newBranchName,
                    onValueChange = { newBranchName = it },
                    singleLine = true,
                    placeholder = { Text("feature/my-branch") },
                    textStyle = TextStyle(fontFamily = RobotoMono, fontSize = TypeScale.body),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newBranchName.trim().isNotEmpty(),
                    onClick = {
                        onCheckoutBranch(newBranchName.trim(), true)
                        showNewBranchDialog = false
                    }
                ) {
                    Text("Создать и переключить")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewBranchDialog = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
private fun GitFileRow(
    entry: IdeGitFileEntry,
    isStagedRow: Boolean,
    onOpenFile: () -> Unit,
    onShowDiff: () -> Unit,
    onToggleStage: () -> Unit
) {
    val badgeColor = when {
        entry.isUntracked -> MaterialTheme.colorScheme.tertiary
        isStagedRow -> StatusSuccess
        entry.workTreeStatus == 'D' -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    val isDeleted = entry.indexStatus == 'D' || entry.workTreeStatus == 'D'
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = if (isDeleted) onShowDiff else onOpenFile)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            shape = RunnerShapes.tiny,
            color = badgeColor.copy(alpha = 0.16f),
            border = BorderStroke(0.5.dp, badgeColor.copy(alpha = 0.45f))
        ) {
            Text(
                text = entry.displayBadge,
                fontFamily = RobotoMono,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = badgeColor,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }

        Text(
            text = entry.path,
            fontFamily = RobotoMono,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (!entry.isUntracked) {
            Surface(
                onClick = onShowDiff,
                shape = RunnerShapes.tiny,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text(
                    text = "Diff",
                    fontSize = 10.sp,
                    fontFamily = RobotoMono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }

        Surface(
            onClick = onToggleStage,
            shape = RunnerShapes.tiny,
            color = if (isStagedRow) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
            } else {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
            }
        ) {
            Text(
                text = if (isStagedRow) "−" else "+",
                fontFamily = RobotoMono,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (isStagedRow) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp)
            )
        }
    }
}


@Composable
private fun IdeArtifactsPanel(
    artifacts: List<IdeArtifactItem>,
    onRefresh: () -> Unit,
    onOpenArtifact: (IdeArtifactItem) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Артефакты (HTML / SVG / изображения)",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRefresh, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = RunnerIcons.Refresh,
                    contentDescription = "Обновить артефакты",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )
        if (artifacts.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Созданные HTML, SVG и изображения из рабочей папки появятся здесь с живым превью и автообновлением.",
                    fontSize = TypeScale.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(artifacts, key = { it.path }) { item ->
                    Surface(
                        onClick = { onOpenArtifact(item) },
                        shape = RunnerShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = when (item.type) {
                                    IdeArtifactType.IMAGE -> RunnerIcons.Image
                                    else -> RunnerIcons.PlayCircle
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    fontSize = TypeScale.label,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.type.label} · ${item.relativePath}",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "Открыть",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
