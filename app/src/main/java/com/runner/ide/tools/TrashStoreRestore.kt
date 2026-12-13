package com.runner.ide.tools

import java.io.File

internal fun detectTrashConflictsForEntries(
    entries: List<TrashStore.TrashEntry>
): List<TrashStore.RollbackConflict> {
    if (entries.isEmpty()) return emptyList()
    val conflicts = mutableListOf<TrashStore.RollbackConflict>()
    val seenPaths = mutableSetOf<String>()
    // Записи идут от новых к старым: для одного пути проверяем самое свежее
    // пост-операционное состояние агента (первое в списке).
    entries.forEach { entry ->
        entry.items.forEach { item ->
            val checkPath = when (entry.kind) {
                TrashStore.EntryKind.OVERWRITE, TrashStore.EntryKind.DELETE -> item.originalPath
                TrashStore.EntryKind.CREATE, TrashStore.EntryKind.MOVE -> item.currentPath
            }
            if (!seenPaths.add(checkPath)) return@forEach
            val file = File(checkPath)
            when (entry.kind) {
                TrashStore.EntryKind.OVERWRITE -> {
                    if (item.postOpSizeBytes >= 0L && item.postOpLastModified > 0L) {
                        when {
                            !file.exists() -> conflicts += TrashStore.RollbackConflict(
                                entryId = entry.id,
                                path = checkPath,
                                name = item.name,
                                kind = entry.kind,
                                reason = "файл удалён вручную после правки агента"
                            )
                            file.length() != item.postOpSizeBytes || file.lastModified() != item.postOpLastModified ->
                                conflicts += TrashStore.RollbackConflict(
                                    entryId = entry.id,
                                    path = checkPath,
                                    name = item.name,
                                    kind = entry.kind,
                                    reason = "файл изменён вручную после правки агента"
                                )
                        }
                    }
                }
                TrashStore.EntryKind.CREATE -> {
                    if (!item.isDirectory && item.postOpSizeBytes >= 0L && item.postOpLastModified > 0L) {
                        if (file.exists() &&
                            (file.length() != item.postOpSizeBytes || file.lastModified() != item.postOpLastModified)
                        ) {
                            conflicts += TrashStore.RollbackConflict(
                                entryId = entry.id,
                                path = checkPath,
                                name = item.name,
                                kind = entry.kind,
                                reason = "созданный файл изменён вручную после хода агента"
                            )
                        }
                    }
                }
                TrashStore.EntryKind.MOVE -> {
                    if (!item.isDirectory && item.postOpSizeBytes >= 0L && item.postOpLastModified > 0L) {
                        if (file.exists() &&
                            (file.length() != item.postOpSizeBytes || file.lastModified() != item.postOpLastModified)
                        ) {
                            conflicts += TrashStore.RollbackConflict(
                                entryId = entry.id,
                                path = checkPath,
                                name = item.name,
                                kind = entry.kind,
                                reason = "перемещённый файл изменён вручную после хода агента"
                            )
                        }
                    }
                }
                TrashStore.EntryKind.DELETE -> {
                    if (file.exists()) {
                        conflicts += TrashStore.RollbackConflict(
                            entryId = entry.id,
                            path = checkPath,
                            name = item.name,
                            kind = entry.kind,
                            reason = "на месте удалённого файла уже создан новый файл"
                        )
                    }
                }
            }
        }
    }
    return conflicts
}

internal fun restoreTrashEntry(entryId: String): TrashStore.RestoreOutcome {
    val rootDir = TrashStore.root()
    val manifest = when (val read = readTrashManifestResult(rootDir)) {
        is TrashStore.ManifestRead.Ok -> read.entries
        TrashStore.ManifestRead.ReadError -> return TrashStore.RestoreOutcome(0, 0, emptyList())
    }
    val entry = manifest.firstOrNull { it.id == entryId }
        ?: return TrashStore.RestoreOutcome(0, 0, emptyList())

    // Перезапись откатывается не переносом, а записью: файл никуда
    // не исчезал, на его месте — новый текст, и «вернуть» здесь значит
    // положить прежнюю версию обратно поверх текущей.
    if (entry.kind == TrashStore.EntryKind.OVERWRITE) {
        return restoreOverwriteEntry(rootDir, manifest, entry)
    }
    if (entry.kind == TrashStore.EntryKind.CREATE) {
        return restoreCreateEntry(rootDir, manifest, entry)
    }

    var restored = 0
    var failed = 0
    val renamedTo = mutableListOf<String>()
    val leftovers = mutableListOf<TrashStore.TrashItem>()

    entry.items.forEach { item ->
        val current = File(item.currentPath)
        if (!current.exists()) {
            failed++
            return@forEach
        }

        val original = File(item.originalPath)
        original.parentFile?.mkdirs()

        // Место могло быть занято, пока объект лежал в корзине или стоял
        // на новом месте: молча перезаписывать чужой файл нельзя, поэтому
        // даём новое имя.
        val target = if (original.exists()) nonConflictingTrashTarget(original) else original
        if (target != original) renamedTo += target.absolutePath

        if (moveTrashFile(current, target)) {
            restored++
        } else {
            failed++
            leftovers += item
        }
    }

    // Запись убираем только когда в ней ничего не осталось; иначе она
    // продолжает висеть в журнале, и объект всё ещё можно вернуть.
    val rest = manifest.mapNotNull { candidate ->
        when {
            candidate.id != entryId -> candidate
            leftovers.isEmpty() -> null
            else -> candidate.copy(
                items = leftovers,
                totalBytes = leftovers.filter { it.storedInTrash }.sumOf { it.sizeBytes }
            )
        }
    }
    if (leftovers.isEmpty()) {
        File(File(rootDir, TRASH_ITEMS_DIR), entryId).deleteRecursively()
    }
    writeTrashManifest(rootDir, rest)

    return TrashStore.RestoreOutcome(restored, failed, renamedTo)
}

