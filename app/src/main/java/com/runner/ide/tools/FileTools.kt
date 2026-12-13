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
 * Доменный модуль файловых операций (чтение, точечное редактирование, запись, перенос, копирование, удаление).
 * Выделен из ToolDispatcher.kt в рамках Этапа 3.1.
 */
object FileTools

// --- File read/write ---

private const val READ_FILE_MAX_CHARS = 256 * 1024

internal fun ToolDispatcher.readFileLinesCappedImpl(
    file: File,
    maxLines: Int,
    maxChars: Int = READ_FILE_MAX_CHARS
): Pair<List<String>, Boolean> {
    val safeMaxLines = maxLines.coerceAtLeast(1)
    val safeMaxChars = maxChars.coerceAtLeast(1)
    val lines = mutableListOf<String>()
    val currentLine = StringBuilder()
    var totalChars = 0
    var truncated = false

    file.bufferedReader(Charsets.UTF_8).use { reader ->
        val buf = CharArray(4096)
        var skipNextLf = false
        loop@ while (true) {
            val read = reader.read(buf)
            if (read <= 0) break
            for (i in 0 until read) {
                val ch = buf[i]
                if (skipNextLf) {
                    skipNextLf = false
                    if (ch == '\n') continue
                }
                if (ch == '\n' || ch == '\r') {
                    if (ch == '\r') skipNextLf = true
                    lines.add(currentLine.toString())
                    currentLine.setLength(0)
                    if (lines.size >= safeMaxLines) {
                        // Проверяем, есть ли ещё данные за лимитом строк (учитывая парный \n после \r).
                        val hasMore = if (ch == '\r') {
                            if (i + 1 < read) {
                                if (buf[i + 1] == '\n') {
                                    i + 2 < read || reader.read() != -1
                                } else {
                                    true
                                }
                            } else {
                                val next = reader.read()
                                if (next == '\n'.code) reader.read() != -1 else next != -1
                            }
                        } else {
                            i + 1 < read || reader.read() != -1
                        }
                        if (hasMore) truncated = true
                        break@loop
                    }
                } else {
                    if (totalChars >= safeMaxChars) {
                        truncated = true
                        break@loop
                    }
                    currentLine.append(ch)
                    totalChars++
                }
            }
        }
    }
    if (currentLine.isNotEmpty() && lines.size < safeMaxLines) {
        lines.add(currentLine.toString())
    }
    return lines to truncated
}

internal fun ToolDispatcher.readFileImpl(rawPath: String, maxLines: Int): String {
    if (rawPath.isBlank()) return "Ошибка: путь к файлу не указан."
    val file = try {
        resolveFile(rawPath)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!file.exists()) return "resolved_path: ${file.absolutePath}\nФайл '${file.absolutePath}' не существует."
    if (file.isDirectory) return "resolved_path: ${file.absolutePath}\nОшибка: '${file.absolutePath}' является папкой, а не файлом."

    recordFileReadSnapshot(file)
    val (lines, truncated) = readFileLinesCapped(file, maxLines)

    return buildString {
        append("resolved_path: ${file.absolutePath}\n")
        append("Содержимое файла '${file.name}' (${formatFileSize(file.length())}):\n")
        append("```\n")
        append(lines.joinToString("\n"))
        append("\n```")
        if (truncated) {
            append("\n[Показаны первые ${lines.size} строк; файл обрезан по лимиту чтения]")
        }
    }
}

