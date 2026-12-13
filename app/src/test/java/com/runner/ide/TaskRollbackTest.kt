package com.runner.ide

import com.runner.ide.data.FileChange
import com.runner.ide.data.FileChangeKind
import com.runner.ide.tools.FileChangeTracker
import com.runner.ide.tools.TrashStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Тесты Этапа 2.1:
 * - полный цикл «агент изменил 3 файла (создание, перезапись, удаление) → откат задачи одной кнопкой»;
 * - проверка актуальности файлов перед откатом (конфликт при ручной правке после хода агента);
 * - откат отдельного хода по turnId.
 */
class TaskRollbackTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var trashRoot: File
    private lateinit var workspace: File

    @Before
    fun setUp() {
        trashRoot = tempFolder.newFolder("runner_trash")
        workspace = tempFolder.newFolder("workspace")
        TrashStore.rootOverrideForTest = trashRoot
        FileChangeTracker.resetTaskCheckpointForTest()
    }

    @After
    fun tearDown() {
        FileChangeTracker.resetTaskCheckpointForTest()
        TrashStore.rootOverrideForTest = null
    }

    @Test
    fun threeFileTaskRollbackRestoresWorkspaceToExactInitialState() {
        val existingOverwrite = File(workspace, "Main.kt").apply { writeText("fun main() = println(\"v1\")\n") }
        val existingDelete = File(workspace, "Legacy.kt").apply { writeText("val legacy = 1\n") }
        val newlyCreated = File(workspace, "Feature.kt")

        FileChangeTracker.beginTaskCheckpoint(groupId = "task-3files", turnId = "turn-1")

        // 1. Перезапись Main.kt
        val overwriteBackup = TrashStore.recordOverwrite(existingOverwrite)
        assertNotNull(overwriteBackup)
        existingOverwrite.writeText("fun main() = println(\"v2\")\n")
        assertTrue(TrashStore.capturePostOpState(overwriteBackup!!.id, existingOverwrite))
        FileChangeTracker.recordTaskChange(
            FileChange(
                kind = FileChangeKind.MODIFIED,
                path = existingOverwrite.absolutePath,
                linesAdded = 1,
                linesRemoved = 1
            ),
            trashEntryId = overwriteBackup.id
        )

        // 2. Создание Feature.kt
        newlyCreated.writeText("class Feature\n")
        FileChangeTracker.recordTaskChange(
            FileChange(
                kind = FileChangeKind.CREATED,
                path = newlyCreated.absolutePath,
                linesAdded = 1,
                linesRemoved = 0
            )
        )

        // 3. Удаление Legacy.kt
        val deleteResult = TrashStore.moveToTrash(listOf(existingDelete))
        assertNotNull(deleteResult.entry)
        assertFalse(existingDelete.exists())
        FileChangeTracker.recordTaskChange(
            FileChange(
                kind = FileChangeKind.DELETED,
                path = existingDelete.absolutePath
            ),
            trashEntryId = deleteResult.entry!!.id
        )

        val checkpoint = FileChangeTracker.finishTaskCheckpoint()
        assertNotNull(checkpoint)
        assertEquals(3, checkpoint!!.distinctFileCount)
        assertTrue("Без ручных правок конфликтов быть не должно", FileChangeTracker.detectCheckpointConflicts(checkpoint).isEmpty())

        // Откат всей задачи одной кнопкой
        val outcome = FileChangeTracker.rollbackTaskCheckpoint(checkpoint)
        assertTrue(outcome.restored >= 3)
        assertEquals(0, outcome.failed)

        assertEquals("fun main() = println(\"v1\")\n", existingOverwrite.readText())
        assertFalse("Созданный файл должен быть удалён откатом", newlyCreated.exists())
        assertTrue("Удалённый файл должен вернуться на место", existingDelete.exists())
        assertEquals("val legacy = 1\n", existingDelete.readText())
    }

    @Test
    fun detectConflictsCatchesManualEditAfterAgentOverwriteAndCreate() {
        val edited = File(workspace, "Config.kt").apply { writeText("const val VER = 1\n") }
        val created = File(workspace, "Helper.kt")

        TrashStore.beginGroup("task-conflict", turnId = "turn-conflict")
        val overwriteEntry = TrashStore.recordOverwrite(edited)!!
        edited.writeText("const val VER = 2\n")
        assertTrue(TrashStore.capturePostOpState(overwriteEntry.id, edited))

        created.writeText("fun help() = Unit\n")
        val createEntry = TrashStore.recordCreate(created)!!
        TrashStore.endGroup("task-conflict")

        // До ручных правок конфликтов нет
        assertTrue(TrashStore.detectGroupConflicts("task-conflict").isEmpty())

        // Пользователь вручную отредактировал оба файла после хода агента
        edited.writeText("const val VER = 999 // manual edit\n")
        edited.setLastModified(System.currentTimeMillis() + 5_000L)
        created.writeText("fun help() = println(\"user custom\")\n")
        created.setLastModified(System.currentTimeMillis() + 5_000L)

        val conflicts = TrashStore.detectGroupConflicts("task-conflict")
        assertEquals(2, conflicts.size)
        assertTrue(conflicts.any { it.path == edited.absolutePath && it.kind == TrashStore.EntryKind.OVERWRITE })
        assertTrue(conflicts.any { it.path == created.absolutePath && it.kind == TrashStore.EntryKind.CREATE })

        // После явного подтверждения пользователя откат всё равно срабатывает
        val outcome = TrashStore.restoreGroup("task-conflict")
        assertEquals(2, outcome.restored)
        assertEquals("const val VER = 1\n", edited.readText())
        assertFalse(created.exists())
    }

    @Test
    fun detectConflictsCatchesManualFileCreatedOverDeletedPathAndTurnRollbackWorks() {
        val deletedFile = File(workspace, "Notes.md").apply { writeText("old notes") }
        TrashStore.beginGroup("task-turn", turnId = "turn-42")
        val deleteRes = TrashStore.moveToTrash(listOf(deletedFile))
        TrashStore.endGroup("task-turn")

        assertNotNull(deleteRes.entry)
        assertFalse(deletedFile.exists())

        // Пользователь вручную создал новый файл на том же месте
        deletedFile.writeText("new user notes")
        val conflicts = TrashStore.detectTurnConflicts("turn-42")
        assertEquals(1, conflicts.size)
        assertEquals(TrashStore.EntryKind.DELETE, conflicts.first().kind)

        // Убираем ручной файл и откатываем ход по turnId
        deletedFile.delete()
        assertTrue(TrashStore.detectTurnConflicts("turn-42").isEmpty())
        val outcome = TrashStore.restoreTurn("turn-42")
        assertEquals(1, outcome.restored)
        assertEquals("old notes", deletedFile.readText())
    }
}
