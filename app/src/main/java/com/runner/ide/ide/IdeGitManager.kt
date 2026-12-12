package com.runner.ide.ide

import android.content.Context
import com.runner.ide.tools.TermuxBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Результат выполнения Git-операции поверх TermuxBridge (или локального git, если он есть в PATH).
 */
data class IdeGitCommandResult(
    val success: Boolean,
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int = 0,
    val errorMessage: String? = null
)

/**
 * Базовый Git-менеджер для Runner IDE:
 * `git status`, `git diff`, `git add / reset`, `git commit`, `git branch / checkout`.
 */
object IdeGitManager {

    internal fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    /**
     * Находит корень Git-репозитория, поднимаясь от [startDir] вверх до папки с `.git`.
     */
    fun findGitRoot(startDir: File): File? {
        var current: File? = if (startDir.isFile) startDir.parentFile else startDir
        while (current != null) {
            if (File(current, ".git").exists()) return current
            current = current.parentFile
        }
        return null
    }

    internal fun buildStatusCommand(repoRoot: String): String =
        "git -C ${shellQuote(repoRoot)} -c core.quotepath=false status --porcelain=v1 -b"

    internal fun buildBranchesCommand(repoRoot: String): String =
        "git -C ${shellQuote(repoRoot)} branch -a"

    internal fun buildDiffCommand(
        repoRoot: String,
        filePath: String? = null,
        staged: Boolean = false
    ): String {
        val stagedFlag = if (staged) "--cached " else ""
        val pathArg = filePath?.takeIf { it.isNotBlank() }?.let { " -- ${shellQuote(it)}" }.orEmpty()
        return "git -C ${shellQuote(repoRoot)} -c core.quotepath=false diff ${stagedFlag}--no-color$pathArg"
    }

    internal fun buildStageCommand(repoRoot: String, filePath: String? = null): String {
        val target = filePath?.takeIf { it.isNotBlank() }?.let { "-- ${shellQuote(it)}" } ?: "-A"
        return "git -C ${shellQuote(repoRoot)} add $target"
    }

    internal fun buildUnstageCommand(repoRoot: String, filePath: String): String =
        "git -C ${shellQuote(repoRoot)} reset HEAD -- ${shellQuote(filePath)}"

    internal fun buildCommitCommand(repoRoot: String, message: String): String =
        "git -C ${shellQuote(repoRoot)} commit -m ${shellQuote(message.trim())}"

    internal fun buildCheckoutCommand(
        repoRoot: String,
        branchName: String,
        createNew: Boolean = false
    ): String {
        val cleanBranch = branchName.trim()
            .removePrefix("remotes/")
            .removePrefix("origin/")
        val flag = if (createNew) "-b " else ""
        return "git -C ${shellQuote(repoRoot)} checkout $flag${shellQuote(cleanBranch)}"
    }