internal fun ToolDispatcher.readFileRangeImpl(rawPath: String, startLine: Int, endLine: Int): String {
    if (rawPath.isBlank()) return "Ошибка: путь к файлу не указан."
    val file = try {
        resolveFile(rawPath)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!file.exists()) return "resolved_path: ${file.absolutePath}\nФайл '${file.absolutePath}' не существует."
    if (file.isDirectory) return "resolved_path: ${file.absolutePath}\nОшибка: '${file.absolutePath}' является папкой, а не файлом."

    val safeStart = startLine.coerceAtLeast(1)
    val safeEnd = endLine.coerceAtLeast(safeStart).coerceAtMost(safeStart + 399)
    recordFileReadSnapshot(file)

    val selected = mutableListOf<String>()
    var totalLines = 0
    var totalChars = 0
    var charTruncated = false

    try {
        file.bufferedReader(Charsets.UTF_8).useLines { seq ->
            seq.forEach { line ->
                totalLines++
                if (totalLines in safeStart..safeEnd && !charTruncated) {
                    val numbered = "${totalLines} | $line"
                    if (totalChars + numbered.length > READ_FILE_MAX_CHARS) {
                        charTruncated = true
                    } else {
                        selected += numbered
                        totalChars += numbered.length + 1
                    }
                }
            }
        }
    } catch (e: Exception) {
        return "resolved_path: ${file.absolutePath}\nОшибка чтения файла: ${e.localizedMessage}"
    }

    if (totalLines == 0) {
        return "resolved_path: ${file.absolutePath}\nФайл '${file.name}' пуст (0 строк)."
    }
    if (safeStart > totalLines) {
        return "resolved_path: ${file.absolutePath}\nОшибка: start_line ($safeStart) превышает число строк в файле ($totalLines)."
    }

    val actualEnd = minOf(safeEnd, totalLines)
    return buildString {
        append("resolved_path: ${file.absolutePath}\n")
        append("Файл '${file.name}' · строки $safeStart..$actualEnd из $totalLines (${formatFileSize(file.length())}):\n")
        append("```\n")
        append(selected.joinToString("\n"))
        append("\n```")
        if (charTruncated) {
            append("\n[Диапазон обрезан по лимиту объёма текста]")
        }
    }
}

