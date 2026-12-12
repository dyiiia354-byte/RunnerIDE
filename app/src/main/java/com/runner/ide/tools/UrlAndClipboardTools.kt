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
 * Доменный модуль веб-ссылок, буфера обмена, конверта недоверенных данных и безопасной обрезки вывода.
 * Выделен из ToolDispatcher.kt в рамках Этапа 3.1.
 */
object UrlAndClipboardTools

internal fun ToolDispatcher.wrapUntrustedImpl(body: String): String {
    val cleaned = ENVELOPE_LINE.replace(body, "‹маркер удалён›").trim()
    return "$UNTRUSTED_OPEN\n$cleaned\n$UNTRUSTED_CLOSE"
}

/**
 * Обрезает недоверенное тело ДО оборачивания в конверт, чтобы закрывающий
 * маркер [UNTRUSTED_CLOSE] никогда не срезался, а строки `resolved_path:`
 * и `trash_id:` внутри чужого текста никогда не выносились наружу.
 *
 * Для `list_dir` и `read_file` разрешено вынести только строго ведущие
 * строки `resolved_path:` в самом начале вывода (их формирует сам инструмент).
 */
internal fun ToolDispatcher.wrapUntrustedPreservingLeadingHeadersImpl(
    raw: String,
    maxBytes: Int = 12_000,
    maxLines: Int = 200,
    extractLeadingResolvedPath: Boolean = false
): String {
    val lines = raw.lines()
    val headerLines = mutableListOf<String>()
    var bodyStart = 0
    if (extractLeadingResolvedPath) {
        while (bodyStart < lines.size && lines[bodyStart].startsWith("resolved_path:")) {
            headerLines += lines[bodyStart]
            bodyStart++
        }
    }
    val rawBody = if (bodyStart == 0) raw else lines.drop(bodyStart).joinToString("\n")
    val truncatedBody = truncateRawBody(rawBody, maxBytes = maxBytes, maxLines = maxLines)
    val wrapped = wrapUntrusted(truncatedBody)
    return if (headerLines.isEmpty()) {
        wrapped
    } else {
        (headerLines + wrapped).joinToString("\n")
    }
}

// --- Clipboard ---

internal suspend fun ToolDispatcher.clipboardReadImpl(context: Context): String = withContext(Dispatchers.Main) {
    try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        if (clip != null && clip.itemCount > 0) {
            val text = clip.getItemAt(0).coerceToText(context).toString()
            if (text.isNotBlank()) {
                "Текст из буфера обмена:\n\"$text\""
            } else {
                "Буфер обмена пуст."
            }
        } else {
            "Буфер обмена пуст."
        }
    } catch (e: Exception) {
        "Не удалось прочитать буфер обмена: ${e.localizedMessage}"
    }
}

internal suspend fun ToolDispatcher.clipboardWriteImpl(text: String, context: Context): String = withContext(Dispatchers.Main) {
    try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Runner Agent", text)
        cm.setPrimaryClip(clip)
        "Текст (${text.length} симв.) успешно скопирован в буфер обмена."
    } catch (e: Exception) {
        "Не удалось записать в буфер обмена: ${e.localizedMessage}"
    }
}

/** Схемы, которыми можно запустить чужое приложение или открыть файл на исполнение. */
private val BLOCKED_URL_SCHEMES = setOf("javascript", "data", "file", "content", "intent")

/** Схемы, которые открываем как есть: они не иерархические и идут целиком. */
private val RAW_URL_SCHEMES = setOf("mailto", "tel", "sms", "smsto", "geo")

/**
 * Кодирует компонент URL, не задевая уже закодированные последовательности.
 *
 * Uri.encode не пропускает символ «%», поэтому готовый «%20» превращался
 * в «%2520». Здесь корректная последовательность «%XX» переносится как
 * есть, а одиночный «%» кодируется в «%25».
 */
internal fun ToolDispatcher.encodeUrlComponentImpl(value: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < value.length) {
        val ch = value[i]
        if (ch == '%' && i + 2 < value.length &&
            Character.digit(value[i + 1], 16) >= 0 &&
            Character.digit(value[i + 2], 16) >= 0
        ) {
            out.append(value, i, i + 3)
            i += 3
            continue
        }
        out.append(Uri.encode(ch.toString()))
        i++
    }
    return out.toString()
}

/** Хост может прийти кириллицей: приводим к ASCII-форме через IDN. */
internal fun ToolDispatcher.asciiHost(host: String): String = try {
    java.net.IDN.toASCII(host)
} catch (e: Exception) {
    host
}


