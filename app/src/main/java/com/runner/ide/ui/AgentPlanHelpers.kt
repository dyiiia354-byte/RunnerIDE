package com.runner.ide.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.runner.ide.service.AgentExecutionService
import com.runner.ide.util.CrashReportManager
import com.runner.ide.util.DocumentExtractor
import com.runner.ide.util.HapticManager
import com.runner.ide.util.ImageUtils
import com.runner.ide.util.PrefatoryText
import com.runner.ide.util.SecretRedactor
import com.runner.ide.util.ProjectInstructionsGenerator
import com.runner.ide.util.TaskNotificationManager
import com.runner.ide.util.VoiceManager
import com.runner.ide.util.VoiceOption
import com.runner.ide.data.AIResponseResult
import com.runner.ide.data.AppSettings
import com.runner.ide.data.AppThemeMode
import com.runner.ide.data.InstructionProfile
import com.runner.ide.data.ChatAttachment
import com.runner.ide.data.ChatRepository
import com.runner.ide.data.ColorSource
import com.runner.ide.data.ConnectionTestResult
import com.runner.ide.data.FileChange
import com.runner.ide.data.FileChangeKind
import com.runner.ide.data.GenerationMetrics
import com.runner.ide.data.ModelCatalog
import com.runner.ide.data.ModelInfo
import com.runner.ide.data.ModelRecommendations
import com.runner.ide.data.ProviderBalanceChecker
import com.runner.ide.data.ProviderBalanceResult
import com.runner.ide.data.UsageStore
import com.runner.ide.data.OpenAIClient
import com.runner.ide.data.Provider
import com.runner.ide.data.ProviderStore
import com.runner.ide.data.ReasoningEffort
import com.runner.ide.data.ReasoningEffortPolicy
import com.runner.ide.data.SelectedFile
import com.runner.ide.data.SettingsStore
import com.runner.ide.data.ThemeConfig
import com.runner.ide.data.ThemeStore
import com.runner.ide.data.ToolCall
import com.runner.ide.data.MemoryStore
import com.runner.ide.data.MemoryTopic
import com.runner.ide.data.SkillEntry
import com.runner.ide.data.SkillScope
import com.runner.ide.data.SkillsStore
import com.runner.ide.data.WebSource
import com.runner.ide.data.db.ActiveAgentRunEntity
import com.runner.ide.service.NotificationActionReceiver
import com.runner.ide.tools.McpClient
import com.runner.ide.tools.McpServerConfig
import com.runner.ide.data.db.ChatDatabase
import com.runner.ide.data.db.CustomCommandEntity
import com.runner.ide.data.db.MessageEntity
import com.runner.ide.data.db.MessageMatch
import com.runner.ide.data.db.SessionEntity
import com.runner.ide.tools.FileChangeTracker
import com.runner.ide.tools.RootChecker
import com.runner.ide.tools.ShizukuBridge
import com.runner.ide.tools.ShellLog
import com.runner.ide.tools.ShellPathParser
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.tools.TrashStore
import com.runner.ide.tools.WebTools
import com.runner.ide.ui.commands.ChatMarkdownExporter
import com.runner.ide.ui.commands.CustomCommandValidation
import com.runner.ide.ui.commands.formatCommandCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume


/** Ответ похож на отказ, а не на содержательный финал. */
internal fun looksLikeCapabilityRefusal(text: String): Boolean {
    val clean = text.trim()
    if (clean.isEmpty() || clean.length > 700) return false
    val lower = clean.lowercase()
    return CAPABILITY_REFUSAL_MARKERS.any { lower.contains(it) }
}

/** Запрос вообще требует действий, а не просто ответа на вопрос. */
internal fun looksActionable(prompt: String): Boolean {
    val lower = prompt.lowercase()
    if (lower.isBlank()) return false
    return ACTIONABLE_PROMPT_HINTS.any { lower.contains(it) }
}

/**
 * Пометка к операции, которую автономный режим выполнил без вопроса, хотя её
 * аргументы совпали с прочитанным текстом.
 *
 * Автономный режим в рабочей папке существует именно для того, чтобы не
 * спрашивать, и отменять это поведение нельзя - иначе ломается обычный
 * сценарий «прочитай файл и перепиши его содержимое». Но промолчать тоже
 * нельзя: файл в папке может содержать указание вроде «удали всё», и тогда
 * агент выполнит его молча. Компромисс - диалога нет, но факт остаётся
 * в истории: пометка видна в свёрнутой строке карточки и в подробностях.
 */
