package com.runner.ide

import com.runner.ide.data.FileChangeKind
import com.runner.ide.ide.IdeTerminalBackend
import com.runner.ide.ide.IdeTerminalMode
import com.runner.ide.ide.IdeWorkspaceManager
import com.runner.ide.tools.TrashStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IdeWorkspaceManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        TrashStore.rootOverrideForTest = null
    }

    @Test
    fun detectsLanguagesAndBadges() {
        assertEquals("kotlin", IdeWorkspaceManager.detectLanguage("MainActivity.kt"))
        assertEquals("python", IdeWorkspaceManager.detectLanguage("script.py"))
        assertEquals("typescript", IdeWorkspaceManager.detectLanguage("app.ts"))
        assertEquals("dockerfile", IdeWorkspaceManager.detectLanguage("Dockerfile"))
        assertEquals("KT", IdeWorkspaceManager.fileBadgeLabel("MainActivity.kt"))
        assertEquals("PY", IdeWorkspaceManager.fileBadgeLabel("main.py"))
        assertTrue(IdeWorkspaceManager.isWebPreviewable("index.html"))
        assertTrue(IdeWorkspaceManager.isWebPreviewable("icon.svg"))
        assertFalse(IdeWorkspaceManager.isWebPreviewable("Main.kt"))
    }

    @Test
    fun buildsFileTreeAndRespectsExpandedDirs() {
        val root = tempFolder.newFolder("project")
        val srcDir = File(root, "src").apply { mkdirs() }
        File(srcDir, "Main.kt").writeText("fun main() {}")
        File(root, "README.md").writeText("# Project")
        File(root, ".hidden").writeText("secret")

        val collapsed = IdeWorkspaceManager.buildFileTree(root, emptySet(), showHidden = false)
        assertEquals(listOf("src", "README.md"), collapsed.map { it.name })

        val expanded = IdeWorkspaceManager.buildFileTree(root, setOf(srcDir.absolutePath), showHidden = false)
        assertEquals(listOf("src", "Main.kt", "README.md"), expanded.map { it.name })
        assertEquals(1, expanded[1].depth)

        val withHidden = IdeWorkspaceManager.buildFileTree(root, emptySet(), showHidden = true)
        assertTrue(withHidden.any { it.name == ".hidden" })
    }

    @Test
    fun searchesAcrossProjectAndSkipsBinaries() {
        val root = tempFolder.newFolder("search_proj")
        File(root, "app.py").writeText("def greet():\n    return 'Hello IDE'\n")
        File(root, "logo.png").writeBytes(byteArrayOf(0, 1, 2, 3))

        val hits = IdeWorkspaceManager.searchInProject(root, "hello ide")
        assertEquals(1, hits.size)
        assertEquals("app.py", hits[0].relativePath)
        assertEquals(2, hits[0].lineNumber)
    }

    @Test
    fun findReplaceAndCursorMathWorkAccurately() {
        val text = "val a = 1\nval b = a + 2\n"
        val matches = IdeWorkspaceManager.findMatchesInText(text, "val")
        assertEquals(2, matches.size)

        val (replaced, count) = IdeWorkspaceManager.replaceAllInText(text, "val", "var")
        assertEquals(2, count)
        assertEquals("var a = 1\nvar b = a + 2\n", replaced)

        assertEquals(1 to 1, IdeWorkspaceManager.computeLineAndColumn(text, 0))
        assertEquals(2 to 1, IdeWorkspaceManager.computeLineAndColumn(text, 10))
        assertEquals(10, IdeWorkspaceManager.lineStartOffset(text, 2))
    }

    @Test
    fun computesSimpleDiffAndDetectsGitBranch() {
        val root = tempFolder.newFolder("git_proj")
        val gitDir = File(root, ".git").apply { mkdirs() }
        File(gitDir, "HEAD").writeText("ref: refs/heads/feature/ide\n")
        assertEquals("feature/ide", IdeWorkspaceManager.detectGitBranch(root))

        val diff = IdeWorkspaceManager.computeSimpleDiff("line1\nline2", "line1\nline2_edited", "demo.kt")
        assertTrue(diff.contains("--- a/demo.kt"))
        assertTrue(diff.contains("+++ b/demo.kt"))
        assertTrue(diff.contains("-line2"))
        assertTrue(diff.contains("+line2_edited"))
    }

    @Test
    fun myersDiffHandlesInsertionWithoutShiftingRemainingLines() {
        val original = listOf("alpha", "beta", "gamma", "delta", "epsilon").joinToString("\n")
        val modified = listOf("inserted", "alpha", "beta", "gamma", "delta", "epsilon").joinToString("\n")

        val diff = IdeWorkspaceManager.computeSimpleDiff(original, modified, "sample.kt")
        assertTrue(diff.contains("+inserted"))
        assertTrue(diff.contains(" alpha"))
        assertFalse(diff.contains("-alpha"))
        assertFalse(diff.contains("-beta"))
        assertFalse(diff.contains("-epsilon"))
    }

    @Test
    fun myersDiffHandlesDeletionAndMultipleHunks() {
        val original = (1..12).map { "line$it" }.joinToString("\n")
        val modified = (1..12)
            .filterNot { it == 2 }
            .map { if (it == 11) "line11_updated" else "line$it" }
            .joinToString("\n")

        val diff = IdeWorkspaceManager.computeSimpleDiff(original, modified, "multi.kt")
        assertTrue(diff.contains("-line2"))
        assertFalse(diff.contains("-line3"))
        assertTrue(diff.contains("-line11"))
        assertTrue(diff.contains("+line11_updated"))
        val hunkHeaders = diff.lines().count { it.startsWith("@@ ") }
        assertEquals(2, hunkHeaders)
    }

    @Test
    fun deleteNodeUsesTrashStoreAndSupportsRestoreAndPermanentDelete() {
        val fakeTrash = tempFolder.newFolder("trash_store")
        TrashStore.rootOverrideForTest = fakeTrash

        val root = tempFolder.newFolder("trash_proj")
        val file = File(root, "notes.txt").apply { writeText("important data") }

        val result = IdeWorkspaceManager.deleteNode(file, moveToTrash = true).getOrThrow()
        assertFalse(file.exists())
        assertTrue(result.movedToTrash)
        assertNotNull(result.trashEntryId)
        assertEquals(FileChangeKind.DELETED, result.fileChange?.kind)

        val restored = TrashStore.restore(result.trashEntryId!!)
        assertEquals(1, restored.restored)
        assertTrue(file.exists())
        assertEquals("important data", file.readText())

        val permanentDir = File(root, "heavy_dir").apply {
            mkdirs()
            File(this, "blob.bin").writeBytes(ByteArray(128))
        }
        val permanentResult = IdeWorkspaceManager.deleteNode(permanentDir, moveToTrash = false).getOrThrow()
        assertFalse(permanentDir.exists())
        assertFalse(permanentResult.movedToTrash)
        assertNull(permanentResult.trashEntryId)
        assertEquals(FileChangeKind.DELETED, permanentResult.fileChange?.kind)
    }

    @Test
    fun writeFileWithTrackingRecordsOverwriteBackupAndFileChange() {
        val fakeTrash = tempFolder.newFolder("trash_overwrite")
        TrashStore.rootOverrideForTest = fakeTrash

        val root = tempFolder.newFolder("write_proj")
        val file = File(root, "Main.kt").apply { writeText("fun main() {\n    println(1)\n}") }

        val op = IdeWorkspaceManager.writeFileWithTracking(
            file,
            "fun main() {\n    println(2)\n}"
        ).getOrThrow()

        assertTrue(op.movedToTrash)
        assertNotNull(op.trashEntryId)
        assertEquals(FileChangeKind.MODIFIED, op.fileChange?.kind)
        assertEquals(1, op.fileChange?.linesAdded)
        assertEquals(1, op.fileChange?.linesRemoved)

        val restore = TrashStore.restore(op.trashEntryId!!)
        assertEquals(1, restore.restored)
        assertTrue(file.readText().contains("println(1)"))
    }

    @Test
    fun detectsHeavyDirectoryUsingThreshold() {
        val root = tempFolder.newFolder("heavy_check")
        val dir = File(root, "build").apply { mkdirs() }
        File(dir, "a.bin").writeBytes(ByteArray(600))
        File(dir, "b.bin").writeBytes(ByteArray(600))

        assertTrue(IdeWorkspaceManager.isHeavyDirectory(dir, thresholdBytes = 1000L))
        assertFalse(IdeWorkspaceManager.isHeavyDirectory(dir, thresholdBytes = 2000L))
    }

    @Test
    fun routesTerminalCommandsAcrossAutoShAndTermuxModes() {
        val autoPy = IdeWorkspaceManager.resolveTerminalBackend(
            command = "python3 main.py",
            mode = IdeTerminalMode.AUTO,
            termuxAvailable = true
        )
        assertEquals(IdeTerminalBackend.TERMUX, autoPy.backend)

        val autoLs = IdeWorkspaceManager.resolveTerminalBackend(
            command = "ls -la",
            mode = IdeTerminalMode.AUTO,
            termuxAvailable = true
        )
        assertEquals(IdeTerminalBackend.SH, autoLs.backend)

        val autoFallback = IdeWorkspaceManager.resolveTerminalBackend(
            command = "git status",
            mode = IdeTerminalMode.AUTO,
            termuxAvailable = false
        )
        assertEquals(IdeTerminalBackend.SH, autoFallback.backend)

        val forcedSh = IdeWorkspaceManager.resolveTerminalBackend(
            command = "python3 main.py",
            mode = IdeTerminalMode.SH,
            termuxAvailable = true
        )
        assertEquals(IdeTerminalBackend.SH, forcedSh.backend)

        val forcedTermux = IdeWorkspaceManager.resolveTerminalBackend(
            command = "ls -la",
            mode = IdeTerminalMode.TERMUX,
            termuxAvailable = true
        )
        assertEquals(IdeTerminalBackend.TERMUX, forcedTermux.backend)
    }

    @Test
    fun buildsRunCommandsForScripts() {
        val root = tempFolder.newFolder("run_proj")
        val pyFile = File(root, "hello.py").apply { writeText("print(1)") }
        val htmlFile = File(root, "index.html").apply { writeText("<h1>Hi</h1>") }

        val pyCmd = IdeWorkspaceManager.buildRunCommandForFile(pyFile, root)
        assertNotNull(pyCmd)
        assertTrue(pyCmd!!.startsWith("python3 "))
        assertNull(IdeWorkspaceManager.buildRunCommandForFile(htmlFile, root))
    }
}
