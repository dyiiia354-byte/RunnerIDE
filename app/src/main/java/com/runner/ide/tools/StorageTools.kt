package com.runner.ide.tools

import android.util.Log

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
 * Доменный модуль анализа хранилища, сортировки загрузок, поиска дубликатов и очистки.
 * Выделен из ToolDispatcher.kt в рамках Этапа 3.1.
 */
object StorageTools

// --- Existing Utilities ---

internal fun ToolDispatcher.getFolderSummaryImpl(rawPath: String): String {
    val dir = try {
        resolveFolder(rawPath.ifBlank { "Download" })
    } catch (e: SecurityException) {
        return "Ошибка: ${e.message}"
    }
    if (!dir.exists()) return "resolved_path: ${dir.absolutePath}\nПапка '${dir.absolutePath}' не найдена."
    if (!dir.isDirectory) return "resolved_path: ${dir.absolutePath}\n'${dir.absolutePath}' не является папкой."

    val allFiles = dir.listFiles() ?: return "resolved_path: ${dir.absolutePath}\nНе удалось получить список файлов (нет доступа)."

    var totalFiles = 0
    var totalDirs = 0
    var imagesCount = 0
    var docsCount = 0
    var archivesCount = 0
    var apksCount = 0
    var othersCount = 0

    val fileList = mutableListOf<File>()

    for (item in allFiles) {
        if (item.isDirectory) {
            totalDirs++
        } else if (item.isFile) {
            totalFiles++
            fileList.add(item)
            val ext = item.extension.lowercase()
            when {
                ext in imageExtensions -> imagesCount++
                ext in docExtensions -> docsCount++
                ext in archiveExtensions -> archivesCount++
                ext in apkExtensions -> apksCount++
                else -> othersCount++
            }
        }
    }

    val topHeaviest = fileList
        .sortedByDescending { it.length() }
        .take(5)
        .joinToString("\n") { "  • ${it.absolutePath} (${formatFileSize(it.length())})" }

    val heaviestSection = if (topHeaviest.isNotEmpty()) "\nТоп-5 самых тяжелых файлов:\n$topHeaviest" else ""

    return buildString {
        append("resolved_path: ${dir.absolutePath}\n")
        // Явно указываем охват: search_files ходит рекурсивно, и без этой пометки
        // модель подавала «12 картинок» и «найдено 13» как одно и то же число.
        append("Сводка по папке '${dir.absolutePath}' (только файлы верхнего уровня, вложенные папки не считаются):\n")
        append("Всего файлов: $totalFiles, подпапок: $totalDirs.\n")
        append("Категории (верхний уровень): Документы: $docsCount, Картинки: $imagesCount, Архивы: $archivesCount, APK: $apksCount, Другое: $othersCount.")
        append(heaviestSection)
    }
}

internal fun ToolDispatcher.organizeDownloadsImpl(category: String): String {
    val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    if (!downloadsDir.exists() || !downloadsDir.isDirectory) return "Папка Download не найдена."

    val allFiles = downloadsDir.listFiles()?.filter { it.isFile } ?: emptyList()
    if (allFiles.isEmpty()) return "В папке Download нет файлов для перемещения."

    val normCategory = category.lowercase().trim()
    val movedFiles = mutableListOf<String>()
    // Пары «откуда → куда»: по ним операцию можно будет откатить целиком.
    val relocations = mutableListOf<Pair<File, File>>()

    fun moveMatching(files: List<File>, extensions: Set<String>, targetFolder: File) {
        if (!targetFolder.exists()) targetFolder.mkdirs()
        for (file in files) {
            if (file.extension.lowercase() in extensions) {
                val dest = getNonConflictingDestination(targetFolder, file.name)
                if (file.renameTo(dest)) {
                    movedFiles.add("${file.name} -> ${targetFolder.name}/${dest.name}")
                    relocations.add(file to dest)
                }
            }
        }
    }

    val docsDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "Runner")
    val apksDir = File(Environment.getExternalStorageDirectory(), "Backups/APKs")
    val archivesDir = File(docsDir, "Archives")
    val picturesDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Runner")

    when (normCategory) {
        "documents" -> moveMatching(allFiles, docExtensions, docsDir)
        "apks" -> moveMatching(allFiles, apkExtensions, apksDir)
        "archives" -> moveMatching(allFiles, archiveExtensions, archivesDir)
        "images" -> moveMatching(allFiles, imageExtensions, picturesDir)
        "all" -> {
            moveMatching(allFiles, docExtensions, docsDir)
            moveMatching(allFiles, apkExtensions, apksDir)
            moveMatching(allFiles, archiveExtensions, archivesDir)
            moveMatching(allFiles, imageExtensions, picturesDir)
        }
        else -> return "Неизвестная категория: '$category'. Допустимые: 'documents', 'apks', 'archives', 'images', 'all'."
    }

    return if (movedFiles.isEmpty()) {
        "В папке Download не найдено файлов для категории '$category'."
    } else {
        // Одна запись на всю операцию: пользователь подтвердил одно действие
        // и откатить его должен одной кнопкой, а не сотней.
        val entry = TrashStore.recordMove(relocations)
        buildString {
            append("resolved_path: ${downloadsDir.absolutePath}\n")
            if (entry != null) {
                append(TrashStore.markerLine(entry.id, TrashStore.EntryKind.MOVE)).append("\n")
            }
            append("Перемещено файлов: ${movedFiles.size} (категория '$category'):\n")
            movedFiles.take(10).forEach { append("  • $it\n") }
            if (movedFiles.size > 10) append("  …и ещё ${movedFiles.size - 10} файлов.")
            if (entry != null) {
                append("\nОткатить сортировку можно кнопкой «Отменить» в этом сообщении.")
            }
        }
    }
}