internal fun ToolDispatcher.editFileImpl(
    rawPath: String,
    oldText: String,
    newText: String,
    replaceAll: Boolean = false,
    dryRun: Boolean = false,
    force: Boolean = false
): String {
    if (rawPath.isBlank()) return "Ошибка: путь к файлу не указан."
    if (oldText.isEmpty()) return "Ошибка: параметр old_text не может быть пустым."
    val file = try {
        resolveFile(rawPath)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (TrashStore.isTrashPath(file)) {
        return "resolved_path: ${file.absolutePath}\nОшибка: редактирование внутри корзины (${TrashStore.DIR_NAME}) запрещена."
    }
    if (!file.exists()) {
        return "resolved_path: ${file.absolutePath}\nОшибка: файл '${file.absolutePath}' не существует."
    }
    if (file.isDirectory) {
        return "resolved_path: ${file.absolutePath}\nОшибка: '${file.absolutePath}' является папкой, а не файлом."
    }
    if (!force && !dryRun) {
        checkStaleFileConflict(file)?.let { return it }
    }

    val original = try {
        file.readText(Charsets.UTF_8)
    } catch (e: Exception) {
        return "resolved_path: ${file.absolutePath}\nОшибка чтения файла: ${e.localizedMessage}"
    }

    val matchOffsets = mutableListOf<Int>()
    var searchFrom = 0
    while (searchFrom <= original.length) {
        val found = original.indexOf(oldText, searchFrom)
        if (found < 0) break
        matchOffsets += found
        searchFrom = found + oldText.length.coerceAtLeast(1)
    }

    if (matchOffsets.isEmpty()) {
        return "resolved_path: ${file.absolutePath}\n" +
            "Ошибка: фрагмент old_text не найден в файле '${file.name}'. " +
            "Прочитай актуальный фрагмент через read_file или read_file_range и передай точный текст с учётом пробелов и переносов строк."
    }
    if (matchOffsets.size > 1 && !replaceAll) {
        val matchLines = matchOffsets.take(8).map { offset ->
            1 + original.substring(0, offset).count { it == '\n' }
        }
        val linesHint = matchLines.joinToString(", ") + if (matchOffsets.size > 8) ", …" else ""
        return "resolved_path: ${file.absolutePath}\n" +
            "Ошибка: найдено ${matchOffsets.size} совпадений old_text (строки: $linesHint). " +
            "Уточни old_text, добавив больше окружающего контекста для уникальности, либо передай replace_all=true."
    }

    val updated = if (replaceAll) {
        original.replace(oldText, newText)
    } else {
        val idx = matchOffsets.first()
        original.substring(0, idx) + newText + original.substring(idx + oldText.length)
    }

    val diff = FileChangeTracker.LineDiff.compare(original, updated)
    val replacements = if (replaceAll) matchOffsets.size else 1

    if (dryRun) {
        return buildString {
            append("resolved_path: ${file.absolutePath}\n")
            append("Режим предпросмотра (dry-run): файл '${file.name}' не изменён.\n")
            append("Планируется замен: $replacements (+${diff.added} / −${diff.removed} строк).\n")
            if (!diff.preview.isNullOrBlank()) {
                append("```diff\n")
                append(diff.preview)
                append("\n```")
            }
        }
    }

    return try {
        val backup = TrashStore.recordOverwrite(file)
        file.writeText(updated, Charsets.UTF_8)
        if (backup != null) TrashStore.capturePostOpState(backup.id, file)
        recordFileReadSnapshot(file)
        buildString {
            append("resolved_path: ${file.absolutePath}\n")
            if (backup != null) {
                append(TrashStore.markerLine(backup.id, TrashStore.EntryKind.OVERWRITE)).append("\n")
            }
            append("Файл '${file.name}' точечно обновлён (замен: $replacements, +${diff.added} / −${diff.removed} строк, размер: ${formatFileSize(file.length())}).")
            if (backup != null) {
                append("\nПрежняя версия сохранена в корзине: вернуть её можно кнопкой «Отменить».")
            } else {
                append("\nПрежняя версия не сохранена: файл больше ${formatFileSize(TrashStore.OVERWRITE_BACKUP_LIMIT_BYTES)}.")
            }
        }
    } catch (e: Exception) {
        "resolved_path: ${file.absolutePath}\nОшибка при редактировании файла: ${e.localizedMessage}"
    }
}

internal fun ToolDispatcher.writeFileImpl(rawPath: String, content: String, append: Boolean, force: Boolean = false): String {
    if (rawPath.isBlank()) return "Ошибка: путь к файлу не указан."
    val file = try {
        resolveFile(rawPath)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (TrashStore.isTrashPath(file)) {
        return "resolved_path: ${file.absolutePath}\nОшибка: запись внутрь корзины (${TrashStore.DIR_NAME}) запрещена."
    }

    // Папки молча не создаём: их создаёт только явный тул create_dir.
    val parent = file.parentFile
    if (parent != null && !parent.exists()) {
        return "resolved_path: ${file.absolutePath}\nОшибка: родительской папки нет: '${parent.absolutePath}'. Сначала проверь папку через list_dir и создай её тулом create_dir."
    }

    if (!force && !append && file.exists() && file.isFile) {
        checkStaleFileConflict(file)?.let { return it }
    }

    return try {
        if (append && file.exists()) {
            file.appendText(content, Charsets.UTF_8)
            recordFileReadSnapshot(file)
            "resolved_path: ${file.absolutePath}\nТекст успешно добавлен в конец файла: '${file.absolutePath}'. Новый размер: ${formatFileSize(file.length())}."
        } else {
            // Прежнюю версию сохраняем ДО записи: если запись сорвётся
            // на середине, уцелевшая версия будет только в корзине.
            val overwritten = file.exists() && file.isFile
            val backup = if (overwritten) TrashStore.recordOverwrite(file) else null
            file.writeText(content, Charsets.UTF_8)
            if (backup != null) TrashStore.capturePostOpState(backup.id, file)
            recordFileReadSnapshot(file)
            buildString {
                append("resolved_path: ${file.absolutePath}\n")
                if (backup != null) {
                    append(TrashStore.markerLine(backup.id, TrashStore.EntryKind.OVERWRITE)).append("\n")
                }
                append("Файл успешно записан: '${file.absolutePath}' (${formatFileSize(file.length())}).")
                when {
                    backup != null ->
                        append("\nПрежняя версия сохранена в корзине: вернуть её можно кнопкой «Отменить» в этом сообщении.")
                    overwritten ->
                        append("\nПрежняя версия не сохранена: файл больше ${formatFileSize(TrashStore.OVERWRITE_BACKUP_LIMIT_BYTES)} и в корзину не копировался.")
                }
            }
        }
    } catch (e: Exception) {
        "Ошибка записи в файл: ${e.localizedMessage}"
    }
}

/**
 * File.delete() возвращает false без причины. Разбираем типичные случаи,
 * чтобы в чате было видно, что именно мешает, а не сухое «не удалось».
 */
internal fun ToolDispatcher.explainDeleteFailure(file: File): String {
    val reasons = mutableListOf<String>()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        !Environment.isExternalStorageManager()
    ) {
        reasons += "нет разрешения «Доступ ко всем файлам» — включи его в системных настройках"
    }

    val parent = file.parentFile
    if (parent != null && parent.exists() && !parent.canWrite()) {
        reasons += "нет прав на запись в папку ${parent.absolutePath}"
    }

    if (file.exists() && !file.canWrite()) {
        reasons += "файл помечен «только для чтения»"
    }

    if (file.isDirectory) {
        val children = file.listFiles()
        if (!children.isNullOrEmpty()) {
            reasons += "папка не пуста (${children.size} элементов) — нужен recursive=true"
        }
    }

    return if (reasons.isEmpty()) {
        "Файл держит другое приложение или система. Закрой проводник, плеер или " +
                "установщик, который мог его открыть, и повтори удаление."
    } else {
        reasons.joinToString("; ").replaceFirstChar { it.uppercase() } + "."
    }
}

/**
 * Удаление = перенос в корзину.
 *
 * Безвозвратного удаления файловым тулом больше нет: объект уезжает в
 * [TrashStore] и оттуда возвращается кнопкой «Отменить». Именно это
 * позволяет пользователю ослабить подтверждения, не теряя данные из-за
 * ошибки модели. Полностью корзина чистится отдельно, в настройках агента.
 */
internal fun ToolDispatcher.deleteFileImpl(rawPath: String, recursive: Boolean): String {
    if (rawPath.isBlank()) return "Ошибка: путь для удаления не указан."
    val file = try {
        resolveFile(rawPath)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!file.exists()) {
        return "resolved_path: ${file.absolutePath}\n" +
                "Файл или папка '${file.absolutePath}' не найден(а). " +
                "Проверь путь или выдай доступ ко всем файлам в системных настройках."
    }

    // Safety check: protect root and primary storage dirs
    val extRoot = Environment.getExternalStorageDirectory().canonicalPath
    val canonical = file.canonicalPath
    if (canonical == extRoot || canonical == "/" || canonical == "/storage/emulated/0") {
        return "resolved_path: ${file.absolutePath}\nЗащита безопасности: удаление корневой директории запрещено!"
    }

    // Корзину не «удаляем в корзину»: восстановление такого объекта вернуло
    // бы его внутрь себя же. Чистится она только явным действием в настройках.
    if (TrashStore.isTrashPath(file)) {
        return "resolved_path: ${file.absolutePath}\n" +
                "Это объект внутри корзины. Верни его кнопкой «Отменить» в сообщении об удалении, " +
                "а очистить корзину целиком можно в «Настройки → Агент»."
    }

    // Папку без recursive не трогаем: подтверждение было выдано на непустую
    // папку, а это уже другое действие, чем «удалить один объект».
    if (file.isDirectory && !recursive) {
        val children = file.listFiles()
        if (!children.isNullOrEmpty()) {
            return "resolved_path: ${file.absolutePath}\nПапка '${file.name}' содержит элементы (${children.size}). Укажите recursive=true для подтверждения удаления всей папки."
        }
    }

    val result = TrashStore.moveToTrash(listOf(file))
    val entry = result.entry
    if (entry == null) {
        return "resolved_path: ${file.absolutePath}\n" +
                "Не удалось переместить в корзину '${file.name}': " +
                explainDeleteFailure(file)
    }

    val item = entry.items.first()
    val subject = if (item.isDirectory) {
        val inside = if (item.fileCount > 0) ", внутри файлов: ${item.fileCount}" else ""
        "Папка '${file.name}'$inside"
    } else {
        "Файл '${file.name}' (${formatFileSize(item.sizeBytes)})"
    }

    return buildString {
        append("resolved_path: ${file.absolutePath}\n")
        append(TrashStore.markerLine(entry.id)).append("\n")
        append("$subject перемещён в корзину. Данные не потеряны: верни их кнопкой «Отменить» в этом сообщении.")
    }
}

internal fun ToolDispatcher.createDirImpl(rawPath: String): String {
    if (rawPath.isBlank()) return "Ошибка: путь к папке не указан."
    val dir = try {
        resolveFolder(rawPath)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (TrashStore.isTrashPath(dir)) {
        return "resolved_path: ${dir.absolutePath}\nОшибка: создание папок внутри корзины (${TrashStore.DIR_NAME}) запрещено."
    }
    // create_dir — единственный тул, которому разрешено создавать папки.
    return if (dir.exists()) {
        "resolved_path: ${dir.absolutePath}\nПапка уже существует: '${dir.absolutePath}'."
    } else {
        if (dir.mkdirs()) {
            "resolved_path: ${dir.absolutePath}\nПапка успешно создана: '${dir.absolutePath}'."
        } else {
            "resolved_path: ${dir.absolutePath}\nНе удалось создать папку '${dir.absolutePath}'."
        }
    }
}

internal fun ToolDispatcher.canonicalOrAbsolute(file: File): String =
    try {
        file.canonicalPath
    } catch (_: Exception) {
        file.absolutePath
    }

internal fun ToolDispatcher.checkCopyOrMovePathConflictImpl(
    srcCanonical: String,
    destCanonical: String,
    srcIsDirectory: Boolean
): String? {
    val normSrc = srcCanonical.replace('\\', '/').trimEnd('/')
    val normDest = destCanonical.replace('\\', '/').trimEnd('/')
    if (normSrc == normDest) {
        return "Ошибка: исходный и целевой пути совпадают ('$srcCanonical'). Операция отменена, чтобы не потерять данные."
    }
    if (srcIsDirectory && normDest.startsWith("$normSrc/")) {
        return "Ошибка: нельзя скопировать или переместить папку саму в себя ('$destCanonical' находится внутри '$srcCanonical')."
    }
    return null
}

internal fun ToolDispatcher.moveFileImpl(rawSource: String, rawDest: String): String {
    if (rawSource.isBlank() || rawDest.isBlank()) return "Ошибка: укажите исходный и целевой пути."
    val src = try {
        resolveFile(rawSource)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!src.exists()) return "resolved_path_src: ${src.absolutePath}\nИсходный файл '${src.absolutePath}' не существует."

    var dest = try {
        resolveFile(rawDest)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (dest.isDirectory) {
        dest = File(dest, src.name)
    } else {
        val parent = dest.parentFile
        if (parent != null && !parent.exists()) {
            return "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\nОшибка: родительской папки нет: '${parent.absolutePath}'. Сначала создай её тулом create_dir."
        }
    }
    if (TrashStore.isTrashPath(src) || TrashStore.isTrashPath(dest)) {
        return "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\nОшибка: перемещение объектов внутри корзины (${TrashStore.DIR_NAME}) запрещено. Используйте кнопку «Отменить» или экран корзины в настройках."
    }
    checkCopyOrMovePathConflict(canonicalOrAbsolute(src), canonicalOrAbsolute(dest), src.isDirectory)?.let { conflict ->
        return "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\n$conflict"
    }
    if (dest.exists()) {
        return "resolved_path_src: ${src.absolutePath}\n" +
                "resolved_path_dst: ${dest.absolutePath}\n" +
                "Цель уже существует. Перемещение не перезаписывает файлы и не " +
                "сливает папки: укажите другое имя."
    }

    // Объявляем без начальных значений: обе ветки ниже присваивают обе
    // переменные, и пустой инициализатор компилятор считает лишним.
    // Именно var, а не val: val, присвоенный в try, нельзя переприсвоить
    // в catch — компилятор не знает, успело ли присваивание произойти.
    var success: Boolean
    var message: String
    var warning: String? = null
    try {
        if (src.renameTo(dest)) {
            success = true
            message = "Перемещено"
        } else {
            // renameTo не сработал: другая ФС, запрет переименования и т.п.
            // Копируем через временное имя — см. moveAcrossFilesystems.
            when (val fallback = moveAcrossFilesystems(src, dest)) {
                FallbackMove.Moved -> {
                    success = true
                    message = "Перемещено (через копирование)"
                }
                is FallbackMove.MovedWithWarning -> {
                    success = true
                    warning = fallback.warning
                    message = "Скопировано, источник не удалён"
                }
                is FallbackMove.Failed -> {
                    success = false
                    message = fallback.reason
                }
            }
        }
    } catch (e: Exception) {
        success = false
        message = "Ошибка при перемещении: ${e.localizedMessage}"
    }

    if (!success) {
        return "resolved_path_src: ${src.absolutePath}\n" +
                "resolved_path_dst: ${dest.absolutePath}\n$message"
    }

    // Записываем перемещение в журнал: файлы не потерялись, но разложить их
    // обратно руками, когда агент растащил сотню файлов по папкам, почти
    // невозможно. Отсюда и кнопка «Отменить» в карточке операции.
    val entry = TrashStore.recordMove(listOf(src to dest))

    return buildString {
        append("resolved_path_src: ${src.absolutePath}\n")
        append("resolved_path_dst: ${dest.absolutePath}\n")
        append("resolved_path: ${dest.absolutePath}\n")
        if (entry != null) {
            append(TrashStore.markerLine(entry.id, TrashStore.EntryKind.MOVE)).append("\n")
        }
        append("$message: '${src.name}' -> '${dest.absolutePath}'.")
        warning?.let { append("\n⚠ $it") }
        if (entry != null) {
            append("\nОткатить перемещение можно кнопкой «Отменить» в этом сообщении.")
        }
    }
}

/** Результат переноса через копирование. */
internal sealed interface FallbackMove {
    data object Moved : FallbackMove

    /**
     * Копия на месте, но источник удалить не удалось: данные целы,
     * дубликат остался. Это честный частичный успех, а не «перемещено».
     */
    data class MovedWithWarning(val warning: String) : FallbackMove

    data class Failed(val reason: String) : FallbackMove
}

/**
 * Переносит файл или папку, когда renameTo не сработал (другая ФС,
 * запрет переименования).
 *
 * Копия всегда идёт во временное имя рядом с целью и только потом
 * переименовывается в итоговое: обрыв копирования не оставляет
 * полузаписанный файл или папку под целевым именем. Существующую цель
 * не перезаписываем и не сливаем — это другое действие, чем «переместить».
 *
 * Если источник не удалился, копию НЕ удаляем: deleteRecursively мог
 * стереть часть исходника, и тогда копия — единственная полная версия.
 */
internal fun ToolDispatcher.moveAcrossFilesystems(src: File, dest: File): FallbackMove {
    val parent = dest.parentFile
        ?: return FallbackMove.Failed("У целевого пути нет родительской папки.")
    if (!parent.exists() && !parent.mkdirs()) {
        return FallbackMove.Failed(
            "Не удалось создать родительскую папку '${parent.absolutePath}'."
        )
    }
    if (dest.exists()) {
        return FallbackMove.Failed(
            "Цель '${dest.absolutePath}' уже существует. Укажите другое имя " +
                    "или удалите её: перезапись и слияние папок этим тулом не выполняются."
        )
    }

    // Временное имя в том же каталоге, что и цель: rename в его пределах
    // атомарен и не зависит от границы файловых систем.
    val temp = File(parent, ".${dest.name}.moving-${System.nanoTime()}")
    if (temp.exists()) temp.deleteRecursively()

    val copied = try {
        if (src.isDirectory) {
            src.copyRecursively(temp, overwrite = false)
        } else {
            src.copyTo(temp, overwrite = false)
            true
        }
    } catch (e: Exception) {
        temp.deleteRecursively()
        return FallbackMove.Failed("Ошибка копирования: ${e.localizedMessage}")
    }
    if (!copied) {
        temp.deleteRecursively()
        return FallbackMove.Failed("Не удалось скопировать '${src.name}' целиком.")
    }

    if (dest.exists() || !temp.renameTo(dest)) {
        temp.deleteRecursively()
        return FallbackMove.Failed("Не удалось закрепить копию по пути '${dest.absolutePath}'.")
    }

    val removed = try {
        if (src.isDirectory) src.deleteRecursively() else src.delete()
    } catch (_: Exception) {
        false
    }
    if (!removed) {
        return FallbackMove.MovedWithWarning(
            "Источник '${src.absolutePath}' удалить не удалось (занят другим " +
                    "приложением или нет прав). Полная копия лежит в " +
                    "'${dest.absolutePath}', исходник мог остаться частично."
        )
    }
    return FallbackMove.Moved
}

internal fun ToolDispatcher.copyFileImpl(rawSource: String, rawDest: String): String {
    if (rawSource.isBlank() || rawDest.isBlank()) return "Ошибка: укажите исходный и целевой пути."
    val src = try {
        resolveFile(rawSource)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!src.exists()) return "resolved_path_src: ${src.absolutePath}\nИсходный файл '${src.absolutePath}' не существует."

    var dest = try {
        resolveFile(rawDest)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (dest.isDirectory) {
        dest = File(dest, src.name)
    } else {
        val parent = dest.parentFile
        if (parent != null && !parent.exists()) {
            return "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\nОшибка: родительской папки нет: '${parent.absolutePath}'. Сначала создай её тулом create_dir."
        }
    }
    if (TrashStore.isTrashPath(src) || TrashStore.isTrashPath(dest)) {
        return "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\nОшибка: копирование объектов из/в корзину (${TrashStore.DIR_NAME}) запрещено."
    }
    checkCopyOrMovePathConflict(canonicalOrAbsolute(src), canonicalOrAbsolute(dest), src.isDirectory)?.let { conflict ->
        return "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\n$conflict"
    }

    return try {
        val destExisted = dest.exists()
        val overwriteBackup = if (destExisted && dest.isFile) TrashStore.recordOverwrite(dest) else null
        if (src.isDirectory) {
            val ok = src.copyRecursively(dest, overwrite = true)
            if (!ok) {
                "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\nОшибка при копировании: не удалось скопировать папку '${src.name}' целиком."
            } else {
                val createdEntry = if (!destExisted) TrashStore.recordCreate(dest) else null
                val marker = createdEntry?.let { TrashStore.markerLine(it.id, TrashStore.EntryKind.CREATE) + "\n" }.orEmpty()
                "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\nresolved_path: ${dest.absolutePath}\n${marker}Папка '${src.name}' успешно скопирована в '${dest.absolutePath}'."
            }
        } else {
            src.copyTo(dest, overwrite = true)
            if (overwriteBackup != null) TrashStore.capturePostOpState(overwriteBackup.id, dest)
            val marker = when {
                overwriteBackup != null -> TrashStore.markerLine(overwriteBackup.id, TrashStore.EntryKind.OVERWRITE) + "\n"
                !destExisted -> TrashStore.recordCreate(dest)?.let { TrashStore.markerLine(it.id, TrashStore.EntryKind.CREATE) + "\n" }.orEmpty()
                else -> ""
            }
            "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\nresolved_path: ${dest.absolutePath}\n${marker}Файл '${src.name}' успешно скопирован в '${dest.absolutePath}' (${formatFileSize(dest.length())})."
        }
    } catch (e: Exception) {
        "resolved_path_src: ${src.absolutePath}\nresolved_path_dst: ${dest.absolutePath}\nОшибка при копировании: ${e.localizedMessage}"
    }
}