/**
 * Откат перезаписи: прежнее содержимое пишется обратно поверх текущего.
 *
 * Имя файла не меняется и `_restored` не добавляется: откат перезаписи —
 * это возврат версии, а не возврат объекта, место которого могли занять.
 */
private fun restoreOverwriteEntry(
    rootDir: File,
    manifest: MutableList<TrashStore.TrashEntry>,
    entry: TrashStore.TrashEntry
): TrashStore.RestoreOutcome {
    var restored = 0
    var failed = 0
    val leftovers = mutableListOf<TrashStore.TrashItem>()

    entry.items.forEach { item ->
        val stored = File(item.currentPath)
        val target = File(item.originalPath)
        val ok = try {
            if (!stored.exists()) {
                false
            } else {
                target.parentFile?.mkdirs()
                stored.inputStream().use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                true
            }
        } catch (_: Exception) {
            false
        }
        if (ok) restored++ else {
            failed++
            leftovers += item
        }
    }

    // Запись убираем только когда всё вернулось; иначе остаток остаётся
    // в журнале и доступен повторным нажатием.
    val rest = manifest.mapNotNull { candidate ->
        when {
            candidate.id != entry.id -> candidate
            leftovers.isEmpty() -> null
            else -> candidate.copy(
                items = leftovers,
                totalBytes = leftovers.sumOf { it.sizeBytes }
            )
        }
    }
    if (leftovers.isEmpty()) {
        File(File(rootDir, TRASH_ITEMS_DIR), entry.id).deleteRecursively()
    }
    writeTrashManifest(rootDir, rest)

    return TrashStore.RestoreOutcome(restored, failed, emptyList())
}

/**
 * Откат создания: удаляет созданный в рамках задачи файл или папку.
 */
private fun restoreCreateEntry(
    rootDir: File,
    manifest: MutableList<TrashStore.TrashEntry>,
    entry: TrashStore.TrashEntry
): TrashStore.RestoreOutcome {
    var restored = 0
    var failed = 0
    val leftovers = mutableListOf<TrashStore.TrashItem>()

    entry.items.forEach { item ->
        val target = File(item.currentPath)
        val ok = try {
            when {
                TrashStore.isTrashPath(target) -> false
                !target.exists() -> true
                target.isDirectory -> target.deleteRecursively()
                else -> target.delete()
            }
        } catch (_: Exception) {
            false
        }
        if (ok) restored++ else {
            failed++
            leftovers += item
        }
    }

    val rest = manifest.mapNotNull { candidate ->
        when {
            candidate.id != entry.id -> candidate
            leftovers.isEmpty() -> null
            else -> candidate.copy(items = leftovers, totalBytes = 0L)
        }
    }
    writeTrashManifest(rootDir, rest)

    return TrashStore.RestoreOutcome(restored, failed, emptyList())
}

internal fun purgeExpiredTrashEntries(retentionDays: Int): Int {
    TrashStore.sweepOrphans()
    if (retentionDays <= 0) return 0

    val rootDir = TrashStore.root()
    val manifest = when (val read = readTrashManifestResult(rootDir)) {
        is TrashStore.ManifestRead.Ok -> read.entries
        TrashStore.ManifestRead.ReadError -> return 0
    }
    val cutoff = System.currentTimeMillis() - retentionDays * 24L * 60L * 60L * 1000L
    val expired = manifest.filter { it.at in 1L until cutoff }
    if (expired.isEmpty()) return 0

    expired.forEach { entry ->
        entry.items
            .filter { it.storedInTrash }
            .forEach { item -> File(item.currentPath).deleteRecursively() }
        File(File(rootDir, TRASH_ITEMS_DIR), entry.id).deleteRecursively()
    }
    val expiredIds = expired.map { it.id }.toSet()
    writeTrashManifest(rootDir, manifest.filterNot { it.id in expiredIds })
    return expired.size
}

internal fun sweepTrashOrphans(): Int {
    val rootDir = TrashStore.root()
    val manifest = when (val read = readTrashManifestResult(rootDir)) {
        is TrashStore.ManifestRead.Ok -> read.entries
        TrashStore.ManifestRead.ReadError -> return 0
    }
    val itemsDir = File(rootDir, TRASH_ITEMS_DIR)
    val dirs = itemsDir.listFiles()?.filter { it.isDirectory } ?: return 0
    val known = manifest.map { it.id }.toSet()
    var removed = 0
    dirs.forEach { dir ->
        if (dir.name in known) return@forEach
        val leftovers = dir.walkTopDown().count { it.isFile }
        if (leftovers == 0) {
            dir.deleteRecursively()
            removed++
        }
    }
    return removed
}
