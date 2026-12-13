package com.runner.ide.ui

import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.role
import com.runner.ide.data.FileChangeKind
import com.runner.ide.util.PluralUtils

/**
 * Хронологический сегмент внутри хода агента.
 *
 * Позволяет рендерить промежуточные пояснения модели обычным текстом
 * между компактными безрамными группами действий (в стиле Antigravity / Codex / Claude Code),
 * сохраняя единый стабильный ключ хода в LazyColumn.
 */
internal sealed interface TurnSegment {
    data class Plan(val message: ChatMessage) : TurnSegment

    data class Thought(
        val id: String,
        val text: String,
        val durationMs: Long?
    ) : TurnSegment

    data class Commentary(
        val message: ChatMessage,
        val reasoningText: String? = null,
        val reasoningMs: Long? = null
    ) : TurnSegment

    data class ActionRun(
        val id: String,
        val tools: List<ChatMessage>,
        val reasoningText: String? = null,
        val reasoningMs: Long? = null
    ) : TurnSegment
}

/** Представление одного шага инструмента в dev/консольном стиле. */
internal data class ToolStepDisplay(
    val verb: String,
    val target: String? = null,
    val isCodeTarget: Boolean = false,
    val errorPreview: String? = null
) {
    fun plainText(): String = if (target.isNullOrBlank()) verb else "$verb $target"
}

/**
 * Разбивает сообщения одного хода на хронологические сегменты:
 * план, обычный текст пояснений, размышления по месту и компактные группы инструментов.
 */
internal fun buildTurnSegments(messages: List<ChatMessage>): List<TurnSegment> {
    if (messages.isEmpty()) return emptyList()
    val out = mutableListOf<TurnSegment>()
    val pendingTools = mutableListOf<ChatMessage>()
    var pendingRunReasoning: String? = null
    var pendingRunReasoningMs: Long? = null
    var pendingStandaloneReasoning: String? = null
    var pendingStandaloneReasoningMs: Long? = null
    var pendingStandaloneReasoningId: String = "thought"

    fun flushTools() {
        if (pendingTools.isNotEmpty()) {
            out += TurnSegment.ActionRun(
                id = "run_${pendingTools.first().id}",
                tools = pendingTools.toList(),
                reasoningText = pendingRunReasoning,
                reasoningMs = pendingRunReasoningMs
            )
            pendingTools.clear()
            pendingRunReasoning = null
            pendingRunReasoningMs = null
        }
    }

    fun mergeReasoning(a: String?, b: String?): String? = listOfNotNull(
        a?.takeIf { it.isNotBlank() },
        b?.takeIf { it.isNotBlank() }
    ).joinToString("\n\n").takeIf { it.isNotBlank() }

    fun sumMs(a: Long?, b: Long?): Long? {
        val total = (a ?: 0L) + (b ?: 0L)
        return total.takeIf { it > 0L }
    }

    for (message in messages) {
        when (message.role) {
            MessageRole.PLAN -> {
                flushTools()
                if (!pendingStandaloneReasoning.isNullOrBlank()) {
                    out += TurnSegment.Thought(
                        id = "thought_$pendingStandaloneReasoningId",
                        text = pendingStandaloneReasoning!!,
                        durationMs = pendingStandaloneReasoningMs
                    )
                    pendingStandaloneReasoning = null
                    pendingStandaloneReasoningMs = null
                }
                out += TurnSegment.Plan(message)
            }

            MessageRole.NARRATION -> {
                flushTools()
                if (message.content.isNotBlank()) {
                    out += TurnSegment.Commentary(
                        message = message,
                        reasoningText = pendingStandaloneReasoning,
                        reasoningMs = pendingStandaloneReasoningMs
                    )
                    pendingStandaloneReasoning = null
                    pendingStandaloneReasoningMs = null
                }
            }

            MessageRole.ASSISTANT -> {
                if (message.content.isBlank()) {
                    val r = message.reasoningText?.takeIf { it.isNotBlank() }
                    if (r != null) {
                        if (pendingStandaloneReasoning == null) {
                            pendingStandaloneReasoningId = message.id
                        }
                        pendingStandaloneReasoning = mergeReasoning(pendingStandaloneReasoning, r)
                        pendingStandaloneReasoningMs = sumMs(pendingStandaloneReasoningMs, message.reasoningMs)
                    }
                } else {
                    flushTools()
                    out += TurnSegment.Commentary(
                        message = message,
                        reasoningText = mergeReasoning(pendingStandaloneReasoning, message.reasoningText),
                        reasoningMs = sumMs(pendingStandaloneReasoningMs, message.reasoningMs)
                    )
                    pendingStandaloneReasoning = null
                    pendingStandaloneReasoningMs = null
                }
            }

            MessageRole.TOOL_EXECUTION -> {
                if (pendingTools.isEmpty() && !pendingStandaloneReasoning.isNullOrBlank()) {
                    pendingRunReasoning = pendingStandaloneReasoning
                    pendingRunReasoningMs = pendingStandaloneReasoningMs
                    pendingStandaloneReasoning = null
                    pendingStandaloneReasoningMs = null
                }
                pendingTools += message
            }

            else -> Unit
        }
    }

    flushTools()
    if (!pendingStandaloneReasoning.isNullOrBlank()) {
        out += TurnSegment.Thought(
            id = "thought_$pendingStandaloneReasoningId",
            text = pendingStandaloneReasoning!!,
            durationMs = pendingStandaloneReasoningMs
        )
    }

    return out
}

