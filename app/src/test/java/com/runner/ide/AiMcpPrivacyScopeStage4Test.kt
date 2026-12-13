package com.runner.ide

import com.runner.ide.data.AIResponseResult
import com.runner.ide.data.AnthropicMessagesAdapter
import com.runner.ide.data.ChatRepository
import com.runner.ide.data.DisclosureKind
import com.runner.ide.data.GenerationMetrics
import com.runner.ide.data.PrivacyAuditStore
import com.runner.ide.data.Provider
import com.runner.ide.data.ProviderKind
import com.runner.ide.data.ProviderStore
import com.runner.ide.data.ReasoningEffort
import com.runner.ide.data.isApiKeyOptional
import com.runner.ide.data.isLocalInferenceUrl
import com.runner.ide.tools.McpClient
import com.runner.ide.tools.McpResourcesAndPrompts
import com.runner.ide.tools.McpServerConfig
import com.runner.ide.tools.TaskScopeDecision
import com.runner.ide.tools.TaskScopeGuard
import com.runner.ide.tools.ToolDispatcher
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class AiMcpPrivacyScopeStage4Test {

    @After
    fun tearDown() {
        PrivacyAuditStore.clearAll()
        McpClient.clearCacheForTest()
    }

    @Test
    fun anthropicAdapter_buildsCachingBreakpointsAndParsesToolUse() {
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", "Системные инструкции"))
            put(JSONObject().put("role", "user").put("content", "Первый вопрос"))
            put(JSONObject().put("role", "assistant").put("content", "Первый ответ"))
            put(JSONObject().put("role", "user").put("content", "Прочитай файл"))
        }
        val tools = JSONArray().put(
            JSONObject()
                .put("type", "function")
                .put(
                    "function",
                    JSONObject()
                        .put("name", "read_file")
                        .put("description", "Читает файл")
                        .put("parameters", JSONObject().put("type", "object"))
                )
        )

        val prepared = AnthropicMessagesAdapter.buildRequestBody(
            model = "claude-sonnet-4-5",
            messages = messages,
            tools = tools,
            temperature = 0.2,
            allowTemperature = true,
            maxTokens = 4096,
            streaming = true,
            enablePromptCaching = true,
            allowThinking = true,
            forceThinking = true,
            reasoningEffort = ReasoningEffort.MEDIUM
        )

        val body = prepared.body
        assertTrue(body.has("system"))
        val sysBlock = body.getJSONArray("system").getJSONObject(0)
        assertEquals("ephemeral", sysBlock.getJSONObject("cache_control").getString("type"))
        val toolBlock = body.getJSONArray("tools").getJSONObject(0)
        assertEquals("ephemeral", toolBlock.getJSONObject("cache_control").getString("type"))
        assertTrue(prepared.thinkingEnabled)

        val responseJson = """
            {
              "id": "msg_123",
              "type": "message",
              "role": "assistant",
              "stop_reason": "tool_use",
              "usage": {
                "input_tokens": 120,
                "cache_creation_input_tokens": 800,
                "cache_read_input_tokens": 400,
                "output_tokens": 45
              },
              "content": [
                {"type": "thinking", "thinking": "Проверяю файл"},
                {"type": "text", "text": "Читаю"},
                {"type": "tool_use", "id": "toolu_1", "name": "read_file", "input": {"path": "a.txt"}}
              ]
            }
        """.trimIndent()
        val metrics = GenerationMetrics()
        val parsed = AnthropicMessagesAdapter.parseBlockingJson(responseJson, metrics)
        assertTrue(parsed is AIResponseResult.ToolCallsResult)
        val tcResult = parsed as AIResponseResult.ToolCallsResult
        assertEquals(1, tcResult.toolCalls.size)
        assertEquals("read_file", tcResult.toolCalls[0].name)
        assertEquals(1320, metrics.promptTokens)
        assertEquals(400, metrics.cacheReadInputTokens)
        assertEquals(800, metrics.cacheCreationInputTokens)
    }

    @Test
    fun localPresets_detectLocalUrlsAndAllowKeylessExecution() {
        assertTrue(isLocalInferenceUrl("http://127.0.0.1:11434/v1"))
        assertTrue(isLocalInferenceUrl("http://192.168.1.42:1234/v1"))
        assertTrue(isLocalInferenceUrl("http://macbook.local:8000/v1"))
        assertFalse(isLocalInferenceUrl("https://api.openai.com/v1"))

        assertTrue(isApiKeyOptional("http://192.168.0.10:11434/v1"))
        assertTrue(isApiKeyOptional("https://custom.proxy", providerId = "ollama"))
        assertFalse(isApiKeyOptional("https://api.anthropic.com/v1", providerId = "anthropic"))

        val ollama = ProviderStore.PRESETS.first { it.id == "ollama" }
        assertFalse(ollama.requiresApiKey)
        assertTrue(ollama.isReady)

        val anthropic = Provider(id = "anthropic", name = "Anthropic", baseUrl = "https://api.anthropic.com/v1")
        assertEquals(ProviderKind.ANTHROPIC, anthropic.kind)
    }

    @Test
    fun mcpClient_supports2025ProtocolHeadersResourcesAndPrompts() {
        assertEquals("2025-03-26", McpClient.PROTOCOL_VERSION)
        val cfg = McpServerConfig(
            id = "srv-1",
            name = "cf-mcp",
            url = "https://mcp.example.com/mcp",
            hasAuthToken = true,
            hasCustomHeaders = true
        )
        val restored = McpClient.parseServersJson(McpClient.serializeServersJson(listOf(cfg)))
        assertEquals(1, restored.size)
        assertTrue(restored[0].hasCustomHeaders)

        val resResp = JSONObject(
            """{"jsonrpc":"2.0","id":1,"result":{"resources":[{"uri":"file:///a.kt","name":"a.kt","mimeType":"text/plain"}]}}"""
        )
        val resources = McpResourcesAndPrompts.parseResourcesListResponse(cfg, resResp)
        assertEquals(1, resources.size)
        assertEquals("file:///a.kt", resources[0].uri)

        val prmResp = JSONObject(
            """{"jsonrpc":"2.0","id":2,"result":{"prompts":[{"name":"review","description":"Code review","arguments":[{"name":"file","required":true}]}]}}"""
        )
        val prompts = McpResourcesAndPrompts.parsePromptsListResponse(cfg, prmResp)
        assertEquals(1, prompts.size)
        assertEquals("review", prompts[0].name)

        assertTrue("mcp_list_resources" in ToolDispatcher.ALL_TOOL_NAMES)
        assertTrue("mcp_read_resource" in ToolDispatcher.ALL_TOOL_NAMES)
        assertTrue("mcp_list_prompts" in ToolDispatcher.ALL_TOOL_NAMES)
        assertTrue("mcp_get_prompt" in ToolDispatcher.ALL_TOOL_NAMES)
    }

    @Test
    fun privacyAuditStore_masksSecretsAndPurgesIncognito() {
        val secret = "sk-ant-api03-verysecretvalue123456"
        val ex = PrivacyAuditStore.recordExchange(
            providerName = "Anthropic",
            modelName = "claude-sonnet-4-5",
            protocol = "Anthropic Messages",
            method = "POST",
            url = "https://api.anthropic.com/v1/messages",
            requestHeaders = mapOf(
                "x-api-key" to secret,
                "CF-Access-Client-Secret" to "cf_secret_987654321"
            ),
            requestBody = """{"api_key":"$secret","text":"hello"}""",
            statusCode = 200,
            durationMs = 120,
            rawResponse = """{"ok":true}""",
            explicitSecrets = listOf(secret, "cf_secret_987654321"),
            isIncognito = true
        )
        assertFalse(ex.maskedRequestHeaders["x-api-key"].orEmpty().contains("verysecretvalue"))
        assertFalse(ex.maskedRequestHeaders["CF-Access-Client-Secret"].orEmpty().contains("cf_secret_987654321"))
        assertFalse(ex.maskedRequestBody.contains("verysecretvalue"))

        PrivacyAuditStore.recordDisclosure(
            sessionId = "${ChatRepository.INCOGNITO_SESSION_PREFIX}1",
            pathOrName = "/storage/emulated/0/secret.txt",
            kind = DisclosureKind.READ_FILE,
            charsSent = 500,
            providerName = "Anthropic",
            endpointUrl = "https://api.anthropic.com/v1/messages",
            isIncognito = true
        )
        assertEquals(1, PrivacyAuditStore.exchanges.value.size)
        assertEquals(1, PrivacyAuditStore.disclosures.value.size)

        PrivacyAuditStore.purgeIncognito()
        assertEquals(0, PrivacyAuditStore.exchanges.value.size)
        assertEquals(0, PrivacyAuditStore.disclosures.value.size)
    }

    @Test
    fun taskScopeGuard_allowsInsideAndDeniesOutside() {
        val tempRoot = Files.createTempDirectory("runner_scope_test").toFile()
        try {
            val scopeDir = Files.createDirectory(tempRoot.toPath().resolve("project")).toFile()
            val insideFile = scopeDir.resolve("Main.kt").apply { writeText("fun main() {}") }
            val outsideFile = tempRoot.resolve("other.txt").apply { writeText("secret") }

            val allowRead = TaskScopeGuard.evaluate(
                "read_file",
                JSONObject().put("path", insideFile.absolutePath).toString(),
                scopeDir.absolutePath
            )
            assertTrue(allowRead is TaskScopeDecision.AllowedInScope)

            val denyRead = TaskScopeGuard.evaluate(
                "read_file",
                JSONObject().put("path", outsideFile.absolutePath).toString(),
                scopeDir.absolutePath
            )
            assertTrue(denyRead is TaskScopeDecision.DeniedOutsideScope)

            val denyParent = TaskScopeGuard.evaluate(
                "run_shell_command",
                JSONObject().put("command", "cat ../other.txt").toString(),
                scopeDir.absolutePath
            )
            assertTrue(denyParent is TaskScopeDecision.DeniedOutsideScope)

            val denyGlobal = TaskScopeGuard.evaluate(
                "find_largest_files",
                "{}",
                scopeDir.absolutePath
            )
            assertTrue(denyGlobal is TaskScopeDecision.DeniedOutsideScope)

            val denyShizuku = TaskScopeGuard.evaluate(
                "shizuku_run",
                JSONObject().put("command", "pm list packages").toString(),
                scopeDir.absolutePath
            )
            assertTrue(denyShizuku is TaskScopeDecision.DeniedOutsideScope)
            assertNotNull(denyShizuku)
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
