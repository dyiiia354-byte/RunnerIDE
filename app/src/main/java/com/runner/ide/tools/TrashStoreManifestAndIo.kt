package com.runner.ide.tools

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal const val TRASH_MANIFEST = "manifest.json"
internal const val TRASH_ITEMS_DIR = "items"

internal fun newTrashEntryId(): String {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    // Случайный хвост нужен против совпадения в одну секунду: две операции
    // подряд дали бы одинаковый id, и вторая запись затёрла бы первую.
    val suffix = UUID.randomUUID().toString().substring(0, 6)
    return "$stamp-$suffix"
}

/**
 * Сначала rename (быстро и атомарно в пределах тома), иначе копирование.
 *
 * Важно: при сбое этапа копирования чистим неполный [destination], но если
 * копия уже полностью записана, а удаление [source] провалилось/упало на
 * середине каталога — полную копию [destination] НЕ удаляем, чтобы не
 * уничтожить единственную целую версию данных.
 */
internal fun moveTrashFile(source: File, destination: File): Boolean {
    if (source.renameTo(destination)) return true

    val copied = try {
        if (source.isDirectory) {
            copyTrashDirectory(source, destination)
        } else {
            destination.parentFile?.mkdirs()
            source.inputStream().use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
            true
        }
    } catch (_: Exception) {
        false
    }
    if (!copied) {
        destination.deleteRecursively()
        return false
    }

    val deleted = try {
        if (source.isDirectory) source.deleteRecursively() else source.delete()
    } catch (_: Exception) {
        false
    }
    if (!deleted) {
        // Для одиночного файла, если исходник полностью цел, можно безопасно убрать дубль.
        // Для каталога deleteRecursively() мог успеть удалить часть файлов — копию сохраняем!
        if (!source.isDirectory && source.exists()) {
            destination.delete()
        }
        return false
    }
    return true
}

