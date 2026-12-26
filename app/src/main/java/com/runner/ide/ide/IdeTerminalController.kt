package com.runner.ide.ide

import android.app.Application
import android.os.Environment
import androidx.lifecycle.viewModelScope
import com.runner.ide.data.AppSettings
import com.runner.ide.tools.ShellLog
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.ui.components.WebPreviewSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Контроллер встроенного терминала IDE: потоковый вывод sh/Termux, остановка процессов, буфер строк.
 */
internal class IdeTerminalController(private val vm: IdeViewModel) {

    private val _uiState get() = vm._uiState
    private val viewModelScope get() = vm.viewModelScope
    private fun <T : Application> getApplication(): T = vm.getApplication()
    private val terminalEntryCounter = AtomicLong(1L)
    private var commandJob: Job? = null

    @Volatile
    private var activeProcess: Process? = null
    private val stopRequested = AtomicBoolean(false)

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

        val workspaceRoot = _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath(settings.defaultWorkingDir) }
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
            vm.saveTab(tab.path) {
                runTerminalCommand(command, settings)
            }
        } else {
            runTerminalCommand(command, settings)
        }
    }

    /**
     * Останавливает текущий запущенный процесс в терминале IDE.
     */
    fun stopTerminalCommand() {
        stopRequested.set(true)
        activeProcess?.let { proc ->
            try {
                proc.destroy()
                if (proc.isAlive) {
                    proc.destroyForcibly()
                }
            } catch (_: Exception) {
                // Процесс уже завершён
            }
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
            _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath(settings.defaultWorkingDir) }
        }

        // Локальная обработка `cd <dir>` для удобной навигации в терминале IDE
        if (cmd == "cd" || cmd.startsWith("cd ")) {
            val rawArg = cmd.removePrefix("cd").trim()
            val arg = if (rawArg.length >= 2 &&
                ((rawArg.startsWith("\"") && rawArg.endsWith("\"")) ||
                    (rawArg.startsWith("'") && rawArg.endsWith("'")))
            ) {
                rawArg.substring(1, rawArg.length - 1)
            } else {
                rawArg
            }
            val target = try {
                when {
                    arg.isEmpty() || arg == "~" -> _uiState.value.workspaceRoot.ifBlank { vm.resolveRootPath(settings.defaultWorkingDir) }
                    arg.startsWith("/") -> File(arg).canonicalPath
                    else -> File(cwd, arg).canonicalPath
                }
            } catch (_: Exception) {
                ""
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

        // Останавливаем предыдущую запущенную команду перед стартом новой
        stopTerminalCommand()
        commandJob?.cancel()
        stopRequested.set(false)

        val termuxAvailable = settings.termuxEnabled &&
            TermuxBridge.isInstalled(getApplication()) &&
            TermuxBridge.hasRunCommandPermission(getApplication())

        val route = IdeWorkspaceManager.resolveTerminalBackend(
            command = cmd,
            mode = _uiState.value.terminalMode,
            termuxAvailable = termuxAvailable
        )
        val useTermux = route.backend == IdeTerminalBackend.TERMUX

        if (!useTermux) {
            val refusal = ToolDispatcher.shellRefusal(
                command = cmd,
                allowOutsideStorage = settings.shellOutsideStorage,
                allowRootShell = settings.allowRootShell
            )
            if (refusal != null) {
                ShellLog.append(getApplication(), "ОТКАЗ (IDE)", cmd)
                val refusedEntry = IdeTerminalEntry(
                    id = terminalEntryCounter.getAndIncrement(),
                    command = cmd,
                    output = refusal,
                    workingDir = cwd,
                    isError = true,
                    usedTermux = false
                )
                _uiState.update { state ->
                    state.copy(
                        activeBottomPanel = IdeBottomPanel.TERMINAL,
                        isRunningCommand = false,
                        terminalEntries = (state.terminalEntries + refusedEntry).takeLast(MAX_TERMINAL_ENTRIES),
                        terminalHistory = (listOf(cmd) + state.terminalHistory.filterNot { it == cmd }).take(25),
                        lastFailedTerminalCommand = IdeTerminalCommandRef(
                            command = cmd,
                            workingDir = cwd,
                            usedTermux = false
                        )
                    )
                }
                return
            }
        }

        val entryId = terminalEntryCounter.getAndIncrement()
        val initialEntry = IdeTerminalEntry(
            id = entryId,
            command = cmd,
            output = if (useTermux) "Выполняется в Termux…" else "",
            workingDir = cwd,
            isError = false,
            usedTermux = useTermux,
            isStreaming = true
        )

        _uiState.update { state ->
            state.copy(
                activeBottomPanel = IdeBottomPanel.TERMINAL,
                isRunningCommand = true,
                terminalEntries = (state.terminalEntries + initialEntry).takeLast(MAX_TERMINAL_ENTRIES),
                terminalHistory = (listOf(cmd) + state.terminalHistory.filterNot { it == cmd }).take(25)
            )
        }

        commandJob = viewModelScope.launch {
            if (useTermux) {
                val output = withContext(Dispatchers.IO) {
                    val escapedCwd = "'" + cwd.replace("'", "'\\''") + "'"
                    TermuxBridge.run(
                        context = getApplication(),
                        command = "cd $escapedCwd && $cmd",
                        timeoutSeconds = 60,
                        label = "Runner IDE",
                        shouldStop = { stopRequested.get() }
                    )
                }
                val isError = output.startsWith("Ошибка") ||
                    output.startsWith("Отказано") ||
                    output.startsWith("Termux не установлен") ||
                    output.startsWith("Нет разрешения") ||
                    (output.contains("код выхода:", ignoreCase = true) && !output.contains("код выхода: 0")) ||
                    (output.contains("Код выполнения:", ignoreCase = true) && !output.contains("Код выполнения: 0")) ||
                    (output.contains("Выполнено (код ", ignoreCase = true) && !output.contains("Выполнено (код 0)"))

                updateTerminalEntry(
                    entryId = entryId,
                    output = output.ifBlank { "(без вывода)" },
                    isError = isError,
                    isStreaming = false
                )
                _uiState.update { state ->
                    state.copy(
                        isRunningCommand = false,
                        lastFailedTerminalCommand = if (isError) {
                            IdeTerminalCommandRef(command = cmd, workingDir = cwd, usedTermux = true)
                        } else {
                            state.lastFailedTerminalCommand
                        }
                    )
                }
                vm.refreshTree()
            } else {
                executeStreamingLocalShell(
                    entryId = entryId,
                    cmd = cmd,
                    cwd = cwd,
                    settings = settings
                )
            }
        }
    }

    private suspend fun executeStreamingLocalShell(
        entryId: Long,
        cmd: String,
        cwd: String,
        settings: AppSettings
    ) {
        val result = withContext(Dispatchers.IO) {
            val captured = StringBuilder()
            var truncated = false
            var process: Process? = null

            try {
                val builder = ProcessBuilder("/system/bin/sh", "-c", cmd)
                    .redirectErrorStream(true)

                val effectiveDir = resolveSafeShellDir(cwd, settings.shellOutsideStorage)
                if (effectiveDir != null && effectiveDir.isDirectory) {
                    builder.directory(effectiveDir)
                }

                process = builder.start()
                activeProcess = process
                val timedOut = AtomicBoolean(false)
                val startedProcess = process
                val timeoutWatchdog = launch {
                    delay(LOCAL_SHELL_TIMEOUT_SECONDS * 1000L)
                    if (startedProcess.isAlive) {
                        timedOut.set(true)
                        startedProcess.destroy()
                        delay(1500L)
                        if (startedProcess.isAlive) {
                            startedProcess.destroyForcibly()
                        }
                    }
                }

                try {
                    var lastEmitAt = 0L
                    val chunk = CharArray(1024)
                    startedProcess.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (true) {
                            val read = reader.read(chunk)
                            if (read <= 0) break
                            val remaining = MAX_STREAM_CAPTURE_CHARS - captured.length
                            if (remaining > 0) {
                                captured.append(chunk, 0, minOf(read, remaining))
                                if (read > remaining) truncated = true
                            } else {
                                truncated = true
                            }

                            val now = System.currentTimeMillis()
                            var hasNewline = false
                            for (i in 0 until read) {
                                if (chunk[i] == '\n') {
                                    hasNewline = true
                                    break
                                }
                            }
                            if (hasNewline || now - lastEmitAt >= STREAM_FLUSH_INTERVAL_MS) {
                                lastEmitAt = now
                                updateTerminalEntry(
                                    entryId = entryId,
                                    output = captured.toString(),
                                    isError = false,
                                    isStreaming = true
                                )
                            }
                        }
                    }
                } finally {
                    timeoutWatchdog.cancel()
                }

                val finished = !timedOut.get() && startedProcess.waitFor(5, TimeUnit.SECONDS)
                if (!finished) {
                    process.destroy()
                    if (!process.waitFor(2, TimeUnit.SECONDS)) {
                        process.destroyForcibly()
                    }
                    ShellLog.append(getApplication(), "ТАЙМАУТ (IDE)", cmd)
                    val text = buildString {
                        val body = captured.toString().trimEnd()
                        if (body.isNotBlank()) appendLine(body)
                        append("[Остановлено по таймауту ${LOCAL_SHELL_TIMEOUT_SECONDS}с]")
                    }
                    return@withContext text to true
                }

                val exitCode = process.exitValue()
                val stopped = stopRequested.get()
                val statusTag = when {
                    stopped -> "ОСТАНОВЛЕНО (IDE)"
                    exitCode == 0 -> "OK (IDE)"
                    else -> "КОД $exitCode (IDE)"
                }
                ShellLog.append(getApplication(), statusTag, cmd)

                val finalOutput = buildString {
                    val body = captured.toString().trimEnd()
                    if (body.isNotBlank()) {
                        append(body)
                    } else if (!stopped && exitCode == 0) {
                        append("(без вывода)")
                    }
                    if (truncated) {
                        if (isNotEmpty()) append("\n")
                        append("[Вывод обрезан по лимиту ${MAX_STREAM_CAPTURE_CHARS / 1024} КБ]")
                    }
                    if (stopped) {
                        if (isNotEmpty()) append("\n")
                        append("[Остановлено пользователем]")
                    } else if (exitCode != 0) {
                        if (isNotEmpty()) append("\n")
                        append("[Код выхода: $exitCode]")
                    }
                }
                finalOutput to (exitCode != 0 && !stopped)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val stopped = stopRequested.get()
                if (stopped) {
                    val partial = captured.toString().trimEnd()
                    val text = if (partial.isNotBlank()) {
                        "$partial\n[Остановлено пользователем]"
                    } else {
                        "[Остановлено пользователем]"
                    }
                    text to false
                } else {
                    ShellLog.append(getApplication(), "ОШИБКА (IDE)", cmd)
                    ("Ошибка запуска sh: ${e.localizedMessage ?: e.message ?: "неизвестная ошибка"}") to true
                }
            } finally {
                if (activeProcess === process) {
                    activeProcess = null
                }
            }
        }

        updateTerminalEntry(
            entryId = entryId,
            output = result.first,
            isError = result.second,
            isStreaming = false
        )
        _uiState.update { state ->
            state.copy(
                isRunningCommand = false,
                lastFailedTerminalCommand = if (result.second) {
                    IdeTerminalCommandRef(command = cmd, workingDir = cwd, usedTermux = false)
                } else {
                    state.lastFailedTerminalCommand
                }
            )
        }
        vm.refreshTree()
    }

    private fun resolveSafeShellDir(cwd: String, allowOutsideStorage: Boolean): File? {
        return try {
            val candidate = File(cwd).canonicalFile
            if (allowOutsideStorage) {
                if (candidate.isDirectory) candidate else null
            } else {
                val root = Environment.getExternalStorageDirectory().canonicalFile
                if (candidate.isDirectory &&
                    (candidate.canonicalPath == root.canonicalPath ||
                        candidate.canonicalPath.startsWith("${root.canonicalPath}/"))
                ) {
                    candidate
                } else {
                    root
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun updateTerminalEntry(
        entryId: Long,
        output: String,
        isError: Boolean,
        isStreaming: Boolean
    ) {
        _uiState.update { state ->
            state.copy(
                terminalEntries = state.terminalEntries.map { entry ->
                    if (entry.id == entryId) {
                        entry.copy(
                            output = output,
                            isError = isError,
                            isStreaming = isStreaming
                        )
                    } else {
                        entry
                    }
                }
            )
        }
    }

    fun clearTerminal() {
        _uiState.update { it.copy(terminalEntries = emptyList()) }
    }

    // --- Быстрый переход к файлу (Ctrl+P) ---

    companion object {
        private const val MAX_TERMINAL_ENTRIES = 100
        private const val MAX_STREAM_CAPTURE_CHARS = 64 * 1024
        private const val STREAM_FLUSH_INTERVAL_MS = 60L
        private const val LOCAL_SHELL_TIMEOUT_SECONDS = 300L
    }
}