/**
 * Показываем ли нижнюю полосу `AgentStatusIndicator` над полем ввода.
 * Если в ленте уже тикает активный шаг инструмента, нижний дубль скрываем,
 * чтобы на экране не было двух пульсирующих точек и двух таймеров.
 */
internal fun shouldShowBottomStatusIndicator(
    isRunning: Boolean,
    hasActiveToolInFeed: Boolean,
    streamingText: String
): Boolean = isRunning && !hasActiveToolInFeed && streamingText.isBlank()

/**
 * Безопасное извлечение строкового поля из JSON-аргументов инструмента
 * без зависимости от Android `org.json.JSONObject` (работает и в JVM-тестах).
 */
internal fun extractJsonStringField(json: String?, key: String): String {
    if (json.isNullOrBlank() || key.isBlank()) return ""
    val pattern = Regex(""""${Regex.escape(key)}"\s*:\s*"((?:[^"\\]|\\.)*)"""")
    val raw = pattern.find(json)?.groupValues?.getOrNull(1) ?: return ""
    return unescapeJsonString(raw).trim()
}

private fun unescapeJsonString(raw: String): String {
    if (!raw.contains('\\')) return raw
    val sb = StringBuilder(raw.length)
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        if (ch == '\\' && i + 1 < raw.length) {
            when (val next = raw[i + 1]) {
                '"' -> sb.append('"')
                '\\' -> sb.append('\\')
                '/' -> sb.append('/')
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                'b' -> sb.append('\b')
                'f' -> sb.append('\u000C')
                'u' -> {
                    if (i + 5 < raw.length) {
                        val hex = raw.substring(i + 2, i + 6).toIntOrNull(16)
                        if (hex != null) {
                            sb.append(hex.toChar())
                            i += 6
                            continue
                        }
                    }
                    sb.append(next)
                }
                else -> sb.append(next)
            }
            i += 2
        } else {
            sb.append(ch)
            i++
        }
    }
    return sb.toString()
}

private fun shortPathName(raw: String): String {
    val clean = raw.trim().trimEnd('/')
    if (clean.isEmpty()) return ""
    return clean.substringAfterLast('/')
}

private fun compactCommandPreview(raw: String, limit: Int = 52): String {
    val oneLine = raw.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }
        .orEmpty()
        .replace(Regex("\\s+"), " ")
    return if (oneLine.length > limit) oneLine.take(limit - 1).trimEnd() + "…" else oneLine
}

private fun extractDomainName(url: String): String {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return ""
    val noScheme = trimmed.substringAfter("://", trimmed)
    return noScheme.substringBefore('/').substringBefore('?').removePrefix("www.")
}

internal fun extractToolErrorPreview(message: ChatMessage): String? {
    if (!message.isError) return null
    val summary = message.toolSummary?.trim()
    if (!summary.isNullOrBlank() &&
        !summary.startsWith("Выполнено", ignoreCase = true) &&
        !summary.equals("OK", ignoreCase = true)
    ) {
        return summary.take(110)
    }
    val output = message.toolOutput?.trim().orEmpty()
    if (output.isBlank()) return "Ошибка выполнения"
    val meaningfulLine = output.lineSequence()
        .map { it.trim() }
        .firstOrNull { line ->
            line.isNotEmpty() &&
                !line.startsWith("```") &&
                !line.startsWith("НЕДОВЕРЕННЫЕ-ДАННЫЕ") &&
                !line.startsWith("КОНЕЦ-НЕДОВЕРЕННЫХ-ДАННЫХ") &&
                !line.startsWith("resolved_path")
        }
    return meaningfulLine?.let {
        if (it.length > 110) it.take(109).trimEnd() + "…" else it
    } ?: "Ошибка выполнения"
}