    /**
     * Разбирает вывод `git status --porcelain=v1 -b`.
     */
    fun parseGitStatusPorcelain(output: String): IdeGitStatus {
        val lines = output.lines().filter { it.isNotEmpty() }
        if (lines.isEmpty()) {
            return IdeGitStatus(isGitRepo = true)
        }

        var branch: String? = null
        var upstream: String? = null
        var ahead = 0
        var behind = 0
        val entries = ArrayList<IdeGitFileEntry>()

        for (line in lines) {
            if (line.startsWith("## ")) {
                val header = line.removePrefix("## ").trim()
                when {
                    header.startsWith("No commits yet on ") -> {
                        branch = header.removePrefix("No commits yet on ").trim()
                    }
                    header.startsWith("HEAD (no branch)") -> {
                        branch = "HEAD (detached)"
                    }
                    else -> {
                        val bracketIdx = header.indexOf(" [")
                        val branchPart = if (bracketIdx >= 0) header.substring(0, bracketIdx) else header
                        val trackingPart = if (bracketIdx >= 0) {
                            header.substring(bracketIdx + 2).removeSuffix("]")
                        } else ""

                        val dotsIdx = branchPart.indexOf("...")
                        if (dotsIdx >= 0) {
                            branch = branchPart.substring(0, dotsIdx).trim()
                            upstream = branchPart.substring(dotsIdx + 3).trim()
                        } else {
                            branch = branchPart.trim()
                        }

                        if (trackingPart.isNotEmpty()) {
                            Regex("""ahead\s+(\d+)""").find(trackingPart)?.groupValues?.get(1)?.toIntOrNull()?.let {
                                ahead = it
                            }
                            Regex("""behind\s+(\d+)""").find(trackingPart)?.groupValues?.get(1)?.toIntOrNull()?.let {
                                behind = it
                            }
                        }
                    }
                }
                continue
            }

            if (line.length < 4) continue
            val x = line[0]
            val y = line[1]
            val rawPath = line.substring(3).trim()
            val (path, originalPath) = if (rawPath.contains(" -> ")) {
                val parts = rawPath.split(" -> ", limit = 2)
                parts[1].trim('"', ' ') to parts[0].trim('"', ' ')
            } else {
                rawPath.trim('"') to null
            }

            entries.add(
                IdeGitFileEntry(
                    path = path,
                    indexStatus = x,
                    workTreeStatus = y,
                    originalPath = originalPath
                )
            )
        }

        return IdeGitStatus(
            branch = branch,
            upstream = upstream,
            ahead = ahead,
            behind = behind,
            entries = entries,
            isGitRepo = true
        )
    }

    /**
     * Разбирает вывод `git branch -a`.
     */
    fun parseGitBranches(output: String): List<IdeGitBranch> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<IdeGitBranch>()

        for (rawLine in output.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.contains(" -> ")) continue
            val isCurrent = rawLine.startsWith("*")
            val cleanName = trimmed.removePrefix("*").trim()
            if (cleanName.startsWith("(HEAD detached")) continue

