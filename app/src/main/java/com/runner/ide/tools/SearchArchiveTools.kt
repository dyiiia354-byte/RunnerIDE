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
 * Доменный модуль поиска файлов, листинга каталогов и работы с ZIP-архивами.
 * Выделен из ToolDispatcher.kt в рамках Этапа 3.1.
 */
object SearchArchiveTools

// --- Search ---

internal fun ToolDispatcher.searchFilesImpl(query: String, rawPath: String, extension: String): String {
    val rootDir = try {
        resolveFolder(rawPath.ifBlank { "Download" })
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!rootDir.exists() || !rootDir.isDirectory) {
        return "resolved_path: ${rootDir.absolutePath}\nПапка для поиска '${rootDir.absolutePath}' не найдена."
    }

    val normQuery = query.lowercase().trim()
    val normExt = extension.lowercase().removePrefix(".").trim()

    val results = mutableListOf<File>()
    val maxResults = 30

    try {
        rootDir.walkTopDown()
            .maxDepth(5)
            // В корзину не заглядываем: иначе удалённый файл находился бы
            // поиском как обычный, и агент предлагал бы его удалить снова.
            // Если корзину выбрали явно как папку поиска — ищем в ней.
            .onEnter { dir -> dir == rootDir || !isTrashDir(dir) }
            .filter { it.isFile }
            .filter { file ->
                val matchesQuery = normQuery.isEmpty() || file.name.lowercase().contains(normQuery)
                val matchesExt = normExt.isEmpty() || file.extension.lowercase() == normExt
                matchesQuery && matchesExt
            }
            .take(maxResults + 1)
            .forEach { results.add(it) }
    } catch (e: Exception) {
        return "Ошибка при поиске: ${e.localizedMessage}"
    }

    if (results.isEmpty()) {
        return "resolved_path: ${rootDir.absolutePath}\nФайлов по запросу (query='$query', ext='$extension') в '${rootDir.absolutePath}' не найдено."
    }

    val isTruncated = results.size > maxResults
    val displayList = results.take(maxResults)

    return buildString {
        append("resolved_path: ${rootDir.absolutePath}\n")
        append("Найдено совпадений: ${displayList.size}${if (isTruncated) " (показаны первые $maxResults)" else ""}:\n")
        displayList.forEach { f ->
            append("  • ${f.absolutePath} (${formatFileSize(f.length())})\n")
        }
    }
}

/**
 * list_dir: плоский листинг папки. Возвращает только абсолютные пути,
 * чтобы модель не конструировала относительные и не плодила Download/Download.
 */
internal fun ToolDispatcher.listDirImpl(rawPath: String, limit: Int = 50): String {
    val dir = try {
        resolveFolder(rawPath.ifBlank { "Download" })
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!dir.exists()) return "resolved_path: ${dir.absolutePath}\nПапка '${dir.absolutePath}' не найдена."
    if (!dir.isDirectory) return "resolved_path: ${dir.absolutePath}\n'${dir.absolutePath}' не является папкой."

    val safeLimit = limit.coerceIn(1, 100)
    val children = try {
        dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
    } catch (e: Exception) {
        return "resolved_path: ${dir.absolutePath}\nНе удалось получить список файлов: ${e.localizedMessage}"
    }

    return buildString {
        append("resolved_path: ${dir.absolutePath}\n")
        append("Содержимое '${dir.absolutePath}' (папок: ${children.count { it.isDirectory }}, файлов: ${children.count { it.isFile }}):\n")
        children.take(safeLimit + 1).take(safeLimit).forEach { f ->
            if (f.isDirectory) {
                append("  • ${f.absolutePath}/\n")
            } else {
                append("  • ${f.absolutePath} (${formatFileSize(f.length())})\n")
            }
        }
        if (children.size > safeLimit) {
            append("[Показаны первые $safeLimit из ${children.size}]")
        }
    }
}

// --- Archive operations ---

