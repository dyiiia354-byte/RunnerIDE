package com.runner.ide.tools

import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Корзина: обратимая история файловых операций агента.
 *
 * Зачем это нужно. Агент умеет удалять и перемещать файлы, а модель ошибается.
 * Пока операции были безвозвратными, единственной защитой оставался диалог
 * подтверждения — то есть пользователь был зажат между «терпеть шторку на каждое
 * действие» и «снять её и рискнуть». Корзина убирает эту вилку: ошибку можно
 * откатить, поэтому подтверждения разрешено ослаблять.
 *
 * Запись описывает ОДНУ операцию и может быть трёх видов:
 *
 * - **Удаление.** Объекты физически лежат внутри корзины
 *   (`items/<id>/<слот>/<имя>`), `storedInTrash = true`. Они занимают место,
 *   и именно они удаляются безвозвратно при очистке.
 * - **Перемещение.** Объекты стоят на новых местах, корзина их не занимает
 *   (`storedInTrash = false`). Запись хранит только пару «откуда → куда»,
 *   чтобы перемещение можно было откатить.
 * - **Перезапись.** Прежняя версия файла лежит в корзине (занимает место),
 *   а сам файл никуда не исчезал — на его месте уже новый текст. Откат
 *   записывает прежнее содержимое обратно, а не переносит файл.
 *   У перезаписи есть явное поле `op` в журнале: вывести вид из расположения
 *   объектов здесь нельзя — содержимое лежит и в корзине, и на месте файла.
 *
 * Удаление и перемещение вид записи не хранят: он выводится из расположения
 * объектов. Так не бывает расхождения между флагом и фактическим положением файла.
 *
 * Раскладка на диске:
 *
 * ```
 * /storage/emulated/0/.runner-trash/
 *   manifest.json              — журнал операций
 *   items/<id>/<слот>/<имя>    — объекты удалённого
 * ```
 *
 * Каталог начинается с точки, поэтому не мозолит глаза в галерее и файловых
 * менеджерах. Аналитические тулы его пропускают (см. `findLargestFiles`,
 * `searchFiles`) — иначе удалённое всплывало бы в «самых тяжёлых файлах».
 */
object TrashStore {

    const val DIR_NAME = ".runner-trash"
    private const val MANIFEST = "manifest.json"
    private const val ITEMS_DIR = "items"

    /** Маркер в выводе инструмента: по нему UI находит, что можно откатить. */
    const val ID_PREFIX = "trash_id:"

    /** Маркер «эту запись уже откатили»: кнопка отмены больше не показывается. */
    const val RESTORED_PREFIX = "trash_restored:"

    /**
     * Файлы больше этого размера при перезаписи не версионируются: копия
     * стоила бы столько же места, сколько сам файл, а такой обмен скрытым
     * образом удваивал бы занятое место. Ограничение честно проговаривается
     * в выводе инструмента и в диалоге подтверждения.
     */
    const val OVERWRITE_BACKUP_LIMIT_BYTES: Long = 25L * 1024 * 1024

    /** Разбор маркера: id и, для перемещений и перезаписей, признак вида операции. */
    private val MARKER_REGEX = Regex("""(?m)^trash_id:\s*([A-Za-z0-9\-]+)(?:\s+kind=(\w+))?\s*$""")

    private const val KIND_MOVE = "move"
    private const val KIND_OVERWRITE = "overwrite"
    private const val KIND_CREATE = "create"

    /** Подмена корня корзины для JVM unit-тестов (в продакшене всегда null). */
    @Volatile
    internal var rootOverrideForTest: File? = null

    /** Идентификатор активной группы операций (чекпоинт задачи AI). */
    @Volatile
    private var activeGroupId: String? = null

    /** Идентификатор активного хода агента (turnId) для отката одного шага/хода. */
    @Volatile
    private var activeTurnId: String? = null

    /** Вид записи: удаление (объект в корзине), перемещение, перезапись или создание нового файла/папки. */
    enum class EntryKind { DELETE, MOVE, OVERWRITE, CREATE }

