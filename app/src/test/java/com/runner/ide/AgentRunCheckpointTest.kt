package com.runner.ide

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.runner.ide.data.db.ActiveAgentRunEntity
import com.runner.ide.data.db.ChatDatabase
import com.runner.ide.ui.AgentRunCheckpointHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Тесты Этапа 2.2:
 * - сохранение и восстановление Room-чекпоинта активного хода агента;
 * - учёт выполненных tool-calls и шага плана в промпте продолжения без дублирования файловых операций.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AgentRunCheckpointTest {

    @Test
    fun checkpointHelperSerializesToolCallsAndBuildsNonDuplicatingResumePrompt() {
        var json = "[]"
        json = AgentRunCheckpointHelper.appendCompletedToolCall(
            existingJson = json,
            toolName = "write_file",
            argsJson = """{"path":"/workspace/App.kt","content":"fun main() {}"}""",
            succeeded = true,
            nowMillis = 1000L
        )
        json = AgentRunCheckpointHelper.appendCompletedToolCall(
            existingJson = json,
            toolName = "edit_file",
            argsJson = """{"path":"/workspace/Utils.kt","old_text":"a","new_text":"b"}""",
            succeeded = true,
            nowMillis = 2000L
        )

        val parsed = AgentRunCheckpointHelper.parseCompletedToolCalls(json)
        assertEquals(2, parsed.size)
        assertEquals("write_file", parsed[0].toolName)
        assertEquals("/workspace/App.kt", parsed[0].summary)
        assertEquals("edit_file", parsed[1].toolName)
        assertEquals("/workspace/Utils.kt", parsed[1].summary)

        val entity = ActiveAgentRunEntity(
            sessionId = "session-1",
            userPrompt = "Добавь валидацию и покрой тестами",
            stepIndex = 3,
            statusText = "Редактирует Utils.kt",
            updatedAt = 2500L,
            turnId = "turn-99",
            completedToolCallsJson = json,
            currentPlanStep = "Шаг 2: написать юнит-тесты",
            status = ActiveAgentRunEntity.STATUS_RUNNING
        )

        val resumePrompt = AgentRunCheckpointHelper.buildResumePrompt(entity)
        assertTrue(resumePrompt.contains("шаге 3"))
        assertTrue(resumePrompt.contains("Шаг 2: написать юнит-тесты"))
        assertTrue(resumePrompt.contains("НЕ дублируй"))
        assertTrue(resumePrompt.contains("/workspace/App.kt"))
        assertTrue(resumePrompt.contains("/workspace/Utils.kt"))
        assertTrue(resumePrompt.contains("Добавь валидацию и покрой тестами"))
    }

    @Test
    fun roomPersistsRestoresAndDeletesInterruptedAgentRunCheckpoint() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = Room.inMemoryDatabaseBuilder(app, ChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.chatDao()
            val completedJson = AgentRunCheckpointHelper.appendCompletedToolCall(
                existingJson = "[]",
                toolName = "create_dir",
                argsJson = """{"path":"/workspace/feature"}""",
                succeeded = true
            )
            val run = ActiveAgentRunEntity(
                sessionId = "sess-crash-1",
                userPrompt = "Создай модуль feature",
                stepIndex = 2,
                statusText = "Создаёт папку feature",
                updatedAt = 5000L,
                turnId = "turn-crash-1",
                completedToolCallsJson = completedJson,
                currentPlanStep = "Создание структуры каталогов",
                status = ActiveAgentRunEntity.STATUS_RUNNING
            )
            dao.upsertActiveAgentRun(run)

            val restored = dao.getLatestActiveAgentRun()
            assertNotNull(restored)
            assertEquals("sess-crash-1", restored!!.sessionId)
            assertEquals("turn-crash-1", restored.turnId)
            assertEquals(ActiveAgentRunEntity.STATUS_RUNNING, restored.status)
            assertEquals("Создание структуры каталогов", restored.currentPlanStep)
            assertEquals(1, AgentRunCheckpointHelper.parseCompletedToolCalls(restored.completedToolCallsJson).size)

            dao.deleteActiveAgentRun("sess-crash-1")
            assertNull(dao.getLatestActiveAgentRun())
        } finally {
            db.close()
        }
    }
}
