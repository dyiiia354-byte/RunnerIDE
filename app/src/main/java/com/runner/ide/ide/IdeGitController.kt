package com.runner.ide.ide

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.runner.ide.data.GitHubAuthManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * Контроллер Git и GitHub OAuth операций в IDE.
 */
internal class IdeGitController(private val vm: IdeViewModel) {

    private val _uiState get() = vm._uiState
    private val viewModelScope get() = vm.viewModelScope
    private fun <T : Application> getApplication(): T = vm.getApplication()
    private var gitJob: Job? = null
    private var githubAuthJob: Job? = null

    fun refreshGitStatus() {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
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
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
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
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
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
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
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
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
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
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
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
                vm.reloadCleanTabsFromDisk()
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
                shouldCancel = { coroutineContext[Job]?.isActive != true }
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
                val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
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
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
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
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true, statusMessage = "Выполняю git pull…") }
            val res = IdeGitManager.pull(getApplication(), rootPath)
            if (res.success) {
                _uiState.update { it.copy(statusMessage = "git pull выполнен") }
                vm.reloadCleanTabsFromDisk()
                refreshGitStatus()
            } else {
                _uiState.update {
                    it.copy(isGitBusy = false, statusMessage = res.errorMessage ?: "Ошибка git pull")
                }
            }
        }
    }

    fun gitPush() {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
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
        val baseDir = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
        val cleanName = folderName.trim().ifBlank {
            remoteUrl.trim().substringAfterLast('/').removeSuffix(".git").ifBlank { "cloned-repo" }
        }
        val targetPath = File(baseDir, cleanName).absolutePath
        viewModelScope.launch {
            _uiState.update { it.copy(isGitBusy = true, statusMessage = "Клонирую $cleanName…") }
            val res = IdeGitManager.cloneRepository(getApplication(), remoteUrl.trim(), targetPath)
            if (res.success) {
                _uiState.update { it.copy(isGitBusy = false, statusMessage = "Клонировано в $cleanName") }
                vm.syncWorkspace(targetPath)
                refreshGitStatus()
            } else {
                _uiState.update {
                    it.copy(isGitBusy = false, statusMessage = res.errorMessage ?: "Ошибка git clone")
                }
            }
        }
    }

    fun createGitHubPullRequest(title: String, body: String, baseBranch: String) {
        val rootPath = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath("") }
        val headBranch = _uiState.value.gitStatus.branch.orEmpty().trim()
        if (headBranch.isEmpty() || headBranch.startsWith("HEAD")) {
            _uiState.update {
                it.copy(statusMessage = "Не удалось определить текущую ветку (переключитесь с detached HEAD)")
            }
            return
        }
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

}