    /**
     * Объект операции.
     *
     * [originalPath] — откуда объект взялся и куда его вернёт отмена.
     * [currentPath] — где он находится сейчас.
     * [storedInTrash] — лежит ли он внутри корзины, то есть занимает ли место.
     */
    data class TrashItem(
        val originalPath: String,
        val name: String,
        val isDirectory: Boolean,
        val sizeBytes: Long,
        val fileCount: Int,
        val currentPath: String,
        val storedInTrash: Boolean,
        /** Размер файла сразу после хода агента (для проверки ручных правок перед откатом). */
        val postOpSizeBytes: Long = -1L,
        /** Время последней модификации файла сразу после хода агента. */
        val postOpLastModified: Long = 0L
    )

    data class TrashEntry(
        val id: String,
        val at: Long,
        val items: List<TrashItem>,
        /** Занятые корзиной байты. У перемещений — ноль: объекты стоят на новых местах. */
        val totalBytes: Long,
        /**
         * Явно объявленный вид записи. null — вид выводится из расположения
         * объектов (старые записи журнала и записи об удалении/перемещении).
         * Перезапись так вывести нельзя: прежняя версия лежит в корзине
         * (`storedInTrash = true`), но файл на месте, и откат у неё другой.
         */
        val declaredKind: EntryKind? = null,
        /** Идентификатор группы операций (чекпоинта AI-задачи), в рамках которой создана запись. */
        val groupId: String? = null,
        /** Идентификатор хода агента (turnId), в рамках которого выполнена операция. */
        val turnId: String? = null
    ) {
        /** Алиас [groupId] для совместимости с терминологией задач. */
        val taskId: String? get() = groupId

        val fileCount: Int get() = items.sumOf { it.fileCount }

        /** Удаление, если хотя бы один объект реально лежит в корзине. */
        val kind: EntryKind
            get() = declaredKind
                ?: if (items.any { it.storedInTrash }) EntryKind.DELETE else EntryKind.MOVE

        val isMove: Boolean get() = kind == EntryKind.MOVE
        val isOverwrite: Boolean get() = kind == EntryKind.OVERWRITE
        val isCreate: Boolean get() = kind == EntryKind.CREATE
    }

    data class TrashResult(
        val entry: TrashEntry?,
        val movedNames: List<String>,
        val failedNames: List<String>
    )

    data class RestoreOutcome(
        val restored: Int,
        val failed: Int,
        /** Объекты, которым при возврате пришлось дать новое имя (место было занято). */
        val renamedTo: List<String>
    )

    /** Конфликт актуальности перед откатом: пользователь правил файл вручную после хода агента. */
    data class RollbackConflict(
        val entryId: String,
        val path: String,
        val name: String,
        val kind: EntryKind,
        val reason: String
    )

    /** Ссылка на запись, которую можно откатить, из вывода инструмента. */
    data class UndoRef(val entryId: String, val kind: EntryKind) {
        val isMove: Boolean get() = kind == EntryKind.MOVE
        val isOverwrite: Boolean get() = kind == EntryKind.OVERWRITE
        val isCreate: Boolean get() = kind == EntryKind.CREATE
    }

    internal sealed interface ManifestRead {
        data class Ok(val entries: MutableList<TrashEntry>) : ManifestRead
        data object ReadError : ManifestRead
    }

    /** Корень корзины. Всегда внутри общей памяти, иначе файловые тулы до него не дойдут. */
    fun root(): File = rootOverrideForTest ?: File(Environment.getExternalStorageDirectory(), DIR_NAME)

    /** Путь ведёт внутрь корзины? Нужно, чтобы не трогать файлы самой корзины. */
    fun isTrashPath(file: File): Boolean {
        val rootPath = try {
            root().canonicalPath
        } catch (_: Exception) {
            root().absolutePath
        }
        val path = try {
            file.canonicalPath
        } catch (_: Exception) {
            file.absolutePath
        }
        return path == rootPath || path.startsWith("$rootPath${File.separator}") || path.startsWith("$rootPath/")
    }

    // --- Группировка операций (чекпоинт задачи) ---

    /** Открывает группу операций: все последующие записи в корзину получат [groupId] и [turnId]. */
    @Synchronized
    fun beginGroup(groupId: String, turnId: String? = null) {
        activeGroupId = groupId.trim().ifEmpty { null }
        activeTurnId = turnId?.trim()?.ifEmpty { null }
    }

