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
 * Доменный модуль shell-инструментов и песочницы команд.
 * Выделен из ToolDispatcher.kt в рамках Этапа 3.1.
 */
object ShellTools

/**
 * Пути вне общей памяти, которые shell не трогает при выключенном тумблере.
 * Разрешены /system/bin и /system/xbin (там лежат сами утилиты) и
 * /proc/meminfo (безобидная сводка о памяти).
 *
 * Разделители в шаблоне перечислены явно и включают закрывающую скобку,
 * точку с запятой, пайп и перенаправления: без них `/data)` или `/data;`
 * проходили проверку — строка обрывалась на неизвестном разделителе.
 * Проверка по-прежнему строковая, а не настоящая песочница, поэтому
 * перестраховывается: лучше лишний отказ, чем обход.
 */
private val SHELL_DENIED_PATH = Regex(
    """(?<![A-Za-z0-9_./-])(?:/data|/dev|/sys|/vendor|/apex|/etc|/mnt|/root|/sbin|/product|/tmp|/cache|/oem|/odm|/config|/acct|/metadata|/linkerconfig)(?=[\s/).;,:|&<>"'}\]]|$)|""" +
            """(?<![A-Za-z0-9_./-])/system(?=[\s/).;,:|&<>"'}\]]|$)(?!/bin(?=[\s/).;,:|&<>"'}\]]|$)|/xbin(?=[\s/).;,:|&<>"'}\]]|$))|""" +
            """(?<![A-Za-z0-9_./-])/proc(?=[\s/).;,:|&<>"'}\]]|$)(?!/meminfo(?=[\s/).;,:|&<>"'}\]]|$))|""" +
            """(?<![A-Za-z0-9_./-])/storage(?=[\s/).;,:|&<>"'}\]]|$)(?!/emulated/0(?=[\s/).;,:|&<>"'}\]]|$))"""
)

/** Корневые системные каталоги, запрещённые при выключенном тумблере «Shell вне памяти». */
private val SHELL_DENIED_ROOTS = setOf(
    "data", "dev", "sys", "vendor", "apex", "etc", "mnt", "root", "sbin",
    "product", "tmp", "cache", "oem", "odm", "config", "acct", "metadata", "linkerconfig"
)

/** Системные корни, удаление файлов внутри которых запрещено навсегда. */
private val SHELL_PROTECTED_DELETE_ROOTS = setOf(
    "system", "vendor", "apex", "dev", "etc", "sbin", "product",
    "root", "proc", "sys", "oem", "odm", "mnt", "config", "metadata"
)

/**
 * Токены-пути, ведущие за пределы памяти: голый корень `/`, домашний каталог `~`/`~/...`
 * и переход в родительский каталог `..` (`..`, `../foo`, `foo/../bar`).
 * Имена с двойной точкой внутри вроде `file..txt` не затрагиваются.
 */
private val SHELL_BARE_PATH = Regex(
    """(?m)(?:^|[\s;&|"'=(])/(?=[\s;&|"'*)]|$)|""" +
            """(?:^|[\s;&|"'=(])~(?=[/\s;&|"')]|$)|""" +
            """(?:^|[\s;&|"'=(/])\.\.(?=[\s;&|"'/)]|$)"""
)

/**
 * Подстановка переменных (`$VAR`, `${...}`, `$(...)`) и команд (обратные
 * кавычки). Строковая проверка пути не видит путь, собранный в переменной
 * (`D=/data; ls $D`), поэтому в песочнице подстановки запрещены целиком.
 * Для shell, которым пользуется агент (df, du, ls, pm), они не нужны.
 */
private val SHELL_EXPANSION = Regex("""[${'$'}`]""")

