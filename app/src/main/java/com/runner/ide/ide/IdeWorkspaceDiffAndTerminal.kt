package com.runner.ide.ide

import java.io.File
import java.util.Locale

/**
 * Хелперы Git-ветки, маршрутизации терминала, промпта починки ошибок и Myers-диффа
 * для [IdeWorkspaceManager].
 */
internal object IdeWorkspaceDiffAndTerminal {

    /** Утилиты и тулчейны, которые в Android обычно доступны только в окружении Termux. */
    private val TERMUX_TOOLCHAIN_COMMANDS = setOf(
        "python", "python3", "pip", "pip3", "pytest",
        "node", "npm", "npx", "yarn", "pnpm", "bun", "deno",
        "git", "gh",
        "pkg", "apt", "apt-get", "dpkg",
        "clang", "clang++", "gcc", "g++", "cc", "c++", "make", "cmake", "ninja",
        "cargo", "rustc", "rustup",
        "go", "gofmt",
        "ruby", "gem", "bundle", "php", "composer", "perl",
        "java", "javac", "kotlinc", "gradle", "gradlew",
        "dart", "flutter",
        "ffmpeg", "ffprobe", "convert", "magick",
        "curl", "wget", "ssh", "scp", "sftp", "rsync",
        "jq", "yq", "rg", "fd", "fzf", "tmux", "vim", "nvim", "nano",
        "sqlite3", "zip", "unzip", "7z", "tar"
    )

    /** Команды, для которых предпочтителен локальный потоковый Android sh. */
    private val LOCAL_STREAMING_SH_COMMANDS = setOf(
        "ls", "pwd", "cat", "head", "tail", "grep", "egrep", "fgrep", "find",
        "wc", "echo", "printf", "mkdir", "rmdir", "rm", "cp", "mv", "touch",
        "stat", "chmod", "chown", "du", "df", "env", "printenv", "id", "whoami",
        "uname", "date", "ps", "top", "ping", "logcat", "getprop", "setprop",
        "pm", "am", "dumpsys", "sh", "sleep", "seq", "sort", "uniq", "cut",
        "tr", "sed", "awk", "xargs", "test", "[", "true", "false", "which",
        "realpath", "basename", "dirname", "md5sum", "sha256sum", "for", "while", "if"
    )

    private const val MAX_MYERS_EDIT_DISTANCE = 2000
    private const val DIFF_CONTEXT_LINES = 2
    private const val MAX_TERMINAL_FIX_OUTPUT_CHARS = 6_000

    private enum class DiffOpKind { EQUAL, DELETE, INSERT }

    private data class DiffOp(
        val kind: DiffOpKind,
        val text: String,
        val oldLine: Int,
        val newLine: Int
    )

