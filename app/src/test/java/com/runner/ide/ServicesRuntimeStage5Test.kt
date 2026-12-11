package com.runner.ide

import com.runner.ide.service.AgentExecutionService
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.util.VoiceManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Регрессионные тесты Android-сервисов и runtime (этап 5):
 * счётчик активных задач AgentExecutionService, TermuxBridge (версии и коды ошибок)
 * и разбивка длинного текста для TTS.
 */
class ServicesRuntimeStage5Test {

    // --- AgentExecutionService: защита от гонки activeTasks ---

    @Test
    fun agentExecutionService_releaseRaceDoesNotKillConcurrentlyStartedTask() {
        AgentExecutionService.resetActiveTasksForTest()
        try {
            // Задача A стартовала (0 -> 1)
            assertEquals(1, AgentExecutionService.markTaskStarted())
            assertFalse(AgentExecutionService.shouldStopServiceOnRelease())

            // Задача A завершилась (1 -> 0) и поставила ACTION_RELEASE в очередь
            assertTrue(AgentExecutionService.markTaskReleased())

            // Пока ACTION_RELEASE в очереди, задача B стартовала (0 -> 1)
            assertEquals(1, AgentExecutionService.markTaskStarted())

            // Доставка отложенного ACTION_RELEASE НЕ должна гасить службу или обнулять счётчик
            assertFalse(AgentExecutionService.shouldStopServiceOnRelease())
            assertEquals(1, AgentExecutionService.activeTaskCountForTest())

            // Задача B завершилась (1 -> 0) -> теперь службу можно гасить
            assertTrue(AgentExecutionService.markTaskReleased())
            assertTrue(AgentExecutionService.shouldStopServiceOnRelease())
            assertEquals(0, AgentExecutionService.activeTaskCountForTest())

            // Лишний release не уводит счётчик в минус
            assertFalse(AgentExecutionService.markTaskReleased())
            assertEquals(0, AgentExecutionService.activeTaskCountForTest())
        } finally {
            AgentExecutionService.resetActiveTasksForTest()
        }
    }

    // --- TermuxBridge: версии с суффиксами и коды ошибок ---

    @Test
    fun termuxBridge_supportsResultCallback_handlesSuffixVersions() {
        assertTrue(TermuxBridge.supportsResultCallback(null))
        assertTrue(TermuxBridge.supportsResultCallback(""))
        assertTrue(TermuxBridge.supportsResultCallback("0.109"))
        assertTrue(TermuxBridge.supportsResultCallback("0.118.1"))
        assertTrue(TermuxBridge.supportsResultCallback("0.118-beta1"))
        assertTrue(TermuxBridge.supportsResultCallback("0.118+github"))
        assertTrue(TermuxBridge.supportsResultCallback("v0.119.0-rc2"))
        assertTrue(TermuxBridge.supportsResultCallback("1.0-rc1"))

        assertFalse(TermuxBridge.supportsResultCallback("0.108"))
        assertFalse(TermuxBridge.supportsResultCallback("0.108-beta2"))
        assertFalse(TermuxBridge.supportsResultCallback("0.95"))
    }

    @Test
    fun termuxBridge_formatResult_distinguishesSuccessFromMissingBundleAndCancelled() {
        val ok = TermuxBridge.formatResult(
            TermuxBridge.TermuxResult(
                stdout = "hello",
                stderr = "",
                exitCode = 0,
                err = TermuxBridge.ERRNO_SUCCESS,
                errMsg = ""
            ),
            label = "Termux"
        )
        assertTrue(ok.startsWith("Выполнено (код 0) [Termux]:"))
        assertTrue(ok.contains("hello"))

        // Отсутствующий result bundle (ERRNO_FAILED) обязан считаться ошибкой Termux
        val missingBundle = TermuxBridge.formatResult(
            TermuxBridge.TermuxResult(
                stdout = "",
                stderr = "Termux не вернул result bundle",
                exitCode = -1,
                err = TermuxBridge.ERRNO_FAILED,
                errMsg = "Termux не вернул result bundle"
            ),
            label = "Termux"
        )
        assertTrue(missingBundle.startsWith("Ошибка Termux:"))
        assertFalse(missingBundle.startsWith("Выполнено"))

        // err == 0 в Termux — это ERRNO_CANCELLED, а не успех
        val cancelled = TermuxBridge.formatResult(
            TermuxBridge.TermuxResult(
                stdout = "",
                stderr = "",
                exitCode = -1,
                err = 0,
                errMsg = ""
            ),
            label = "Termux"
        )
        assertTrue(cancelled.startsWith("Ошибка Termux:"))
    }

    // --- VoiceManager: разбивка длинных текстов для TTS ---

    @Test
    fun voiceManager_splitTextForTts_keepsAllChunksWithinLimit() {
        assertTrue(VoiceManager.splitTextForTts("   ", 100).isEmpty())
        assertEquals(listOf("Короткая фраза."), VoiceManager.splitTextForTts("Короткая фраза.", 100))

        // Длинный текст с предложениями > 3800 символов
        val sentence = "Это тестовое предложение для проверки корректного разбиения длинного ответа. "
        val longText = sentence.repeat(120) // ~9240 символов
        val chunks = VoiceManager.splitTextForTts(longText, maxChunkLength = 500)

        assertTrue("Ожидалось несколько фрагментов", chunks.size > 10)
        chunks.forEach { chunk ->
            assertTrue("Фрагмент не должен быть пустым", chunk.isNotEmpty())
            assertTrue("Фрагмент превысил лимит: ${chunk.length}", chunk.length <= 500)
        }
        assertEquals(
            longText.trim().replace(Regex("\\s+"), " "),
            chunks.joinToString(" ").replace(Regex("\\s+"), " ")
        )

        // Сплошная строка без пробелов не зацикливается
        val unbroken = "a".repeat(350)
        val hardChunks = VoiceManager.splitTextForTts(unbroken, maxChunkLength = 100)
        assertEquals(4, hardChunks.size)
        assertEquals(unbroken, hardChunks.joinToString(""))
    }
}
