package com.runner.ide

import com.runner.ide.ide.IdeWorkspaceManager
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