    /** Закрывает активную группу операций (если [groupId] задан — закрывает только при совпадении). */
    @Synchronized
    fun endGroup(groupId: String? = null) {
        if (groupId == null || activeGroupId == groupId) {
            activeGroupId = null
            activeTurnId = null
        }
    }

    /** Текущий идентификатор активной группы операций, либо null. */
    fun currentGroupId(): String? = activeGroupId

    /** Текущий идентификатор активного хода агента, либо null. */
    fun currentTurnId(): String? = activeTurnId

    // --- Чтение состояния ---

    /** Записи журнала, новые сверху. */
    @Synchronized
    fun list(): List<TrashEntry> = when (val res = readManifestResult()) {
        is ManifestRead.Ok -> res.entries.sortedByDescending { it.at }
        ManifestRead.ReadError -> emptyList()
    }

    /** Записи конкретной группы (чекпоинта), от новых к старым для корректного обратного отката. */
    @Synchronized
    fun listByGroup(groupId: String): List<TrashEntry> {
        if (groupId.isBlank()) return emptyList()
        return when (val res = readManifestResult()) {
            is ManifestRead.Ok -> res.entries.filter { it.groupId == groupId }
            ManifestRead.ReadError -> emptyList()
        }
    }

    /** Записи конкретного хода агента (turnId), от новых к старым для обратного отката. */
    @Synchronized
    fun listByTurn(turnId: String): List<TrashEntry> {
        if (turnId.isBlank()) return emptyList()
        return when (val res = readManifestResult()) {
            is ManifestRead.Ok -> res.entries.filter { it.turnId == turnId }
            ManifestRead.ReadError -> emptyList()
        }
    }

    /** Сколько места занимает корзина. Записи о перемещениях не считаются. */
    @Synchronized
    fun totalBytes(): Long = when (val res = readManifestResult()) {
        is ManifestRead.Ok -> res.entries.sumOf { it.totalBytes }
        ManifestRead.ReadError -> 0L
    }

    // --- Запись операций ---

    /**
     * Переносит объекты в корзину одной записью (удаление).
     *
     * Частичный успех допускается и честно возвращается в [TrashResult]: если
     * объект занят другим приложением, остальные всё равно попадут в корзину,
     * а пользователь увидит, что именно не удалось.
     */
    @Synchronized
    fun moveToTrash(files: List<File>): TrashResult {
        val failed = mutableListOf<String>()
        val candidates = mutableListOf<File>()
        files.forEach { file ->
            when {
                !file.exists() -> failed += file.name
                isTrashPath(file) -> failed += file.name
                else -> candidates += file
            }
        }
        if (candidates.isEmpty()) {
            return TrashResult(null, emptyList(), failed)
        }

        // Проверяем читаемость журнала ДО переноса файлов: если manifest.json
        // временно недоступен или повреждён, не перезаписываем его пустым списком.
        val manifest = when (val read = readManifestResult()) {
            is ManifestRead.Ok -> read.entries
            ManifestRead.ReadError ->
                return TrashResult(null, emptyList(), failed + candidates.map { it.name })
        }

        val id = newEntryId()
        val entryRoot = File(File(root(), ITEMS_DIR), id)
        if (!entryRoot.mkdirs() && !entryRoot.isDirectory) {
            return TrashResult(null, emptyList(), failed + candidates.map { it.name })
        }

        val items = mutableListOf<TrashItem>()
        val moved = mutableListOf<String>()

        candidates.forEachIndexed { index, source ->
            val slot = File(entryRoot, index.toString())
            if (!slot.mkdirs() && !slot.isDirectory) {
                failed += source.name
                return@forEachIndexed
            }

            val destination = File(slot, source.name)
            if (!moveFile(source, destination)) {
                // Удаляем слот только если копия там не единственная уцелевшая версия:
                // если исходник исчез или оказался частично удалён, резерв оставляем.
                if (source.exists() && (!source.isDirectory || !destination.exists())) {
                    slot.deleteRecursively()
                }
                failed += source.name
                return@forEachIndexed
            }

            items += TrashItem(
                originalPath = source.absolutePath,
                name = source.name,
                isDirectory = destination.isDirectory,
                sizeBytes = sizeOf(destination),
                fileCount = fileCountOf(destination),
                currentPath = destination.absolutePath,
                storedInTrash = true
            )
            moved += source.name
        }

        if (items.isEmpty()) {
            if (entryRoot.walkTopDown().none { it.isFile }) {
                entryRoot.deleteRecursively()
            }
            return TrashResult(null, emptyList(), failed)
        }

        val entry = TrashEntry(
            id = id,
            at = System.currentTimeMillis(),
            items = items,
            totalBytes = items.sumOf { it.sizeBytes },
            groupId = activeGroupId,
            turnId = activeTurnId
        )

        manifest.add(0, entry)
        if (!writeManifest(manifest)) {
            // Журнал не записался — пробуем вернуть объекты на исходные места.
            // Удаляем каталог items/<id> ТОЛЬКО если каждый объект действительно
            // вернулся обратно: иначе удалили бы единственную копию файла.
            var allRolledBack = true
            entry.items.forEach { item ->
                val payload = File(item.currentPath)
                if (payload.exists()) {
                    if (!moveFile(payload, File(item.originalPath))) {
                        allRolledBack = false
                    }
                }
            }
            if (allRolledBack) {
                entryRoot.deleteRecursively()
            }
            return TrashResult(null, emptyList(), failed + candidates.map { it.name })
        }

        return TrashResult(entry, moved, failed)
    }