    /**
     * Читает имя текущей ветки Git из `.git/HEAD` без вызова shell.
     */
    fun detectGitBranch(root: File): String? {
        val headFile = File(root, ".git/HEAD")
        if (!headFile.exists() || !headFile.isFile) return null
        return try {
            val text = headFile.readText(Charsets.UTF_8).trim()
            when {
                text.startsWith("ref: refs/heads/") -> text.removePrefix("ref: refs/heads/").trim()
                text.startsWith("ref: ") -> text.removePrefix("ref: ").substringAfterLast('/').trim()
                text.length >= 7 -> text.take(7)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Формирует структурированный контекст ошибки терминала для подстановки в поле ввода AI-панели.
     * Не отправляет запрос автоматически — пользователь может дописать уточнение и отправить сам.
     */
    fun buildTerminalFixPrompt(
        entry: IdeTerminalEntry,
        activeTab: IdeTab?,
        maxOutputChars: Int = MAX_TERMINAL_FIX_OUTPUT_CHARS
    ): String {
        val rawOutput = entry.output.trim()
        val boundedOutput = if (rawOutput.length > maxOutputChars) {
            "…(начало вывода обрезано)\n" + rawOutput.takeLast(maxOutputChars)
        } else {
            rawOutput.ifEmpty { "(вывод отсутствует)" }
        }
        val backendLabel = if (entry.usedTermux) "Termux" else "sh"

        return buildString {
            appendLine("Почини ошибку выполнения команды в терминале:")
            appendLine("Команда: `${entry.command}` ($backendLabel)")
            if (entry.workingDir.isNotBlank()) {
                appendLine("Рабочая папка (cwd): `${entry.workingDir}`")
            }
            if (activeTab != null && activeTab.loadError == null) {
                appendLine("Активный файл: `${activeTab.path}` (${activeTab.language}, строка ${activeTab.cursorLine})")
            }
            appendLine()
            appendLine("Вывод / стектрейс ошибки:")
            appendLine("```")
            appendLine(boundedOutput)
            appendLine("```")
            append("Уточнение: ")
        }
    }

    /**
     * Подбирает shell-команду для быстрого запуска открытого файла.
     * Для HTML/SVG возвращает null — они открываются во встроенном WebPreview.
     */
    fun buildRunCommandForFile(file: File, workingDir: File?): String? {
        if (IdeWorkspaceManager.isWebPreviewable(file.name)) return null
        val quotedPath = shellQuote(file.absolutePath)
        val ext = file.extension.lowercase()
        return when (ext) {
            "py" -> "python3 $quotedPath"
            "sh", "bash" -> "sh $quotedPath"
            "js", "mjs", "cjs" -> "node $quotedPath"
            "ts" -> "npx ts-node $quotedPath"
            "rb" -> "ruby $quotedPath"
            "php" -> "php $quotedPath"
            "go" -> "go run $quotedPath"
            "dart" -> "dart run $quotedPath"
            "c" -> "cc $quotedPath -o /tmp/runner_out && /tmp/runner_out"
            "cpp", "cc", "cxx" -> "c++ $quotedPath -o /tmp/runner_out && /tmp/runner_out"
            "rs" -> "rustc $quotedPath -o /tmp/runner_out && /tmp/runner_out"
            "kt" -> "kotlinc $quotedPath -include-runtime -d /tmp/runner_out.jar && java -jar /tmp/runner_out.jar"
            "kts" -> {
                if (file.name == "build.gradle.kts" && workingDir != null && File(workingDir, "gradlew").exists()) {
                    "./gradlew assembleDebug"
                } else {
                    "kotlinc -script $quotedPath"
                }
            }
            "java" -> "java $quotedPath"
            else -> null
        }
    }

    /**
     * Определяет исполнитель команды терминала для режимов Авто | sh | Termux.
     * В режиме Авто учитывает доступность Termux, требуемые утилиты и необходимость
     * потокового вывода (в локальном sh вывод идёт в реальном времени с кнопкой остановки).
     */
    fun resolveTerminalBackend(
        command: String,
        mode: IdeTerminalMode,
        termuxAvailable: Boolean
    ): IdeTerminalRoute {
        return when (mode) {
            IdeTerminalMode.SH -> IdeTerminalRoute(
                backend = IdeTerminalBackend.SH,
                reason = "выбран локальный sh"
            )
            IdeTerminalMode.TERMUX -> IdeTerminalRoute(
                backend = IdeTerminalBackend.TERMUX,
                reason = "выбран Termux"
            )
            IdeTerminalMode.AUTO -> {
                if (!termuxAvailable) {
                    return IdeTerminalRoute(
                        backend = IdeTerminalBackend.SH,
                        reason = "Termux недоступен"
                    )
                }
                val primary = extractPrimaryExecutable(command)
                when {
                    primary in TERMUX_TOOLCHAIN_COMMANDS -> IdeTerminalRoute(
                        backend = IdeTerminalBackend.TERMUX,
                        reason = "инструмент $primary доступен в Termux"
                    )
                    primary in LOCAL_STREAMING_SH_COMMANDS -> IdeTerminalRoute(
                        backend = IdeTerminalBackend.SH,
                        reason = "потоковый локальный sh"
                    )
                    else -> IdeTerminalRoute(
                        backend = IdeTerminalBackend.TERMUX,
                        reason = "окружение Termux по умолчанию"
                    )
                }
            }
        }
    }

    private fun extractPrimaryExecutable(command: String): String {
        val segments = command
            .split(Regex("""&&|\|\||;|\|"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        for (segment in segments) {
            val tokens = segment.split(Regex("""\s+""")).filter { it.isNotEmpty() }
            var idx = 0
            while (idx < tokens.size && isEnvAssignment(tokens[idx])) {
                idx++
            }
            val raw = tokens.getOrNull(idx) ?: continue
            val normalized = raw
                .trim('\'', '"')
                .substringAfterLast('/')
                .lowercase()
            if (normalized == "cd" || normalized == "export" || normalized == "env") {
                continue
            }
            return normalized
        }
        return ""
    }

    private fun isEnvAssignment(token: String): Boolean {
        val eq = token.indexOf('=')
        if (eq <= 0) return false
        val name = token.substring(0, eq)
        return name.all { it.isLetterOrDigit() || it == '_' } && !name[0].isDigit()
    }

    /**
     * Генерирует корректный unified diff на базе алгоритма Myers (SES),
     * чтобы вставки и удаления строк не вызывали каскадного сдвига всего файла.
     */
    fun computeSimpleDiff(original: String, modified: String, fileName: String): String {
        if (original == modified) return ""

        val oldLines = splitDiffLines(original)
        val newLines = splitDiffLines(modified)
        val ops = buildMyersDiffOps(oldLines, newLines)
        if (ops.none { it.kind != DiffOpKind.EQUAL }) return ""

        val sb = StringBuilder()
        sb.appendLine("--- a/$fileName")
        sb.appendLine("+++ b/$fileName")

        // Собираем интервалы изменённых операций с контекстом и сливаем пересекающиеся ханки
        val hunks = ArrayList<IntRange>()
        var idx = 0
        while (idx < ops.size) {
            if (ops[idx].kind != DiffOpKind.EQUAL) {
                val start = (idx - DIFF_CONTEXT_LINES).coerceAtLeast(0)
                var end = idx
                while (end < ops.size) {
                    if (ops[end].kind != DiffOpKind.EQUAL) {
                        end++
                        continue
                    }
                    // Проверяем, есть ли следующее изменение в пределах 2 * DIFF_CONTEXT_LINES
                    var lookahead = end
                    while (lookahead < ops.size &&
                        lookahead - end <= DIFF_CONTEXT_LINES * 2 &&
                        ops[lookahead].kind == DiffOpKind.EQUAL
                    ) {
                        lookahead++
                    }
                    if (lookahead < ops.size && ops[lookahead].kind != DiffOpKind.EQUAL) {
                        end = lookahead
                    } else {
                        break
                    }
                }
                val hunkEnd = (end + DIFF_CONTEXT_LINES - 1).coerceAtMost(ops.lastIndex)
                hunks.add(start..hunkEnd)
                idx = hunkEnd + 1
            } else {
                idx++
            }
        }

        for (hunk in hunks) {
            var oldCount = 0
            var newCount = 0
            var firstOldLine = -1
            var firstNewLine = -1
            for (i in hunk) {
                val op = ops[i]
                if (op.kind != DiffOpKind.INSERT) {
                    if (firstOldLine < 0) firstOldLine = op.oldLine
                    oldCount++
                }
                if (op.kind != DiffOpKind.DELETE) {
                    if (firstNewLine < 0) firstNewLine = op.newLine
                    newCount++
                }
            }
            val oldStart = if (oldCount == 0) {
                ops[hunk.first].oldLine.coerceAtLeast(0)
            } else {
                firstOldLine
            }
            val newStart = if (newCount == 0) {
                ops[hunk.first].newLine.coerceAtLeast(0)
            } else {
                firstNewLine
            }

            sb.appendLine("@@ -$oldStart,$oldCount +$newStart,$newCount @@")
            for (i in hunk) {
                val op = ops[i]
                when (op.kind) {
                    DiffOpKind.EQUAL -> sb.appendLine(" ${op.text}")
                    DiffOpKind.DELETE -> sb.appendLine("-${op.text}")
                    DiffOpKind.INSERT -> sb.appendLine("+${op.text}")
                }
            }
        }

        return sb.toString().trimEnd()
    }

    private fun splitDiffLines(text: String): List<String> =
        if (text.isEmpty()) emptyList() else text.split('\n')

    private fun buildMyersDiffOps(oldLines: List<String>, newLines: List<String>): List<DiffOp> {
        val totalOld = oldLines.size
        val totalNew = newLines.size

        // Отсекаем общие префикс и суффикс, чтобы минимизировать размер задачи для Myers
        var prefix = 0
        while (prefix < totalOld && prefix < totalNew && oldLines[prefix] == newLines[prefix]) {
            prefix++
        }
        var suffix = 0
        while (suffix < (totalOld - prefix) &&
            suffix < (totalNew - prefix) &&
            oldLines[totalOld - 1 - suffix] == newLines[totalNew - 1 - suffix]
        ) {
            suffix++
        }

        val midA = oldLines.subList(prefix, totalOld - suffix)
        val midB = newLines.subList(prefix, totalNew - suffix)
        val midKinds = computeMyersMiddleOps(midA, midB)

        val result = ArrayList<DiffOp>(prefix + midKinds.size + suffix)
        var oldNum = 1
        var newNum = 1

        for (i in 0 until prefix) {
            result.add(DiffOp(DiffOpKind.EQUAL, oldLines[i], oldNum, newNum))
            oldNum++
            newNum++
        }

        for ((kind, text) in midKinds) {
            when (kind) {
                DiffOpKind.EQUAL -> {
                    result.add(DiffOp(DiffOpKind.EQUAL, text, oldNum, newNum))
                    oldNum++
                    newNum++
                }
                DiffOpKind.DELETE -> {
                    result.add(DiffOp(DiffOpKind.DELETE, text, oldNum, newNum - 1))
                    oldNum++
                }
                DiffOpKind.INSERT -> {
                    result.add(DiffOp(DiffOpKind.INSERT, text, oldNum - 1, newNum))
                    newNum++
                }
            }
        }

        for (i in (totalOld - suffix) until totalOld) {
            result.add(DiffOp(DiffOpKind.EQUAL, oldLines[i], oldNum, newNum))
            oldNum++
            newNum++
        }

        return result
    }

    private fun computeMyersMiddleOps(
        a: List<String>,
        b: List<String>
    ): List<Pair<DiffOpKind, String>> {
        val n = a.size
        val m = b.size
        if (n == 0 && m == 0) return emptyList()
        if (n == 0) return b.map { DiffOpKind.INSERT to it }
        if (m == 0) return a.map { DiffOpKind.DELETE to it }

        val maxD = minOf(n + m, MAX_MYERS_EDIT_DISTANCE)
        val offset = maxD
        val v = IntArray(2 * maxD + 1)
        val trace = ArrayList<IntArray>(minOf(maxD + 1, 64))

        var foundD = -1
        outer@ for (d in 0..maxD) {
            trace.add(v.copyOfRange(offset - d, offset + d + 1))
            var k = -d
            while (k <= d) {
                val xStart = if (k == -d || (k != d && v[k - 1 + offset] < v[k + 1 + offset])) {
                    v[k + 1 + offset]
                } else {
                    v[k - 1 + offset] + 1
                }
                var x = xStart
                var y = x - k
                while (x < n && y < m && a[x] == b[y]) {
                    x++
                    y++
                }
                v[k + offset] = x
                if (x >= n && y >= m) {
                    foundD = d
                    break@outer
                }
                k += 2
            }
        }

        // Если файлы радикально отличаются (> MAX_MYERS_EDIT_DISTANCE правок), возвращаем безопасный блок-дифф
        if (foundD < 0) {
            val fallback = ArrayList<Pair<DiffOpKind, String>>(n + m)
            a.forEach { fallback.add(DiffOpKind.DELETE to it) }
            b.forEach { fallback.add(DiffOpKind.INSERT to it) }
            return fallback
        }

        val reversed = ArrayList<Pair<DiffOpKind, String>>(n + m)
        var x = n
        var y = m
        for (d in foundD downTo 1) {
            val prevV = trace[d]
            val k = x - y
            val prevK = if (k == -d || (k != d && prevV[k - 1 + d] < prevV[k + 1 + d])) {
                k + 1
            } else {
                k - 1
            }
            val prevX = prevV[prevK + d]
            val midX = if (prevK == k + 1) prevX else prevX + 1
            val midY = midX - k

            while (x > midX && y > midY) {
                x--
                y--
                reversed.add(DiffOpKind.EQUAL to a[x])
            }
            if (prevK == k + 1) {
                y--
                reversed.add(DiffOpKind.INSERT to b[y])
            } else {
                x--
                reversed.add(DiffOpKind.DELETE to a[x])
            }
        }
        while (x > 0 && y > 0) {
            x--
            y--
            reversed.add(DiffOpKind.EQUAL to a[x])
        }

        reversed.reverse()
        return reversed
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