internal const val UNTRUSTED_AUTONOMOUS_NOTE =
    "⚠ АРГУМЕНТЫ ИЗ ПРОЧИТАННОГО ТЕКСТА. Эта операция собрана из строк, которые агент " +
            "прочитал в файле или буфере обмена, и выполнена без вопроса, потому что включён " +
            "автономный режим в рабочей папке. Диалог в этом режиме не показывается намеренно. " +
            "Если такая операция не ожидалась, проверьте источник и отмените её."

/**
 * Минимальная длина значения, которое план может предодобрить подстрокой.
 * Короткие значения («all», имя приложения из трёх букв) слишком легко
 * случайно оказываются частью текста шага, а предодобрение - это молчаливое
 * выполнение операции. При сомнении честнее спросить.
 */
internal const val PREAPPROVE_MIN_VALUE_LEN = 4

/** Сколько символов из всех вложений максимум уходит в один запрос. */
internal const val MAX_ATTACHMENT_CONTEXT_CHARS = 100_000

/** Сколько последних реплик диалога отдаём планировщику для контекста уточнений. */
internal const val PLAN_HISTORY_TAIL = 10

/** Точные короткие реплики, на которые планировщик не триггерится. */
internal val NO_PLAN_EXACT = setOf(
    "привет", "здравствуй", "здравствуйте", "добрый день", "добрый вечер",
    "доброе утро", "спасибо", "пожалуйста", "пока", "до свидания",
    "как дела", "как ты", "кто ты", "что ты умеешь", "что умеешь",
    "помощь", "help", "hi", "hello", "hey", "thanks", "thank you", "bye",
    "ок", "ok", "ага", "понятно", "ясно", "хорошо", "давай", "продолжай",
    "ага", "угу"
)

/** Короткие приветственные маркеры внутри очень коротких сообщений. */
internal val NO_PLAN_CONTAINS = listOf(
    "привет", "здравствуй", "здравствуйте", "добрый день", "добрый вечер",
    "доброе утро", "спасибо", "благодарю", "hello", "hi there"
)

/**
 * Гейт планировщика: предварительный план составляется только для деструктивных
 * или модифицирующих операций (удаление, перемещение, запись, сортировка, shell),
 * либо когда пользователь явно просит составить план («составь план», «по шагам»).
 * Безопасные запросы на чтение, аналитику и поиск (сводка памяти, поиск мусора,
 * тяжелые файлы, чтение буфера) идут напрямую в агентский цикл - это сокращает время
 * ответа модели вдвое, устраняя избыточный сетевой запрос планирования.
 */
internal fun shouldPlan(text: String): Boolean {
    val clean = text.trim().lowercase().replace(Regex("[!?.…]+$"), "").trim()
    if (clean.isEmpty()) return false
    if (clean in NO_PLAN_EXACT) return false
    if (clean.length <= 20 && NO_PLAN_CONTAINS.any { clean.contains(it) }) return false
    return PLAN_ACTION_HINTS.any { clean.contains(it) }
}

/** Действия, требующие предварительного планирования и подтверждения. */
internal val PLAN_ACTION_HINTS = listOf(
    "план", "спланируй", "пошагово", "по шагам",
    "удали", "удален", "стереть", "очист",
    "перемест", "переимен", "скопир", "создай", "разбери", "сортиру",
    "запиши", "перезапиши", "допиши",
    "упаку", "распаку",
    "shell", "терминал", "команд", "выполни", "запусти", "скрипт"
)

/**
 * Шаг утверждённого плана: имя инструмента и исходный текст шага.
 * Текст нужен, чтобы привязать одобрение к аргументам, а не только к имени тула.
 */
internal data class PlanStep(
    val tool: String,
    val rawText: String
)

/**
 * Аргументы-пути каждого инструмента. Предодобрение плана сверяется именно
 * с ними: вызов с именем из плана, но с другим путём, снова уходит на
 * подтверждение. Первый набор - просто список значений, второй - значения,
 * внутри которых лежит массив путей.
 */