    /**
     * Записывает уже выполненные перемещения, чтобы их можно было откатить.
     *
     * Диск не трогает: файлы уже на новых местах, здесь только журнал.
     * Поэтому при неудачной записи терять нечего — объекты остаются там, куда
     * их положили, и метод просто возвращает null.
     *
     * [pairs] — пары «исходное расположение → новое расположение».
     */
    @Synchronized
    fun recordMove(pairs: List<Pair<File, File>>): TrashEntry? {
        // Пишем только то, что действительно уехало: если перемещение не удалось,
        // откатывать нечего, а запись с недостоверным «куда» только запутала бы.
        val landed = pairs.filter { (source, destination) ->
            destination.exists() && !source.exists()
        }
        if (landed.isEmpty()) return null

        val manifest = when (val read = readManifestResult()) {
            is ManifestRead.Ok -> read.entries
            ManifestRead.ReadError -> return null
        }

        val items = landed.map { (source, destination) ->
            TrashItem(
                originalPath = source.absolutePath,
                name = destination.name,
                isDirectory = destination.isDirectory,
                // Размер и число файлов у перемещения не считаем: обход большого
                // каталога ради справочной цифры в журнале — лишняя работа.
                // Место корзины эти объекты всё равно не занимают.
                sizeBytes = if (destination.isFile) destination.length() else 0L,
                fileCount = if (destination.isFile) 1 else 0,
                currentPath = destination.absolutePath,
                storedInTrash = false,
                postOpSizeBytes = if (destination.isFile) destination.length() else -1L,
                postOpLastModified = if (destination.isFile) destination.lastModified() else 0L
            )
        }

        val entry = TrashEntry(
            id = newEntryId(),
            at = System.currentTimeMillis(),
            items = items,
            totalBytes = 0L,
            groupId = activeGroupId,
            turnId = activeTurnId
        )

        manifest.add(0, entry)
        if (!writeManifest(manifest)) return null
        return entry
    }