/**
 * Катастрофические команды, запрещённые ВСЕГДА — независимо от тумблеров
 * «Shell вне памяти» и «Root-команды» и от выданного пользователем root.
 *
 * Список появился после реального инцидента: агент получил root и выполнил
 * `pm clear` вместо очистки кеша, стерев данные приложений. Root обнуляет
 * песочницу путей, поэтому от катастрофы должна защищать проверка самой
 * команды, а не путей.
 *
 * Запрещены: `pm clear` и `cmd package clear` (стереть данные приложения),
 * `pm uninstall` и `cmd package uninstall` (удаление приложений), `wipe`,
 * `mkfs` и `dd` с записью на блок-устройство (низкоуровневое стирание),
 * `fastboot` (прошивка). В тексте комментариев НЕЛЬЗЯ писать «/» и «*»
 * вместе: Kotlin вкладывает блочные комментарии, и такая пара открывает
 * вложенный комментарий, ломая весь файл.
 * Проверки «-delete» и удаления в /data — в [shellDataRefusal]:
 * там нужен разбор путей, а не одно регулярное выражение.
 *
 * Шаблоны собираются списком: одна длинная конкатенация из десятка строк
 * читается хуже, а каждая строка списка самодостаточна.
 */
private val SHELL_FORBIDDEN_COMMAND = Regex(
    "(?m)" + listOf(
        """(?<![A-Za-z0-9_.-])pm\s+clear(?![A-Za-z0-9_.-])""",
        """(?<![A-Za-z0-9_.-])pm\s+uninstall(?![A-Za-z0-9_.-])""",
        """(?<![A-Za-z0-9_.-])cmd\s+package\s+clear(?![A-Za-z0-9_.-])""",
        """(?<![A-Za-z0-9_.-])cmd\s+package\s+uninstall(?![A-Za-z0-9_.-])""",
        """(?<![A-Za-z0-9_.-])wipe(?![A-Za-z0-9_.-])""",
        """(?<![A-Za-z0-9_.-])mkfs(?:\.\w+)?(?![A-Za-z0-9_.-])""",
        """(?<![A-Za-z0-9_.-])dd(?![A-Za-z0-9_.-])[^;&|\n]*\bof\s*=\s*/dev/""",
        """(?<![A-Za-z0-9_.-])fastboot(?![A-Za-z0-9_.-])"""
    ).joinToString("|")
)

/**
 * Запуск от root: `su`, `su -c ...`, `/system/xbin/su`, `sudo`, включая
 * переносы строк и обёртки (`env su`, `exec su`, `busybox su`, `sh -c su`).
 * Ищем именно команду (начало сегмента), а не слово в аргументе:
 * `cat /sdcard/su` — это чтение файла, а не запуск su.
 */
private val SHELL_ROOT_INVOCATION = Regex(
    """(?m)(?:^|[;&|()\n]\s*)(?:(?:(?:[^\s;&|()\n]*/)?(?:env|exec|command|nohup|busybox|toybox|timeout|nice|ionice|time|chrt|setsid|xargs)\s+(?:(?:-\S+|\d+|[A-Za-z_][A-Za-z0-9_]*=\S*)\s+)*)|(?:(?:[^\s;&|()\n]*/)?(?:sh|bash|ash|mksh|zsh)\s+(?:-[A-Za-z]+\s+)*))?(?:[^\s;&|()\n]*/)?(?:su|sudo)(?=[\s;&|()\n]|$)"""
)

/**
 * Удаляющие операции, после которых разбираем, что именно удаляется.
 * В lookbehind есть `/`: имя файла вроде /sdcard/rm — это не команда rm,
 * и путь не должен превращать чтение в «команду удаления».
 */
private val SHELL_DELETE_ACTION = Regex(
    """(?m)(?<![A-Za-z0-9_./-])(?:rm|shred|unlink)(?![A-Za-z0-9_.-])|(?:^|\s)-delete(?:\s|$)"""
)

/**
 * Все похожие на абсолютные пути подстроки команды (включая голый `/`):
 * нужны для разбора адресатов удаления.
 */
private val SHELL_PATH_TOKEN = Regex("""(?<![A-Za-z0-9_./-])/[^\s;&|()"']*""")

/** Разделители независимых сегментов команды в shell. */
private val SHELL_SEGMENT_SPLIT = Regex("""(?:\r?\n|&&|\|\||[;|])""")

/** Экранирование символов внутри имён команд и путей (`r\m`, `/et\c/hosts`, `s\u`). */
private val SHELL_ESCAPED_CHAR = Regex("""\\+([A-Za-z0-9_./*?'\"-])""")

/**
 * Относительные цели «удалить всё»: звёздочка, `.`, `./`, `..` и `./`
 * со звёздочкой. У них нет ведущего слэша, поэтому [SHELL_PATH_TOKEN]
 * их не видит.
 */
