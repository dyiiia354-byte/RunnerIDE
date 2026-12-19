package com.runner.ide.tools

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import com.runner.ide.data.MemoryStore
import com.runner.ide.data.SkillScope
import com.runner.ide.data.SkillsStore
import com.runner.ide.data.WebSource
import com.runner.ide.util.CrashReportManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import java.io.File
import java.text.DecimalFormat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import org.json.JSONArray
import org.json.JSONObject


/**
 * Метаданные подтверждений (HITL), заголовки действий и краткие сводки результатов.
 * Выделен из ToolDispatcher.kt в рамках Этапа 3.1.
 */
object ToolHitlMetadata

internal fun ToolDispatcher.isReadOnlyOperationImpl(toolName: String): Boolean {
    val cleanToolName = toolName.substringAfterLast(":")
    return cleanToolName in READ_ONLY_TOOLS && cleanToolName !in DANGEROUS_OPERATIONS
}

internal fun ToolDispatcher.isCriticalOperationImpl(toolName: String): Boolean {
    val cleanToolName = toolName.substringAfterLast(":")
    return cleanToolName in DANGEROUS_OPERATIONS || McpClient.isMcpToolName(cleanToolName)
}

internal fun ToolDispatcher.describeCriticalActionImpl(toolName: String, argsJson: String): ToolDispatcher.CriticalActionInfo {
    val cleanToolName = toolName.substringAfterLast(":")
    val args = try {
        if (argsJson.isBlank()) JSONObject() else JSONObject(argsJson)
    } catch (e: Exception) {
        JSONObject()
    }

    return when (cleanToolName) {
        "delete_file" -> {
            val path = args.optString("path", "").trim()
            val recursive = args.optBoolean("recursive", false)
            val target = try {
                resolvePath(path)
            } catch (e: Exception) {
                null
            }
            val items = if (target != null && target.isDirectory) {
                collectActionItems(target)
            } else {
                emptyList()
            }
            ToolDispatcher.CriticalActionInfo(
                title = "Удаление данных",
                details = "Объект: $path${if (recursive) " (рекурсивно, включая вложенные файлы)" else ""}",
                warning = "Объект уедет в корзину и его можно будет вернуть кнопкой «Отменить». " +
                        "Безвозвратно данные удаляются только при очистке корзины.",
                preview = previewForPath(path),
                items = items
            )
        }
        "edit_file" -> {
            val path = args.optString("path", "").trim()
            val oldText = args.optString("old_text", "")
            val newText = args.optString("new_text", "")
            val replaceAll = args.optBoolean("replace_all", false)
            val dryRun = args.optBoolean("dry_run", false)
            val diff = FileChangeTracker.LineDiff.compare(oldText, newText)
            ToolDispatcher.CriticalActionInfo(
                title = if (dryRun) "Предпросмотр правки файла" else "Точечная правка файла",
                details = "Файл: $path" + if (replaceAll) " (заменить все совпадения)" else "",
                warning = if (dryRun) {
                    "Режим dry-run: файл на диске изменён не будет."
                } else {
                    "Указанный фрагмент будет заменён. Прежняя версия сохранится в корзине и откатывается кнопкой «Отменить»."
                },
                preview = diff.preview ?: "+${diff.added} / −${diff.removed} строк"
            )
        }
        "write_file" -> {
            val path = args.optString("path", "").trim()
            val append = args.optBoolean("append", false)
            val content = args.optString("content", "")
            ToolDispatcher.CriticalActionInfo(
                title = if (append) "Дозапись в файл" else "Перезапись файла",
                details = "Файл: $path",
                warning = if (append) {
                    "Текст будет добавлен в конец существующего файла. Отменить дозапись нельзя."
                } else {
                    "Содержимое файла будет полностью перезаписано. Прежняя версия сохранится " +
                            "в корзине, и её можно будет вернуть кнопкой «Отменить» (не сохраняются " +
                            "файлы больше ${formatFileSize(TrashStore.OVERWRITE_BACKUP_LIMIT_BYTES)})."
                },
                preview = writePreview(path, content, append)
            )
        }
        "move_file" -> {
            val src = args.optString("source_path", "").trim()
            val dest = args.optString("destination_path", "").trim()
            ToolDispatcher.CriticalActionInfo(
                title = "Перемещение",
                details = "Из: $src\nВ: $dest",
                warning = "Исходный путь перестанет существовать.",
                preview = previewForPath(src)
            )
        }
        "organize_downloads" -> {
            // Значение по умолчанию обязано совпадать с тем, что реально
            // исполнится в execute. Здесь стояло 'all', а исполнялось
            // 'documents': диалог описывал не ту операцию, которую подтверждали.
            val category = args.optString("category", "documents")
            ToolDispatcher.CriticalActionInfo(
                title = "Сортировка загрузок",
                details = "Категория: $category (папка Download)",
                warning = "Файлы будут перемещены в Documents/Runner, Backups/APKs или Pictures/Runner.",
                preview = previewForDownloads(category)
            )
        }
        "run_shell_command" -> {
            val command = args.optString("command", "").trim()
            val rootRequested = isRootShellCommand(command)
            ToolDispatcher.CriticalActionInfo(
                title = if (rootRequested) "Выполнение shell-команды (root)" else "Выполнение shell-команды",
                details = command,
                warning = if (rootRequested) {
                    "Команда запускается от root (su): права суперпользователя обходят песочницу " +
                            "и способны изменить систему или уничтожить данные. Проверьте команду " +
                            "перед запуском."
                } else {
                    "Команда запускается в sh с правами приложения. Проверьте команду перед запуском."
                },
                preview = "Длина команды: ${command.length} символов"
            )
        }
        "copy_file" -> {
            val src = args.optString("source_path", "").trim()
            val dest = args.optString("destination_path", "").trim()
            ToolDispatcher.CriticalActionInfo(
                title = "Копирование",
                details = "Из: $src\nВ: $dest",
                warning = "Если файл назначения уже существует, он будет перезаписан.",
                preview = buildString {
                    append(existingFileInfo(dest) ?: "Файла назначения пока нет.")
                    existingFileInfo(src)?.let { append("\nИсточник: $it") }
                }
            )
        }
        "create_archive" -> {
            val zipPath = args.optString("zip_path", "").trim()
            val sources = args.optJSONArray("source_paths")?.length() ?: 0
            ToolDispatcher.CriticalActionInfo(
                title = "Создание архива",
                details = "Архив: $zipPath\nИсходных путей: $sources",
                warning = "Существующий архив по этому пути будет перезаписан.",
                preview = existingFileInfo(zipPath) ?: "Архива по этому пути пока нет."
            )
        }
        "extract_archive" -> {
            val zipPath = args.optString("zip_path", "").trim()
            val targetDir = args.optString("target_dir", "").trim()
            ToolDispatcher.CriticalActionInfo(
                title = "Распаковка архива",
                details = "Архив: $zipPath\nКуда: $targetDir",
                warning = "Файлы с совпадающими именами в папке назначения будут перезаписаны.",
                preview = existingFileInfo(zipPath) ?: "Архив не найден."
            )
        }
        "clipboard_write" -> {
            val text = args.optString("text", "")
            ToolDispatcher.CriticalActionInfo(
                title = "Запись в буфер обмена",
                details = "Текущее содержимое буфера будет заменено.",
                warning = "Прежнее содержимое буфера восстановить не получится.",
                preview = "Объём: ${text.length} символов"
            )
        }
        "open_url" -> {
            val url = args.optString("url", "").trim()
            ToolDispatcher.CriticalActionInfo(
                title = "Открытие ссылки",
                details = url,
                warning = "Ссылка откроется в приложении, которое её обрабатывает.",
                preview = "Runner уйдёт в фон."
            )
        }
        "termux_run" -> {
            val command = args.optString("command", "").trim()
            ToolDispatcher.CriticalActionInfo(
                title = "Команда в Termux",
                details = "Команда: ${command.take(800)}",
                warning = "Выполняется в окружении Termux с правами Termux. " +
                        "Команда может устанавливать пакеты и менять файлы Termux и общей памяти.",
                preview = "Termux: bash -lc \"${command.take(120)}\""
            )
        }
        "shizuku_run" -> {
            val command = args.optString("command", "").trim()
            ToolDispatcher.CriticalActionInfo(
                title = "Команда через Shizuku",
                details = "Команда: ${command.take(800)}",
                warning = "Выполняется с ADB-правами через Shizuku и rish. " +
                        "Такие команды могут менять системные настройки и приложения.",
                preview = "Shizuku: rish -c \"${command.take(120)}\""
            )
        }
        else -> if (McpClient.isMcpToolName(cleanToolName)) {
            val desc = McpClient.findCachedTool(cleanToolName)
            ToolDispatcher.CriticalActionInfo(
                title = if (desc != null) {
                    "Внешний MCP: ${desc.serverName} / ${desc.remoteName}"
                } else {
                    "Внешний MCP-инструмент"
                },
                details = "Инструмент: $cleanToolName\nАргументы: ${argsJson.take(400)}",
                warning = "Внешний недоверенный MCP-сервер. Проверьте передаваемые параметры перед запуском."
            )
        } else {
            ToolDispatcher.CriticalActionInfo(
                title = "Выполнение операции",
                details = "Инструмент: $cleanToolName",
                warning = "Операция может изменить локальные файлы."
            )
        }
    }
}

