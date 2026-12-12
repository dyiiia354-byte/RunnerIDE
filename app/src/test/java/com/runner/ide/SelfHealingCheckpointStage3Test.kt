package com.runner.ide

import com.runner.ide.data.FileChangeKind
import com.runner.ide.ide.IdeTab
import com.runner.ide.ide.IdeTerminalEntry
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.tools.FileChangeTracker
import com.runner.ide.tools.TrashStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SelfHealingCheckpointStage3Test {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        FileChangeTracker.resetTaskCheckpointForTest()
        TrashStore.rootOverrideForTest = null
    }

    @Test
    fun buildTerminalFixPromptIncludesCommandCwdErrorAndActiveFile() {
        val entry = IdeTerminalEntry(
            id = 42L,
            command = "python3 app.py",
            output = "Traceback (most recent call last):\n  File \"app.py\", line 7\nZeroDivisionError: division by zero",
            workingDir = "/storage/emulated/0/Projects/demo",
            isError = true,
            usedTermux = true
        )
        val tab = IdeTab(
            path = "/storage/emulated/0/Projects/demo/app.py",
            name = "app.py",
            content = "print(1 / 0)\n",
            savedContent = "print(1 / 0)\n",
            language = "python",
            cursorLine = 7,
            cursorColumn = 1
        )

        val prompt = IdeWorkspaceManager.buildTerminalFixPrompt(entry, tab)
        assertTrue(prompt.contains("python3 app.py"))
        assertTrue(prompt.contains("Termux"))
        assertTrue(prompt.contains("/storage/emulated/0/Projects/demo"))
        assertTrue(prompt.contains("app.py"))
        assertTrue(prompt.contains("строка 7"))
        assertTrue(prompt.contains("ZeroDivisionError: division by zero"))
        assertTrue(prompt.endsWith("Уточнение: "))
    }

    @Test
    fun buildTerminalFixPromptTruncatesLongLogsPreservingStackTraceTail() {
        val hugePrefix = "log line\n".repeat(400)
        val tailError = "FATAL: NullPointerException at Main.kt:99"
        val entry = IdeTerminalEntry(
            id = 7L,
            command = "./gradlew test",
            output = hugePrefix + tailError,
            workingDir = "/storage/emulated/0/Projects/app",
            isError = true,
            usedTermux = false
        )

        val prompt = IdeWorkspaceManager.buildTerminalFixPrompt(entry, activeTab = null, maxOutputChars = 200)
        assertTrue(prompt.contains("начало вывода обрезано"))
        assertTrue(prompt.contains(tailError))
    }

    @Test
    fun trashStoreGroupRollbackRestoresMultiStepTaskInReverseOrder() {
        val fakeTrash = tempFolder.newFolder("trash_group")
        TrashStore.rootOverrideForTest = fakeTrash

        val workspace = tempFolder.newFolder("ws_group")
        val existingFile = File(workspace, "main.py").apply { writeText("v0") }
        val deletedFile = File(workspace, "old.txt").apply { writeText("keep me") }
        val movedSrc = File(workspace, "a.txt").apply { writeText("moved data") }
        val movedDst = File(workspace, "b.txt")
        val unrelatedFile = File(workspace, "outside.txt").apply { writeText("outside_v0") }

        // Операция вне группы не должна затрагиваться откатом группы
        val outsideBackup = TrashStore.recordOverwrite(unrelatedFile)
        assertNotNull(outsideBackup)
        unrelatedFile.writeText("outside_v1")

        // Начинаем группу задачи AI
        val groupId = "task-stage3-demo"
        TrashStore.beginGroup(groupId)
        try {
            // 1. Первая перезапись main.py: v0 -> v1
            assertNotNull(TrashStore.recordOverwrite(existingFile))
            existingFile.writeText("v1")

            // 2. Вторая перезапись main.py: v1 -> v2
            assertNotNull(TrashStore.recordOverwrite(existingFile))
            existingFile.writeText("v2")

            // 3. Создание нового файла
            val createdFile = File(workspace, "helper.py").apply { writeText("def helper(): pass") }
            val createdEntry = TrashStore.recordCreate(createdFile)
            assertNotNull(createdEntry)
            assertEquals(TrashStore.EntryKind.CREATE, createdEntry?.kind)
            assertEquals(groupId, createdEntry?.groupId)

            // 4. Удаление old.txt
            val delRes = TrashStore.moveToTrash(listOf(deletedFile))
            assertNotNull(delRes.entry)
            assertFalse(deletedFile.exists())

            // 5. Перемещение a.txt -> b.txt
            assertTrue(movedSrc.renameTo(movedDst))
            assertNotNull(TrashStore.recordMove(listOf(movedSrc to movedDst)))
        } finally {
            TrashStore.endGroup(groupId)
        }

        assertEquals(5, TrashStore.listByGroup(groupId).size)

        // Полный откат группы одним вызовом
        val outcome = TrashStore.restoreGroup(groupId)
        assertEquals(5, outcome.restored)
        assertEquals(0, outcome.failed)
        assertEquals(0, TrashStore.listByGroup(groupId).size)

        // Все файлы группы вернулись в исходное состояние до задачи
        assertEquals("v0", existingFile.readText())
        assertTrue(deletedFile.exists())
        assertEquals("keep me", deletedFile.readText())
        assertTrue(movedSrc.exists())
        assertFalse(movedDst.exists())
        assertFalse(File(workspace, "helper.py").exists())

        // Операция вне группы осталась нетронутой
        assertEquals("outside_v1", unrelatedFile.readText())
        assertTrue(TrashStore.list().any { it.id == outsideBackup!!.id })
    }

    @Test
    fun fileChangeTrackerCheckpointRecordsAndRollsBackEntireAiTask() {
        val fakeTrash = tempFolder.newFolder("trash_checkpoint")
        TrashStore.rootOverrideForTest = fakeTrash

        val workspace = tempFolder.newFolder("ws_checkpoint")
        val targetFile = File(workspace, "calc.py").apply {
            writeText("def div(a, b):\n    return a / b\n")
        }
        val newFile = File(workspace, "test_calc.py")

        val started = FileChangeTracker.beginTaskCheckpoint("task-checkpoint-1")
        assertEquals(FileChangeTracker.CheckpointStatus.RECORDING, started.status)

        // 1. AI перезаписывает calc.py
        val oldText = targetFile.readText()
        val overwriteBackup = TrashStore.recordOverwrite(targetFile)
        val fixedText = "def div(a, b):\n    if b == 0:\n        return 0\n    return a / b\n"
        targetFile.writeText(fixedText)
        val modChange = FileChangeTracker.recordWorkspaceWrite(
            file = targetFile,
            existed = true,
            oldText = oldText,
            newText = fixedText
        )
        FileChangeTracker.recordTaskChange(modChange, overwriteBackup?.id)

        // 2. AI создаёт новый файл test_calc.py
        newFile.writeText("assert div(4, 0) == 0\n")
        val createChange = FileChangeTracker.recordWorkspaceWrite(
            file = newFile,
            existed = false,
            oldText = null,
            newText = newFile.readText()
        )
        FileChangeTracker.recordTaskChange(createChange, trashEntryId = null)

        val finished = FileChangeTracker.finishTaskCheckpoint()
        assertNotNull(finished)
        assertEquals(FileChangeTracker.CheckpointStatus.PENDING_REVIEW, finished!!.status)
        assertEquals(2, finished.changeCount)
        assertEquals(2, finished.distinctFileCount)
        assertTrue(finished.hasRevertibleChanges)
        assertEquals(FileChangeKind.MODIFIED, finished.changes[0].kind)
        assertEquals(FileChangeKind.CREATED, finished.changes[1].kind)
        assertTrue(finished.totalLinesAdded >= 3)

        // Откатываем весь чекпоинт одним нажатием
        val rollback = FileChangeTracker.rollbackTaskCheckpoint(finished)
        assertEquals(2, rollback.restored)
        assertEquals(0, rollback.failed)
        assertEquals(oldText, targetFile.readText())
        assertFalse(newFile.exists())
    }

    @Test
    fun emptyTaskCheckpointFinishesAsAcceptedWithoutRevertibleChanges() {
        val fakeTrash = tempFolder.newFolder("trash_empty_cp")
        TrashStore.rootOverrideForTest = fakeTrash

        FileChangeTracker.beginTaskCheckpoint("task-empty")
        val finished = FileChangeTracker.finishTaskCheckpoint()
        assertNotNull(finished)
        assertEquals(FileChangeTracker.CheckpointStatus.ACCEPTED, finished!!.status)
        assertFalse(finished.hasRevertibleChanges)
        assertEquals(0, finished.changeCount)
    }
}
