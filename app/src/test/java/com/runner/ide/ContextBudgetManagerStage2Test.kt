package com.runner.ide

import com.runner.ide.data.AppSettings
import com.runner.ide.data.ContextBudgetManager
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Тесты Этапа 2.3:
 * - Ступень 1: сжатие длинных выводов инструментов старше N ходов без потери сообщений;
 * - Ступень 2: суммаризация ранней части диалога с сохранением цели и изменённых файлов;
 * - Настройка порога сжатия контекста в AppSettings.
 */
class ContextBudgetManagerStage2Test {

    @Test
    fun stage1CompressesOldVerboseToolOutputsBeforeDroppingMessages() {
        val longFileOutput = buildString {
            appendLine("resolved_path: /workspace/BigFile.kt")
            for (i in 1..120) {
                appendLine("line $i: val value$i = \"some payload text for context budget test\"")
            }
        }

        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", "You are RunnerIDE assistant."))
            // Ход 1 (старый)
            put(JSONObject().put("role", "user").put("content", "Прочитай BigFile.kt"))
            put(
                JSONObject().put("role", "assistant").put("content", "").put(
                    "tool_calls",
                    JSONArray().put(
                        JSONObject().put("id", "tc1").put("type", "function").put(
                            "function",
                            JSONObject().put("name", "read_file").put("arguments", """{"path":"/workspace/BigFile.kt"}""")
                        )
                    )
                )
            )
            put(
                JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", "tc1")
                    .put("name", "read_file")
                    .put("content", longFileOutput)
            )
            put(JSONObject().put("role", "assistant").put("content", "Прочитал BigFile.kt."))
            // Ход 2
            put(JSONObject().put("role", "user").put("content", "Проверь зависимости"))
            put(JSONObject().put("role", "assistant").put("content", "Зависимости в порядке."))
            // Ход 3 (последний, защищённый хвост)
            put(JSONObject().put("role", "user").put("content", "Добавь логирование"))
        }

        val fullLen = messages.toString().length
        assertTrue(fullLen > 4500)

        // Ставим бюджет так, чтобы после сжатия вывода read_file диалог поместился целиком без удаления реплик.
        val trimmed = ContextBudgetManager.trimMessagesToBudget(
            messages = messages,
            budgetChars = 2500,
            compressToolsOlderThanTurns = 2
        )

        // Все 8 сообщений сохранились, но tool-вывод из хода 1 сжат до сводки.
        assertEquals(messages.length(), trimmed.length())
        val compressedToolContent = trimmed.getJSONObject(3).getString("content")
        assertTrue(compressedToolContent.startsWith("[Сжатый вывод read_file"))
        assertTrue(compressedToolContent.contains("/workspace/BigFile.kt"))
        assertTrue(compressedToolContent.contains("пропущено строк"))
        assertTrue(compressedToolContent.length < longFileOutput.length / 3)
    }

    @Test
    fun stage2SummaryPreservesModifiedFilesAndGoalsWhenOverBudget() {
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", "System prompt."))
            // Ход 1: агент изменил AuthManager.kt и UserRepo.kt
            put(JSONObject().put("role", "user").put("content", "Почини авторизацию в AuthManager и UserRepo"))
            put(
                JSONObject().put("role", "assistant").put("content", "Обновил токен-рефреш и кеш пользователя.").put(
                    "tool_calls",
                    JSONArray()
                        .put(
                            JSONObject().put("id", "tc_w1").put("type", "function").put(
                                "function",
                                JSONObject().put("name", "edit_file").put("arguments", """{"path":"/workspace/AuthManager.kt"}""")
                            )
                        )
                        .put(
                            JSONObject().put("id", "tc_w2").put("type", "function").put(
                                "function",
                                JSONObject().put("name", "write_file").put("arguments", """{"path":"/workspace/UserRepo.kt"}""")
                            )
                        )
                )
            )
            put(JSONObject().put("role", "tool").put("tool_call_id", "tc_w1").put("name", "edit_file").put("content", "resolved_path: /workspace/AuthManager.kt\nOK " + "x".repeat(900)))
            put(JSONObject().put("role", "tool").put("tool_call_id", "tc_w2").put("name", "write_file").put("content", "resolved_path: /workspace/UserRepo.kt\nOK " + "y".repeat(900)))
            // Ход 2
            put(JSONObject().put("role", "user").put("content", "Добавь подробное описание архитектуры " + "z".repeat(700)))
            put(JSONObject().put("role", "assistant").put("content", "Архитектура обновлена: " + "w".repeat(700)))
            // Ход 3 (хвост)
            put(JSONObject().put("role", "user").put("content", "Запусти финальную проверку"))
        }

        val trimmed = ContextBudgetManager.trimMessagesToBudget(
            messages = messages,
            budgetChars = 1500,
            compressToolsOlderThanTurns = 1
        )

        // После system-сообщения вставлено резюме с целью и списком изменённых файлов.
        assertTrue(trimmed.length() >= 3)
        val summaryMsg = trimmed.getJSONObject(1)
        assertEquals("system", summaryMsg.getString("role"))
        val summaryText = summaryMsg.getString("content")
        assertTrue("Резюме должно содержать блок изменённых файлов: $summaryText", summaryText.contains("Изменённые файлы"))
        assertTrue(summaryText.contains("/workspace/AuthManager.kt"))
        assertTrue(summaryText.contains("/workspace/UserRepo.kt"))
        assertTrue(summaryText.contains("Почини авторизацию"))
    }

    @Test
    fun appSettingsExposesCompressionThresholdDefaultAndPresets() {
        val defaults = AppSettings()
        assertEquals(75, defaults.contextCompressionThresholdPercent)
        assertTrue(AppSettings.CONTEXT_COMPRESSION_THRESHOLD_PRESETS.containsAll(listOf(60, 75, 85, 90)))
    }
}