internal fun copyTrashDirectory(source: File, destination: File): Boolean {
    if (!destination.mkdirs() && !destination.isDirectory) return false
    val children = source.listFiles() ?: return false
    for (child in children) {
        val target = File(destination, child.name)
        if (child.isDirectory) {
            if (!copyTrashDirectory(child, target)) return false
        } else {
            target.parentFile?.mkdirs()
            child.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }
    return true
}

/**
 * Свободное имя рядом с занятым. Суффикс латиницей: файл попадает в общую
 * память, а по ней потом ходит `run_shell_command`.
 */
internal fun nonConflictingTrashTarget(target: File): File {
    val parent = target.parentFile ?: return target
    val name = target.name
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val extension = if (dot > 0) name.substring(dot) else ""

    var counter = 1
    var candidate = File(parent, "${base}_restored$extension")
    while (candidate.exists()) {
        candidate = File(parent, "${base}_restored_$counter$extension")
        counter++
    }
    return candidate
}

internal fun trashSizeOf(file: File): Long = when {
    file.isFile -> file.length()
    file.isDirectory -> file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    else -> 0L
}

internal fun trashFileCountOf(file: File): Int = when {
    file.isFile -> 1
    file.isDirectory -> file.walkTopDown().count { it.isFile }
    else -> 0
}

private fun JSONObject.optStringSafe(key: String, fallback: String = ""): String =
    (opt(key) as? String) ?: fallback

internal fun readTrashManifestResult(rootDir: File): TrashStore.ManifestRead {
    val file = File(rootDir, TRASH_MANIFEST)
    if (!file.exists()) return TrashStore.ManifestRead.Ok(mutableListOf())
    return try {
        val array = JSONArray(file.readText())
        val entries = (0 until array.length()).mapNotNull entryLoop@{ index ->
            val obj = array.optJSONObject(index) ?: return@entryLoop null
            val id = obj.optStringSafe("id").trim()
            if (id.isEmpty()) return@entryLoop null

            val rawItems = obj.optJSONArray("items") ?: JSONArray()
            val items = (0 until rawItems.length()).mapNotNull itemLoop@{ itemIndex ->
                val itemObj = rawItems.optJSONObject(itemIndex) ?: return@itemLoop null
                val originalPath = itemObj.optStringSafe("originalPath").trim()
                if (originalPath.isEmpty()) return@itemLoop null

                // currentPath появился, когда журнал научился хранить ещё и
                // перемещения. Старые записи (и сборки, где поле называлось
                // payloadPath) читаем по прежнему виду, чтобы уже лежащая
                // корзина не осиротела после обновления.
                val legacyPayload = itemObj.optStringSafe("payloadPath").trim()
                val stored = itemObj.optBoolean("storedInTrash", legacyPayload.isNotEmpty())
                val currentPath = itemObj.optStringSafe("currentPath").trim().ifEmpty {
                    if (legacyPayload.isEmpty()) "" else File(rootDir, legacyPayload).absolutePath
                }
                if (currentPath.isEmpty()) return@itemLoop null

                TrashStore.TrashItem(
                    originalPath = originalPath,
                    name = itemObj.optStringSafe("name", File(originalPath).name),
                    isDirectory = itemObj.optBoolean("isDirectory", false),
                    sizeBytes = itemObj.optLong("sizeBytes", 0L),
                    fileCount = itemObj.optInt("fileCount", 1),
                    currentPath = currentPath,
                    storedInTrash = stored,
                    postOpSizeBytes = itemObj.optLong("postOpSizeBytes", -1L),
                    postOpLastModified = itemObj.optLong("postOpLastModified", 0L)
                )
            }
            if (items.isEmpty()) return@entryLoop null

            TrashStore.TrashEntry(
                id = id,
                // Раньше метка времени называлась deletedAt: запись тогда
                // описывала только удаление.
                at = obj.optLong("at", obj.optLong("deletedAt", 0L)),
                items = items,
                totalBytes = obj.optLong("totalBytes", 0L),
                // Поле появилось вместе с перезаписью. Старые записи его
                // не имеют — вид у них и так выводится из расположения.
                declaredKind = when (obj.optStringSafe("op").lowercase()) {
                    "delete" -> TrashStore.EntryKind.DELETE
                    "move" -> TrashStore.EntryKind.MOVE
                    "overwrite" -> TrashStore.EntryKind.OVERWRITE
                    "create" -> TrashStore.EntryKind.CREATE
                    else -> null
                },
                groupId = obj.optStringSafe("groupId").trim().ifEmpty { null },
                turnId = obj.optStringSafe("turnId").trim().ifEmpty { null }
            )
        }.toMutableList()
        TrashStore.ManifestRead.Ok(entries)
    } catch (_: Exception) {
        // При ошибке чтения/разбора существующего manifest.json НЕ возвращаем
        // пустой список под видом «корзина пуста», чтобы мутирующие методы
        // не затёрли журнал с предыдущими записями.
        TrashStore.ManifestRead.ReadError
    }
}

internal fun writeTrashManifest(rootDir: File, entries: List<TrashStore.TrashEntry>): Boolean {
    if (!rootDir.exists() && !rootDir.mkdirs()) return false

    val array = JSONArray()
    entries.forEach { entry ->
        val items = JSONArray()
        entry.items.forEach { item ->
            items.put(
                JSONObject().apply {
                    put("originalPath", item.originalPath)
                    put("name", item.name)
                    put("isDirectory", item.isDirectory)
                    put("sizeBytes", item.sizeBytes)
                    put("fileCount", item.fileCount)
                    put("currentPath", item.currentPath)
                    put("storedInTrash", item.storedInTrash)
                    if (item.postOpSizeBytes >= 0L) put("postOpSizeBytes", item.postOpSizeBytes)
                    if (item.postOpLastModified > 0L) put("postOpLastModified", item.postOpLastModified)
                }
            )
        }
        array.put(
            JSONObject().apply {
                put("id", entry.id)
                put("at", entry.at)
                put("totalBytes", entry.totalBytes)
                entry.declaredKind?.let { put("op", it.name.lowercase()) }
                entry.groupId?.let { put("groupId", it) }
                entry.turnId?.let { put("turnId", it) }
                put("items", items)
            }
        )
    }

    // Пишем через временный файл и переносим его атомарно: обрыв записи
    // не должен оставить журнал в состоянии, из которого нельзя прочитать
    // корзину. Раньше target сначала удалялся, и сбой rename оставлял
    // корзину без манифеста.
    return try {
        val tmp = File(rootDir, "$TRASH_MANIFEST.tmp")
        tmp.writeText(array.toString())
        val target = File(rootDir, TRASH_MANIFEST)
        try {
            java.nio.file.Files.move(
                tmp.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: Exception) {
            // ATOMIC_MOVE поддерживается не всеми файловыми системами.
            java.nio.file.Files.move(
                tmp.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        }
        true
    } catch (_: Exception) {
        false
    }
}