private val SHELL_RELATIVE_DELETE_ALL = Regex(
    """(?m)(?:^|[\s;&|"'(])(?:\.\.?/?|\*|\./\*|\.\./\*)(?=[\s;&|"')]|$)"""
)

/**
 * Снимает простую shell-обфускацию перед проверками песочницы:
 * переводы строк `\r\n` -> `\n`, экранирование букв (`r\m`, `s\u`, `/et\c/hosts`)
 * и склейку через кавычки (`p'm' clear`, `s"u"`, `/d""ata`).
 */
internal fun ToolDispatcher.normalizeShellForInspectionImpl(command: String): String {
    val unifiedLines = command.replace("\r\n", "\n").replace('\r', '\n')
    return SHELL_ESCAPED_CHAR.replace(unifiedLines, "$1")
        .replace("'", "")
        .replace("\"", "")
}

/**
 * Запрошена ли команда от root. Нужна и гейту подтверждения, и исполнителю.
 */
internal fun ToolDispatcher.isRootShellCommandImpl(command: String): Boolean {
    val normalized = normalizeShellForInspection(command)
    return SHELL_ROOT_INVOCATION.containsMatchIn(command) ||
            SHELL_ROOT_INVOCATION.containsMatchIn(normalized)
}

/**
 * Проверяет конкретный абсолютный путь на выход за пределы разрешённой памяти
 * при выключенном тумблере «Shell вне памяти».
 */
internal fun ToolDispatcher.deniedOutsideStoragePath(rawPath: String): String? {
    val collapsed = rawPath.replace(Regex("/+"), "/")
    val trimmed = collapsed.trimEnd('/')
    if (trimmed.isEmpty()) return rawPath
    val segments = trimmed.split('/').filter { it.isNotBlank() && it != "." }
    val first = segments.firstOrNull() ?: return rawPath
    return when (first) {
        in SHELL_DENIED_ROOTS -> rawPath
        "system" -> {
            val second = segments.getOrNull(1)
            if (second == "bin" || second == "xbin") null else rawPath
        }
        "proc" -> {
            if (segments.size == 2 && segments[1] == "meminfo") null else rawPath
        }
        "storage" -> {
            val isPrimaryUser = segments.size >= 3 && segments[1] == "emulated" && segments[2] == "0"
            if (isPrimaryUser) null else rawPath
        }
        else -> null
    }
}

/**
 * Проверяет команду на недопустимое удаление данных.
 *
 * Возвращает причину отказа или null. Два класса проблем:
 *  1. Удаление под `/data`, кроме каталогов `cache`: в /data лежат данные
 *     приложений, а чистка кеша — это ровно `.../cache`. Точка с `..`
 *     отклоняется, иначе `.../cache/../databases` обходил бы правило.
 *  2. Удаление самого корня системы `/` или корня общей памяти `/sdcard`,
 *     `/storage/emulated/0` (включая маску со звёздочкой): это стирание всех
 *     файлов пользователя разом.
 *
 * Проверка консервативная: сомнительный путь отклоняется. Легитимные
 * команды, которым нужен `find` по всем /data, отсекаются тоже — здесь
 * это осознанный компромисс.
 */