internal fun ToolDispatcher.buildSafeUrlImpl(rawInput: String): ToolDispatcher.SafeUrl {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return ToolDispatcher.SafeUrl(error = "Ошибка: ссылка не указана.")

    val hasKnownNonHierarchicalScheme = (RAW_URL_SCHEMES + BLOCKED_URL_SCHEMES).any { known ->
        trimmed.startsWith("$known:", ignoreCase = true)
    }
    val withScheme = if (trimmed.contains("://") || hasKnownNonHierarchicalScheme) {
        trimmed
    } else {
        "https://$trimmed"
    }

    val scheme = withScheme.substringBefore(':').lowercase()
    if (scheme in BLOCKED_URL_SCHEMES) {
        return ToolDispatcher.SafeUrl(
            error = "Схему '$scheme:' открывать нельзя: она выполнит код или отдаст файл наружу."
        )
    }
    if (scheme.isBlank()) return ToolDispatcher.SafeUrl(error = "Ошибка: в ссылке не указана схема.")
    if (!scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }) {
        return ToolDispatcher.SafeUrl(error = "Ошибка: схема '$scheme:' выглядит некорректно.")
    }
    if (withScheme.contains("://") && scheme !in RAW_URL_SCHEMES &&
        withScheme.substringAfter("://").substringBefore('/').contains('@')
    ) {
        // user:pass@host выглядит как подстановка учётных данных в чужой хост.
        return ToolDispatcher.SafeUrl(error = "Ошибка: ссылки с логином и паролем в адресе не поддерживаются.")
    }

    // mailto:, tel:, sms: — не иерархические: параметры и «?» в них значимы.
    if (scheme in RAW_URL_SCHEMES) return ToolDispatcher.SafeUrl(url = withScheme)

    val uri = try {
        Uri.parse(withScheme)
    } catch (e: Exception) {
        return ToolDispatcher.SafeUrl(error = "Ошибка: ссылку разобрать не удалось.")
    }
    val host = uri.host.orEmpty()
    if (host.isBlank()) {
        return ToolDispatcher.SafeUrl(error = "Ошибка: в ссылке не найден адрес сайта.")
    }

    val target = try {
        val encodedAuthority = if (uri.port > 0) "${asciiHost(host)}:${uri.port}" else asciiHost(host)
        Uri.Builder()
            .scheme(scheme)
            .encodedAuthority(encodedAuthority)
            .path(uri.path.orEmpty())
            .apply {
                uri.queryParameterNames?.forEach { name ->
                    uri.getQueryParameters(name).orEmpty().forEach { value ->
                        // Uri.Builder.appendQueryParameter сам кодирует значение:
                        // повторный encodeUrlComponent превращал кириллицу и пробелы в %25...
                        appendQueryParameter(name, value)
                    }
                }
                uri.fragment?.let { fragment(it) }
            }
            .build()
            .toString()
    } catch (e: Exception) {
        return ToolDispatcher.SafeUrl(error = "Ошибка: ссылку собрать не удалось (${e.localizedMessage}).")
    }

    return ToolDispatcher.SafeUrl(url = target)
}

internal suspend fun ToolDispatcher.openUrlImpl(rawUrl: String, context: Context): String = withContext(Dispatchers.Main) {
    val safe = buildSafeUrl(rawUrl)
    safe.error?.let { return@withContext it }
    val target = safe.url ?: return@withContext "Ошибка: ссылка не указана."

    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    try {
        context.startActivity(intent)
        "Открыл $target"
    } catch (e: ActivityNotFoundException) {
        "Ни одно приложение на устройстве не берётся открывать такую ссылку."
    } catch (e: Exception) {
        "Не удалось открыть ссылку: ${e.localizedMessage}"
    }
}

// --- Safety Truncation ---

internal fun ToolDispatcher.truncateRawBody(text: String, maxBytes: Int, maxLines: Int): String {
    val bytes = text.toByteArray(Charsets.UTF_8)
    if (bytes.size <= maxBytes) {
        val lines = text.lines()
        if (lines.size <= maxLines) {
            return text
        }
        val truncatedLines = lines.take(maxLines).joinToString("\n")
        return "$truncatedLines\n\n[Вывод сокращен: показано $maxLines из ${lines.size} строк. Для детального просмотра уточни запрос]"
    }

    val budget = if (maxBytes > 160) maxBytes - 120 else (maxBytes * 2 / 3).coerceAtLeast(16)
    var cutIndex = 0
    var byteCount = 0
    for (i in text.indices) {
        val charBytes = text[i].toString().toByteArray(Charsets.UTF_8).size
        if (byteCount + charBytes > budget) break
        byteCount += charBytes
        cutIndex = i + 1
    }

    val truncatedText = text.substring(0, cutIndex)
    val lastNewline = truncatedText.lastIndexOf('\n')
    val cleanCut = if (lastNewline > cutIndex / 2) truncatedText.substring(0, lastNewline) else truncatedText

    return "$cleanCut\n\n[Вывод сокращен: размер превысил лимит ${formatFileSize(maxBytes.toLong())}. Для детального просмотра уточни запрос]"
}

internal fun ToolDispatcher.truncateOutputImpl(text: String, maxBytes: Int = 3500, maxLines: Int = 35): String {
    // resolved_path и trash_id — служебные строки: без первой UI не покажет
    // путь и модель потеряет абсолютный адрес, без второй пропадёт кнопка
    // «Отменить». Собираем их ТОЛЬКО из доверенных частей вывода (вне конверта
    // недоверенных данных), чтобы файл не мог подбросить фальшивый trash_id.
    val pinnedLines = mutableListOf<String>()
    var insideUntrusted = false
    for (line in text.lines()) {
        val trimmed = line.trim()
        if (trimmed.startsWith(UNTRUSTED_OPEN)) {
            insideUntrusted = true
            continue
        }
        if (trimmed == UNTRUSTED_CLOSE) {
            insideUntrusted = false
            continue
        }
        if (!insideUntrusted && (line.startsWith("resolved_path") || line.startsWith(TrashStore.ID_PREFIX))) {
            pinnedLines += line
        }
    }

    fun finalizeTruncated(body: String): String {
        var openCount = 0
        var closeCount = 0
        for (line in body.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith(UNTRUSTED_OPEN)) openCount++
            else if (trimmed == UNTRUSTED_CLOSE) closeCount++
        }
        val closedBody = if (openCount > closeCount) "$body\n$UNTRUSTED_CLOSE" else body
        if (pinnedLines.isEmpty()) return closedBody
        val missing = pinnedLines.filter { !closedBody.contains(it) }
        return if (missing.isEmpty()) closedBody else (missing + closedBody).joinToString("\n")
    }

    val truncated = truncateRawBody(text, maxBytes = maxBytes, maxLines = maxLines)
    return if (truncated == text) text else finalizeTruncated(truncated)
}