/**
 * Форматирует один шаг инструмента в dev/консольном стиле:
 * - пока работает (`isRunning`): настоящее время («Читает SettingsScreen.kt»);
 * - после завершения: прошедшее время («Прочитал SettingsScreen.kt», «Выполнил git status»);
 * - при отказе: «Отклонено»;
 * - при ошибке: заполняет `errorPreview`.
 */
internal fun formatToolStepDisplay(message: ChatMessage): ToolStepDisplay {
    val cleanTool = message.toolName?.substringAfterLast(':')?.trim().orEmpty()
    val args = message.toolArgs
    val running = message.isRunning
    val errorPreview = extractToolErrorPreview(message)

    if (message.isDeclined) {
        val target = extractPrimaryTarget(cleanTool, args)
        return ToolStepDisplay(
            verb = "Отклонено:",
            target = target ?: message.content.ifBlank { cleanTool.ifBlank { "действие" } },
            isCodeTarget = target != null
        )
    }

    val pathName = shortPathName(extractJsonStringField(args, "path"))
    val srcName = shortPathName(extractJsonStringField(args, "source_path"))
    val zipName = shortPathName(extractJsonStringField(args, "zip_path"))
    val cmd = compactCommandPreview(extractJsonStringField(args, "command"))
    val query = extractJsonStringField(args, "query")
    val ext = extractJsonStringField(args, "extension")
    val urlDomain = extractDomainName(extractJsonStringField(args, "url"))
    val app = extractJsonStringField(args, "app")
    val uiLabel = extractJsonStringField(args, "label")
    val uiText = extractJsonStringField(args, "text")
    val uiPkg = extractJsonStringField(args, "package")

    val createdFile = message.fileChanges.any {
        it.kind == FileChangeKind.CREATED || it.kind == FileChangeKind.DIR_CREATED
    }

    return when (cleanTool) {
        "read_file" -> ToolStepDisplay(
            verb = if (running) "Читает" else "Прочитал",
            target = pathName.ifBlank { "файл" },
            isCodeTarget = pathName.isNotBlank(),
            errorPreview = errorPreview
        )
        "read_file_range" -> ToolStepDisplay(
            verb = if (running) "Читает строки" else "Прочитал строки",
            target = pathName.ifBlank { "файла" },
            isCodeTarget = pathName.isNotBlank(),
            errorPreview = errorPreview
        )
        "edit_file" -> ToolStepDisplay(
            verb = if (running) "Редактирует" else "Отредактировал",
            target = pathName.ifBlank { "файл" },
            isCodeTarget = pathName.isNotBlank(),
            errorPreview = errorPreview
        )
        "write_file" -> ToolStepDisplay(
            verb = when {
                running -> "Записывает"
                createdFile -> "Создал"
                else -> "Изменил"
            },
            target = pathName.ifBlank { "файл" },
            isCodeTarget = pathName.isNotBlank(),
            errorPreview = errorPreview
        )
        "delete_file" -> ToolStepDisplay(
            verb = if (running) "Удаляет" else "Удалил",
            target = pathName.ifBlank { "файл" },
            isCodeTarget = pathName.isNotBlank(),
            errorPreview = errorPreview
        )
        "create_dir" -> ToolStepDisplay(
            verb = if (running) "Создаёт папку" else "Создал папку",
            target = pathName.ifBlank { null },
            isCodeTarget = pathName.isNotBlank(),
            errorPreview = errorPreview
        )
        "move_file" -> ToolStepDisplay(
            verb = if (running) "Перемещает" else "Переместил",
            target = srcName.ifBlank { "файл" },
            isCodeTarget = srcName.isNotBlank(),
            errorPreview = errorPreview
        )
        "copy_file" -> ToolStepDisplay(
            verb = if (running) "Копирует" else "Скопировал",
            target = srcName.ifBlank { "файл" },
            isCodeTarget = srcName.isNotBlank(),
            errorPreview = errorPreview
        )
        "list_dir" -> ToolStepDisplay(
            verb = if (running) "Открывает" else "Просмотрел",
            target = pathName.ifBlank { "Download" }.let { "$it/" },
            isCodeTarget = true,
            errorPreview = errorPreview
        )
        "get_folder_summary" -> ToolStepDisplay(
            verb = if (running) "Сканирует" else "Просканировал",
            target = pathName.ifBlank { "Download" }.let { "$it/" },
            isCodeTarget = true,
            errorPreview = errorPreview
        )
        "get_storage_summary" -> ToolStepDisplay(
            verb = if (running) "Проверяет память устройства" else "Проверил память устройства",
            errorPreview = errorPreview
        )
        "find_largest_files" -> ToolStepDisplay(
            verb = if (running) "Ищет крупные файлы" else "Нашёл крупные файлы",
            errorPreview = errorPreview
        )
        "find_junk_files" -> ToolStepDisplay(
            verb = if (running) "Ищет кэш и мусор" else "Проверил кэш и мусор",
            errorPreview = errorPreview
        )
        "search_files" -> {
            val target = when {
                query.isNotBlank() -> query.take(40)
                ext.isNotBlank() -> "*.$ext"
                else -> null
            }
            ToolStepDisplay(
                verb = if (running) "Ищет" else "Искал",
                target = target ?: "файлы",
                isCodeTarget = target != null,
                errorPreview = errorPreview
            )
        }
        "create_archive" -> ToolStepDisplay(
            verb = if (running) "Упаковывает ZIP" else "Упаковал ZIP",
            target = zipName.ifBlank { null },
            isCodeTarget = zipName.isNotBlank(),
            errorPreview = errorPreview
        )
        "extract_archive" -> ToolStepDisplay(
            verb = if (running) "Распаковывает" else "Распаковал",
            target = zipName.ifBlank { "архив" },
            isCodeTarget = zipName.isNotBlank(),
            errorPreview = errorPreview
        )
        "organize_downloads" -> ToolStepDisplay(
            verb = if (running) "Разбирает" else "Разобрал",
            target = "Download/",
            isCodeTarget = true,
            errorPreview = errorPreview
        )
        "run_shell_command" -> ToolStepDisplay(
            verb = if (running) "Выполняет" else "Выполнил",
            target = cmd.ifBlank { "shell" },
            isCodeTarget = true,
            errorPreview = errorPreview
        )
        "termux_run" -> ToolStepDisplay(
            verb = "Termux:",
            target = cmd.ifBlank { "команда" },
            isCodeTarget = true,
            errorPreview = errorPreview
        )
        "shizuku_run" -> ToolStepDisplay(
            verb = "Shizuku:",
            target = cmd.ifBlank { "команда" },
            isCodeTarget = true,
            errorPreview = errorPreview
        )
        "web_search" -> ToolStepDisplay(
            verb = if (running) "Ищет в сети" else "Искал в сети",
            target = query.takeIf { it.isNotBlank() }?.let { "«${it.take(42)}${if (it.length > 42) "…" else ""}»" },
            isCodeTarget = false,
            errorPreview = errorPreview
        )
        "web_fetch" -> ToolStepDisplay(
            verb = if (running) "Открывает" else "Загрузил",
            target = urlDomain.ifBlank { "страницу" },
            isCodeTarget = urlDomain.isNotBlank(),
            errorPreview = errorPreview
        )
        "clipboard_read" -> ToolStepDisplay(
            verb = if (running) "Читает буфер обмена" else "Прочитал буфер обмена",
            errorPreview = errorPreview
        )
        "clipboard_write" -> ToolStepDisplay(
            verb = if (running) "Записывает в буфер" else "Записал в буфер",
            errorPreview = errorPreview
        )
        "open_url" -> ToolStepDisplay(
            verb = if (running) "Открывает" else "Открыл",
            target = urlDomain.ifBlank { "ссылку" },
            isCodeTarget = urlDomain.isNotBlank(),
            errorPreview = errorPreview
        )
        else -> ToolStepDisplay(
            verb = message.content.ifBlank { cleanTool.ifBlank { "Действие" } },
            isCodeTarget = false,
            errorPreview = errorPreview
        )
    }
}