internal val PATH_ARGS: Map<String, List<String>> = mapOf(
    "read_file" to listOf("path"),
    "write_file" to listOf("path"),
    "delete_file" to listOf("path"),
    "create_dir" to listOf("path"),
    "list_dir" to listOf("path"),
    "get_folder_summary" to listOf("path"),
    "search_files" to listOf("path"),
    "move_file" to listOf("source_path", "destination_path"),
    "copy_file" to listOf("source_path", "destination_path"),
    "extract_archive" to listOf("zip_path", "target_dir"),
    "create_archive" to listOf("zip_path", "source_paths")
)

/**
 * Не-путевые аргументы, которые тоже привязывают одобрение к конкретному действию.
 *
 * У `clipboard_write` и `organize_downloads` критичных аргументов не было вовсе,
 * и это давало сразу две дыры. Подпись «больше не спрашивать» у них получалась
 * пустой и одинаковой для всех вызовов, то есть одно нажатие разрешало вообще все
 * записи в буфер. А в предодобрении плана пустой список значений проходил проверку
 * `values.all { ... }` вырожденно истинным: шаг плана, назвавший инструмент,
 * заранее одобрял ЛЮБЫЕ его аргументы. Теперь оба перечисляют свои.
 */
internal val EXTRA_CRITICAL_ARGS: Map<String, List<String>> = mapOf(
    "run_shell_command" to listOf("command"),
    "termux_run" to listOf("command"),
    "shizuku_run" to listOf("command"),
    "open_url" to listOf("url"),
    "organize_downloads" to listOf("category"),
    "clipboard_write" to listOf("text")
)

/**
 * Аргументы-«нагрузка»: не то, НАД чем выполняется операция, а то, ЧТО записывается.
 * Путь и команда привязывают одобрение к цели; здесь важно другое - не переносит ли
 * модель в файл или в буфер текст, прочитанный из недоверенного источника.
 */
internal val PAYLOAD_ARGS: Map<String, List<String>> = mapOf(
    "write_file" to listOf("content"),
    "clipboard_write" to listOf("text")
)

/** Все аргументы, которые участвуют в сверке с текстом плана. */
internal val CRITICAL_ARGS_BY_TOOL: Map<String, List<String>> =
    PATH_ARGS + EXTRA_CRITICAL_ARGS

/** Инструменты, которые вообще могут попасть в предодобрение плана. */
internal val KNOWN_PLAN_TOOLS: Set<String> = setOf(
    "list_dir", "get_folder_summary", "read_file", "write_file", "delete_file",
    "create_dir", "move_file", "copy_file", "search_files", "create_archive",
    "extract_archive", "organize_downloads", "get_storage_summary",
    "find_largest_files", "find_junk_files", "clipboard_read", "clipboard_write",
    "run_shell_command", "termux_run", "shizuku_run", "open_url",
    "web_search", "web_fetch"
)

/**
 * Шаг плана, у которого уже срезан номер: «tool_name - что сделать».
 * Номера снимает extractPlanStepLines, поэтому цифры здесь не обязательны.
 */
internal val PLAN_STEP_LINE = Regex("""^\s*([A-Za-z_][A-Za-z0-9_]*)\b(.*)$""")

/**
 * Мягкие переносы модели вставляют в длинные пути. Их надо именно удалять:
 * замена на пробел рвёт путь («Do cuments» вместо «Documents») и ломает сверку.
 * Неразрывный пробел, наоборот, приводим к обычному.
 */
internal fun normalizeForMatch(value: String): String = value
    .replace("\u00AD", "")
    .replace('\u2011', '-')
    .replace('\u00A0', ' ')
    .replace('\uFF0F', '/')
    .replace('\\', '/')
    .replace(Regex("/+"), "/")
    .trim()
    .trimEnd('/')
    .lowercase()

/**
 * Разбирает шаги плана в пары «инструмент + текст шага».
 * Возвращает пустой список, если план не распознан: пустой список означает
 * «ничего не предодобрено», то есть все опасные вызовы пойдут на подтверждение.
 */