            val isRemote = cleanName.startsWith("remotes/")
            val displayName = if (isRemote) cleanName.removePrefix("remotes/") else cleanName
            if (seen.add(displayName)) {
                result.add(
                    IdeGitBranch(
                        name = displayName,
                        isCurrent = isCurrent,
                        isRemote = isRemote
                    )
                )
            }
        }
        return result
    }

    suspend fun fetchStatus(context: Context, repoRoot: String): IdeGitStatus {
        val rootDir = File(repoRoot)
        val gitRoot = if (rootDir.exists()) findGitRoot(rootDir) else null
        if (gitRoot == null) {
            return IdeGitStatus(
                branch = IdeWorkspaceManager.detectGitBranch(rootDir),
                isGitRepo = false,
                errorMessage = "В этой папке нет Git-репозитория (.git не найден)"
            )
        }
        val effectiveRoot = gitRoot.absolutePath
        val res = executeGit(context, effectiveRoot, buildStatusCommand(effectiveRoot))
        if (!res.success) {
            return IdeGitStatus(
                branch = IdeWorkspaceManager.detectGitBranch(rootDir),
                isGitRepo = true,
                errorMessage = res.errorMessage ?: res.stderr.ifBlank { "Не удалось выполнить git status" }
            )
        }
        return parseGitStatusPorcelain(res.stdout)
    }

    suspend fun fetchBranches(context: Context, repoRoot: String): Result<List<IdeGitBranch>> {
        val res = executeGit(context, repoRoot, buildBranchesCommand(repoRoot))
        return if (res.success) {
            Result.success(parseGitBranches(res.stdout))
        } else {
            Result.failure(IllegalStateException(res.errorMessage ?: res.stderr.ifBlank { "Ошибка git branch" }))
        }
    }

    suspend fun fetchDiff(
        context: Context,
        repoRoot: String,
        filePath: String? = null,
        staged: Boolean = false
    ): Result<String> {
        val res = executeGit(context, repoRoot, buildDiffCommand(repoRoot, filePath, staged))
        return if (res.success) {
            Result.success(res.stdout)
        } else {
            Result.failure(IllegalStateException(res.errorMessage ?: res.stderr.ifBlank { "Ошибка git diff" }))
        }
    }

    suspend fun stageFile(context: Context, repoRoot: String, filePath: String? = null): IdeGitCommandResult =
        executeGit(context, repoRoot, buildStageCommand(repoRoot, filePath))

    suspend fun unstageFile(context: Context, repoRoot: String, filePath: String): IdeGitCommandResult =
        executeGit(context, repoRoot, buildUnstageCommand(repoRoot, filePath))

    suspend fun commit(context: Context, repoRoot: String, message: String): IdeGitCommandResult {
        if (message.isBlank()) {
            return IdeGitCommandResult(
                success = false,
                exitCode = 1,
                errorMessage = "Введите сообщение коммита"
            )
        }
        return executeGit(context, repoRoot, buildCommitCommand(repoRoot, message))
    }

    suspend fun checkoutBranch(
        context: Context,
        repoRoot: String,
        branchName: String,
        createNew: Boolean = false
    ): IdeGitCommandResult {
        if (branchName.isBlank()) {
            return IdeGitCommandResult(
                success = false,
                exitCode = 1,
                errorMessage = "Укажите имя ветки"
            )
        }
        return executeGit(context, repoRoot, buildCheckoutCommand(repoRoot, branchName, createNew))
    }

    private suspend fun executeGit(
        context: Context,
        repoRoot: String,
        command: String
    ): IdeGitCommandResult {
        val termuxReady = TermuxBridge.isInstalled(context) &&
            TermuxBridge.hasRunCommandPermission(context)

        if (termuxReady) {
            val res = withContext(Dispatchers.IO) {
                TermuxBridge.runRaw(
                    context = context,
                    command = command,
                    workingDir = repoRoot,
                    timeoutSeconds = 30
                )
            }
            val internalErr = res.err != TermuxBridge.ERRNO_SUCCESS || res.errMsg.isNotBlank()
            val ok = !internalErr && res.exitCode == 0
            val errText = when {
                res.errMsg.isNotBlank() -> res.errMsg
                internalErr -> "Ошибка Termux (код ${res.err})"
                res.exitCode != 0 -> res.stderr.ifBlank { res.stdout }.ifBlank { "git завершился с кодом ${res.exitCode}" }
                else -> null
            }
            return IdeGitCommandResult(
                success = ok,
                stdout = res.stdout,
                stderr = res.stderr,
                exitCode = res.exitCode,
                errorMessage = errText
            )
        }

        // Резервный запуск через локальный sh (если git установлен в системе)
        return withContext(Dispatchers.IO) {
            try {
                val proc = ProcessBuilder("sh", "-c", command)
                    .directory(File(repoRoot))
                    .start()
                val finished = proc.waitFor(20, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@withContext IdeGitCommandResult(
                        success = false,
                        exitCode = 124,
                        errorMessage = "Таймаут выполнения git"
                    )
                }
                val stdout = proc.inputStream.bufferedReader(Charsets.UTF_8).readText()
                val stderr = proc.errorStream.bufferedReader(Charsets.UTF_8).readText()
                val exit = proc.exitValue()
                val errMsg = if (exit != 0) {
                    if (stderr.contains("not found", ignoreCase = true) || exit == 127) {
                        "Для работы Git нужен Termux с установленным пакетом git и разрешением RUN_COMMAND."
                    } else {
                        stderr.ifBlank { stdout }.ifBlank { "git завершился с кодом $exit" }
                    }
                } else null
                IdeGitCommandResult(
                    success = exit == 0,
                    stdout = stdout,
                    stderr = stderr,
                    exitCode = exit,
                    errorMessage = errMsg
                )
            } catch (e: Exception) {
                IdeGitCommandResult(
                    success = false,
                    exitCode = 1,
                    errorMessage = "Для работы Git нужен Termux (установите git и выдайте разрешение RUN_COMMAND): ${e.message}"
                )
            }
        }
    }
}
