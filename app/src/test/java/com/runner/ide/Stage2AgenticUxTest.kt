package com.runner.ide

import com.runner.ide.data.GitHubAuthManager
import com.runner.ide.data.MemoryStore
import com.runner.ide.data.SkillEntry
import com.runner.ide.data.SkillScope
import com.runner.ide.data.SkillsStore
import com.runner.ide.ide.IdeGitManager
import com.runner.ide.service.NotificationActionReceiver
import com.runner.ide.tools.McpClient
import com.runner.ide.tools.McpServerConfig
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.ui.commands.SlashCommandGroup
import com.runner.ide.ui.commands.SlashCommandRequests
import com.runner.ide.ui.commands.SlashCommands
import com.runner.ide.ui.components.RichChartType
import com.runner.ide.ui.components.parseRichChartSpec
import org.json.JSONObject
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

class Stage2AgenticUxTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        McpClient.clearCacheForTest()
        NotificationActionReceiver.unregisterConfirmationHandler("stage2_test_owner")
    }

    // ─────────────────────────── 2.1 SKILL.md ───────────────────────────

    @Test
    fun skillsStoreParsesYamlFrontmatterAndLoadsFromDirectories() {
        val raw = """
            ---
            name: android-release
            description: "Сборка и проверка релизного APK"
            ---
            1. Проверь versionCode.
            2. Запусти ./gradlew assembleRelease.
        """.trimIndent()

        val parsed = SkillsStore.parseSkillMarkdown(raw, fallbackName = "fallback")
        assertNotNull(parsed)
        assertEquals("android-release", parsed!!.name)
        assertEquals("Сборка и проверка релизного APK", parsed.description)
        assertTrue(parsed.body.contains("assembleRelease"))

        val globalDir = tempFolder.newFolder("global_skills")
        val projectDir = tempFolder.newFolder("project_skills")

        val gSkillDir = File(globalDir, "android-release").apply { mkdirs() }
        File(gSkillDir, "SKILL.md").writeText(raw)

        val pSkillDir = File(projectDir, "code-audit").apply { mkdirs() }
        File(pSkillDir, "SKILL.md").writeText(
            SkillsStore.formatSkillMarkdown(
                name = "code-audit",
                description = "Аудит безопасности Kotlin-кода",
                body = "Проверь SQL-инъекции и утечки ключей."
            )
        )

        val loaded = SkillsStore.loadFromDirectories(
            globalDir = globalDir,
            projectDirs = listOf(projectDir),
            disabledIds = emptySet()
        )
        assertEquals(2, loaded.size)
        assertTrue(loaded.any { it.name == "android-release" && it.scope == SkillScope.GLOBAL })
        assertTrue(loaded.any { it.name == "code-audit" && it.scope == SkillScope.PROJECT })

        val catalog = SkillsStore.buildSkillsPromptCatalog(loaded)
        assertTrue(catalog.contains("use_skill"))
        assertTrue(catalog.contains("android-release"))
        assertTrue(catalog.contains("code-audit"))
    }

    @Test
    fun slashCommandsExposeSkillsAndExpandSkillRequest() {
        val skill = SkillEntry(
            id = "global:deploy-helper",
            name = "deploy-helper",
            description = "Помощник по деплою",
            body = "Сначала прогони тесты, потом собери релиз.",
            scope = SkillScope.GLOBAL,
            dirPath = "/tmp/deploy-helper",
            filePath = "/tmp/deploy-helper/SKILL.md",
            enabled = true
        )

        val slashList = SlashCommands.fromSkills(listOf(skill), occupiedNames = setOf("help", "commit"))
        assertEquals(1, slashList.size)
        val cmd = slashList.first()
        assertEquals("deploy-helper", cmd.name)
        assertEquals(SlashCommandGroup.SKILLS, cmd.group)
        assertTrue(cmd.isSkill)

        val req = SlashCommandRequests.from(cmd, "staging")
        assertNotNull(req)
        assertTrue(req!!.prompt.contains("Сначала прогони тесты"))
        assertTrue(req.prompt.contains("staging"))
    }

    // ─────────────────────────── 2.2 ask_user & lock-screen ───────────────────────────

    @Test
    fun notificationActionReceiverDispatchesApproveAndDecline() {
        val received = mutableListOf<Pair<String?, Boolean>>()
        NotificationActionReceiver.registerConfirmationHandler("stage2_test_owner") { reqId, approved ->
            received += reqId to approved
        }

        NotificationActionReceiver.dispatchDecision("req-42", true)
        NotificationActionReceiver.dispatchDecision("req-43", false)

        assertEquals(listOf("req-42" to true, "req-43" to false), received)

        NotificationActionReceiver.unregisterConfirmationHandler("stage2_test_owner")
        NotificationActionReceiver.dispatchDecision("req-44", true)
        assertEquals(2, received.size)
    }

    // ─────────────────────────── 2.3 GitHub OAuth & Git cycle ───────────────────────────

    @Test
    fun gitHubAuthParsesDeviceCodeProfileAndRepoUrls() {
        val deviceJson = """
            {
              "device_code": "dc_12345",
              "user_code": "ABCD-1234",
              "verification_uri": "https://github.com/login/device",
              "expires_in": 900,
              "interval": 5
            }
        """.trimIndent()
        val session = GitHubAuthManager.parseDeviceCodeJson(deviceJson)
        assertEquals("dc_12345", session.deviceCode)
        assertEquals("ABCD-1234", session.userCode)
        assertEquals("https://github.com/login/device", session.verificationUri)
        assertEquals(5, session.intervalSec)

        val profileJson = """
            {
              "login": "runnerdev",
              "name": "Runner Dev",
              "email": "dev@runner.ide"
            }
        """.trimIndent()
        val profile = GitHubAuthManager.parseUserProfileJson(profileJson)
        assertEquals("runnerdev", profile.login)
        assertEquals("Runner Dev", profile.name)
        assertEquals("dev@runner.ide", profile.email)

        assertEquals("octocat" to "hello-world", GitHubAuthManager.parseGitHubOwnerRepo("https://github.com/octocat/hello-world.git"))
        assertEquals("octocat" to "hello-world", GitHubAuthManager.parseGitHubOwnerRepo("git@github.com:octocat/hello-world.git"))

        val authed = GitHubAuthManager.injectTokenIntoHttpsUrl("https://github.com/octocat/hello-world.git", "gho_secret")
        assertEquals("https://x-access-token:gho_secret@github.com/octocat/hello-world.git", authed)
    }

    @Test
    fun ideGitManagerBuildsFullCycleCommandsAndParsesLog() {
        val cloneCmd = IdeGitManager.buildCloneCommand("https://github.com/a/b.git", "/tmp/b", "tok123")
        assertTrue(cloneCmd.contains("git clone"))
        assertTrue(cloneCmd.contains("x-access-token:tok123@github.com/a/b.git"))

        val pullCmd = IdeGitManager.buildPullCommand("/repo", "https://x-access-token:tok@github.com/a/b.git")
        assertTrue(pullCmd.contains(" pull "))
        assertTrue(pullCmd.contains("x-access-token:tok@github.com/a/b.git"))

        val pushCmd = IdeGitManager.buildPushCommand("/repo", "main", "https://x-access-token:tok@github.com/a/b.git")
        assertTrue(pushCmd.contains(" push -u "))
        assertTrue(pushCmd.contains("main"))

        val cfgCmd = IdeGitManager.buildSetUserConfigCommand("/repo", "Runner Dev", "dev@runner.ide", global = false)
        assertTrue(cfgCmd.contains("user.name"))
        assertTrue(cfgCmd.contains("user.email"))

        val logCmd = IdeGitManager.buildLogCommand("/repo", limit = 15)
        assertTrue(logCmd.contains(" log -n 15 "))

        val logRaw = "a1b2c3d000000000000000000000000000000000\u001fa1b2c3d\u001fRunner Dev\u001f2 hours ago\u001ffeat: stage 2\n" +
            "d4e5f6a000000000000000000000000000000000\u001fd4e5f6a\u001fRunner Dev\u001fyesterday\u001ffix: minor"
        val entries = IdeGitManager.parseGitLog(logRaw)
        assertEquals(2, entries.size)
        assertEquals("a1b2c3d", entries[0].shortHash)
        assertEquals("feat: stage 2", entries[0].subject)
        assertEquals("d4e5f6a", entries[1].shortHash)
    }

    // ─────────────────────────── 2.4 Memory & Rich Blocks ───────────────────────────

    @Test
    fun memoryStoreSavesAppendsReadsAndDeletesTopics() {
        val memDir = tempFolder.newFolder("memory_topics")
        assertEquals("project_architecture", MemoryStore.normalizeTopicName("Project Architecture!"))

        val saved = MemoryStore.saveTopicInDir(memDir, "user-prefs", "Предпочитает Kotlin и Compose.", append = false)
        assertTrue(saved.isSuccess)
        val appended = MemoryStore.saveTopicInDir(memDir, "user-prefs", "Сборка через Termux.", append = true)
        assertTrue(appended.isSuccess)

        val loaded = MemoryStore.readTopicInDir(memDir, "user-prefs")
        assertNotNull(loaded)
        assertTrue(loaded!!.content.contains("Kotlin"))
        assertTrue(loaded.content.contains("Termux"))

        val all = MemoryStore.listTopicsInDir(memDir)
        assertEquals(1, all.size)

        val prompt = MemoryStore.buildMemoryPromptContext(all)
        assertTrue(prompt.contains("user-prefs"))
        assertTrue(prompt.contains("memory_save"))

        assertTrue(MemoryStore.deleteTopicInDir(memDir, "user-prefs"))
        assertNull(MemoryStore.readTopicInDir(memDir, "user-prefs"))
    }

    @Test
    fun markdownRichBlocksParsesChartSpecsSafely() {
        val barJson = """
            {
              "type": "bar",
              "title": "Продажи по кварталам",
              "labels": ["Q1", "Q2", "Q3"],
              "values": [12, 25, 19]
            }
        """.trimIndent()
        val bar = parseRichChartSpec(barJson)
        assertNotNull(bar)
        assertEquals(RichChartType.BAR, bar!!.type)
        assertEquals("Продажи по кварталам", bar.title)
        assertEquals(3, bar.labels.size)
        assertEquals(25.0, bar.values[1], 0.001)

        val pieJson = """
            {
              "type": "pie",
              "data": [
                {"label": "Kotlin", "value": 70},
                {"label": "XML", "value": 30}
              ]
            }
        """.trimIndent()
        val pie = parseRichChartSpec(pieJson)
        assertNotNull(pie)
        assertEquals(RichChartType.PIE, pie!!.type)
        assertEquals(listOf("Kotlin", "XML"), pie.labels)

        assertNull(parseRichChartSpec("{not valid json"))
    }

    // ─────────────────────────── 2.5 MCP, Termux Wizard & Tools ───────────────────────────

    @Test
    fun mcpClientSerializesServersParsesSseAndMarksToolsCritical() {
        val srv = McpServerConfig(
            id = "local_docs",
            name = "Local Docs",
            url = "http://127.0.0.1:8080/mcp",
            enabled = true,
            hasAuthToken = true
        )
        val serialized = McpClient.serializeServersJson(listOf(srv))
        val restored = McpClient.parseServersJson(serialized)
        assertEquals(1, restored.size)
        assertEquals("local_docs", restored[0].id)
        assertEquals("http://127.0.0.1:8080/mcp", restored[0].url)
        assertTrue(restored[0].hasAuthToken)

        val ssePayload = """
            event: message
            data: {"jsonrpc":"2.0","id":"1","result":{"tools":[{"name":"search_docs","description":"Поиск по докам","inputSchema":{"type":"object","properties":{"q":{"type":"string"}}}}]}}
        """.trimIndent()
        val rpcJson = McpClient.extractJsonFromHttpOrSse(ssePayload)
        val tools = McpClient.parseToolsListResponse(srv, rpcJson)
        assertEquals(1, tools.size)
        val tool = tools.first()
        assertTrue(McpClient.isMcpToolName(tool.qualifiedToolName))
        assertTrue(ToolDispatcher.isCriticalOperation(tool.qualifiedToolName))
        assertFalse(ToolDispatcher.isReadOnlyOperation(tool.qualifiedToolName))

        val callResultJson = JSONObject(
            """{"jsonrpc":"2.0","id":"2","result":{"content":[{"type":"text","text":"Найдено 3 совпадения"}]}}"""
        )
        val formatted = McpClient.formatToolCallResponse(tool, callResultJson)
        assertTrue(formatted.contains("Найдено 3 совпадения"))
    }

    @Test
    fun stage2ToolsRegisteredWithExpectedSafetyLevelsAndBootstrapScriptPresent() {
        assertTrue("use_skill" in ToolDispatcher.ALL_TOOL_NAMES)
        assertTrue("create_skill" in ToolDispatcher.ALL_TOOL_NAMES)
        assertTrue("ask_user" in ToolDispatcher.ALL_TOOL_NAMES)
        assertTrue("memory_save" in ToolDispatcher.ALL_TOOL_NAMES)
        assertTrue("memory_read" in ToolDispatcher.ALL_TOOL_NAMES)

        assertTrue(ToolDispatcher.isReadOnlyOperation("use_skill"))
        assertTrue(ToolDispatcher.isReadOnlyOperation("memory_read"))
        assertFalse(ToolDispatcher.isCriticalOperation("use_skill"))
        assertFalse(ToolDispatcher.isCriticalOperation("memory_read"))
        assertFalse(ToolDispatcher.isCriticalOperation("ask_user"))

        assertTrue(TermuxBridge.BOOTSTRAP_SCRIPT.contains("allow-external-apps=true"))
        assertTrue(TermuxBridge.BOOTSTRAP_SCRIPT.contains("git"))
    }
}