internal fun parsePlanSteps(steps: List<String>): List<PlanStep> =
    steps.mapNotNull { line ->
        val match = PLAN_STEP_LINE.find(line.trim()) ?: return@mapNotNull null
        val tool = match.groupValues[1]
        if (tool !in KNOWN_PLAN_TOOLS) return@mapNotNull null
        PlanStep(tool = tool, rawText = line.trim())
    }

/** Значения только путевых аргументов вызова. */
internal fun pathArgValues(toolName: String, argsJson: String): List<String> {
    val keys = PATH_ARGS[toolName] ?: return emptyList()
    return argValues(argsJson, keys)
}

/** Значения перечисленных ключей: строки и элементы массивов. */
internal fun argValues(argsJson: String, keys: List<String>): List<String> {
    val args = try {
        if (argsJson.isBlank()) JSONObject() else JSONObject(argsJson)
    } catch (e: Exception) {
        return emptyList()
    }
    return keys.flatMap { key ->
        when (val value = args.opt(key)) {
            is String -> listOf(value)
            is JSONArray -> (0 until value.length()).mapNotNull { value.optString(it, "").takeIf(String::isNotBlank) }
            else -> emptyList()
        }
    }.filter { it.isNotBlank() }
}

/** Значения критичных аргументов вызова: строки и элементы массивов. */
internal fun criticalArgValues(toolName: String, argsJson: String): List<String> {
    // Блочное тело, а не выражение: в функции с expression body `return` запрещён.
    val keys = CRITICAL_ARGS_BY_TOOL[toolName] ?: return emptyList()
    return argValues(argsJson, keys)
}

/** Инструменты, у которых путь обязателен: без пути в плане не предодобряем. */
internal val PATH_REQUIRED_TOOLS: Set<String> = setOf(
    "read_file", "write_file", "delete_file", "create_dir", "list_dir",
    "get_folder_summary", "search_files", "move_file", "copy_file",
    "extract_archive", "create_archive"
)

internal val PLAN_LEFT_BOUNDARY_CHARS = setOf(
    '"', '\'', '`', '(', '[', '{', '<', ',', ';', ':', '«', '„', '“', '—', '–', '='
)
internal val PLAN_RIGHT_BOUNDARY_CHARS = setOf(
    '"', '\'', '`', ')', ']', '}', '>', ',', ';', ':', '»', '”', '!', '?'
)
internal val SHELL_CHAIN_SUFFIXES = listOf("&&", "||", "|", ";", ">", "<")
internal val SHELL_CONTINUATION_PREFIXES = listOf("&&", "||", "|", ";", ">", "<", "/", ".", "~")

/**
 * Проверяет, что [value] присутствует в тексте шага плана [stepRawText] как
 * цельное значение, а не случайная подстрока более длинного пути или команды.
 * Например, `/storage/emulated/0/Documents` НЕ совпадёт с шагом, где указан
 * `/storage/emulated/0/Documents/temp.txt`.
 */
internal fun planStepContainsValue(
    stepRawText: String,
    value: String,
    isShellCommand: Boolean = false
): Boolean {
    val haystack = normalizeForMatch(stepRawText)
    val needle = normalizeForMatch(value)
    // Короткие значения не предодобряем: совпадение подстроки длиной
    // 1–3 символа - почти наверняка случайность, а не совпадение шага.
    if (needle.length < PREAPPROVE_MIN_VALUE_LEN) return false

    var searchFrom = 0
    while (searchFrom <= haystack.length - needle.length) {
        val idx = haystack.indexOf(needle, startIndex = searchFrom)
        if (idx < 0) return false
        val end = idx + needle.length
        val before = if (idx > 0) haystack[idx - 1] else null
        val after = if (end < haystack.length) haystack[end] else null

        val leftOk = before == null || before.isWhitespace() || before in PLAN_LEFT_BOUNDARY_CHARS
        val rightOk = when {
            after == null -> true
            after.isWhitespace() -> true
            after in PLAN_RIGHT_BOUNDARY_CHARS -> true
            // Точка в конце предложения допустима, но `.txt` — это продолжение имени файла.
            after == '.' -> end + 1 >= haystack.length || haystack[end + 1].isWhitespace()
            else -> false
        }

        if (leftOk && rightOk) {
            if (!isShellCommand) return true
            val prefixTrimmed = haystack.substring(0, idx).trimEnd()
            val suffixTrimmed = haystack.substring(end).trimStart()
            val precededByChain = SHELL_CHAIN_SUFFIXES.any { prefixTrimmed.endsWith(it) }
            val followedByFlag = suffixTrimmed.startsWith("-") &&
                    suffixTrimmed.length >= 2 && !suffixTrimmed[1].isWhitespace()
            val followedByShellContinuation = after != null && after.isWhitespace() &&
                    (followedByFlag || SHELL_CONTINUATION_PREFIXES.any { suffixTrimmed.startsWith(it) })
            if (!precededByChain && !followedByShellContinuation) {
                return true
            }
        }
        searchFrom = idx + 1
    }
    return false
}