internal fun ToolDispatcher.getStorageStatsImpl(): ToolDispatcher.StorageStats? {
    return try {
        val extDir = Environment.getExternalStorageDirectory()
        val stat = StatFs(extDir.path)
        val totalBytes = stat.blockCountLong * stat.blockSizeLong
        val availableBytes = stat.availableBlocksLong * stat.blockSizeLong
        ToolDispatcher.StorageStats(
            usedBytes = (totalBytes - availableBytes).coerceAtLeast(0L),
            totalBytes = totalBytes
        )
    } catch (e: Exception) {
        null
    }
}

internal fun ToolDispatcher.getStorageSummaryImpl(): String {
    return try {
        val extDir = Environment.getExternalStorageDirectory()
        val stat = StatFs(extDir.path)
        val blockSize = stat.blockSizeLong
        val totalBytes = stat.blockCountLong * blockSize
        val availableBytes = stat.availableBlocksLong * blockSize
        val usedBytes = (totalBytes - availableBytes).coerceAtLeast(0L)

        var videoBytes = 0L
        var photoBytes = 0L
        var docsBytes = 0L
        var archiveBytes = 0L
        var junkBytes = 0L

        fun scanCategoryDir(dir: File, maxDepth: Int = 4) {
            if (!dir.exists() || !dir.isDirectory) return
            try {
                dir.walkTopDown().maxDepth(maxDepth).forEach { file ->
                    if (file.isFile) {
                        val len = file.length()
                        val ext = file.extension.lowercase()
                        when {
                            ext in videoExtensions -> videoBytes += len
                            ext in imageExtensions -> photoBytes += len
                            ext in docExtensions -> docsBytes += len
                            ext in archiveExtensions -> archiveBytes += len
                            ext in junkExtensions -> junkBytes += len
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d("StorageTools", "Пропущен недоступный каталог при обходе хранилища", e)
            }
        }

        scanCategoryDir(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
        scanCategoryDir(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM))
        scanCategoryDir(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES))
        scanCategoryDir(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES))
        scanCategoryDir(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS))

        val usedPercent = if (totalBytes > 0) ((usedBytes.toDouble() / totalBytes) * 100).toInt() else 0

        buildString {
            append("Сводка по хранилищу устройства:\n")
            append("• Всего памяти: ${formatFileSize(totalBytes)}\n")
            append("• Занято: ${formatFileSize(usedBytes)} ($usedPercent%)\n")
            append("• Свободно: ${formatFileSize(availableBytes)}\n\n")
            append("Вес основных категорий в медиа-папках:\n")
            append("• Фото и изображения: ${formatFileSize(photoBytes)}\n")
            append("• Видеозаписи: ${formatFileSize(videoBytes)}\n")
            append("• Документы: ${formatFileSize(docsBytes)}\n")
            append("• Архивы: ${formatFileSize(archiveBytes)}\n")
            append("• Временные файлы и кэш: ${formatFileSize(junkBytes)}")
        }
    } catch (e: Exception) {
        "Ошибка при получении сводки хранилища: ${e.localizedMessage}"
    }
}

/**
 * Это каталог корзины? Сравниваем абсолютный путь, а не имя: папка с таким
 * же именем в другом месте — обычная папка, и прятать её от аналитики нельзя.
 */
internal fun ToolDispatcher.isTrashDir(dir: File): Boolean =
    dir.absolutePath == TrashStore.root().absolutePath

