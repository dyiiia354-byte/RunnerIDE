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
 * Резолвинг путей в песочнице, форматирование размеров и генерация построчных diff-превью.
 * Выделен из ToolDispatcher.kt в рамках Этапа 3.1.
 */
object FileDiffAndPathTools


internal fun ToolDispatcher.getNonConflictingDestination(targetDir: File, originalName: String): File {
    var dest = File(targetDir, originalName)
    if (!dest.exists()) return dest

    val dotIndex = originalName.lastIndexOf('.')
    val baseName = if (dotIndex > 0) originalName.substring(0, dotIndex) else originalName
    val extension = if (dotIndex > 0) originalName.substring(dotIndex) else ""

    var counter = 1
    while (dest.exists()) {
        dest = File(targetDir, "${baseName}_$counter$extension")
        counter++
    }
    return dest
}

// --- Превью записи: построчный diff ---

/** Больше этого не читаем: сравнивать половину файла с целым нельзя. */
private const val DIFF_MAX_READ_BYTES = 60_000
private const val DIFF_MAX_LINES = 300

/** Сколько строк diff показываем в диалоге. */
private const val DIFF_MAX_OUTPUT_LINES = 26
private const val DIFF_CONTEXT_LINES = 2

/**
 * Превью записи: что именно изменится в файле.
 *
 * Раньше показывался только объём в символах — то есть запись вслепую:
 * пользователь подтверждал «N символов», не видя ни строки. Для перезаписи
 * считаем построчный diff, для дозаписи показываем добавляемый кусок.
 */
internal fun ToolDispatcher.writePreview(rawPath: String, content: String, append: Boolean): String {
    val newLines = content.lines()
    val header = "Объём записи: ${content.length} символов, строк: ${newLines.size}"

    val additions = newLines.take(DIFF_MAX_OUTPUT_LINES).joinToString("\n") { "+ $it" }
    val additionsTail = if (newLines.size > DIFF_MAX_OUTPUT_LINES) {
        "\n  …и ещё ${newLines.size - DIFF_MAX_OUTPUT_LINES} строк"
    } else {
        ""
    }

    val target = try {
        resolvePath(rawPath)
    } catch (e: Exception) {
        null
    }
    if (target == null || !target.exists() || !target.isFile) {
        return "$header\n\nНовый файл, будет создан:\n$additions$additionsTail"
    }
    if (append) {
        return "$header\n\nДопишется в конец '${target.name}':\n$additions$additionsTail"
    }

    val existingSize = target.length()
    if (existingSize > DIFF_MAX_READ_BYTES) {
        return "$header\n\nСуществующий файл '${target.name}' слишком большой для " +
                "построчного сравнения (${formatFileSize(existingSize)}). " +
                "Будет перезаписан целиком."
    }

    val oldText = try {
        target.readText()
    } catch (e: Exception) {
        null
    }
    if (oldText == null) {
        return "$header\n\nСуществующий файл '${target.name}' прочитать не удалось. " +
                "Будет перезаписан целиком."
    }

    var oldLines = oldText.lines()
    var compareLines = newLines
    var note = ""
    if (oldLines.size > DIFF_MAX_LINES || compareLines.size > DIFF_MAX_LINES) {
        oldLines = oldLines.take(DIFF_MAX_LINES)
        compareLines = compareLines.take(DIFF_MAX_LINES)
        note = "\n(сравнение ограничено первыми $DIFF_MAX_LINES строками)"
    }

    val diff = buildContextDiff(oldLines, compareLines)
    val body = if (diff.isEmpty()) {
        "Содержимое не изменится."
    } else {
        val shown = diff.take(DIFF_MAX_OUTPUT_LINES).joinToString("\n")
        if (diff.size > DIFF_MAX_OUTPUT_LINES) {
            "$shown\n  …и ещё ${diff.size - DIFF_MAX_OUTPUT_LINES} строк изменений"
        } else {
            shown
        }
    }

    return "$header\n\nЧто изменится в '${target.name}' ('-' было, '+' станет):\n$body$note"
}

/**
 * Построчный diff со сворачиванием контекста: только изменённые участки
 * и [DIFF_CONTEXT_LINES] строк вокруг них.
 *
 * Полный вывод LCS на файле в тысячу строк в диалоге бесполезен — читать его
 * никто не станет, а нужное изменение в нём не найти.
 */
internal fun ToolDispatcher.buildContextDiff(oldLines: List<String>, newLines: List<String>): List<String> {
    val n = oldLines.size
    val m = newLines.size

    // Таблица LCS. Размер входа ограничен DIFF_MAX_LINES, поэтому память
    // предсказуема: 300×300 чисел — это доли мегабайта.
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            dp[i][j] = if (oldLines[i] == newLines[j]) {
                dp[i + 1][j + 1] + 1
            } else {
                maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
    }

    val ops = ArrayList<Pair<Char, String>>(n + m)
    var i = 0
    var j = 0
    while (i < n && j < m) {
        when {
            oldLines[i] == newLines[j] -> {
                ops.add(' ' to oldLines[i])
                i++
                j++
            }
            dp[i + 1][j] >= dp[i][j + 1] -> {
                ops.add('-' to oldLines[i])
                i++
            }
            else -> {
                ops.add('+' to newLines[j])
                j++
            }
        }
    }
    while (i < n) {
        ops.add('-' to oldLines[i])
        i++
    }
    while (j < m) {
        ops.add('+' to newLines[j])
        j++
    }

    val keep = BooleanArray(ops.size)
    ops.forEachIndexed { index, op ->
        if (op.first != ' ') {
            val from = (index - DIFF_CONTEXT_LINES).coerceAtLeast(0)
            val to = (index + DIFF_CONTEXT_LINES).coerceAtMost(ops.size - 1)
            for (k in from..to) keep[k] = true
        }
    }

    // Без этой проверки у полностью совпадающего текста оставался бы один
    // хвост «…пропущено строк: N», и диалог сообщал бы об изменениях там,
    // где их нет. Пустой список означает «ничего не изменится».
    if (ops.none { it.first != ' ' }) return emptyList()

    val out = mutableListOf<String>()
    var skipped = 0
    ops.forEachIndexed { index, op ->
        if (keep[index]) {
            if (skipped > 0) {
                out.add("  …пропущено строк: $skipped")
                skipped = 0
            }
            out.add("${op.first} ${op.second}")
        } else {
            skipped++
        }
    }
    if (skipped > 0) out.add("  …пропущено строк: $skipped")
    return out
}