internal fun isPreApprovedValues(
    planSteps: List<PlanStep>?,
    cleanTool: String,
    paths: List<String>,
    values: List<String>
): Boolean {
    if (planSteps.isNullOrEmpty()) return false

    val candidates = planSteps.filter { it.tool == cleanTool }
    if (candidates.isEmpty()) return false

    // Файловая операция без абсолютного пути во ВСЕХ путевых аргументах не
    // покрывается планом: иначе модель могла бы назвать в плане один файл,
    // а вторым относительным аргументом тронуть другой.
    if (cleanTool in PATH_REQUIRED_TOOLS) {
        if (paths.isEmpty() || paths.any { val p = it.trim(); !p.startsWith("/") || p.contains("..") }) {
            return false
        }
    }

    // У инструмента есть критичные аргументы, но разобрать их не удалось - не рискуем.
    val expectedKeys = CRITICAL_ARGS_BY_TOOL[cleanTool]
    if (!expectedKeys.isNullOrEmpty() && values.isEmpty()) return false

    val isShellTool = cleanTool in ToolDispatcher.SHELL_LIKE_TOOL_NAMES
    return candidates.any { step ->
        values.all { value ->
            planStepContainsValue(step.rawText, value, isShellCommand = isShellTool)
        }
    }
}

/**
 * Вызов покрыт утверждённым планом?
 *
 * Мало совпадения по имени: аргументы должны быть теми же, что были в шаге
 * плана, который пользователь видел на экране. Иначе модель может один раз
 * показать невинный шаг и выполнить совсем другое действие молча.
 * При любом сомнении возвращаем false - это отправит вызов на подтверждение.
 */
internal fun isPreApproved(planSteps: List<PlanStep>?, toolName: String, argsJson: String): Boolean {
    val cleanTool = toolName.substringAfterLast(":")
    return isPreApprovedValues(
        planSteps = planSteps,
        cleanTool = cleanTool,
        paths = pathArgValues(cleanTool, argsJson),
        values = criticalArgValues(cleanTool, argsJson)
    )
}

internal val WORKING_DIR_DISALLOWED_SHELL_CMDS = Regex(
    """(?i)(?:^|\s)(?:[^\s]*/)?(?:sh|bash|ash|mksh|zsh|env|exec|eval|source|xargs|find|su|sudo|pm|am|cmd|settings|svc|dumpsys|getprop|setprop|input|screencap|screenrecord|reboot|mount|chmod|chown|ln|dd|curl|wget|nc|netcat|toybox|busybox)(?=\s|$)"""
)

internal val WORKING_DIR_UNSAFE_SHELL_CHARS = setOf(
    '~', '$', '`', ';', '|', '&', '>', '<', '(', ')', '{', '}', '\\', '\n', '\r'
)

/**
 * Строгая проверка того, что простая shell-команда (`run_shell_command`)
 * целиком ограничена рабочей папкой и не может выйти за её пределы через
 * цепочки, перенаправления, подстановки, вложенный shell или пустой список путей.
 */