internal fun ToolDispatcher.findLargestFilesImpl(limit: Int = 10, minSizeMb: Long = 50L): String {
    val root = Environment.getExternalStorageDirectory()
    val minSizeBytes = minSizeMb * 1024L * 1024L
    val largeFiles = mutableListOf<File>()
    // Потолок нужен только против неограниченной памяти на огромных деревьях.
    // Раньше здесь стоял take(150) ДО сортировки: в топ попадали первые 150
    // файлов в порядке обхода, а не самые тяжёлые.
    val collectLimit = 4000
    var truncated = false

    try {
        val candidates = root.walkTopDown()
            .maxDepth(6)
            .onEnter { dir ->
                val name = dir.name
                // Корзину пропускаем: иначе недавно удалённый файл продолжал бы
                // занимать верхушку топа и выглядел бы как обычный мусор на диске.
                !isTrashDir(dir) &&
                        !(name.equals("Android", ignoreCase = true) && dir.parentFile == root)
            }
            .filter { it.isFile && it.length() >= minSizeBytes }

        for (file in candidates) {
            if (largeFiles.size >= collectLimit) {
                truncated = true
                break
            }
            largeFiles.add(file)
        }
    } catch (e: Exception) {
        Log.d("StorageTools", "Ошибка обхода крупных файлов", e)
    }

    if (largeFiles.isEmpty()) {
        return "Файлов размером более $minSizeMb МБ не обнаружено."
    }

    // Сортируем весь найденный набор, и только потом берём верхушку.
    val sorted = largeFiles.sortedByDescending { it.length() }
    val displayList = sorted.take(limit.coerceIn(1, 30))

    return buildString {
        append("Топ самых тяжелых файлов (>${minSizeMb} МБ):\n")
        displayList.forEachIndexed { i, file ->
            append("${i + 1}. ${file.absolutePath} - ${formatFileSize(file.length())}\n")
        }
        if (sorted.size > displayList.size) {
            append("\n[Ещё ${sorted.size - displayList.size} файлов тяжелее порога. " +
                    "Поднимите min_size_mb, чтобы список стал короче]")
        }
        if (truncated) {
            append("\n[Обход остановлен на $collectLimit файлах: в памяти слишком много " +
                    "крупных файлов. Поднимите min_size_mb для точной выборки]")
        }
    }
}

internal fun ToolDispatcher.findJunkFilesImpl(): String {
    val root = Environment.getExternalStorageDirectory()
    val junkFiles = mutableListOf<File>()
    val emptyDirs = mutableListOf<File>()
    var totalJunkBytes = 0L

    val scanFolders = listOf(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
        File(root, "Telegram"),
        File(root, "WhatsApp")
    ).filter { it.exists() && it.isDirectory }

    for (dir in scanFolders) {
        try {
            dir.walkTopDown().maxDepth(4).forEach { f ->
                if (f.isFile) {
                    val ext = f.extension.lowercase()
                    if (ext in junkExtensions || f.name.startsWith(".tmp") || f.name.endsWith(".tmp")) {
                        junkFiles.add(f)
                        totalJunkBytes += f.length()
                    }
                } else if (f.isDirectory && f != dir) {
                    val contents = f.list()
                    if (contents != null && contents.isEmpty()) {
                        emptyDirs.add(f)
                    }
                }
            }
        } catch (e: Exception) {
            Log.d("StorageTools", "Ошибка анализа структуры каталогов", e)
        }
    }

    // Только отчёт: дубли вида Download/Download, Documents/Documents и т.п.
    // Ничего не удаляем и не перемещаем — решение за пользователем.
    val duplicates = findDuplicateDirs(scanFolders)

    if (junkFiles.isEmpty() && emptyDirs.isEmpty() && duplicates.isEmpty()) {
        return "Мусорные файлы (.tmp, .log, .crdownload), пустые папки и дубли вида Download/Download не обнаружены. Система чиста."
    }

    return buildString {
        append("Обнаружено мусорных данных:\n")
        append("• Временных файлов: ${junkFiles.size} (${formatFileSize(totalJunkBytes)})\n")
        append("• Пустых папок: ${emptyDirs.size}\n")
        append("• Подозрений на дубли (X/X): ${duplicates.size}\n\n")
        if (junkFiles.isNotEmpty()) {
            append("Файлы для возможной очистки (первые 20):\n")
            junkFiles.take(20).forEach {
                append("  • ${it.absolutePath} (${formatFileSize(it.length())})\n")
            }
        }
        if (emptyDirs.isNotEmpty()) {
            append("\nПустые папки:\n")
            emptyDirs.take(10).forEach {
                append("  • ${it.absolutePath}/\n")
            }
        }
        if (duplicates.isNotEmpty()) {
            append("\nВозможные дубли папок (только для просмотра, ничего не удалено):\n")
            duplicates.take(10).forEach {
                append("  • ${it.absolutePath}/\n")
            }
        }
    }
}