/** Человеческое название действия в настоящем времени: «Сканирую Download». */
internal fun ToolDispatcher.actionTitleImpl(toolName: String, argsJson: String): String {
    val cleanToolName = toolName.substringAfterLast(":")
    val args = try {
        if (argsJson.isBlank()) JSONObject() else JSONObject(argsJson)
    } catch (e: Exception) {
        JSONObject()
    }
    val shortName = { key: String ->
        args.optString(key, "").trim().trimEnd('/').substringAfterLast('/')
    }

    return when (cleanToolName) {
        "spawn_subagent" -> {
            val role = args.optString("role", "").trim().ifBlank { "Исследователь" }
            "Субагент: $role"
        }
        "get_storage_summary" -> "Сканирую память устройства"
        "find_largest_files" -> "Ищу тяжёлые файлы"
        "find_junk_files" -> "Ищу мусор и временные файлы"
        "get_folder_summary" -> "Сканирую ${shortName("path").ifBlank { "Download" }}"
        "list_dir" -> "Открываю ${shortName("path").ifBlank { "Download" }}"
        "search_files" -> {
            val query = args.optString("query", "").trim()
            val extension = args.optString("extension", "").trim()
            when {
                query.isNotBlank() -> "Ищу «$query»"
                extension.isNotBlank() -> "Ищу *.$extension"
                else -> "Ищу файлы"
            }
        }
        "read_file" -> "Читаю ${shortName("path").ifBlank { "файл" }}"
        "read_file_range" -> "Читаю строки ${shortName("path").ifBlank { "файла" }}"
        "edit_file" -> "Редактирую ${shortName("path").ifBlank { "файл" }}"
        "write_file" -> "Пишу ${shortName("path").ifBlank { "файл" }}"
        "delete_file" -> "Удаляю ${shortName("path").ifBlank { "объект" }}"
        "create_dir" -> "Создаю папку ${shortName("path").ifBlank { "" }}".trim()
        "move_file" -> "Перемещаю ${shortName("source_path").ifBlank { "объект" }}"
        "copy_file" -> "Копирую ${shortName("source_path").ifBlank { "объект" }}"
        "create_archive" -> "Упаковываю в ZIP"
        "extract_archive" -> "Распаковываю ${shortName("zip_path").ifBlank { "архив" }}"
        "organize_downloads" -> "Раскладываю Download по папкам"
        "clipboard_read" -> "Читаю буфер обмена"
        "clipboard_write" -> "Пишу в буфер обмена"
        "open_url" -> "Открываю ссылку"
        "web_search" -> {
            val query = args.optString("query", "").trim()
            if (query.isNotBlank()) {
                "Ищу в интернете «${query.take(48)}${if (query.length > 48) "…" else ""}»"
            } else {
                "Ищу в интернете"
            }
        }
        "web_fetch" -> {
            val domain = WebSource.domainOf(args.optString("url", "").trim())
            if (domain.isNotBlank()) "Читаю $domain" else "Читаю страницу"
        }
        "run_shell_command" -> {
            val command = args.optString("command", "").trim()
            if (command.isNotBlank()) "Выполняю: ${compactShellCommand(command)}"
            else "Выполняю команду"
        }
        "termux_run" -> {
            val command = args.optString("command", "").trim()
            if (command.isNotBlank()) "Termux: ${compactShellCommand(command)}"
            else "Команда в Termux"
        }
        "shizuku_run" -> {
            val command = args.optString("command", "").trim()
            if (command.isNotBlank()) "Shizuku: ${compactShellCommand(command)}"
            else "Команда через Shizuku"
        }
        "use_skill" -> "Загружаю скилл ${args.optString("name", "").trim()}"
        "create_skill" -> "Создаю скилл ${args.optString("name", "").trim()}"
        "ask_user" -> "Уточняю у пользователя"
        "memory_save" -> "Сохраняю память (${args.optString("topic", "").trim()})"
        "memory_read" -> "Читаю память (${args.optString("topic", "").trim().ifBlank { "список" }})"
        "mcp_list_resources" -> "Список MCP-ресурсов"
        "mcp_read_resource" -> "Читаю MCP-ресурс ${args.optString("uri", "").trim()}"
        "mcp_list_prompts" -> "Список MCP-промптов"
        "mcp_get_prompt" -> "Получаю MCP-промпт ${args.optString("name", "").trim()}"
        else -> if (McpClient.isMcpToolName(cleanToolName)) "MCP: ${cleanToolName.removePrefix(McpClient.TOOL_PREFIX)}" else cleanToolName
    }
}