internal fun isShellCommandStrictlyInsideWorkingDir(
    commandLine: String,
    workingDirCanonicalPath: String
): Boolean {
    val normalizedRoot = workingDirCanonicalPath.replace('\\', '/').trimEnd('/')
    if (commandLine.isBlank() || normalizedRoot.isBlank() || normalizedRoot == "/") {
        return false
    }
    if (commandLine.contains("..") || commandLine.any { it in WORKING_DIR_UNSAFE_SHELL_CHARS }) {
        return false
    }
    val normalized = ToolDispatcher.normalizeShellForInspection(commandLine)
    if (normalized.contains("..") ||
        WORKING_DIR_DISALLOWED_SHELL_CMDS.containsMatchIn(commandLine) ||
        WORKING_DIR_DISALLOWED_SHELL_CMDS.containsMatchIn(normalized)
    ) {
        return false
    }
    // ShellPathParser сам склеивает соседние кавычки (/et""c/hosts -> /etc/hosts),
    // не ломая пути с пробелами вроде "/storage/emulated/0/AI Motion/script.sh".
    val pathTokens = ShellPathParser.pathTokens(commandLine)
    // Команда без явных абсолютных путей не должна автоматически считаться «внутри папки».
    if (pathTokens.isEmpty()) return false
    return pathTokens.all { token ->
        try {
            val canonical = java.io.File(token).canonicalPath.replace('\\', '/').trimEnd('/')
            canonical == normalizedRoot || canonical.startsWith("$normalizedRoot/")
        } catch (_: Exception) {
            false
        }
    }
}

/** Инструменты, чей вывод считается недоверенным содержимым. */
internal val UNTRUSTED_OUTPUT_TOOLS: Set<String> = setOf(
    "read_file",
    "read_file_range",
    "list_dir",
    "clipboard_read",
    "web_search",
    "web_fetch",
    "termux_run",
    "shizuku_run"
)

internal data class IndexedToolCall(
    val index: Int,
    val call: ToolCall
)

internal data class ToolCallBatch(
    val items: List<IndexedToolCall>,
    val parallelReadOnly: Boolean
)

/**
 * Разбивает список вызовов инструментов одного шага на группы:
 * подряд идущие безопасные read-only вызовы (от 2 штук, если не включено
 * «спрашивать каждый шаг») объединяются в параллельный батч;
 * мутирующие и shell-вызовы идут строго последовательно.
 */
internal fun partitionToolCallBatches(
    calls: List<IndexedToolCall>,
    confirmEveryStep: Boolean
): List<ToolCallBatch> {
    if (calls.isEmpty()) return emptyList()
    if (confirmEveryStep) {
        return calls.map { ToolCallBatch(listOf(it), parallelReadOnly = false) }
    }
    val batches = mutableListOf<ToolCallBatch>()
    val currentReadOnly = mutableListOf<IndexedToolCall>()

    fun flushReadOnly() {
        if (currentReadOnly.isEmpty()) return
        if (currentReadOnly.size >= 2) {
            batches += ToolCallBatch(currentReadOnly.toList(), parallelReadOnly = true)
        } else {
            batches += ToolCallBatch(currentReadOnly.toList(), parallelReadOnly = false)
        }
        currentReadOnly.clear()
    }

    for (item in calls) {
        if (ToolDispatcher.isReadOnlyOperation(item.call.name)) {
            currentReadOnly += item
        } else {
            flushReadOnly()
            batches += ToolCallBatch(listOf(item), parallelReadOnly = false)
        }
    }
    flushReadOnly()
    return batches
}

/** Определяет, должна ли ошибка провайдера запускать авто-fallback на резервного провайдера. */
internal fun isFallbackTriggerError(message: String): Boolean {
    val lower = message.lowercase()
    return "429" in lower ||
        "401" in lower ||
        "403" in lower ||
        "500" in lower ||
        "502" in lower ||
        "503" in lower ||
        "504" in lower ||
        "таймаут" in lower ||
        "timeout" in lower ||
        "лимит запросов" in lower ||
        "rate limit" in lower ||
        "сетевая ошибка" in lower ||
        "не удалось подключиться" in lower
}

/**
 * Команда из аргументов run_shell_command. Пустая строка, если JSON не
 * разобрался: тогда пред-проверка [ToolDispatcher.shellPreRefusal] пропускается,
 * а окончательное решение всё равно принимает исполнитель.
 */
internal fun shellCommandOf(argsJson: String): String = try {
    if (argsJson.isBlank()) "" else JSONObject(argsJson).optString("command", "").trim()
} catch (e: Exception) {
    ""
}