    /**
     * Сохраняет прежнее содержимое файла перед перезаписью (`write_file`).
     *
     * Копия делается ДО записи нового текста: если запись сорвётся на середине,
     * уцелевшая версия будет только здесь, поэтому журнал обязан быть записан
     * до того, как новое содержимое коснётся файла.
     *
     * Возвращает null, если версию сохранить не удалось: большие файлы
     * не копируются ([OVERWRITE_BACKUP_LIMIT_BYTES]), а объект остаётся
     * неоткатываемым. Неудачную запись журнала тоже не маскируем.
     */
    @Synchronized
    fun recordOverwrite(file: File): TrashEntry? {
        if (!file.isFile || isTrashPath(file)) return null
        if (file.length() > OVERWRITE_BACKUP_LIMIT_BYTES) return null

        val manifest = when (val read = readManifestResult()) {
            is ManifestRead.Ok -> read.entries
            ManifestRead.ReadError -> return null
        }

        val id = newEntryId()
        val entryRoot = File(File(root(), ITEMS_DIR), id)
        val slot = File(entryRoot, "0")
        if (!slot.mkdirs() && !slot.isDirectory) return null

        val copy = File(slot, file.name)
        try {
            file.inputStream().use { input ->
                copy.outputStream().use { output -> input.copyTo(output) }
            }
        } catch (_: Exception) {
            entryRoot.deleteRecursively()
            return null
        }

        val item = TrashItem(
            originalPath = file.absolutePath,
            name = file.name,
            isDirectory = false,
            sizeBytes = copy.length(),
            fileCount = 1,
            currentPath = copy.absolutePath,
            storedInTrash = true
        )
        val entry = TrashEntry(
            id = id,
            at = System.currentTimeMillis(),
            items = listOf(item),
            totalBytes = copy.length(),
            declaredKind = EntryKind.OVERWRITE,
            groupId = activeGroupId,
            turnId = activeTurnId
        )

        manifest.add(0, entry)
        if (!writeManifest(manifest)) {
            entryRoot.deleteRecursively()
            return null
        }
        return entry
    }

    /**
     * Фиксирует факт создания нового файла или папки в рамках задачи (чекпоинта),
     * чтобы полный откат задачи мог удалить созданный объект.
     */
    @Synchronized
    fun recordCreate(file: File, groupIdOverride: String? = null): TrashEntry? {
        if (!file.exists() || isTrashPath(file)) return null

        val manifest = when (val read = readManifestResult()) {
            is ManifestRead.Ok -> read.entries
            ManifestRead.ReadError -> return null
        }

        val item = TrashItem(
            originalPath = file.absolutePath,
            name = file.name,
            isDirectory = file.isDirectory,
            sizeBytes = if (file.isFile) file.length() else 0L,
            fileCount = if (file.isFile) 1 else 0,
            currentPath = file.absolutePath,
            storedInTrash = false,
            postOpSizeBytes = if (file.isFile) file.length() else -1L,
            postOpLastModified = if (file.isFile) file.lastModified() else 0L
        )
        val entry = TrashEntry(
            id = newEntryId(),
            at = System.currentTimeMillis(),
            items = listOf(item),
            totalBytes = 0L,
            declaredKind = EntryKind.CREATE,
            groupId = groupIdOverride ?: activeGroupId,
            turnId = activeTurnId
        )

        manifest.add(0, entry)
        if (!writeManifest(manifest)) return null
        return entry
    }

    /**
     * Фиксирует состояние файла (размер и lastModified) сразу ПОСЛЕ завершения
     * перезаписи агентом. Используется перед откатом, чтобы не затереть ручные
     * правки пользователя без предупреждения.
     */
    @Synchronized
    fun capturePostOpState(entryId: String, file: File): Boolean {
        if (entryId.isBlank() || !file.isFile) return false
        val manifest = when (val read = readManifestResult()) {
            is ManifestRead.Ok -> read.entries
            ManifestRead.ReadError -> return false
        }
        val targetPath = file.absolutePath
        val postSize = file.length()
        val postMod = file.lastModified()
        var updatedAny = false
        val next = manifest.map { entry ->
            if (entry.id != entryId) {
                entry
            } else {
                val updatedItems = entry.items.map { item ->
                    if (item.originalPath == targetPath || item.currentPath == targetPath) {
                        updatedAny = true
                        item.copy(postOpSizeBytes = postSize, postOpLastModified = postMod)
                    } else {
                        item
                    }
                }
                entry.copy(items = updatedItems)
            }
        }
        if (!updatedAny) return false
        return writeManifest(next)
    }