private fun extractPrimaryTarget(cleanTool: String, args: String?): String? = when (cleanTool) {
    "read_file", "read_file_range", "edit_file", "write_file", "delete_file", "create_dir", "list_dir", "get_folder_summary" ->
        shortPathName(extractJsonStringField(args, "path")).takeIf { it.isNotBlank() }
    "move_file", "copy_file" ->
        shortPathName(extractJsonStringField(args, "source_path")).takeIf { it.isNotBlank() }
    "run_shell_command", "termux_run", "shizuku_run" ->
        compactCommandPreview(extractJsonStringField(args, "command")).takeIf { it.isNotBlank() }
    "web_fetch", "open_url" ->
        extractDomainName(extractJsonStringField(args, "url")).takeIf { it.isNotBlank() }
    else -> null
}

/** Фрагмент 1-строчной сводки: обычный текст, моноширинный код или пометка ошибки. */
internal data class HeadlinePart(
    val text: String,
    val isCode: Boolean = false,
    val isError: Boolean = false
)

/**
 * Смысловая 1-строчная сводка группы действий в стиле Codex / Antigravity / Dev:
 * - пока выполняется: «Выполняет git status… · шаг 3»
 * - после 1 шага: «Прочитал SettingsScreen.kt»
 * - после серии шагов: «Прочитал SettingsScreen.kt, Motion.kt, выполнил git status»
 *   или «Прочитал 4 файла, изменил 2 файла, выполнил 2 команды · 1 ошибка»
 */