/** Компактная подпись shell-команды для строки хода. */
internal fun ToolDispatcher.compactShellCommand(command: String, limit: Int = 64): String {
    val flat = command.replace(Regex("\\s+"), " ").trim()
    return if (flat.length <= limit) flat else flat.take(limit - 1).trimEnd() + "…"
}

/**
 * Короткая сводка результата для свёрнутой карточки: «143 файла», «свободно 24.3 GB».
 * Пустая строка, если ничего осмысленного вытащить не удалось.
 */
internal fun ToolDispatcher.summarizeResultImpl(output: String): String {
    if (output.isBlank()) return ""
    // Конверт недоверенных данных не должен съедать сводку: «Найдено
    // 5 источников» стоит внутри него, а не в служебной строке.
    val cleanOutput = output.replace(ENVELOPE_LINE, "").trim()
    if (cleanOutput.isBlank()) return ""
    val lines = cleanOutput.lineSequence().take(10).toList()
    val flat = lines.joinToString(" ").take(600)

    // Веб-поиск: «Найдено 5 источников по запросу…».
    Regex("""^Найдено (\d+) источников""").find(flat)?.let {
        return "${it.groupValues[1]} источников"
    }
    if (flat.contains("Ошибка Termux")) return "ошибка Termux"

    // Shell: код завершения важнее простыни вывода.
    Regex("""^Выполнено \(код (\d+)\)""").find(flat)?.let { match ->
        val code = match.groupValues[1]
        return if (code == "0") "код 0" else "ошибка, код $code"
    }

    if (flat.startsWith("Источник: ")) {
        val chars = cleanOutput.substringAfter("Текст страницы:", "").trim().length
        return if (chars > 0) {
            "≈ ${(chars / 1000).coerceAtLeast(1)} тыс. знаков"
        } else {
            "страница прочитана"
        }
    }

    if (flat.startsWith("Выполняется прямой вызов") || flat.startsWith("Открыт экран набора номера")) {
        return flat.take(60)
    }

    // Нумерованный список: «1. Download/film.mkv — 2.4 GB»
    TOP_ENTRY.find(flat)?.let { return "макс. ${it.groupValues[1]}" }

    // «Всего файлов: 143», «Найдено совпадений: 7», «Пустых папок: 3»
    COUNT_AFTER_LABEL.find(flat)?.let { match ->
        val noun = match.groupValues[1].lowercase()
        val value = match.groupValues[2].toIntOrNull() ?: return@let
        val word = when {
            noun.startsWith("совпад") -> plural(value, "совпадение", "совпадения", "совпадений")
            noun.startsWith("контакт") -> plural(value, "контакт", "контакта", "контактов")
            noun.startsWith("подпап") || noun.startsWith("пап") ->
                plural(value, "папка", "папки", "папок")
            noun.startsWith("элемент") -> plural(value, "элемент", "элемента", "элементов")
            noun.startsWith("запис") -> plural(value, "запись", "записи", "записей")
            noun.startsWith("модел") -> plural(value, "модель", "модели", "моделей")
            else -> plural(value, "файл", "файла", "файлов")
        }
        return "$value $word"
    }

    // «143 файла» — число перед словом
    COUNT_BEFORE_LABEL.find(flat)?.let { return "${it.groupValues[1]} ${it.groupValues[2]}" }

    // «• Свободно: 24.3 GB»
    FREE_SPACE.find(flat)?.let { return "свободно ${it.groupValues[1]}" }

    // Последний шанс — просто размер, но не из строки-заголовка
    val body = lines.drop(1).joinToString(" ").take(400)
    SIZE.find(body)?.let { return it.value }

    return ""
}