    /**
     * Проверяет актуальность файлов для указанных записей корзины перед откатом.
     * Возвращает список конфликтов, если пользователь изменил, удалил или пересоздал
     * файл вручную после хода агента.
     */
    @Synchronized
    fun detectConflicts(entryIds: List<String>): List<RollbackConflict> {
        val idSet = entryIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (idSet.isEmpty()) return emptyList()
        val manifest = when (val read = readManifestResult()) {
            is ManifestRead.Ok -> read.entries
            ManifestRead.ReadError -> return emptyList()
        }
        return detectConflictsForEntries(manifest.filter { it.id in idSet })
    }

    /** Проверяет конфликты актуальности для всей группы операций [groupId]. */
    @Synchronized
    fun detectGroupConflicts(groupId: String): List<RollbackConflict> {
        if (groupId.isBlank()) return emptyList()
        return detectConflictsForEntries(listByGroup(groupId))
    }

    /** Проверяет конфликты актуальности для конкретного хода агента [turnId]. */
    @Synchronized
    fun detectTurnConflicts(turnId: String): List<RollbackConflict> {
        if (turnId.isBlank()) return emptyList()
        return detectConflictsForEntries(listByTurn(turnId))
    }

    private fun detectConflictsForEntries(entries: List<TrashEntry>): List<RollbackConflict> =
        detectTrashConflictsForEntries(entries)

    // --- Откат ---

    /** Возвращает объекты записи на исходные места. */
    @Synchronized
    fun restore(entryId: String): RestoreOutcome = restoreTrashEntry(entryId)

    /**
     * Откатывает все записи указанной группы [groupId] в обратном хронологическом порядке
     * (от последних операций к первым), возвращая рабочую папку к состоянию до задачи.
     */
    @Synchronized
    fun restoreGroup(groupId: String): RestoreOutcome {
        if (groupId.isBlank()) return RestoreOutcome(0, 0, emptyList())
        val entries = listByGroup(groupId)
        if (entries.isEmpty()) return RestoreOutcome(0, 0, emptyList())

        var restored = 0
        var failed = 0
        val renamedTo = mutableListOf<String>()
        entries.forEach { entry ->
            val outcome = restore(entry.id)
            restored += outcome.restored
            failed += outcome.failed
            renamedTo += outcome.renamedTo
        }
        return RestoreOutcome(restored, failed, renamedTo)
    }

    /** Откатывает все записи указанного хода [turnId] в обратном хронологическом порядке. */
    @Synchronized
    fun restoreTurn(turnId: String): RestoreOutcome {
        if (turnId.isBlank()) return RestoreOutcome(0, 0, emptyList())
        val entries = listByTurn(turnId)
        if (entries.isEmpty()) return RestoreOutcome(0, 0, emptyList())

        var restored = 0
        var failed = 0
        val renamedTo = mutableListOf<String>()
        entries.forEach { entry ->
            val outcome = restore(entry.id)
            restored += outcome.restored
            failed += outcome.failed
            renamedTo += outcome.renamedTo
        }
        return RestoreOutcome(restored, failed, renamedTo)
    }

    /** Откатывает все записи журнала. Возвращает число возвращённых объектов. */
    @Synchronized
    fun restoreAll(): RestoreOutcome {
        var restored = 0
        var failed = 0
        val renamedTo = mutableListOf<String>()
        list().forEach { entry ->
            val outcome = restore(entry.id)
            restored += outcome.restored
            failed += outcome.failed
            renamedTo += outcome.renamedTo
        }
        return RestoreOutcome(restored, failed, renamedTo)
    }

    // --- Очистка ---

    /**
     * Удаляет удалённое безвозвратно и стирает журнал целиком.
     *
     * Объекты перемещений не трогаются: они стоят на своих новых местах, и это
     * не мусор. Теряется только возможность откатить эти перемещения.
     * Возвращает освобождённые байты.
     */
    @Synchronized
    fun empty(): Long {
        val freed = totalBytes()
        File(root(), ITEMS_DIR).deleteRecursively()
        File(root(), MANIFEST).delete()
        File(root(), "$MANIFEST.tmp").delete()
        return freed
    }