internal fun ToolDispatcher.shellDataRefusal(command: String): String? {
    val normalizedCommand = normalizeShellForInspection(command)
    if (!SHELL_DELETE_ACTION.containsMatchIn(command) &&
        !SHELL_DELETE_ACTION.containsMatchIn(normalizedCommand)
    ) {
        return null
    }

    // '..' в команде удаления — попытка выйти из текущего каталога.
    // Разобрать относительный путь без знания рабочего каталога нельзя,
    // поэтому консервативно отклоняем.
    if (command.contains("..") || normalizedCommand.contains("..")) {
        return "путь с '..' в команде удаления"
    }

    val absoluteTokens = buildSet {
        SHELL_PATH_TOKEN.findAll(command).forEach { add(it.value) }
        SHELL_PATH_TOKEN.findAll(normalizedCommand).forEach { add(it.value) }
        ShellPathParser.pathTokens(command).forEach { add(it) }
        ShellPathParser.pathTokens(normalizedCommand).forEach { add(it) }
    }

    for (token in absoluteTokens) {
        val collapsed = token.replace(Regex("/+"), "/")
        val segments = collapsed.split('/').filter { it.isNotBlank() && it != "." }
        val nonWildcardSegments = segments.dropLastWhile { seg ->
            seg == "*" || seg == ".*" || seg == "?" || seg.all { it == '*' || it == '?' }
        }
        if (nonWildcardSegments.isEmpty()) {
            return "удаление корня системы ($token)"
        }
        if (nonWildcardSegments == listOf("sdcard") ||
            nonWildcardSegments == listOf("storage") ||
            nonWildcardSegments == listOf("storage", "emulated") ||
            nonWildcardSegments == listOf("storage", "emulated", "0")
        ) {
            return "удаление корня общей памяти ($token)"
        }
        val first = segments.firstOrNull()
        if (first != null && first in SHELL_PROTECTED_DELETE_ROOTS) {
            return "удаление системных файлов ($token)"
        }
        if (first == "data") {
            if (!segments.contains("cache")) {
                return "удаление данных приложения ($token)"
            }
        }
    }

    // Относительные адресаты удаления (`rm -rf *`, `find . -delete`) проверяем
    // по каждому удаляющему сегменту отдельно, чтобы `cd /sdcard/Docs && rm -rf *`
    // не проскакивал только из-за наличия абсолютного пути в другом сегменте.
    for (segment in SHELL_SEGMENT_SPLIT.split(normalizedCommand)) {
        if (!SHELL_DELETE_ACTION.containsMatchIn(segment)) continue
        SHELL_RELATIVE_DELETE_ALL.find(segment)?.let { match ->
            return "удаление всего в текущем каталоге (${match.value.trim()})"
        }
    }
    return null
}

/**
 * Отказ проверки shell: короткая причина (для журнала) и полный текст
 * ответа агенту.
 */
internal data class ShellRefusal(val reason: String, val message: String)

/** Текст отказа или null. Используется гейтом подтверждения и исполнителем. */
internal fun ToolDispatcher.shellRefusalImpl(
    command: String,
    allowOutsideStorage: Boolean,
    allowRootShell: Boolean
): String? = shellRefusalDetailed(command, allowOutsideStorage, allowRootShell)?.message

/**
 * Абсолютные запреты shell: запрещённая команда, root без тумблера,
 * удаление данных. Проверка песочницы путей сюда не входит (она параметр
 * allowOutsideStorage=true пропускает): путь можно разрешить тумблером,
 * а эти запреты не снимаются ничем.
 *
 * MainViewModel использует функцию до показа подтверждения: диалог для
 * команды, которая всё равно не выполнится, нечестен, а модель должна
 * узнать отказ сразу и попробовать другой подход.
 */
internal fun ToolDispatcher.shellPreRefusalImpl(command: String, allowRootShell: Boolean): String? =
    shellRefusalDetailed(command, allowOutsideStorage = true, allowRootShell = allowRootShell)?.message

/**
 * Единая точка отказа для shell-команд. Вызывается ДО подтверждения
 * (в MainViewModel) и повторно в исполнителе: второй раз — как страховка.
 */