internal fun ToolDispatcher.createArchiveImpl(rawSourcePaths: List<String>, rawZipPath: String): String {
    if (rawSourcePaths.isEmpty()) return "Ошибка: список файлов для архивации пуст."
    if (rawZipPath.isBlank()) return "Ошибка: путь к целевому zip-файлу не указан."

    var targetZip = try {
        resolveFile(rawZipPath)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!targetZip.name.endsWith(".zip", ignoreCase = true)) {
        targetZip = File(targetZip.parentFile ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "${targetZip.name}.zip")
    }

    val zipParent = targetZip.parentFile
    if (zipParent != null && !zipParent.exists()) {
        return "resolved_path: ${targetZip.absolutePath}\nОшибка: родительской папки нет: '${zipParent.absolutePath}'. Сначала создай её тулом create_dir."
    }
    if (TrashStore.isTrashPath(targetZip)) {
        return "resolved_path: ${targetZip.absolutePath}\nОшибка: создание архивов внутри корзины (${TrashStore.DIR_NAME}) запрещено."
    }

    val sources = rawSourcePaths.mapNotNull {
        try {
            resolveFile(it)
        } catch (e: SecurityException) {
            null
        }
    }.filter { it.exists() && !TrashStore.isTrashPath(it) }
    if (sources.isEmpty()) {
        return "resolved_path: ${targetZip.absolutePath}\nНи один из указанных исходных файлов не найден."
    }

    return try {
        val zip = ZipFile(targetZip)
        for (item in sources) {
            if (item.isDirectory) {
                zip.addFolder(item)
            } else if (item.isFile) {
                zip.addFile(item)
            }
        }
        "resolved_path: ${targetZip.absolutePath}\nZIP-архив успешно создан: '${targetZip.absolutePath}' (${formatFileSize(targetZip.length())}). Добавлено элементов: ${sources.size}."
    } catch (e: Exception) {
        "resolved_path: ${targetZip.absolutePath}\nОшибка создания архива: ${e.localizedMessage}"
    }
}

internal fun ToolDispatcher.extractArchiveImpl(rawZipPath: String, rawTargetDir: String): String {
    val zipFile = try {
        resolveFile(rawZipPath)
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!zipFile.exists() || !zipFile.isFile) return "resolved_path: ${zipFile.absolutePath}\nАрхив '${zipFile.absolutePath}' не найден."

    val targetDir = try {
        if (rawTargetDir.isBlank()) {
            val baseName = zipFile.nameWithoutExtension
            val auto = File(zipFile.parentFile ?: Environment.getExternalStorageDirectory(), baseName)
            // Анти-дубль: архив Download/x.zip + target_dir "x" не должны дать x/x.
            resolvePath(auto.absolutePath, base = zipFile.parentFile)
        } else {
            resolvePath(rawTargetDir, base = zipFile.parentFile)
        }
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }

    // Распаковке разрешено создать только саму целевую папку; её родитель обязан существовать.
    val targetParent = targetDir.parentFile
    if (targetParent != null && !targetParent.exists()) {
        return "resolved_path: ${targetDir.absolutePath}\nОшибка: родительской папки нет: '${targetParent.absolutePath}'. Сначала создай её тулом create_dir."
    }
    if (TrashStore.isTrashPath(targetDir)) {
        return "resolved_path: ${targetDir.absolutePath}\nОшибка: распаковка архива внутрь корзины (${TrashStore.DIR_NAME}) запрещена."
    }
    if (!targetDir.exists()) targetDir.mkdirs()

    return try {
        val zip = ZipFile(zipFile)
        if (!zip.isValidZipFile) return "resolved_path: ${targetDir.absolutePath}\nФайл '${zipFile.name}' поврежден или не является валидным ZIP-архивом."
        zip.extractAll(targetDir.absolutePath)
        val extractedCount = targetDir.walkTopDown().filter { it.isFile }.count()
        "resolved_path: ${targetDir.absolutePath}\nАрхив '${zipFile.name}' успешно распакован в '${targetDir.absolutePath}'. Извлечено файлов: $extractedCount."
    } catch (e: Exception) {
        "resolved_path: ${targetDir.absolutePath}\nОшибка при распаковке архива: ${e.localizedMessage}"
    }
}
