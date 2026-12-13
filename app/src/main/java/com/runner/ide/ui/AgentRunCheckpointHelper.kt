package com.runner.ide.ui

import com.runner.ide.data.db.ActiveAgentRunEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Утилиты для Room-чекпоинта активного хода агента:
 * сериализация выполненных tool-calls и сборка безопасного промпта
 * продолжения, чтобы после убийства процесса Android не дублировались
 * уже выполненные файловые операции.
 */
object AgentRunCheckpointHelper {

    private const val MAX_RECORDED_CALLS = 40

    data class CompletedToolCallRecord(
        val toolName: String,
        val summary: String,
        val succeeded: Boolean,
        val at: Long
    )

    fun summarizeToolCallArgs(toolName: String, argsJson: String): String {
        val clean = toolName.substringAfterLast(':').trim()
        val obj = try {
            if (argsJson.isBlank()) JSONObject() else JSONObject(argsJson)
        } catch (_: Exception) {
            JSONObject()
        }
        val path = obj.optString("path").ifBlank { obj.optString("source_path") }.trim()
        val dest = obj.optString("destination_path").ifBlank { obj.optString("dest_path") }.trim()
        val cmd = obj.optString("command").replace(Regex("\\s+"), " ").trim()
        val url = obj.optString("url").trim()
        return when {
            path.isNotBlank() && dest.isNotBlank() -> "$path -> $dest"
            path.isNotBlank() -> path
            cmd.isNotBlank() -> cmd.take(90)
            url.isNotBlank() -> url.take(90)
            else -> clean
        }
    }

    fun appendCompletedToolCall(
        existingJson: String,
        toolName: String,
        argsJson: String,
        succeeded: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val cleanTool = toolName.substringAfterLast(':').trim().ifBlank { toolName.trim() }
        val summary = summarizeToolCallArgs(cleanTool, argsJson)
        val arr = try {
            if (existingJson.isBlank()) JSONArray() else JSONArray(existingJson)
        } catch (_: Exception) {
            JSONArray()
        }
        arr.put(
            JSONObject().apply {
                put("tool", cleanTool)
                put("summary", summary)
                put("ok", succeeded)
                put("at", nowMillis)
            }
        )
        // Ограничиваем длину списка последними MAX_RECORDED_CALLS записями.
        val trimmed = if (arr.length() <= MAX_RECORDED_CALLS) {
            arr
        } else {
            JSONArray().apply {
                for (i in (arr.length() - MAX_RECORDED_CALLS) until arr.length()) {
                    put(arr.get(i))
                }
            }
        }
        return trimmed.toString()
    }

    fun parseCompletedToolCalls(json: String): List<CompletedToolCallRecord> {
        if (json.isBlank()) return emptyList()
        val arr = try {
            JSONArray(json)
        } catch (_: Exception) {
            return emptyList()
        }
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val tool = obj.optString("tool").trim()
                if (tool.isEmpty()) continue
                add(
                    CompletedToolCallRecord(
                        toolName = tool,
                        summary = obj.optString("summary").trim(),
                        succeeded = obj.optBoolean("ok", true),
                        at = obj.optLong("at", 0L)
                    )
                )
            }
        }
    }

    /**
     * Формирует промпт продолжения после прерывания процесса системой.
     * Явно перечисляет уже выполненные инструменты, чтобы агент не повторял
     * файловые мутации (write_file, edit_file, delete_file, move_file, create_dir).
     */
    fun buildResumePrompt(run: ActiveAgentRunEntity): String {
        val completed = parseCompletedToolCalls(run.completedToolCallsJson)
        return buildString {
            append("Продолжи прерванную системой задачу (остановились на шаге ")
            append(run.stepIndex)
            if (run.statusText.isNotBlank()) {
                append(": ").append(run.statusText)
            }
            append(").\n")
            if (run.currentPlanStep.isNotBlank()) {
                append("Текущий шаг плана: ").append(run.currentPlanStep).append("\n")
            }
            if (completed.isNotEmpty()) {
                append("Уже выполненные операции (НЕ дублируй эти файловые изменения повторно, сначала проверь текущее состояние если нужно):\n")
                completed.takeLast(15).forEach { rec ->
                    val mark = if (rec.succeeded) "OK" else "ERR"
                    append("- [").append(mark).append("] ").append(rec.toolName)
                    if (rec.summary.isNotBlank() && rec.summary != rec.toolName) {
                        append(": ").append(rec.summary)
                    }
                    append("\n")
                }
            }
            if (run.userPrompt.isNotBlank()) {
                append("Исходный запрос пользователя: ").append(run.userPrompt)
            }
        }.trim()
    }
}