internal fun ToolDispatcher.shellRefusalDetailed(
    command: String,
    allowOutsideStorage: Boolean,
    allowRootShell: Boolean
): ShellRefusal? {
    val normalized = normalizeShellForInspection(command)
    val forbidden = SHELL_FORBIDDEN_COMMAND.find(command)?.value
        ?: SHELL_FORBIDDEN_COMMAND.find(normalized)?.value
    if (forbidden != null) {
        return ShellRefusal(
            reason = "запрещённая команда '$forbidden'",
            message = "Ошибка: команда '$forbidden' запрещена навсегда. Она стирает данные " +
                    "приложений или устройства, а это необратимо. Данные приложений не трогай " +
                    "никогда; кеш чистится только удалением содержимого каталогов cache."
        )
    }
    if (isRootShellCommand(command) && !allowRootShell) {
        return ShellRefusal(
            reason = "root выключен",
            message = "Ошибка: команда выполнена от root (su), а root-режим выключен. " +
                    "Root обходит песочницу и способен уничтожить данные, поэтому по умолчанию " +
                    "запрещён. Если доступ действительно нужен, пользователь может включить " +
                    "«Root-команды (su)» в настройках агента."
        )
    }
    if (!allowOutsideStorage) {
        val deniedPath = SHELL_DENIED_PATH.find(command)?.value
            ?: SHELL_DENIED_PATH.find(normalized)?.value
            ?: (ShellPathParser.pathTokens(command) + ShellPathParser.pathTokens(normalized))
                .firstNotNullOfOrNull { deniedOutsideStoragePath(it) }
        if (deniedPath != null) {
            return ShellRefusal(
                reason = "путь вне памяти ($deniedPath)",
                message = "Ошибка: команда обращается к пути вне общей памяти ($deniedPath). " +
                        "Файловые инструменты работают только внутри /storage/emulated/0. " +
                        "Если доступ действительно нужен, включите тумблер «Shell вне памяти» " +
                        "в настройках агента."
            )
        }
        if (SHELL_EXPANSION.containsMatchIn(command) || SHELL_EXPANSION.containsMatchIn(normalized)) {
            return ShellRefusal(
                reason = "подстановка \$ или `",
                message = "Ошибка: команда использует подстановку переменных или команд (\$ или `). " +
                        "В песочнице это запрещено: так путь вне памяти можно собрать в обход " +
                        "проверки. Перепишите команду без подстановок; если доступ действительно " +
                        "нужен, включите тумблер «Shell вне памяти» в настройках агента."
            )
        }
        if (SHELL_BARE_PATH.containsMatchIn(command) || SHELL_BARE_PATH.containsMatchIn(normalized)) {
            return ShellRefusal(
                reason = "голый путь /, ~ или ..",
                message = "Ошибка: команда обращается к корню файловой системы, домашнему каталогу " +
                        "или родительской папке. Это вне общей памяти. Работайте с путями внутри " +
                        "/storage/emulated/0; если доступ действительно нужен, включите тумблер " +
                        "«Shell вне памяти» в настройках агента."
            )
        }
    }
    val dataReason = shellDataRefusal(command)
    if (dataReason != null) {
        return ShellRefusal(
            reason = dataReason,
            message = "Ошибка: команда отклонена — $dataReason. Удалять можно только кеш " +
                    "(каталоги cache) и собственные папки внутри /storage/emulated/0. " +
                    "Данные приложений не трогай никогда."
        )
    }
    return null
}

// --- Shell execution ---

/**
 * Выполняет команду через sh.
 *
 * Поток вывода читается параллельно ожиданию процесса. Если читать после
 * waitFor, дочерний процесс упирается в заполненный буфер пайпа, не
 * завершается, и исправная команда выглядит как «превысила таймаут».
 *
 * [allowOutsideStorage] выключен по умолчанию: файловые тулы заперты в
 * /storage/emulated/0 через resolvePath, и shell не должен молча обходить
 * эту песочницу. Проверка грубая (ищет абсолютные пути в строке), поэтому
 * она намеренно консервативна: при сомнении команда отклоняется, а не
 * выполняется.
 *
 * [allowRootShell] — отдельный тумблер для команд с `su`. Даже при нём
 * катастрофические команды (pm clear, wipe, mkfs…) запрещены навсегда.
 * [context] нужен только для журнала [ShellLog]; без него команда
 * выполняется как раньше, просто ничего не записывается.
 */