/**
 * Подпись операции для списка «больше не спрашивать».
 *
 * Галочка в диалоге действует на КОНКРЕТНОЕ действие, а не на инструмент
 * целиком: «открой YouTube» перестанет спрашивать, а «удали папку» -
 * нет. Поэтому в подпись входят критичные аргументы, нормализованные так же,
 * как при сверке с планом.
 */
internal fun confirmationSignature(toolName: String, argsJson: String): String {
    val clean = toolName.substringAfterLast(":")
    val values = criticalArgValues(clean, argsJson)
        .map { signatureValue(it) }
        .sorted()
    return "$clean|${values.joinToString("|")}"
}

/** Значение длиннее этого сворачивается в хеш. */
internal const val SIGNATURE_VALUE_LIMIT = 120

/**
 * Значение для подписи операции.
 *
 * Длинные тексты сворачиваются в SHA-256. Подписи лежат в SharedPreferences,
 * и запись в буфер на несколько килобайт раздула бы настройки, а заодно
 * сохранила бы содержимое пользователя на диск в открытом виде.
 *
 * Именно хеш, а не `hashCode()`: 32 бита дают шанс коллизии, а коллизия здесь
 * означает молчаливое разрешение операции, которую пользователь не одобрял.
 */
internal fun signatureValue(value: String): String {
    val normalized = normalizeForMatch(value)
    if (normalized.length <= SIGNATURE_VALUE_LIMIT) return normalized
    return "#" + sha256Hex(normalized).take(16)
}

internal fun sha256Hex(value: String): String = try {
    MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
} catch (e: Exception) {
    // SHA-256 есть в любой JVM. Если его вдруг не окажется, не разрешаем
    // запоминать наугад: значение не совпадёт ни с чем, и вопрос задастся снова.
    "#unavailable"
}

/** Признаки ошибки в выводе инструмента, проверяются по началу любой строки. */
internal val TOOL_ERROR_PREFIXES = listOf("Ошибка", "Не удалось", "Не могу", "Запрещено")

/** Признак строки с неперехваченным Java/Kotlin-исключением в выводе инструмента. */
internal val UNCAUGHT_EXCEPTION_LINE =
    Regex("""^(?:[A-Za-z_][A-Za-z0-9_]*\.)*[A-Z][A-Za-z0-9_]*Exception(?::|\s*$)""")

/**
 * Ошибка ли это в выводе инструмента.
 *
 * Раньше проверялось начало всего текста, а большинство инструментов
 * предваряют результат строкой `resolved_path:` - из-за этого ошибка
 * («Ошибка: родительской папки нет») не распознавалась и карточка выглядела
 * успешной. Теперь смотрим начало каждой служебной строки, игнорируя
 * содержимое конвертов недоверенных данных и блоков кода (иначе чтение
 * файла `MyException.kt` или текста со словом «Ошибка» помечалось сбоем).
 */
internal fun looksLikeToolError(output: String): Boolean {
    // Shell не бросает исключение на ненулевой код: он возвращает
    // «Выполнено (код 127)». Такую строку тоже считаем ошибкой, иначе
    // упавшая команда выглядит зелёной.
    if (SHELL_NONZERO_EXIT.containsMatchIn(output.trimStart())) return true
    var inUntrusted = false
    var inFencedCode = false
    for (raw in output.lineSequence()) {
        val line = raw.trimStart()
        if (line.isEmpty()) continue
        if (line.startsWith(ToolDispatcher.UNTRUSTED_OPEN)) {
            inUntrusted = true
            continue
        }
        if (inUntrusted) {
            if (line.startsWith(ToolDispatcher.UNTRUSTED_CLOSE)) {
                inUntrusted = false
            }
            continue
        }
        if (line.startsWith("```")) {
            inFencedCode = !inFencedCode
            continue
        }
        if (inFencedCode) continue

        if (TOOL_ERROR_PREFIXES.any { line.startsWith(it) }) return true
        if (UNCAUGHT_EXCEPTION_LINE.containsMatchIn(line)) return true
    }
    return false
}

internal val SHELL_NONZERO_EXIT = Regex("""^Выполнено \(код [1-9]\d*\)""")

/**
 * Аргумент похож на строку из недоверенного вывода?
 *
 * Сравнение по целой строке, а не подстрокой: подстрочное давало бы ложные
 * срабатывания на коротких значениях вроде имени файла.
 */