/** Русские падежи: 1 файл, 2 файла, 143 файла, 11 файлов. */
internal fun ToolDispatcher.plural(count: Int, one: String, few: String, many: String): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> many
        mod10 == 1 -> one
        mod10 in 2..4 -> few
        else -> many
    }
}

internal fun ToolDispatcher.previewForPath(rawPath: String): String = try {
    val file = resolvePath(rawPath)
    if (!file.exists()) {
        "Объект не найден: ${file.absolutePath}"
    } else if (file.isFile) {
        "Файл · ${formatFileSize(file.length())}\n${file.absolutePath}"
    } else {
        val stats = collectStats(file)
        buildString {
            append("Папка · ${stats.fileCount} файлов · ${formatFileSize(stats.totalBytes)}")
            if (stats.truncated) append(" (подсчёт ограничен)")
            append("\n${file.absolutePath}")
        }
    }
} catch (e: Exception) {
    "Не удалось прочитать цель: ${e.localizedMessage}"
}

internal fun ToolDispatcher.existingFileInfo(rawPath: String): String? = try {
    val file = resolvePath(rawPath)
    if (file.isFile) formatFileSize(file.length()) else null
} catch (e: Exception) {
    null
}

/**
 * Файлы внутри папки для списка с галочками. Обход ограничен, чтобы диалог
 * не строился минуту на гигантской папке.
 *
 * Если файлов больше лимита, возвращаем пустой список: выбирать по галочкам
 * из сотни пунктов бессмысленно, а кнопка «удалить все» удалила бы больше,
 * чем показано. В этом случае пользователь подтверждает операцию целиком.
 */
