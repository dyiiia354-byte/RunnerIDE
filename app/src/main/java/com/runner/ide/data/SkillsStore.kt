package com.runner.ide.data

import android.content.Context
import net.lingala.zip4j.ZipFile
import java.io.File

/** Область действия скилла: глобальный (приложение) или локальный (внутри проекта). */
enum class SkillScope(val label: String) {
    GLOBAL("Глобальный"),
    PROJECT("Проект")
}

/** Разобранный скилл в формате SKILL.md (совместим с Claude Code / OpenCode). */
data class SkillEntry(
    val id: String,
    val name: String,
    val description: String,
    val body: String,
    val scope: SkillScope,
    val dirPath: String,
    val filePath: String,
    val enabled: Boolean = true,
    val updatedAt: Long = 0L
) {
    /** Имя для вызова через "/" в палитре команд. */
    val slashName: String
        get() = SkillsStore.normalizeSkillSlug(name)
}

/** Результат разбора файла SKILL.md (YAML frontmatter + тело инструкции). */
data class ParsedSkillMarkdown(
    val name: String,
    val description: String,
    val body: String
)

/**
 * Хранилище скиллов формата `SKILL.md` (совместимость с Claude Code / OpenCode).
 *
 * Поддерживает:
 * - глобальные скиллы: `<app filesDir>/skills/<slug>/SKILL.md`
 * - локальные скиллы проекта: `<workspace>/.runner/skills/<slug>/SKILL.md`,
 *   `<workspace>/.claude/skills/<slug>/SKILL.md`, `<workspace>/.opencode/skills/<slug>/SKILL.md`
 * - включение/выключение отдельных скиллов, импорт `.zip` / `.md` / папок и создание новых скиллов.
 */
object SkillsStore {

    private const val PREFS_NAME = "runner_skills_prefs"
    private const val KEY_DISABLED_IDS = "disabled_skill_ids"
    private const val SKILL_FILENAME = "SKILL.md"
    private const val MAX_SKILL_BYTES = 256 * 1024L

    private val PROJECT_SKILL_DIRS = listOf(
        ".runner/skills",
        ".claude/skills",
        ".opencode/skills"
    )

    private val FRONTMATTER_REGEX = Regex(
        """^\s*---\r?\n([\s\S]*?)\r?\n---\r?\n?([\s\S]*)$"""
    )

    fun globalSkillsDir(context: Context): File =
        File(context.applicationContext.filesDir, "skills").apply { mkdirs() }

    fun projectSkillsDir(workspaceRoot: String): File =
        File(workspaceRoot, ".runner/skills")