internal fun ToolDispatcher.runShellCommandImpl(
    command: String,
    timeoutSeconds: Int,
    allowOutsideStorage: Boolean = false,
    allowRootShell: Boolean = false,
    context: Context? = null
): String {
    if (command.isBlank()) return "Ошибка: команда не задана."

    fun journal(status: String) {
        context?.let { ShellLog.append(it, status, command) }
    }

    // Единая проверка: катастрофические команды, root-гейт, песочница путей
    // и защита данных приложений. Отказы пишутся в журнал: попытка опасной
    // команды — тоже факт, по которому потом разбирается инцидент.
    val refusal = shellRefusalDetailed(command, allowOutsideStorage, allowRootShell)
    if (refusal != null) {
        journal("ОТКАЗ (${refusal.reason})")
        return refusal.message
    }

    var process: Process? = null
    var captured = ""
    return try {
        val builder = ProcessBuilder("/system/bin/sh", "-c", command)
            .redirectErrorStream(true)
        // Рабочий каталог — рабочая папка проекта или корень памяти. Относительные
        // пути тогда ведут внутрь рабочей папки/песочницы, а не к системному корню.
        val workingDirFile = if (defaultWorkingDir.isNotBlank()) {
            try {
                val d = File(defaultWorkingDir).canonicalFile
                val root = Environment.getExternalStorageDirectory().canonicalFile
                if (d.isDirectory && (allowOutsideStorage || d.canonicalPath == root.canonicalPath || d.canonicalPath.startsWith("${root.canonicalPath}/"))) {
                    d
                } else null
            } catch (_: Exception) { null }
        } else null

        val effectiveDir = workingDirFile ?: if (!allowOutsideStorage) {
            Environment.getExternalStorageDirectory()
        } else {
            null
        }
        if (effectiveDir != null && effectiveDir.isDirectory) {
            builder.directory(effectiveDir)
        }
        process = builder.start()

        val target = process
        val captureBuffer = StringBuilder()
        val captureTruncated = java.util.concurrent.atomic.AtomicBoolean(false)
        // Читаем и полностью дренируем вывод (чтобы процесс не завис на переполнении пайпа),
        // но в памяти удерживаем не больше SHELL_MAX_CAPTURE_CHARS — защита от OOM на yes/cat.
        val reader = Thread {
            try {
                target.inputStream.bufferedReader(Charsets.UTF_8).use { br ->
                    val chunk = CharArray(4096)
                    while (true) {
                        val n = br.read(chunk)
                        if (n <= 0) break
                        synchronized(captureBuffer) {
                            val remaining = SHELL_MAX_CAPTURE_CHARS - captureBuffer.length
                            if (remaining > 0) {
                                captureBuffer.append(chunk, 0, minOf(n, remaining))
                                if (n > remaining) captureTruncated.set(true)
                            } else {
                                captureTruncated.set(true)
                            }
                        }
                    }
                }
            } catch (ignored: Exception) {
                // Процесс убит вместе с потоком — читать больше нечего.
            }
        }
        reader.isDaemon = true
        reader.start()

        val finished = process.waitFor(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        if (!finished) {
            process.destroy()
            // destroy() может не сработать: эскалируем.
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
            reader.join(500)
            val partial = synchronized(captureBuffer) { captureBuffer.toString() }.trimEnd()
            journal("ТАЙМАУТ (${timeoutSeconds}с)")
            return buildString {
                append("Команда '$command' превысила таймаут в $timeoutSeconds сек. и была остановлена.")
                if (partial.isNotBlank()) {
                    append("\n\nЧасть вывода до остановки:\n```\n")
                    append(partial.take(4000))
                    append("\n```")
                }
            }
        }

        val code = process.exitValue()
        // Поток закрывается вместе с процессом, ждём дочитывание.
        reader.join(1000)

        captured = synchronized(captureBuffer) { captureBuffer.toString() }
        val lines = captured.trimEnd().lines()
        val shown = lines.take(200)
        val rest = lines.size - shown.size

        journal(if (code == 0) "ВЫПОЛНЕНО" else "ВЫПОЛНЕНО (код $code)")

        buildString {
            append("Выполнено (код $code):\n")
            if (shown.isNotEmpty() && shown.any { it.isNotBlank() }) {
                append("```\n")
                append(shown.joinToString("\n"))
                append("\n```")
                if (rest > 0) append("\n[Показаны первые ${shown.size} строк из ${lines.size}]")
                if (captureTruncated.get()) append("\n[Вывод команды обрезан по лимиту ${SHELL_MAX_CAPTURE_CHARS / 1024} КБ]")
            } else {
                append("[Вывод пуст]")
            }
        }
    } catch (e: Exception) {
        journal("ОШИБКА (${e.localizedMessage})")
        "Ошибка при выполнении shell-команды: ${e.localizedMessage}"
    } finally {
        process?.let {
            try {
                it.inputStream.close()
            } catch (_: Exception) {
                // Поток ввода процесса мог быть уже закрыт при его завершении
            }
            try {
                it.outputStream.close()
            } catch (_: Exception) {
                // Поток вывода процесса мог быть уже закрыт при его завершении
            }
            try {
                it.errorStream.close()
            } catch (_: Exception) {
                // Поток ошибок процесса мог быть уже закрыт при его завершении
            }
        }
    }
}
