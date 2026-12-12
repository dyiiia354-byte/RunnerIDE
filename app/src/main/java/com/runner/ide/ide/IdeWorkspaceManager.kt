package com.runner.ide.ide

import com.runner.ide.tools.FileChangeTracker
import com.runner.ide.tools.TrashStore
import java.io.File
import java.util.Locale

/**
 * Чистая логика файлового пространства IDE без зависимостей от Android-фреймворка:
 * дерево файлов, определение языка, безопасное чтение/запись через корзину и трекер изменений,
 * поиск по проекту, корректный Myers-дифф, определение ветки Git, маршрутизация терминала
 * и подбор команды запуска файла.
 */
object IdeWorkspaceManager {

    private val IGNORED_DIRS = setOf(
        ".git",
        ".gradle",
        ".idea",
        "build",
        "node_modules",
        "__pycache__",
        ".venv",
        "venv",
        "target",
        ".runner-trash"
    )

    private val BINARY_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "gif", "webp", "bmp", "ico", "heic",
        "mp3", "wav", "ogg", "m4a", "flac", "aac",
        "mp4", "mkv", "webm", "avi", "mov",
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "apk", "aab", "jar", "aar", "dex",
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "ttf", "otf", "woff", "woff2",
        "so", "o", "a", "class", "pyc", "exe", "dll", "bin", "db", "sqlite"
    )

    private val WEB_PREVIEW_EXTENSIONS = setOf("html", "htm", "svg")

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

    const val MAX_EDITABLE_FILE_BYTES = 512 * 1024
    const val MAX_SEARCHABLE_FILE_BYTES = 256 * 1024

    /** Порог размера папки (~50 МБ), выше которого при удалении предлагаем выбор: корзина или навсегда. */
    const val HEAVY_DIRECTORY_THRESHOLD_BYTES: Long = 50L * 1024L * 1024L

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
     * Определяет идентификатор языка для CodeSyntaxHighlighter по имени файла.
     */
    fun detectLanguage(fileName: String): String {
        val lower = fileName.lowercase()
        when (lower) {
            "dockerfile" -> return "dockerfile"
            "makefile", "gnumakefile" -> return "makefile"
            "cmakelists.txt" -> return "cmake"
            ".env", ".gitignore", ".editorconfig", ".properties" -> return "ini"
        }
        val ext = lower.substringAfterLast('.', "")
        return when (ext) {
            "kt", "kts" -> "kotlin"
            "java" -> "java"
            "py", "pyw" -> "python"
            "js", "mjs", "cjs" -> "javascript"
            "ts" -> "typescript"
            "jsx" -> "jsx"
            "tsx" -> "tsx"
            "html", "htm" -> "html"
            "xml", "svg", "xhtml", "plist" -> "xml"
            "css" -> "css"
            "scss", "sass", "less" -> "scss"
            "json", "jsonc", "jsonl" -> "json"
            "yaml", "yml" -> "yaml"
            "toml" -> "toml"
            "ini", "conf", "cfg", "properties", "env" -> "ini"
            "sh", "bash", "zsh", "fish" -> "bash"
            "c", "h" -> "c"
            "cpp", "cc", "cxx", "hpp", "hh" -> "cpp"
            "rs" -> "rust"
            "go" -> "go"
            "swift" -> "swift"
            "cs" -> "csharp"
            "dart" -> "dart"
            "php" -> "php"
            "rb" -> "ruby"
            "sql", "sqlite" -> "sql"
            "gradle", "groovy" -> "groovy"
            "md", "markdown" -> "markdown"
            "diff", "patch" -> "diff"
            "s", "asm" -> "asm"
            "txt", "log", "csv", "tsv" -> "plain"
            else -> ext.ifBlank { "plain" }
        }
    }

    /**
     * Короткая метка языка для бейджа файла (2-4 символа).
     */
    fun fileBadgeLabel(fileName: String): String {
        val lower = fileName.lowercase()
        if (lower == "dockerfile") return "DKR"
        if (lower == "makefile") return "MK"
        val ext = lower.substringAfterLast('.', "")
        return when (ext) {
            "kt", "kts" -> "KT"
            "java" -> "JV"
            "py" -> "PY"
            "js", "mjs", "cjs" -> "JS"
            "ts" -> "TS"
            "jsx" -> "JSX"
            "tsx" -> "TSX"
            "html", "htm" -> "HTM"
            "css", "scss" -> "CSS"
            "json" -> "JSN"
            "xml" -> "XML"
            "svg" -> "SVG"
            "yaml", "yml" -> "YML"
            "toml" -> "TML"
            "md", "markdown" -> "MD"
            "sh", "bash", "zsh" -> "SH"
            "c", "h" -> "C"
            "cpp", "cc", "hpp" -> "C++"
            "rs" -> "RS"
            "go" -> "GO"
            "sql" -> "SQL"
            "gradle" -> "GRD"
            "txt" -> "TXT"
            else -> ext.take(3).uppercase().ifBlank { "FIL" }
        }
    }

    fun isWebPreviewable(fileName: String): Boolean {
        val ext = fileName.lowercase().substringAfterLast('.', "")
        return ext in WEB_PREVIEW_EXTENSIONS
    }

    /**
     * Проверяет, является ли файл бинарным (по расширению и NUL-байтам в начале файла).
     */
    fun isBinaryFile(file: File): Boolean {
        val ext = file.name.lowercase().substringAfterLast('.', "")
        if (ext in BINARY_EXTENSIONS) return true
        if (!file.exists() || !file.isFile || file.length() == 0L) return false
        return try {
            val sampleSize = minOf(512, file.length().toInt())
            val buf = ByteArray(sampleSize)
            file.inputStream().use { input ->
                val read = input.read(buf)
                for (i in 0 until read) {
                    if (buf[i] == 0.toByte()) return true
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Строит плоский список видимых узлов дерева файлов с учётом раскрытых директорий.
     */
    fun buildFileTree(
        root: File,
        expandedDirs: Set<String>,
        showHidden: Boolean = false,
        maxNodes: Int = 600,
        respectGitIgnore: Boolean = true
    ): List<IdeFileNode> {
        if (!root.exists() || !root.isDirectory) return emptyList()
        val result = ArrayList<IdeFileNode>(64)
        val rootPath = root.absolutePath.trimEnd('/')
        val rootMatcher = if (respectGitIgnore) GitIgnoreMatcher.fromRoot(root) else GitIgnoreMatcher.empty()

        fun walk(dir: File, depth: Int, matcher: GitIgnoreMatcher) {
            if (result.size >= maxNodes) return
            val children = dir.listFiles() ?: return
            val sorted = children
                .filter { child ->
                    val rel = child.absolutePath.removePrefix(rootPath).trimStart('/')
                    val isDir = child.isDirectory
                    if (respectGitIgnore && !showHidden && matcher.isIgnored(rel, isDir)) {
                        return@filter false
                    }
                    if (showHidden) true
                    else !child.name.startsWith(".") && child.name !in IGNORED_DIRS
                }
                .sortedWith(
                    compareByDescending<File> { it.isDirectory }
                        .thenBy { it.name.lowercase() }
                )

            for (child in sorted) {
                if (result.size >= maxNodes) return
                val isDir = child.isDirectory
                val isExpanded = isDir && child.absolutePath in expandedDirs
                result.add(
                    IdeFileNode(
                        path = child.absolutePath,
                        name = child.name,
                        isDirectory = isDir,
                        depth = depth,
                        isExpanded = isExpanded,
                        sizeBytes = if (isDir) 0L else child.length(),
                        extension = if (isDir) "" else child.extension.lowercase(),
                        lastModified = child.lastModified()
                    )
                )
                if (isExpanded) {
                    val rel = child.absolutePath.removePrefix(rootPath).trimStart('/')
                    val childMatcher = if (respectGitIgnore) {
                        matcher.childMatcher(rel, File(child, ".gitignore"))
                    } else {
                        matcher
                    }
                    walk(child, depth + 1, childMatcher)
                }
            }
        }

        walk(root, 0, rootMatcher)
        return result
    }

    fun readFileSafe(file: File, maxBytes: Int = MAX_EDITABLE_FILE_BYTES): Result<String> {
        return runCatching {
            require(file.exists() && file.isFile) { "Файл не найден: ${file.name}" }
            require(!isBinaryFile(file)) { "Бинарный файл нельзя открыть в текстовом редакторе." }
            require(file.length() <= maxBytes) {
                "Файл слишком большой для редактора (${file.length() / 1024} КБ, лимит ${maxBytes / 1024} КБ)."
            }
            file.readText(Charsets.UTF_8)
        }
    }

    /**
     * Записывает файл с сохранением прежней версии в [TrashStore] (при перезаписи)
     * и фиксацией изменения через [FileChangeTracker].
     */
    fun writeFileWithTracking(file: File, content: String): Result<IdeWorkspaceOperationResult> {
        return runCatching {
            require(!TrashStore.isTrashPath(file)) {
                "Запись внутрь локальной корзины (${TrashStore.DIR_NAME}) запрещена"
            }
            file.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            val existed = file.exists() && file.isFile
            val oldText = if (existed && file.length() <= MAX_EDITABLE_FILE_BYTES) {
                try {
                    file.readText(Charsets.UTF_8)
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
            val backupEntry = if (existed) {
                TrashStore.recordOverwrite(file)
            } else {
                null
            }
            file.writeText(content, Charsets.UTF_8)
            val change = FileChangeTracker.recordWorkspaceWrite(
                file = file,
                existed = existed,
                oldText = oldText,
                newText = content
            )
            IdeWorkspaceOperationResult(
                trashEntryId = backupEntry?.id,
                fileChange = change,
                movedToTrash = backupEntry != null
            )
        }
    }

    fun writeFileSafe(file: File, content: String): Result<Unit> {
        return writeFileWithTracking(file, content).map { Unit }
    }

    fun createFile(parentDir: File, name: String): Result<File> {
        return runCatching {
            val clean = name.trim()
            require(clean.isNotEmpty() && !clean.contains('/') && !clean.contains('\\')) {
                "Некорректное имя файла"
            }
            val target = File(parentDir, clean)
            require(!target.exists()) { "Файл «$clean» уже существует" }
            target.parentFile?.mkdirs()
            check(target.createNewFile()) { "Не удалось создать файл «$clean»" }
            target
        }
    }

    fun createDirectory(parentDir: File, name: String): Result<File> {
        return runCatching {
            val clean = name.trim()
            require(clean.isNotEmpty() && !clean.contains('/') && !clean.contains('\\')) {
                "Некорректное имя папки"
            }
            val target = File(parentDir, clean)
            require(!target.exists()) { "Папка «$clean» уже существует" }
            check(target.mkdirs()) { "Не удалось создать папку «$clean»" }
            target
        }
    }

    fun renameNode(target: File, newName: String): Result<File> {
        return runCatching {
            val clean = newName.trim()
            require(clean.isNotEmpty() && !clean.contains('/') && !clean.contains('\\')) {
                "Некорректное имя"
            }
            val parent = target.parentFile ?: error("Нет родительской папки")
            val dest = File(parent, clean)
            require(!dest.exists()) { "«$clean» уже существует" }
            check(target.renameTo(dest)) { "Не удалось переименовать «${target.name}»" }
            dest
        }
    }

    /**
     * Подсчитывает размер файла или директории в байтах.
     * При достижении [stopAfterBytes] обход досрочно останавливается, чтобы не тормозить
     * на огромных каталогах вроде `node_modules` или `build/`.
     */
    fun measureNodeSizeBytes(target: File, stopAfterBytes: Long = Long.MAX_VALUE): Long {
        if (!target.exists()) return 0L
        if (target.isFile) return target.length()
        if (!target.isDirectory) return 0L

        var total = 0L
        val queue = ArrayDeque<File>()
        queue.add(target)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            val children = current.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    queue.add(child)
                } else if (child.isFile) {
                    total += child.length()
                    if (total > stopAfterBytes) return total
                }
            }
        }
        return total
    }

    /**
     * Возвращает true, если [target] — папка, размер которой превышает [thresholdBytes] (~50 МБ).
     */
    fun isHeavyDirectory(
        target: File,
        thresholdBytes: Long = HEAVY_DIRECTORY_THRESHOLD_BYTES
    ): Boolean {
        if (!target.exists() || !target.isDirectory) return false
        return measureNodeSizeBytes(target, stopAfterBytes = thresholdBytes) > thresholdBytes
    }

    fun formatByteSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe Б"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f КБ", safe / 1024.0)
            safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f МБ", safe / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f ГБ", safe / (1024.0 * 1024.0 * 1024.0))
        }
    }

    /**
     * Удаляет файл или папку. По умолчанию ([moveToTrash] = true) переносит объект в
     * локальную корзину [TrashStore] и фиксирует изменение через [FileChangeTracker].
     * При [moveToTrash] = false удаляет объект с диска безвозвратно (для тяжёлых папок > 50 МБ).
     */
    fun deleteNode(target: File, moveToTrash: Boolean = true): Result<IdeWorkspaceOperationResult> {
        return runCatching {
            require(target.exists()) { "Файл или папка не найдены" }
            require(!TrashStore.isTrashPath(target)) {
                "Нельзя удалить объект внутри локальной корзины (${TrashStore.DIR_NAME})"
            }
            if (moveToTrash) {
                val trashResult = TrashStore.moveToTrash(listOf(target))
                val entry = trashResult.entry
                check(entry != null) { "Не удалось переместить «${target.name}» в корзину" }
                val change = FileChangeTracker.recordWorkspaceDelete(
                    file = target,
                    trashEntry = entry
                )
                IdeWorkspaceOperationResult(
                    trashEntryId = entry.id,
                    fileChange = change,
                    movedToTrash = true
                )
            } else {
                val measured = if (target.isFile) {
                    target.length()
                } else {
                    measureNodeSizeBytes(target, stopAfterBytes = HEAVY_DIRECTORY_THRESHOLD_BYTES + 1L)
                }
                val deleted = if (target.isDirectory) target.deleteRecursively() else target.delete()
                check(deleted) { "Не удалось удалить «${target.name}»" }
                val change = FileChangeTracker.recordWorkspaceDelete(
                    file = target,
                    trashEntry = null,
                    fallbackBytes = measured
                )
                IdeWorkspaceOperationResult(
                    trashEntryId = null,
                    fileChange = change,
                    movedToTrash = false
                )
            }
        }
    }

    /**
     * Быстрый регистронезависимый поиск подстроки по всем текстовым файлам проекта.
     */
    fun searchInProject(
        root: File,
        query: String,
        maxResults: Int = 200,
        respectGitIgnore: Boolean = true
    ): List<IdeSearchResult> {
        val needle = query.trim()
        if (needle.isEmpty() || !root.exists() || !root.isDirectory) return emptyList()

        val results = ArrayList<IdeSearchResult>()
        val rootPath = root.absolutePath.trimEnd('/')
        val rootMatcher = if (respectGitIgnore) GitIgnoreMatcher.fromRoot(root) else GitIgnoreMatcher.empty()

        fun walk(dir: File, matcher: GitIgnoreMatcher) {
            if (results.size >= maxResults) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (results.size >= maxResults) return
                val relativePath = child.absolutePath
                    .removePrefix(rootPath)
                    .trimStart('/')
                val isDir = child.isDirectory
                if (respectGitIgnore && matcher.isIgnored(relativePath, isDir)) continue
                if (isDir) {
                    if (child.name in IGNORED_DIRS || child.name.startsWith(".")) continue
                    val childMatcher = if (respectGitIgnore) {
                        matcher.childMatcher(relativePath, File(child, ".gitignore"))
                    } else {
                        matcher
                    }
                    walk(child, childMatcher)
                } else {
                    if (child.name.startsWith(".")) continue
                    if (child.length() == 0L || child.length() > MAX_SEARCHABLE_FILE_BYTES) continue
                    if (isBinaryFile(child)) continue
                    try {
                        child.bufferedReader(Charsets.UTF_8).useLines { lines ->
                            var lineNum = 0
                            for (line in lines) {
                                lineNum++
                                val idx = line.indexOf(needle, ignoreCase = true)
                                if (idx >= 0) {
                                    results.add(
                                        IdeSearchResult(
                                            filePath = child.absolutePath,
                                            relativePath = relativePath,
                                            lineNumber = lineNum,
                                            lineText = line.trim().take(140),
                                            matchStart = idx,
                                            matchEnd = idx + needle.length
                                        )
                                    )
                                    if (results.size >= maxResults) break
                                }
                            }
                        }
                    } catch (_: Exception) {
                        // Пропускаем нечитаемые файлы
                    }
                }
            }
        }

        walk(root, rootMatcher)
        return results
    }

    /**
     * Собирает список файлов проекта с учётом `.gitignore` для быстрого перехода к файлу (Ctrl+P).
     */
    fun listProjectFiles(
        root: File,
        respectGitIgnore: Boolean = true,
        maxFiles: Int = 2000
    ): List<IdeQuickOpenItem> {
        if (!root.exists() || !root.isDirectory) return emptyList()
        val items = ArrayList<IdeQuickOpenItem>(64)
        val rootPath = root.absolutePath.trimEnd('/')
        val rootMatcher = if (respectGitIgnore) GitIgnoreMatcher.fromRoot(root) else GitIgnoreMatcher.empty()

        fun walk(dir: File, matcher: GitIgnoreMatcher) {
            if (items.size >= maxFiles) return
            val children = dir.listFiles()
                ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                ?: return
            for (child in children) {
                if (items.size >= maxFiles) return
                val relativePath = child.absolutePath
                    .removePrefix(rootPath)
                    .trimStart('/')
                val isDir = child.isDirectory
                if (respectGitIgnore && matcher.isIgnored(relativePath, isDir)) continue
                if (isDir) {
                    if (child.name in IGNORED_DIRS || child.name.startsWith(".")) continue
                    val childMatcher = if (respectGitIgnore) {
                        matcher.childMatcher(relativePath, File(child, ".gitignore"))
                    } else {
                        matcher
                    }
                    walk(child, childMatcher)
                } else {
                    items.add(
                        IdeQuickOpenItem(
                            filePath = child.absolutePath,
                            fileName = child.name,
                            relativePath = relativePath,
                            extension = child.extension.lowercase()
                        )
                    )
                }
            }
        }

        walk(root, rootMatcher)
        return items
    }

    /**
     * Быстрый поиск файлов по имени и пути для диалога быстрого перехода (Ctrl+P).
     */
    fun searchFilesByName(
        root: File,
        query: String,
        respectGitIgnore: Boolean = true,
        maxResults: Int = 80
    ): List<IdeQuickOpenItem> {
        val all = listProjectFiles(root, respectGitIgnore = respectGitIgnore)
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return all.take(maxResults)

        return all.mapNotNull { item ->
            val nameLower = item.fileName.lowercase()
            val relLower = item.relativePath.lowercase()
            val score = when {
                nameLower == needle -> 1000
                nameLower.startsWith(needle) -> 800 - nameLower.length
                nameLower.contains(needle) -> 600 - nameLower.indexOf(needle)
                relLower.contains(needle) -> 400 - relLower.indexOf(needle)
                isSubsequenceMatch(needle, nameLower) -> 200 - nameLower.length
                isSubsequenceMatch(needle, relLower) -> 100 - relLower.length
                else -> -1
            }
            if (score >= 0) item to score else null
        }
            .sortedWith(compareByDescending<Pair<IdeQuickOpenItem, Int>> { it.second }.thenBy { it.first.relativePath.lowercase() })
            .take(maxResults)
            .map { it.first }
    }

    private fun isSubsequenceMatch(needle: String, haystack: String): Boolean {
        if (needle.isEmpty()) return true
        var ni = 0
        for (ch in haystack) {
            if (ch == needle[ni]) {
                ni++
                if (ni == needle.length) return true
            }
        }
        return false
    }

    /**
     * Вычисляет строку автоотступа после нажатия Enter с учётом открывающих блоков (`{`, `(`, `[`, `:`).
     */
    fun computeAutoIndentAfterNewline(
        lineBeforeCursor: String,
        language: String,
        tabSize: Int = 4
    ): String {
        val baseIndent = lineBeforeCursor.takeWhile { it == ' ' || it == '	' }
        val trimmed = lineBeforeCursor.trimEnd()
        val needsExtra = when {
            trimmed.endsWith("{") || trimmed.endsWith("(") || trimmed.endsWith("[") -> true
            language in setOf("python", "yaml", "yml") && trimmed.endsWith(":") -> true
            else -> false
        }
        return if (needsExtra) {
            baseIndent + " ".repeat(tabSize)
        } else {
            baseIndent
        }
    }

    /**
     * Находит все вхождения [query] в тексте файла (без учёта регистра).
     */
    fun findMatchesInText(content: String, query: String): List<IntRange> {
        if (query.isEmpty() || content.isEmpty()) return emptyList()
        val matches = ArrayList<IntRange>()
        var startIndex = 0
        while (startIndex < content.length) {
            val found = content.indexOf(query, startIndex = startIndex, ignoreCase = true)
            if (found < 0) break
            matches.add(found until (found + query.length))
            startIndex = found + maxOf(1, query.length)
        }
        return matches
    }

    /**
     * Заменяет все вхождения [query] на [replacement] (без учёта регистра) и возвращает (новый текст, число замен).
     */
    fun replaceAllInText(content: String, query: String, replacement: String): Pair<String, Int> {
        val matches = findMatchesInText(content, query)
        if (matches.isEmpty()) return content to 0
        val sb = StringBuilder(content.length)
        var lastEnd = 0
        for (range in matches) {
            sb.append(content, lastEnd, range.first)
            sb.append(replacement)
            lastEnd = range.last + 1
        }
        sb.append(content, lastEnd, content.length)
        return sb.toString() to matches.size
    }

    /**
     * Вычисляет 1-based (строка, столбец) по смещению курсора в тексте.
     */
    fun computeLineAndColumn(content: String, cursorOffset: Int): Pair<Int, Int> {
        val safeOffset = cursorOffset.coerceIn(0, content.length)
        var line = 1
        var lastNewline = -1
        for (i in 0 until safeOffset) {
            if (content[i] == '\n') {
                line++
                lastNewline = i
            }
        }
        val column = safeOffset - lastNewline
        return line to column
    }

    /**
     * Возвращает смещение начала указанной 1-based строки.
     */
    fun lineStartOffset(content: String, targetLine: Int): Int {
        if (targetLine <= 1) return 0
        var line = 1
        for (i in content.indices) {
            if (content[i] == '\n') {
                line++
                if (line == targetLine) return (i + 1).coerceAtMost(content.length)
            }
        }
        return content.length
    }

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
        if (isWebPreviewable(file.name)) return null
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