/**
 * Read-only поиск дублей вида X/X (Download/Download, Documents/Documents):
 * папка, внутри которой есть подпапка с тем же именем (регистр игнорируется).
 * Ничего не трогает, только возвращает кандидатов абсолютными путями.
 */
internal fun ToolDispatcher.findDuplicateDirsImpl(scanRoots: List<File>? = null): List<File> {
    val root = Environment.getExternalStorageDirectory()
    val roots = scanRoots ?: listOf(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
        root
    ).filter { it.exists() && it.isDirectory }

    val result = mutableListOf<File>()
    for (base in roots) {
        try {
            base.walkTopDown().maxDepth(3).forEach { dir ->
                if (!dir.isDirectory) return@forEach
                val child = File(dir, dir.name)
                val childCi = dir.listFiles()?.firstOrNull {
                    it.isDirectory && it.name.equals(dir.name, ignoreCase = true)
                }
                if (childCi != null && (child.exists() || childCi.exists())) {
                    result.add(childCi.canonicalFile)
                }
            }
        } catch (e: Exception) {
            Log.d("StorageTools", "Ошибка сканирования кандидатов на очистку", e)
        }
    }
    return result.distinctBy { it.canonicalPath }
}


/**
 * suspend + Dispatchers.IO не для красоты: объекты реально переносятся по
 * диску, а вызывается это из MainViewModel на главном потоке. Без переключения
 * интерфейс замер бы на большом списке.
 */
internal suspend fun ToolDispatcher.deleteSelectedFilesImpl(paths: List<String>): String {
    return withContext(Dispatchers.IO) {
        if (paths.isEmpty()) return@withContext "Ничего не отмечено, удалять нечего."

        val root = try {
            Environment.getExternalStorageDirectory().canonicalPath
        } catch (e: Exception) {
            ""
        }

        val targets = mutableListOf<File>()
        val rejected = mutableListOf<String>()

        for (raw in paths) {
            val file = try {
                resolvePath(raw)
            } catch (e: Exception) {
                rejected.add(raw)
                continue
            }
            val canonical = try {
                file.canonicalPath
            } catch (e: Exception) {
                rejected.add(raw)
                continue
            }
            // Корень, папки и саму корзину не трогаем: список приходит
            // только из файлов, но защита от подмены лишней не бывает
            if (canonical == root || file.isDirectory || TrashStore.isTrashPath(file)) {
                rejected.add(file.name)
                continue
            }
            if (!file.exists()) continue
            targets.add(file)
        }

        if (targets.isEmpty()) {
            return@withContext buildString {
                append("Удалено файлов: 0 из ${paths.size}.\n")
                if (rejected.isNotEmpty()) {
                    append("Не удалось удалить (${rejected.size}): ${rejected.take(10).joinToString(", ")}\n")
                }
                append("Папки не удалялись, поэтому пустые каталоги могли остаться.")
            }
        }

        val result = TrashStore.moveToTrash(targets)
        val entry = result.entry
        val failed = result.failedNames + rejected

        buildString {
            append("Удалено файлов: ${result.movedNames.size} из ${paths.size}.\n")
            if (entry != null) {
                append(TrashStore.markerLine(entry.id)).append("\n")
                result.movedNames.take(20).forEach { append("  • $it\n") }
            }
            if (failed.isNotEmpty()) {
                append("Не удалось удалить (${failed.size}): ${failed.take(10).joinToString(", ")}\n")
            }
            append("Папки не удалялись, поэтому пустые каталоги могли остаться.")
            if (entry != null) {
                append("\nФайлы в корзине, данные не потеряны: вернуть можно кнопкой «Отменить».")
            }
        }
    }
}


internal data class PathStats(val fileCount: Int, val totalBytes: Long, val truncated: Boolean)

/** Обход дерева с ограничением, чтобы превью не подвисало на гигантских папках. */
internal fun ToolDispatcher.collectStats(root: File, maxEntries: Int = 4000): PathStats {
    var count = 0
    var bytes = 0L
    var truncated = false
    val stack = ArrayDeque<File>()
    stack.addLast(root)

    while (stack.isNotEmpty()) {
        val directory = stack.removeLast()
        val children = directory.listFiles() ?: continue
        for (child in children) {
            if (child.isDirectory) {
                stack.addLast(child)
            } else {
                count++
                bytes += child.length()
                if (count >= maxEntries) {
                    truncated = true
                    break
                }
            }
        }
        if (truncated) break
    }
    return PathStats(count, bytes, truncated)
}