    /**
     * Убирает записи старше [retentionDays] и подметает потерянные объекты.
     * Возвращает число убранных записей.
     *
     * У просроченного удаления объекты стираются с диска, у просроченного
     * перемещения — только запись: сам файл остаётся там, куда его положили.
     */
    @Synchronized
    fun purgeExpired(retentionDays: Int): Int = purgeExpiredTrashEntries(retentionDays)

    /**
     * Убирает ПУСТЫЕ каталоги в `items/`, которых нет в журнале.
     */
    @Synchronized
    fun sweepOrphans(): Int = sweepTrashOrphans()

    // --- Маркеры в выводе инструмента ---

    fun markerLine(entryId: String, kind: EntryKind = EntryKind.DELETE): String = when (kind) {
        EntryKind.MOVE -> "$ID_PREFIX $entryId kind=$KIND_MOVE"
        EntryKind.OVERWRITE -> "$ID_PREFIX $entryId kind=$KIND_OVERWRITE"
        EntryKind.CREATE -> "$ID_PREFIX $entryId kind=$KIND_CREATE"
        EntryKind.DELETE -> "$ID_PREFIX $entryId"
    }

    /** Запись, которую можно откатить, если маркер есть в доверенной части вывода инструмента. */
    fun undoRefFromOutput(output: String?): UndoRef? {
        if (output.isNullOrBlank()) return null
        val trustedOutput = stripUntrustedBlocks(output)
        val match = MARKER_REGEX.find(trustedOutput) ?: return null
        val id = match.groupValues[1]
        if (id.isEmpty()) return null
        val kind = when (match.groupValues[2]) {
            KIND_MOVE -> EntryKind.MOVE
            KIND_OVERWRITE -> EntryKind.OVERWRITE
            KIND_CREATE -> EntryKind.CREATE
            else -> EntryKind.DELETE
        }
        return UndoRef(entryId = id, kind = kind)
    }

    /**
     * Вырезает блоки внутри конверта недоверенных данных, чтобы содержимое
     * прочитанного файла или веб-страницы не могло подделать строку `trash_id:`.
     */
    private fun stripUntrustedBlocks(output: String): String {
        if (!output.contains(ToolDispatcher.UNTRUSTED_OPEN)) return output
        val trusted = StringBuilder()
        var insideUntrusted = false
        for (line in output.lines()) {
            val trimmed = line.trim()
            if (trimmed.startsWith(ToolDispatcher.UNTRUSTED_OPEN)) {
                insideUntrusted = true
                continue
            }
            if (trimmed == ToolDispatcher.UNTRUSTED_CLOSE) {
                insideUntrusted = false
                continue
            }
            if (!insideUntrusted) {
                if (trusted.isNotEmpty()) trusted.append('\n')
                trusted.append(line)
            }
        }
        return trusted.toString()
    }

    /** Только id записи. Нужен там, где вид операции неважен. */
    fun trashIdFromOutput(output: String?): String? = undoRefFromOutput(output)?.entryId

    /** Помечает запись откаченной: кнопка «Отменить» гаснет. */
    fun markRestored(output: String, entryId: String): String {
        // Только буквы, цифры и дефис: id генерируем мы, но подставлять
        // произвольную строку в регулярное выражение всё равно нельзя.
        val safe = entryId.filter { it.isLetterOrDigit() || it == '-' }
        if (safe.isEmpty()) return output
        return Regex("(?m)^trash_id:\\s*$safe.*$")
            .replace(output, "$RESTORED_PREFIX $safe")
    }

    /** Дата и время записи для списка журнала. */
    fun formatDate(millis: Long): String = try {
        SimpleDateFormat("d MMMM, HH:mm", Locale("ru")).format(Date(millis))
    } catch (_: Exception) {
        ""
    }

    // --- Внутреннее ---

    private fun newEntryId(): String = newTrashEntryId()

    private fun moveFile(source: File, destination: File): Boolean =
        moveTrashFile(source, destination)

    private fun sizeOf(file: File): Long = trashSizeOf(file)

    private fun fileCountOf(file: File): Int = trashFileCountOf(file)

    private fun readManifestResult(): ManifestRead = readTrashManifestResult(root())

    private fun writeManifest(entries: List<TrashEntry>): Boolean =
        writeTrashManifest(root(), entries)
}