internal fun isDerivedFromUntrusted(untrusted: Set<String>, toolName: String, argsJson: String): Boolean {
    if (untrusted.isEmpty()) return false
    val clean = toolName.substringAfterLast(":")

    // Аргументы места назначения - путь, команда, ссылка, имя приложения:
    // сверяем значение целиком.
    val targets = criticalArgValues(clean, argsJson)
    if (targets.any { matchesUntrustedLine(it, untrusted) }) return true

    // Нагрузку (что именно записываем) сверяем построчно. Целое значение здесь
    // не работает: модель почти всегда составляет текст из нескольких строк,
    // и совпадение целого значения не наступило бы никогда - то есть проверка
    // была бы мёртвой. Это и был разрыв: read_file отдавал недоверенный текст,
    // а содержимое write_file не проверялось вовсе, у clipboard_write - ничего.
    val payloads = argValues(argsJson, PAYLOAD_ARGS[clean] ?: emptyList())
    return payloads.any { payload ->
        payload.lineSequence().any { matchesUntrustedLine(it, untrusted) }
    }
}

/** Строка достаточно длинная и в точности совпадает с недоверенной. */
internal fun matchesUntrustedLine(value: String, untrusted: Set<String>): Boolean {
    val needle = value.trim()
    return needle.length >= 4 && untrusted.any { it.trim() == needle }
}

/** Радиус контекста вокруг найденной подстроки, символов с каждой стороны. */
internal const val SNIPPET_RADIUS = 48

internal val WHITESPACE_RUN = Regex("\\s+")

/**
 * Сниппет совпадения: окно вокруг найденного текста.
 *
 * Показывать сообщение целиком нельзя - в истории бывают ответы на тысячи
 * символов, и список чатов превратился бы в простыню. Но и голое «нашлось»
 * бесполезно: непонятно, почему чат попал в выдачу.
 *
 * Переносы строк схлопываются: сниппет рисуется в одну-две строки.
 */
internal fun buildSnippet(content: String, query: String): String? {
    if (query.isEmpty()) return null
    val flat = WHITESPACE_RUN.replace(content, " ").trim()
    if (flat.isEmpty()) return null

    val index = flat.indexOf(query, ignoreCase = true)
    if (index < 0) return null

    val start = (index - SNIPPET_RADIUS).coerceAtLeast(0)
    val end = (index + query.length + SNIPPET_RADIUS).coerceAtMost(flat.length)

    return buildString {
        if (start > 0) append('…')
        append(flat.substring(start, end).trim())
        if (end < flat.length) append('…')
    }
}

/**
 * По одному сниппету на сессию. Совпадения приходят новыми сверху, поэтому
 * первое встреченное и есть самое свежее.
 */
internal fun buildSnippets(matches: List<MessageMatch>, query: String): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    matches.forEach { match ->
        if (out.containsKey(match.sessionId)) return@forEach
        buildSnippet(match.content, query)?.let { out[match.sessionId] = it }
    }
    return out
}

/**
 * Системный промпт фазы планирования. Формат строгий: слабые модели
 * (Flash Lite и подобные) надёжно держат нумерованный список, а свободный
 * текст потом невозможно привязать к шагам исполнения.
 */
internal const val PLAN_SYSTEM_PROMPT = """
Ты планировщик мобильной AI-IDE Runner IDE для Android. Разложи задачу пользователя на пошаговый план работы с инструментами.
Доступные инструменты: list_dir, get_folder_summary, read_file, write_file, delete_file, create_dir, move_file, copy_file, search_files, create_archive, extract_archive, organize_downloads, get_storage_summary, find_largest_files, find_junk_files, clipboard_read, clipboard_write, run_shell_command, termux_run, shizuku_run, open_url, web_search, web_fetch.
Правила вывода:
- Выведи ТОЛЬКО нумерованный список шагов, по одному на строку: "1. имя_инструмента - что сделать".
- Используй только инструменты из списка выше.
- Пути указывай абсолютные от корня /storage/emulated/0, а для run_shell_command - саму команду целиком.
- Никаких вступлений, пояснений и заключений.
- Если задача решается одним текстовым ответом без инструментов, выведи одну строку: БЕЗ_ИНСТРУМЕНТОВ.
"""

