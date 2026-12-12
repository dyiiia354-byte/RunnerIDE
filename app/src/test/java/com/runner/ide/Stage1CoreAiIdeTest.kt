package com.runner.ide

import com.runner.ide.data.ModelCatalog
import com.runner.ide.data.ModelInfo
import com.runner.ide.data.OpenAIClient
import com.runner.ide.data.Provider
import com.runner.ide.data.ProviderStore
import com.runner.ide.data.ToolCall
import com.runner.ide.data.UsageEvent
import com.runner.ide.data.formatCostUsd
import com.runner.ide.data.totals
import com.runner.ide.tools.FileChangeTracker
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.tools.TrashStore
import com.runner.ide.ui.ChatMessage
import com.runner.ide.ui.IndexedToolCall
import com.runner.ide.ui.MessageRole
import com.runner.ide.ui.formatActionRunHeadline
import com.runner.ide.ui.formatToolStepDisplay
import com.runner.ide.ui.isFallbackTriggerError
import com.runner.ide.ui.partitionToolCallBatches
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

class Stage1CoreAiIdeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        FileChangeTracker.resetTaskCheckpointForTest()
        TrashStore.rootOverrideForTest = null
        ToolDispatcher.clearFileReadSnapshots()
    }

    @Test
    fun editFileAndReadFileRangeRegisteredInToolCatalog() {
        assertTrue("edit_file" in ToolDispatcher.ALL_TOOL_NAMES)
        assertTrue("read_file_range" in ToolDispatcher.ALL_TOOL_NAMES)
        assertTrue("read_file_range" in ToolDispatcher.CORE_TOOL_NAMES)
        assertTrue(ToolDispatcher.isCriticalOperation("edit_file"))
        assertFalse(ToolDispatcher.isCriticalOperation("read_file_range"))
        assertTrue(ToolDispatcher.isReadOnlyOperation("read_file_range"))
        assertTrue(ToolDispatcher.isReadOnlyOperation("read_file"))
        assertFalse(ToolDispatcher.isReadOnlyOperation("edit_file"))
        assertFalse(ToolDispatcher.isReadOnlyOperation("write_file"))
        assertFalse(ToolDispatcher.isReadOnlyOperation("run_shell_command"))
    }

    @Test
    fun staleFileConflictDetectedAfterExternalModification() {
        val file = tempFolder.newFile("sample.kt")
        file.writeText("val x = 1\n")
        ToolDispatcher.recordFileReadSnapshot(file)

        assertNull(ToolDispatcher.checkStaleFileConflict(file))

        file.writeText("val x = 1\nval y = 2\n")
        file.setLastModified(file.lastModified() + 5_000L)

        val conflict = ToolDispatcher.checkStaleFileConflict(file)
        assertNotNull(conflict)
        assertTrue(conflict!!.contains("Конфликт изменений"))
    }

    @Test
    fun partitionToolCallBatchesGroupsConsecutiveReadOnlyCalls() {
        val calls = listOf(
            IndexedToolCall(0, ToolCall("c1", "read_file", """{"path":"a.kt"}""")),
            IndexedToolCall(1, ToolCall("c2", "search_files", """{"query":"foo"}""")),
            IndexedToolCall(2, ToolCall("c3", "edit_file", """{"path":"a.kt","old_text":"1","new_text":"2"}""")),
            IndexedToolCall(3, ToolCall("c4", "read_file_range", """{"path":"b.kt","start_line":1,"end_line":20}""")),
            IndexedToolCall(4, ToolCall("c5", "list_dir", """{"path":"src"}"""))
        )

        val batches = partitionToolCallBatches(calls, confirmEveryStep = false)
        assertEquals(3, batches.size)
        assertTrue(batches[0].parallelReadOnly)
        assertEquals(listOf(0, 1), batches[0].items.map { it.index })
        assertFalse(batches[1].parallelReadOnly)
        assertEquals(listOf(2), batches[1].items.map { it.index })
        assertTrue(batches[2].parallelReadOnly)
        assertEquals(listOf(3, 4), batches[2].items.map { it.index })

        val confirmBatches = partitionToolCallBatches(calls, confirmEveryStep = true)
        assertEquals(5, confirmBatches.size)
        assertTrue(confirmBatches.none { it.parallelReadOnly })
    }

    @Test
    fun trashStoreTracksTurnIdAndRestoresTurnInReverseOrder() {
        TrashStore.rootOverrideForTest = tempFolder.newFolder("trash")
        val workDir = tempFolder.newFolder("work")
        val existing = File(workDir, "main.kt").apply { writeText("v1") }
        val copied = File(workDir, "copy.kt")

        TrashStore.beginGroup("task-1", turnId = "turn-42")
        val ow = TrashStore.recordOverwrite(existing)
        assertNotNull(ow)
        assertEquals("turn-42", ow!!.turnId)
        assertEquals("task-1", ow.taskId)
        existing.writeText("v2")

        copied.writeText("copied-content")
        val created = TrashStore.recordCreate(copied)
        assertNotNull(created)
        assertEquals("turn-42", created!!.turnId)
        TrashStore.endGroup("task-1")

        assertEquals(2, TrashStore.listByTurn("turn-42").size)

        val outcome = TrashStore.restoreTurn("turn-42")
        assertEquals(2, outcome.restored)
        assertEquals(0, outcome.failed)
        assertEquals("v1", existing.readText())
        assertFalse(copied.exists())
        assertTrue(TrashStore.listByTurn("turn-42").isEmpty())
    }

    @Test
    fun providerFallbackChainAndErrorTriggerWorkCorrectly() {
        val primary = Provider(
            id = "groq",
            name = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            apiKey = "sk-1",
            selectedModel = "llama-3"
        )
        val backupReady = Provider(
            id = "openrouter",
            name = "OpenRouter",
            baseUrl = "https://openrouter.ai/api/v1",
            apiKey = "sk-2",
            selectedModel = "deepseek/deepseek-chat"
        )
        val backupNoKey = Provider(
            id = "deepseek",
            name = "DeepSeek",
            baseUrl = "https://api.deepseek.com",
            apiKey = "",
            selectedModel = "deepseek-chat"
        )

        val chain = ProviderStore.buildFallbackChain(
            primaryId = "groq",
            fallbackIds = listOf("deepseek", "openrouter", "groq"),
            providers = listOf(primary, backupReady, backupNoKey)
        )
        assertEquals(listOf("groq", "openrouter"), chain.map { it.id })

        assertTrue(isFallbackTriggerError("Ошибка 429: слишком много запросов"))
        assertTrue(isFallbackTriggerError("Ключ не подошёл (401)"))
        assertTrue(isFallbackTriggerError("Сетевая ошибка: таймаут"))
        assertFalse(isFallbackTriggerError("Ошибка 400: некорректный JSON"))
    }

    @Test
    fun costEstimationAndUsageTotalsCalculateAccurately() {
        val customModel = ModelInfo(
            id = "custom/model",
            promptPricePerMillionUsd = 2.0,
            completionPricePerMillionUsd = 8.0
        )
        val cost = ModelCatalog.estimateCostUsd(
            modelId = "custom/model",
            promptTokens = 500_000L,
            completionTokens = 250_000L,
            modelInfo = customModel
        )
        assertNotNull(cost)
        assertEquals(3.0, cost!!, 0.0001)

        val freeCost = ModelCatalog.estimateCostUsd(
            modelId = "qwen/qwen3:free",
            promptTokens = 100_000L,
            completionTokens = 50_000L
        )
        assertEquals(0.0, freeCost!!, 0.0001)

        assertEquals(1.5, ModelCatalog.parseUsdPerMillion("0.0000015")!!, 0.0001)
        assertEquals("$0.0042", formatCostUsd(0.0042))
        assertEquals("<$0.0001", formatCostUsd(0.00002))

        val events = listOf(
            UsageEvent(0L, "p1", "P1", "m1", "s1", 1000, 500, estimatedCostUsd = 0.01),
            UsageEvent(0L, "p1", "P1", "m1", "s1", 2000, 1000, estimatedCostUsd = 0.025)
        )
        assertEquals(0.035, events.totals().estimatedCostUsd, 0.0001)
    }

    @Test
    fun compactHistorySummaryRetainsUserGoalsAndTools() {
        val dropped = listOf(
            JSONObject().put("role", "user").put("content", "Исправь баг в MainViewModel.kt"),
            JSONObject().put("role", "assistant").put("content", "Проверяю файл и вношу правку"),
            JSONObject().put("role", "tool").put("name", "edit_file").put("content", "OK")
        )
        val summary = OpenAIClient.buildCompactHistorySummary(dropped)
        assertTrue(summary.contains("Исправь баг в MainViewModel.kt"))
        assertTrue(summary.contains("edit_file"))
    }

    @Test
    fun agentTurnTimelineFormatsEditFileAndReadFileRange() {
        val editMsg = ChatMessage(
            id = "m1",
            role = MessageRole.TOOL_EXECUTION,
            content = "Редактирую App.kt",
            toolName = "edit_file",
            toolArgs = """{"path":"src/App.kt","old_text":"a","new_text":"b"}""",
            isRunning = false
        )
        val rangeMsg = ChatMessage(
            id = "m2",
            role = MessageRole.TOOL_EXECUTION,
            content = "Читаю строки App.kt",
            toolName = "read_file_range",
            toolArgs = """{"path":"src/App.kt","start_line":10,"end_line":40}""",
            isRunning = false
        )

        val editDisplay = formatToolStepDisplay(editMsg)
        assertEquals("Отредактировал", editDisplay.verb)
        assertEquals("App.kt", editDisplay.target)

        val rangeDisplay = formatToolStepDisplay(rangeMsg)
        assertEquals("Прочитал строки", rangeDisplay.verb)
        assertEquals("App.kt", rangeDisplay.target)

        val headline = formatActionRunHeadline(listOf(rangeMsg, editMsg))
        assertTrue(headline.contains("App.kt"))
    }
}