/**
 * Единая точка резолва всех файловых путей. Всегда возвращает абсолютный
 * канонический путь внутри корня /storage/emulated/0.
 *
 * Правила:
 * - Пустой ввод -> корень (вызывающие тулы проверяют пустоту отдельно).
 * - Абсолютный путь внутри корня -> как есть (после canonical-проверки).
 * - Относительный путь -> всегда от корня, НЕ от "текущей" папки и НЕ от Download.
 * - Анти-дубль: если задан base и первый сегмент ввода совпадает с именем base
 *   (например base=.../Download, ввод="Download/x"), а вложенного пути
 *   base/ввод не существует — резолвим от родителя base (не создаём Download/Download).
 * - Нормализация: обратные слэши, двойные слэши, хвостовые слэши, префикс file://.
 * - Безопасность: через canonicalPath проверяем, что результат внутри корня,
 *   иначе бросаем SecurityException (вызывающий тул превращает её в "Ошибка: ...").
 */
internal fun ToolDispatcher.resolvePathImpl(input: String, base: File? = null): File {
    val root = Environment.getExternalStorageDirectory().canonicalFile
    val rootPath = root.canonicalPath

    var p = input.trim().replace('\\', '/')
    if (p.startsWith("file://")) p = p.removePrefix("file://")
    p = p.replace(Regex("/+"), "/")
    if (p.length > 1) p = p.trimEnd('/')
    val effectiveWorkingDir: File? = if (defaultWorkingDir.isNotBlank()) {
        try {
            val f = File(defaultWorkingDir).canonicalFile
            if (f.exists() && f.isDirectory && (f.canonicalPath == rootPath || f.canonicalPath.startsWith("$rootPath/"))) {
                f
            } else null
        } catch (_: Exception) { null }
    } else null

    if (p.isEmpty()) return effectiveWorkingDir ?: root

    // Короткие алиасы системных папок резолвятся в те же точки внутри корня.
    val lower = p.lowercase()
    if (lower == "download" || lower == "downloads") {
        return Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).canonicalFile
    }

    val candidate: File = if (p.startsWith("/")) {
        File(p)
    } else {
        val defaultBase = effectiveWorkingDir ?: root
        val b = base?.takeIf { it.isAbsolute }?.canonicalFile ?: defaultBase
        val firstSeg = p.substringBefore('/')
        val nested = File(b, p)
        if (b.canonicalPath != rootPath && firstSeg.equals(b.name, ignoreCase = true) && !nested.exists()) {
            File(b.parentFile?.canonicalFile ?: root, p)
        } else {
            File(b, p)
        }
    }

    val canonical = try {
        candidate.canonicalPath
    } catch (e: Exception) {
        throw SecurityException(
            "Путь «$input» разобрать не удалось: в нём недопустимые символы. " +
                    "Укажи обычный путь внутри /storage/emulated/0."
        )
    }
    if (canonical != rootPath && !canonical.startsWith("$rootPath/")) {
        throw SecurityException(
            "Путь «$input» ведёт за пределы общей памяти. Агент работает только " +
                    "внутри /storage/emulated/0, системные разделы недоступны."
        )
    }
    return File(canonical)
}

/** Папка для файловых тулов. Историческое имя, внутри — resolvePath. */
internal fun ToolDispatcher.resolveFolder(path: String): File {
    val trimmed = path.trim()
    if (trimmed.isEmpty()) {
        val effectiveWorkingDir: File? = if (defaultWorkingDir.isNotBlank()) {
            try {
                val f = File(defaultWorkingDir).canonicalFile
                val root = Environment.getExternalStorageDirectory().canonicalFile
                if (f.exists() && f.isDirectory && (f.canonicalPath == root.canonicalPath || f.canonicalPath.startsWith("${root.canonicalPath}/"))) {
                    f
                } else null
            } catch (_: Exception) { null }
        } else null
        return effectiveWorkingDir ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).canonicalFile
    }
    return resolvePath(trimmed)
}

/** Файл для файловых тулов. Историческое имя, внутри — resolvePath. */
internal fun ToolDispatcher.resolveFile(path: String): File {
    return resolvePath(path.trim())
}

internal fun ToolDispatcher.formatFileSizeImpl(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
    val df = DecimalFormat("#,##0.#")
    return "${df.format(bytes / Math.pow(1024.0, digitGroups.toDouble()))} ${units[digitGroups]}"
}
