package com.runner.ide.ui.ide

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import com.runner.ide.data.GitHubAccountProfile
import com.runner.ide.data.GitHubDeviceCodeSession
import com.runner.ide.ide.IdeGitCommitEntry
import com.runner.ide.ide.IdeGitFileEntry
import com.runner.ide.ide.IdeGitStatus
import com.runner.ide.ui.theme.RobotoMono
import com.runner.ide.ui.theme.RunnerShapes
import com.runner.ide.ui.theme.StatusSuccess
import com.runner.ide.ui.theme.TypeScale

@Composable
internal fun IdeGitDialogs(
    status: IdeGitStatus,
    commits: List<IdeGitCommitEntry>,
    githubProfile: GitHubAccountProfile?,
    githubDeviceSession: GitHubDeviceCodeSession?,
    isGitHubAuthBusy: Boolean,
    showGitHubDialog: Boolean,
    showCloneDialog: Boolean,
    showLogDialog: Boolean,
    showPrDialog: Boolean,
    showNewBranchDialog: Boolean,
    onDismissGitHubDialog: () -> Unit,
    onDismissCloneDialog: () -> Unit,
    onDismissLogDialog: () -> Unit,
    onDismissPrDialog: () -> Unit,
    onDismissNewBranchDialog: () -> Unit,
    onCheckoutBranch: (branchName: String, createNew: Boolean) -> Unit,
    onStartGitHubLogin: (String?) -> Unit,
    onCancelGitHubLogin: () -> Unit,
    onSignOutGitHub: () -> Unit,
    onApplyGitHubIdentity: () -> Unit,
    onClone: (remoteUrl: String, folderName: String) -> Unit,
    onCreatePr: (title: String, body: String, base: String) -> Unit
) {
    if (showGitHubDialog) {
        val ctx = LocalContext.current
        var customClientId by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { onDismissGitHubDialog() },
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
                TextButton(onClick = { onDismissGitHubDialog() }) { Text("Закрыть") }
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
            onDismissRequest = { onDismissCloneDialog() },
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
                        onDismissCloneDialog()
                    }
                ) { Text("Клонировать") }
            },
            dismissButton = {
                TextButton(onClick = { onDismissCloneDialog() }) { Text("Отмена") }
            }
        )
    }

    if (showLogDialog) {
        AlertDialog(
            onDismissRequest = { onDismissLogDialog() },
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
                TextButton(onClick = { onDismissLogDialog() }) { Text("Закрыть") }
            }
        )
    }

    if (showPrDialog) {
        var prTitle by remember { mutableStateOf("") }
        var prBody by remember { mutableStateOf("") }
        var prBase by remember { mutableStateOf("main") }
        AlertDialog(
            onDismissRequest = { onDismissPrDialog() },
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
                        onDismissPrDialog()
                    }
                ) { Text("Создать PR") }
            },
            dismissButton = {
                TextButton(onClick = { onDismissPrDialog() }) { Text("Отмена") }
            }
        )
    }

    if (showNewBranchDialog) {
        var newBranchName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { onDismissNewBranchDialog() },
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
                        onDismissNewBranchDialog()
                    }
                ) {
                    Text("Создать и переключить")
                }
            },
            dismissButton = {
                TextButton(onClick = { onDismissNewBranchDialog() }) {
                    Text("Отмена")
                }
            }
        )
    }
}

@Composable
internal fun GitFileRow(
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

