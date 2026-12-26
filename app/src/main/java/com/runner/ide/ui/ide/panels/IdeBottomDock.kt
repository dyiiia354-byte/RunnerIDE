package com.runner.ide.ui.ide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.GitHubAccountProfile
import com.runner.ide.data.GitHubDeviceCodeSession
import com.runner.ide.ide.IdeArtifactItem
import com.runner.ide.ide.IdeBottomPanel
import com.runner.ide.ide.IdeGitCommitEntry
import com.runner.ide.ide.IdeGitBranch
import com.runner.ide.ide.IdeGitStatus
import com.runner.ide.ide.IdeSearchResult
import com.runner.ide.ide.IdeTab
import com.runner.ide.ide.IdeTerminalCommandRef
import com.runner.ide.ide.IdeTerminalEntry
import com.runner.ide.ide.IdeTerminalMode
import com.runner.ide.tools.FileChangeTracker
import com.runner.ide.ui.ChatMessage
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.TypeScale
import com.runner.ide.util.PluralUtils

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
                horizontalArrangement = Arrangement.spacedBy(2.dp)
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
            val screenHeightDp = LocalConfiguration.current.screenHeightDp
            val adaptivePanelHeight = (screenHeightDp * 0.34f).dp.coerceIn(150.dp, 260.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = adaptivePanelHeight)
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
internal fun BottomPanelTab(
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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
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
internal fun IdeAiReviewBar(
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
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = summaryText,
                    fontSize = TypeScale.caption,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val affectedNames = remember(checkpoint) {
                    checkpoint?.changes
                        ?.map { it.path.substringAfterLast('/').ifBlank { it.displayPath } }
                        ?.distinct()
                        .orEmpty()
                }
                if (affectedNames.isNotEmpty()) {
                    val preview = affectedNames.take(3).joinToString(", ") +
                        if (affectedNames.size > 3) " +${affectedNames.size - 3}" else ""
                    Text(
                        text = preview,
                        fontSize = 10.sp,
                        fontFamily = RobotoMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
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
                            text = "Откатить задачу",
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

