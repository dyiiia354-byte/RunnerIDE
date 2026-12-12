package com.runner.ide

import com.runner.ide.ide.GitIgnoreMatcher
import com.runner.ide.ide.IdeGitManager
import com.runner.ide.ide.IdeWorkspaceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Stage5EditorAndGitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun gitIgnoreMatcher_supportsGlobsNegationAnchoredAndDirOnly() {
        val matcher = GitIgnoreMatcher.fromPatterns(
            listOf(
                "# комментарий",
                "",
                "*.log",
                "!important.log",
                "dist/",
                "/rootOnly.txt",
                "**/cache/*.tmp"
            )
        )

        assertTrue(matcher.isIgnored("app.log", isDirectory = false))
        assertTrue(matcher.isIgnored("logs/debug.log", isDirectory = false))
        assertFalse(matcher.isIgnored("important.log", isDirectory = false))
        assertFalse(matcher.isIgnored("sub/important.log", isDirectory = false))

        assertTrue(matcher.isIgnored("dist", isDirectory = true))
        assertTrue(matcher.isIgnored("dist/bundle.js", isDirectory = false))
        assertTrue(matcher.isIgnored("packages/web/dist", isDirectory = true))
        assertTrue(matcher.isIgnored("packages/web/dist/app.js", isDirectory = false))
        assertFalse(matcher.isIgnored("dist", isDirectory = false))

        assertTrue(matcher.isIgnored("rootOnly.txt", isDirectory = false))
        assertFalse(matcher.isIgnored("nested/rootOnly.txt", isDirectory = false))

        assertTrue(matcher.isIgnored("cache/a.tmp", isDirectory = false))
        assertTrue(matcher.isIgnored("a/b/cache/x.tmp", isDirectory = false))
        assertFalse(matcher.isIgnored("a/b/cache/x.txt", isDirectory = false))
    }

    @Test
    fun workspaceManager_respectsGitIgnoreInTreeSearchAndQuickOpen() {
        val root = tempFolder.newFolder("proj")
        File(root, ".gitignore").writeText("*.generated.kt\nignored_dir/\n")
        File(root, "src").mkdirs()
        File(root, "src/Main.kt").writeText("fun main() { println(\"hello_needle\") }\n")
        File(root, "src/Gen.generated.kt").writeText("fun gen() { println(\"hello_needle\") }\n")
        File(root, "ignored_dir").mkdirs()
        File(root, "ignored_dir/Secret.kt").writeText("val x = \"hello_needle\"\n")

        val tree = IdeWorkspaceManager.buildFileTree(
            root = root,
            expandedDirs = setOf(File(root, "src").absolutePath)
        )
        val treeNames = tree.map { it.name }
        assertTrue("Main.kt" in treeNames)
        assertFalse("Gen.generated.kt" in treeNames)
        assertFalse("ignored_dir" in treeNames)

        val searchResults = IdeWorkspaceManager.searchInProject(root, "hello_needle")
        assertEquals(1, searchResults.size)
        assertEquals("src/Main.kt", searchResults[0].relativePath)

        val quickAll = IdeWorkspaceManager.searchFilesByName(root, "")
        assertEquals(setOf("Main.kt", ".gitignore"), quickAll.map { it.fileName }.toSet())
    }

    @Test
    fun quickOpen_ranksExactAndPrefixMatchesAboveSubstrings() {
        val root = tempFolder.newFolder("quick_proj")
        File(root, "app/src/ui").mkdirs()
        File(root, "app/src/IdeScreen.kt").writeText("")
        File(root, "app/src/ui/IdeCodeEditor.kt").writeText("")
        File(root, "app/src/MyIdeHelper.kt").writeText("")

        val results = IdeWorkspaceManager.searchFilesByName(root, "IdeCode")
        assertTrue(results.isNotEmpty())
        assertEquals("IdeCodeEditor.kt", results.first().fileName)

        val exact = IdeWorkspaceManager.searchFilesByName(root, "IdeScreen.kt")
        assertEquals("IdeScreen.kt", exact.first().fileName)
    }

    @Test
    fun computeAutoIndentAfterNewline_handlesBracesPythonAndPlainLines() {
        assertEquals(
            "        ",
            IdeWorkspaceManager.computeAutoIndentAfterNewline("    if (ok) {", "kotlin", tabSize = 4)
        )
        assertEquals(
            "        ",
            IdeWorkspaceManager.computeAutoIndentAfterNewline("    def run():", "python", tabSize = 4)
        )
        assertEquals(
            "    ",
            IdeWorkspaceManager.computeAutoIndentAfterNewline("    val x = 1", "kotlin", tabSize = 4)
        )
        assertEquals(
            "    ",
            IdeWorkspaceManager.computeAutoIndentAfterNewline("    x: 1", "kotlin", tabSize = 4)
        )
    }

    @Test
    fun gitManager_parsesPorcelainStatusAndBranches() {
        val statusOut = """
            ## main...origin/main [ahead 2, behind 1]
            M  src/Main.kt
             M README.md
            MM app/build.gradle.kts
            R  old.txt -> new.txt
            ?? scratch.py
        """.trimIndent()

        val status = IdeGitManager.parseGitStatusPorcelain(statusOut)
        assertTrue(status.isGitRepo)
        assertEquals("main", status.branch)
        assertEquals("origin/main", status.upstream)
        assertEquals(2, status.ahead)
        assertEquals(1, status.behind)
        assertEquals(5, status.entries.size)

        assertEquals(3, status.stagedEntries.size)
        assertEquals(3, status.unstagedEntries.size)

        val renamed = status.entries.first { it.indexStatus == 'R' }
        assertEquals("new.txt", renamed.path)
        assertEquals("old.txt", renamed.originalPath)

        val untracked = status.entries.first { it.isUntracked }
        assertEquals("scratch.py", untracked.path)
        assertEquals("?", untracked.displayBadge)

        val branchOut = """
            * main
              feature/sora-editor
              remotes/origin/main
              remotes/origin/HEAD -> origin/main
        """.trimIndent()
        val branches = IdeGitManager.parseGitBranches(branchOut)
        assertEquals(3, branches.size)
        assertTrue(branches.first { it.name == "main" }.isCurrent)
        assertFalse(branches.first { it.name == "feature/sora-editor" }.isRemote)
        assertTrue(branches.first { it.name == "origin/main" }.isRemote)
    }

    @Test
    fun gitManager_buildsQuotedCommands() {
        val repo = "/storage/emulated/0/my project"
        assertEquals(
            "git -C '/storage/emulated/0/my project' -c core.quotepath=false status --porcelain=v1 -b",
            IdeGitManager.buildStatusCommand(repo)
        )
        assertEquals(
            "git -C '/storage/emulated/0/my project' -c core.quotepath=false diff --cached --no-color -- 'src/a b.kt'",
            IdeGitManager.buildDiffCommand(repo, "src/a b.kt", staged = true)
        )
        assertEquals(
            "git -C '/storage/emulated/0/my project' add -A",
            IdeGitManager.buildStageCommand(repo, null)
        )
        assertEquals(
            "git -C '/storage/emulated/0/my project' commit -m 'fix: it'\\''s ok'",
            IdeGitManager.buildCommitCommand(repo, "fix: it's ok")
        )
        assertEquals(
            "git -C '/storage/emulated/0/my project' checkout -b 'feat/git-panel'",
            IdeGitManager.buildCheckoutCommand(repo, "feat/git-panel", createNew = true)
        )
        assertEquals(
            "git -C '/storage/emulated/0/my project' checkout 'feature/ui'",
            IdeGitManager.buildCheckoutCommand(repo, "origin/feature/ui", createNew = false)
        )
    }
    @Test
    fun gitManager_findsGitRootFromNestedSubdirectory() {
        val repoRoot = tempFolder.newFolder("nested_git_repo")
        File(repoRoot, ".git").mkdirs()
        val nested = File(repoRoot, "app/src/main").apply { mkdirs() }

        val found = IdeGitManager.findGitRoot(nested)
        assertEquals(repoRoot.canonicalPath, found?.canonicalPath)
    }
}