internal fun ToolDispatcher.collectActionItems(root: File, limit: Int = 60): List<ToolDispatcher.ActionItem> {
    val items = mutableListOf<ToolDispatcher.ActionItem>()
    val stack = ArrayDeque<File>()
    stack.addLast(root)

    while (stack.isNotEmpty() && items.size <= limit) {
        val directory = stack.removeLast()
        val children = directory.listFiles() ?: continue
        for (child in children.sortedBy { it.name }) {
            if (items.size > limit) break
            if (child.isDirectory) {
                stack.addLast(child)
            } else {
                items.add(
                    ToolDispatcher.ActionItem(
                        id = child.absolutePath,
                        label = child.name,
                        detail = formatFileSize(child.length())
                    )
                )
            }
        }
    }
    return if (items.size > limit) emptyList() else items
}

internal fun ToolDispatcher.previewForDownloads(category: String): String {
    return try {
        val downloads = resolveFolder("Download")
        if (!downloads.exists()) return "Папка Download не найдена"

        val extensions = when (category.lowercase()) {
            "documents" -> docExtensions
            "apks" -> apkExtensions
            "archives" -> archiveExtensions
            "images" -> imageExtensions
            else -> docExtensions + apkExtensions + archiveExtensions + imageExtensions
        }
        val files = downloads.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in extensions }
            .orEmpty()
        val bytes = files.sumOf { it.length() }
        "К перемещению: ${files.size} файлов · ${formatFileSize(bytes)}"
    } catch (e: Exception) {
        "Не удалось посчитать файлы: ${e.localizedMessage}"
    }
}


private val TOP_ENTRY = Regex(
    """\d+\.\s+\S.*?[—–-]\s*([\d.,]+\s?(?:TB|GB|MB|KB|ТБ|ГБ|МБ|КБ|B))"""
)

private val COUNT_AFTER_LABEL = Regex(
    """(подпапок|папок|папки|папка|совпадений|файлов|файла|файл|элементов|записей|моделей)\s*[:—-]?\s*(\d+)""",
    RegexOption.IGNORE_CASE
)

private val COUNT_BEFORE_LABEL = Regex(
    """(\d[\d\s\u00A0]*)\s*(файлов|файла|файл|папок|папки|записей|элементов|моделей|совпадений)""",
    RegexOption.IGNORE_CASE
)

private val FREE_SPACE = Regex(
    """Свободно\s*[:—-]?\s*([\d.,]+\s?(?:TB|GB|MB|KB|ТБ|ГБ|МБ|КБ|B))""",
    RegexOption.IGNORE_CASE
)

private val SIZE = Regex("""[\d.,]+\s?(?:TB|GB|MB|KB|ТБ|ГБ|МБ|КБ|B)""")
