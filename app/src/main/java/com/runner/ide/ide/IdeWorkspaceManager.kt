package com.runner.ide.ide

import java.io.File

/**
 * Чистая логика файлового пространства IDE без зависимостей от Android-фреймворка:
 * дерево файлов, определение языка, безопасное чтение/запись, поиск по проекту,
 * дифф, определение ветки Git и подбор команды запуска файла.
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

    const val MAX_EDITABLE_FILE_BYTES = 512 * 1024
    const val MAX_SEARCHABLE_FILE_BYTES = 256 * 1024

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
        maxNodes: Int = 600
    ): List<IdeFileNode> {
        if (!root.exists() || !root.isDirectory) return emptyList()
        val result = ArrayList<IdeFileNode>(64)

        fun walk(dir: File, depth: Int) {
            if (result.size >= maxNodes) return
            val children = dir.listFiles() ?: return
            val sorted = children
                .filter { child ->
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
                    walk(child, depth + 1)
                }
            }
        }

        walk(root, 0)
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

    fun writeFileSafe(file: File, content: String): Result<Unit> {
        return runCatching {
            file.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            file.writeText(content, Charsets.UTF_8)
        }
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

    fun deleteNode(target: File): Result<Unit> {
        return runCatching {
            require(target.exists()) { "Файл или папка не найдены" }
            val deleted = if (target.isDirectory) target.deleteRecursively() else target.delete()
            check(deleted) { "Не удалось удалить «${target.name}»" }
        }
    }

    /**
     * Быстрый регистронезависимый поиск подстроки по всем текстовым файлам проекта.
     */
    fun searchInProject(
        root: File,
        query: String,
        maxResults: Int = 200
    ): List<IdeSearchResult> {
        val needle = query.trim()
        if (needle.isEmpty() || !root.exists() || !root.isDirectory) return emptyList()

        val results = ArrayList<IdeSearchResult>()
        val rootPath = root.absolutePath.trimEnd('/')

        fun walk(dir: File) {
            if (results.size >= maxResults) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (results.size >= maxResults) return
                if (child.isDirectory) {
                    if (child.name in IGNORED_DIRS || child.name.startsWith(".")) continue
                    walk(child)
                } else {
                    if (child.length() == 0L || child.length() > MAX_SEARCHABLE_FILE_BYTES) continue
                    if (isBinaryFile(child)) continue
                    val relativePath = child.absolutePath
                        .removePrefix(rootPath)
                        .trimStart('/')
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

        walk(root)
        return results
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
     * Генерирует компактный unified-подобный diff для просмотра несохранённых изменений.
     */
    fun computeSimpleDiff(original: String, modified: String, fileName: String): String {
        if (original == modified) return ""
        val oldLines = original.split('\n')
        val newLines = modified.split('\n')
        val sb = StringBuilder()
        sb.appendLine("--- a/$fileName")
        sb.appendLine("+++ b/$fileName")

        val maxLen = maxOf(oldLines.size, newLines.size)
        var i = 0
        while (i < maxLen) {
            val oldLine = oldLines.getOrNull(i)
            val newLine = newLines.getOrNull(i)
            if (oldLine != newLine) {
                val contextStart = maxOf(0, i - 2)
                var end = i
                while (end < maxLen && oldLines.getOrNull(end) != newLines.getOrNull(end)) {
                    end++
                }
                val contextEnd = minOf(maxLen, end + 2)
                sb.appendLine("@@ -${contextStart + 1},${maxOf(0, minOf(oldLines.size, contextEnd) - contextStart)} +${contextStart + 1},${maxOf(0, minOf(newLines.size, contextEnd) - contextStart)} @@")
                for (c in contextStart until i) {
                    oldLines.getOrNull(c)?.let { sb.appendLine(" $it") }
                }
                for (d in i until end) {
                    oldLines.getOrNull(d)?.let { sb.appendLine("-$it") }
                }
                for (a in i until end) {
                    newLines.getOrNull(a)?.let { sb.appendLine("+$it") }
                }
                for (c in end until contextEnd) {
                    newLines.getOrNull(c)?.let { sb.appendLine(" $it") }
                }
                i = contextEnd
            } else {
                i++
            }
        }
        return sb.toString().trimEnd()
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