internal fun formatActionRunHeadline(tools: List<ChatMessage>): String =
    formatActionRunHeadlineParts(tools).joinToString("") { it.text }

internal fun formatActionRunHeadlineParts(tools: List<ChatMessage>): List<HeadlinePart> {
    if (tools.isEmpty()) return listOf(HeadlinePart("Действия"))

    val runningTool = tools.lastOrNull { it.isRunning }
    if (runningTool != null) {
        val display = formatToolStepDisplay(runningTool)
        return buildList {
            add(HeadlinePart(display.verb))
            if (!display.target.isNullOrBlank()) {
                add(HeadlinePart(" "))
                add(HeadlinePart(display.target, isCode = display.isCodeTarget))
            }
            add(HeadlinePart(if (tools.size > 1) "… · шаг ${tools.size}" else "…"))
        }
    }

    if (tools.size == 1) {
        val single = tools.first()
        val display = formatToolStepDisplay(single)
        return buildList {
            add(HeadlinePart(display.verb))
            if (!display.target.isNullOrBlank()) {
                add(HeadlinePart(" "))
                add(HeadlinePart(display.target, isCode = display.isCodeTarget))
            }
            if (single.isError) {
                add(HeadlinePart(" · ошибка", isError = true))
            }
        }
    }

    val readFiles = mutableListOf<String>()
    var fileReadCount = 0
    val listedDirs = mutableListOf<String>()
    var dirReadCount = 0
    var storageCheckCount = 0
    val editedFiles = mutableListOf<String>()
    var editCount = 0
    val shellCmds = mutableListOf<String>()
    var shellCount = 0
    var webCount = 0
    var searchCount = 0
    var uiCount = 0
    var otherCount = 0

    for (msg in tools) {
        if (msg.isDeclined) continue
        val name = msg.toolName?.substringAfterLast(':')?.trim().orEmpty()
        val args = msg.toolArgs
        when (name) {
            "read_file", "read_file_range" -> {
                fileReadCount++
                shortPathName(extractJsonStringField(args, "path"))
                    .takeIf { it.isNotBlank() }
                    ?.let { readFiles += it }
            }
            "list_dir", "get_folder_summary" -> {
                dirReadCount++
                val dir = shortPathName(extractJsonStringField(args, "path"))
                if (dir.isNotBlank()) listedDirs += "$dir/"
            }
            "get_storage_summary" -> {
                storageCheckCount++
            }
            "search_files", "find_largest_files", "find_junk_files" -> {
                searchCount++
            }
            "web_search", "web_fetch" -> {
                webCount++
            }
            "write_file", "edit_file", "delete_file", "move_file", "copy_file", "create_dir",
            "create_archive", "extract_archive", "organize_downloads" -> {
                editCount++
                val target = shortPathName(extractJsonStringField(args, "path"))
                    .ifBlank { shortPathName(extractJsonStringField(args, "source_path")) }
                    .ifBlank { shortPathName(extractJsonStringField(args, "zip_path")) }
                if (target.isNotBlank()) editedFiles += target
            }
            "run_shell_command", "termux_run", "shizuku_run" -> {
                shellCount++
                compactCommandPreview(extractJsonStringField(args, "command"), limit = 34)
                    .takeIf { it.isNotBlank() }
                    ?.let { shellCmds += it }
            }
            else -> otherCount++
        }
    }

    val clauses = mutableListOf<List<HeadlinePart>>()

    if (fileReadCount > 0) {
        val uniqueFiles = readFiles.distinct()
        clauses += if (uniqueFiles.size in 1..2 && fileReadCount == readFiles.size) {
            buildList {
                add(HeadlinePart("прочитал "))
                uniqueFiles.forEachIndexed { idx, file ->
                    if (idx > 0) add(HeadlinePart(", "))
                    add(HeadlinePart(file, isCode = true))
                }
            }
        } else {
            listOf(HeadlinePart("прочитал ${PluralUtils.files(fileReadCount)}"))
        }
    }

    if (dirReadCount > 0) {
        val uniqueDirs = listedDirs.distinct()
        clauses += if (uniqueDirs.size == 1 && dirReadCount == 1) {
            listOf(HeadlinePart("просмотрел "), HeadlinePart(uniqueDirs.first(), isCode = true))
        } else {
            listOf(HeadlinePart("просмотрел ${PluralUtils.pluralize(dirReadCount, "папку", "папки", "папок")}"))
        }
    }

    if (storageCheckCount > 0) {
        clauses += listOf(HeadlinePart("проверил память"))
    }

    if (searchCount > 0) {
        clauses += listOf(
            HeadlinePart(
                if (searchCount == 1) {
                    "выполнил поиск"
                } else {
                    "выполнил ${PluralUtils.pluralize(searchCount, "поиск", "поиска", "поисков")}"
                }
            )
        )
    }

    if (webCount > 0) {
        clauses += listOf(
            HeadlinePart(if (webCount == 1) "проверил сеть" else "веб-запросов: $webCount")
        )
    }

    if (editCount > 0) {
        val uniqueEdits = editedFiles.distinct()
        clauses += if (uniqueEdits.size == 1 && editCount == 1) {
            listOf(HeadlinePart("изменил "), HeadlinePart(uniqueEdits.first(), isCode = true))
        } else {
            listOf(HeadlinePart("изменил ${PluralUtils.files(editCount)}"))
        }
    }

    if (shellCount > 0) {
        clauses += if (shellCount == 1 && shellCmds.size == 1) {
            listOf(HeadlinePart("выполнил "), HeadlinePart(shellCmds.first(), isCode = true))
        } else {
            listOf(HeadlinePart("выполнил ${PluralUtils.pluralize(shellCount, "команду", "команды", "команд")}"))
        }
    }

    if (uiCount > 0) {
        clauses += listOf(HeadlinePart("действий на экране: $uiCount"))
    }

    if (otherCount > 0 && clauses.isEmpty()) {
        clauses += listOf(HeadlinePart("выполнил ${PluralUtils.actions(tools.size)}"))
    }

    val errors = tools.count { it.isError }
    val declined = tools.count { it.isDeclined }
    val selected = clauses.take(3)
    val parts = mutableListOf<HeadlinePart>()
    val allDeclinedOnly = selected.isEmpty() && declined > 0 && errors == 0
    if (allDeclinedOnly) {
        parts += HeadlinePart("Отклонено ${PluralUtils.actions(declined)}")
    } else if (selected.isEmpty()) {
        parts += HeadlinePart("Выполнено ${PluralUtils.actions(tools.size)}")
    } else {
        selected.forEachIndexed { idx, clause ->
            if (idx > 0) parts += HeadlinePart(", ")
            parts += clause
        }
        val first = parts.first()
        if (!first.isCode && first.text.isNotEmpty()) {
            parts[0] = first.copy(text = first.text.replaceFirstChar { it.uppercaseChar() })
        }
    }

    when {
        errors > 0 -> parts += HeadlinePart(
            text = " · ${PluralUtils.pluralize(errors, "ошибка", "ошибки", "ошибок")}",
            isError = true
        )
        declined > 0 && !allDeclinedOnly -> parts += HeadlinePart(text = " · отклонено ($declined)")
    }
    return parts
}