    /** Приводит имя скилла к безопасному slug для папки и slash-команды. */
    fun normalizeSkillSlug(raw: String): String {
        val cleaned = raw.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9а-яё_-]+"), "-")
            .replace(Regex("-{2,}"), "-")
            .trim('-', '_')
        return cleaned.ifBlank { "skill" }.take(48)
    }

    /**
     * Разбирает содержимое `SKILL.md`: YAML frontmatter (`name`, `description`) + тело инструкции.
     * Если frontmatter отсутствует, использует [fallbackName] и первую непустую строку как описание.
     */
    fun parseSkillMarkdown(raw: String, fallbackName: String): ParsedSkillMarkdown? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        val match = FRONTMATTER_REGEX.find(trimmed)
        if (match != null) {
            val yamlBlock = match.groupValues[1]
            val body = match.groupValues[2].trim()
            val fields = parseSimpleYamlFrontmatter(yamlBlock)
            val name = fields["name"]?.takeIf { it.isNotBlank() } ?: fallbackName
            val description = fields["description"]?.takeIf { it.isNotBlank() }
                ?: extractFallbackDescription(body)
            return ParsedSkillMarkdown(
                name = name.trim(),
                description = description.trim(),
                body = body
            )
        }

        val description = extractFallbackDescription(trimmed)
        return ParsedSkillMarkdown(
            name = fallbackName.trim().ifBlank { "skill" },
            description = description,
            body = trimmed
        )
    }

    /** Форматирует скилл в стандартный `SKILL.md` с YAML frontmatter. */
    fun formatSkillMarkdown(name: String, description: String, body: String): String {
        val safeName = name.trim().replace("\n", " ")
        val safeDesc = description.trim().replace("\n", " ")
        val quotedDesc = if (safeDesc.contains(':') || safeDesc.contains('#') || safeDesc.startsWith('"')) {
            "\"" + safeDesc.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
        } else {
            safeDesc
        }
        return buildString {
            appendLine("---")
            appendLine("name: $safeName")
            appendLine("description: $quotedDesc")
            appendLine("---")
            appendLine()
            append(body.trim())
            appendLine()
        }
    }

    internal fun parseSimpleYamlFrontmatter(yaml: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val lines = yaml.lines()
        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx]
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                idx++
                continue
            }
            val colon = line.indexOf(':')
            if (colon <= 0) {
                idx++
                continue
            }
            val key = line.substring(0, colon).trim().lowercase()
            var value = line.substring(colon + 1).trim()
            if (value == "|" || value == ">" || value == "|-" || value == ">-") {
                val folded = value.startsWith(">")
                val block = ArrayList<String>()
                idx++
                while (idx < lines.size && (lines[idx].startsWith(" ") || lines[idx].startsWith("\t") || lines[idx].isBlank())) {
                    block.add(lines[idx].trim())
                    idx++
                }
                value = if (folded) block.filter { it.isNotEmpty() }.joinToString(" ") else block.joinToString("\n").trim()
                result[key] = value
                continue
            }
            result[key] = unquoteYamlValue(value)
            idx++
        }
        return result
    }

    private fun unquoteYamlValue(value: String): String {
        if (value.length >= 2 && ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'")))) {
            return value.substring(1, value.length - 1)
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
                .trim()
        }
        return value.trim()
    }

    private fun extractFallbackDescription(body: String): String {
        val firstLine = body.lineSequence()
            .map { it.trim().removePrefix("#").trim() }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()
        return firstLine.take(140).ifBlank { "Пользовательский скилл SKILL.md" }
    }

    private fun disabledIds(context: Context): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_DISABLED_IDS, emptySet()).orEmpty()
    }

    fun setSkillEnabled(context: Context, skillId: String, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val updated = HashSet(prefs.getStringSet(KEY_DISABLED_IDS, emptySet()).orEmpty())
        if (enabled) updated.remove(skillId) else updated.add(skillId)
        prefs.edit().putStringSet(KEY_DISABLED_IDS, updated).apply()
    }

    /**
     * Загружает все скиллы из глобальной директории и директорий проекта.
     * Локальные скиллы проекта имеют приоритет при совпадении имени.
     */
    fun loadAll(context: Context, workspaceRoot: String? = null): List<SkillEntry> {
        val disabled = disabledIds(context)
        val result = ArrayList<SkillEntry>()

        // 1. Локальные скиллы проекта
        if (!workspaceRoot.isNullOrBlank()) {
            val root = File(workspaceRoot)
            if (root.isDirectory) {
                for (rel in PROJECT_SKILL_DIRS) {
                    scanSkillsRoot(File(root, rel), SkillScope.PROJECT, disabled, result)
                }
            }
        }

        // 2. Глобальные скиллы приложения
        scanSkillsRoot(globalSkillsDir(context), SkillScope.GLOBAL, disabled, result)

        return result.sortedWith(compareBy<SkillEntry> { it.scope.ordinal }.thenBy { it.name.lowercase() })
    }

    /** Загружает скиллы из произвольного списка директорий (удобно для unit-тестов). */
    fun loadFromDirectories(
        globalDir: File?,
        projectDirs: List<File> = emptyList(),
        disabledIds: Set<String> = emptySet()
    ): List<SkillEntry> {
        val result = ArrayList<SkillEntry>()
        projectDirs.forEach { scanSkillsRoot(it, SkillScope.PROJECT, disabledIds, result) }
        if (globalDir != null) {
            scanSkillsRoot(globalDir, SkillScope.GLOBAL, disabledIds, result)
        }
        return result.sortedWith(compareBy<SkillEntry> { it.scope.ordinal }.thenBy { it.name.lowercase() })
    }

    private fun scanSkillsRoot(
        rootDir: File,
        scope: SkillScope,
        disabled: Set<String>,
        out: MutableList<SkillEntry>
    ) {
        if (!rootDir.isDirectory) return
        val children = rootDir.listFiles() ?: return
        for (child in children) {
            val skillFile = when {
                child.isDirectory -> {
                    File(child, SKILL_FILENAME).takeIf { it.isFile }
                        ?: File(child, "skill.md").takeIf { it.isFile }
                }
                child.isFile && child.name.equals(SKILL_FILENAME, ignoreCase = true) -> child
                else -> null
            } ?: continue

            if (skillFile.length() > MAX_SKILL_BYTES) continue
            val raw = runCatching { skillFile.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            val fallbackName = if (child.isDirectory) child.name else child.nameWithoutExtension
            val parsed = parseSkillMarkdown(raw, fallbackName) ?: continue
            val id = "${scope.name.lowercase()}:${skillFile.absolutePath}"
            if (out.any { it.id == id }) continue
            out.add(
                SkillEntry(
                    id = id,
                    name = parsed.name,
                    description = parsed.description,
                    body = parsed.body,
                    scope = scope,
                    dirPath = skillFile.parentFile?.absolutePath ?: rootDir.absolutePath,
                    filePath = skillFile.absolutePath,
                    enabled = id !in disabled,
                    updatedAt = skillFile.lastModified()
                )
            )
        }
    }

    /** Находит включённый скилл по точному имени или slug. */
    fun findEnabledSkill(
        context: Context,
        nameOrSlug: String,
        workspaceRoot: String? = null
    ): SkillEntry? {
        val needle = nameOrSlug.trim().removePrefix("/").lowercase()
        if (needle.isEmpty()) return null
        val slugNeedle = normalizeSkillSlug(needle)
        val enabled = loadAll(context, workspaceRoot).filter { it.enabled }
        return enabled.firstOrNull {
            it.name.lowercase() == needle || it.slashName == slugNeedle
        }
    }

    /** Создаёт или обновляет скилл в формате `<root>/<slug>/SKILL.md`. */
    fun saveSkill(
        context: Context,
        name: String,
        description: String,
        body: String,
        scope: SkillScope = SkillScope.GLOBAL,
        workspaceRoot: String? = null
    ): Result<SkillEntry> = runCatching {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Имя скилла не может быть пустым" }
        require(body.trim().isNotEmpty()) { "Тело инструкции скилла не может быть пустым" }

        val slug = normalizeSkillSlug(cleanName)
        val baseDir = when (scope) {
            SkillScope.GLOBAL -> globalSkillsDir(context)
            SkillScope.PROJECT -> {
                require(!workspaceRoot.isNullOrBlank()) { "Рабочая папка проекта не выбрана" }
                projectSkillsDir(workspaceRoot)
            }
        }
        val skillDir = File(baseDir, slug).apply { mkdirs() }
        val skillFile = File(skillDir, SKILL_FILENAME)
        val content = formatSkillMarkdown(
            name = cleanName,
            description = description.ifBlank { extractFallbackDescription(body) },
            body = body
        )
        skillFile.writeText(content, Charsets.UTF_8)
        val id = "${scope.name.lowercase()}:${skillFile.absolutePath}"
        SkillEntry(
            id = id,
            name = cleanName,
            description = description.ifBlank { extractFallbackDescription(body) },
            body = body.trim(),
            scope = scope,
            dirPath = skillDir.absolutePath,
            filePath = skillFile.absolutePath,
            enabled = true,
            updatedAt = skillFile.lastModified()
        )
    }

    fun deleteSkill(context: Context, skill: SkillEntry): Boolean {
        val dir = File(skill.dirPath)
        val file = File(skill.filePath)
        val deleted = if (dir.isDirectory && File(dir, SKILL_FILENAME).absolutePath == file.absolutePath) {
            dir.deleteRecursively()
        } else {
            file.delete()
        }
        setSkillEnabled(context, skill.id, true)
        return deleted
    }

    /**
     * Импортирует скилл из `.md` (содержимое `SKILL.md`) или `.zip`-архива со скиллами.
     * Возвращает список импортированных скиллов.
     */
    fun importFromMarkdownContent(
        context: Context,
        fileName: String,
        rawContent: String,
        scope: SkillScope = SkillScope.GLOBAL,
        workspaceRoot: String? = null
    ): Result<SkillEntry> {
        val fallback = fileName.substringBeforeLast('.').ifBlank { "imported-skill" }
        val parsed = parseSkillMarkdown(rawContent, fallback)
            ?: return Result.failure(IllegalArgumentException("Файл пуст или не содержит валидный SKILL.md"))
        return saveSkill(
            context = context,
            name = parsed.name,
            description = parsed.description,
            body = parsed.body,
            scope = scope,
            workspaceRoot = workspaceRoot
        )
    }

    fun importFromZipFile(
        context: Context,
        zipFile: File,
        scope: SkillScope = SkillScope.GLOBAL,
        workspaceRoot: String? = null
    ): Result<List<SkillEntry>> = runCatching {
        require(zipFile.isFile) { "Архив не найден" }
        val tempDir = File(context.cacheDir, "skill_import_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            ZipFile(zipFile).extractAll(tempDir.absolutePath)
            importFromDirectory(context, tempDir, scope, workspaceRoot).getOrThrow()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun importFromDirectory(
        context: Context,
        sourceDir: File,
        scope: SkillScope = SkillScope.GLOBAL,
        workspaceRoot: String? = null
    ): Result<List<SkillEntry>> = runCatching {
        require(sourceDir.isDirectory) { "Папка не найдена" }
        val imported = ArrayList<SkillEntry>()
        val skillFiles = sourceDir.walkTopDown()
            .maxDepth(4)
            .filter { it.isFile && it.name.equals(SKILL_FILENAME, ignoreCase = true) }
            .toList()
        require(skillFiles.isNotEmpty()) { "В выбранной папке/архиве не найден файл SKILL.md" }

        for (file in skillFiles) {
            val raw = file.readText(Charsets.UTF_8)
            val fallback = file.parentFile?.name?.takeIf { it != sourceDir.name } ?: "skill"
            val parsed = parseSkillMarkdown(raw, fallback) ?: continue
            val saved = saveSkill(
                context = context,
                name = parsed.name,
                description = parsed.description,
                body = parsed.body,
                scope = scope,
                workspaceRoot = workspaceRoot
            ).getOrThrow()
            imported.add(saved)
        }
        require(imported.isNotEmpty()) { "Не удалось импортировать ни одного скилла" }
        imported
    }

    /**
     * Компактный каталог включённых скиллов для системного промпта:
     * модель видит имя и описание каждого скилла и может сама вызвать `use_skill(name)`.
     */
    fun buildSkillsPromptCatalog(skills: List<SkillEntry>): String {
        val enabled = skills.filter { it.enabled }
        if (enabled.isEmpty()) return ""
        return buildString {
            appendLine("Доступные скиллы (SKILL.md). Если задача совпадает с описанием скилла, вызови инструмент use_skill(name) перед выполнением:")
            enabled.forEach { skill ->
                val scopeTag = if (skill.scope == SkillScope.PROJECT) "проект" else "глобальный"
                appendLine("- ${skill.name} (/${skill.slashName}, $scopeTag): ${skill.description.take(180)}")
            }
        }.trimEnd()
    }
}
