package com.runner.ide.ui.ide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runner.ide.data.GitHubAccountProfile
import com.runner.ide.data.GitHubDeviceCodeSession
import com.runner.ide.ide.IdeGitCommitEntry
import com.runner.ide.ide.IdeGitBranch
import com.runner.ide.ide.IdeGitStatus
import com.runner.ide.ui.components.RunnerIcons
import com.runner.ide.ui.components.highlightCodeSyntax
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.TypeScale

@Composable
internal fun IdeGitPanel(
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

    IdeGitDialogs(
        status = status,
        commits = commits,
        githubProfile = githubProfile,
        githubDeviceSession = githubDeviceSession,
        isGitHubAuthBusy = isGitHubAuthBusy,
        showGitHubDialog = showGitHubDialog,
        showCloneDialog = showCloneDialog,
        showLogDialog = showLogDialog,
        showPrDialog = showPrDialog,
        showNewBranchDialog = showNewBranchDialog,
        onDismissGitHubDialog = { showGitHubDialog = false },
        onDismissCloneDialog = { showCloneDialog = false },
        onDismissLogDialog = { showLogDialog = false },
        onDismissPrDialog = { showPrDialog = false },
        onDismissNewBranchDialog = { showNewBranchDialog = false },
        onCheckoutBranch = onCheckoutBranch,
        onStartGitHubLogin = onStartGitHubLogin,
        onCancelGitHubLogin = onCancelGitHubLogin,
        onSignOutGitHub = onSignOutGitHub,
        onApplyGitHubIdentity = onApplyGitHubIdentity,
        onClone = onClone,
        onCreatePr = onCreatePr
    )
}
