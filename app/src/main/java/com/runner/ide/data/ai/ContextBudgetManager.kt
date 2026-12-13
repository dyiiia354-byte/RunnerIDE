package com.runner.ide.data

import org.json.JSONArray
import org.json.JSONObject

internal object ContextBudgetManager {

    private const val TOOL_OUTPUT_COMPRESS_MIN_CHARS = 600
    private const val TOOL_SUMMARY_HEAD_LINES = 4
    private const val TOOL_SUMMARY_TAIL_LINES = 3

    private val VERBOSE_TOOL_NAMES = setOf(
        "read_file",
        "read_file_range",
        "run_shell_command",
        "termux_run",
        "shizuku_run",
        "web_fetch",
        "web_search",
        "search_files",
        "list_files",
        "grep_search"
    )

    private val MUTATING_FILE_TOOLS = setOf(
        "write_file",
        "edit_file",
        "delete_file",
        "move_file",
        "copy_file",
        "create_dir"
    )

    /**
     * Проверяет историю сообщений перед отправкой.
     * Для Gemini гарантирует наличие thought_signature у всех tool_calls в роли assistant.
     */
    fun sanitizeMessages(
        messages: JSONArray,
        isGemini: Boolean,
        forceSkipValidator: Boolean
    ): JSONArray {
        val output = JSONArray()
        for (i in 0 until messages.length()) {
            val msg = messages.optJSONObject(i) ?: continue
            val copy = JSONObject(msg.toString())

            if (isGemini && copy.optNullableString("role") == "assistant") {
                val toolCalls = copy.optJSONArray("tool_calls")
                if (toolCalls != null && toolCalls.length() > 0) {
                    var defaultSig: String? = null
                    for (j in 0 until toolCalls.length()) {
                        val tc = toolCalls.optJSONObject(j) ?: continue

                        val sig = if (forceSkipValidator) {
                            OpenAIClient.GEMINI_THOUGHT_SIGNATURE_BYPASS
                        } else {
                            tc.optJSONObject("extra_content")?.optJSONObject("google")?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                                ?: tc.optJSONObject("extra_content")?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                                ?: tc.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                                ?: copy.optJSONObject("extra_content")?.optJSONObject("google")?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                                ?: copy.optJSONObject("extra_content")?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                                ?: OpenAIClient.GEMINI_THOUGHT_SIGNATURE_BYPASS
                        }

                        if (defaultSig == null) defaultSig = sig

                        val extra = tc.optJSONObject("extra_content") ?: JSONObject()
                        val google = extra.optJSONObject("google") ?: JSONObject()
                        google.put("thought_signature", sig)
                        extra.put("google", google)
                        tc.put("extra_content", extra)
                        tc.put("thought_signature", sig)
                    }

                    if (!copy.has("extra_content") && defaultSig != null) {
                        copy.put(
                            "extra_content",
                            JSONObject().put("google", JSONObject().put("thought_signature", defaultSig))
                        )
                    }
                }
            }

            output.put(copy)
        }
        return output
    }

    /**
     * Двухступенчатое управление контекстным окном:
     * 1. Сначала сжимает длинные выводы инструментов (`read_file`, `run_shell_command`, `web_fetch` и др.)
     *    старше [compressToolsOlderThanTurns] ходов пользователя до короткой сводки
     *    (путь/команда, статус, первые и последние строки), сохраняя структуру диалога целиком.
     * 2. Если контекст всё ещё превышает [budgetChars], вытесняет самые старые не-защищённые
     *    сообщения/группы tool_calls и подставляет компактное резюме ранней части диалога
     *    (цель, изменённые файлы, принятые решения).
     *
     * Инварианты:
     * - system-сообщение (индекс 0) остаётся всегда;
     * - хвост диалога (от последнего сообщения пользователя) сохраняется целиком;
     * - assistant с tool_calls и его ответы tool — неделимая группа.
     */
    fun trimMessagesToBudget(
        messages: JSONArray,
        budgetChars: Int,
        compressToolsOlderThanTurns: Int = 2
    ): JSONArray {
        if (budgetChars <= 0 || messages.length() <= 1) return messages

        val originalAll = (0 until messages.length()).mapNotNull { messages.optJSONObject(it) }
        if (originalAll.size != messages.length()) return messages

        var itemChars = IntArray(originalAll.size) { originalAll[it].toString().length }
        var totalChars = 2 + itemChars.sum() + (originalAll.size - 1).coerceAtLeast(0)
        if (totalChars <= budgetChars) return messages

        // Последнее сообщение пользователя: всё от него и до конца — неприкосновенно.
        var tailStart = -1
        for (i in originalAll.indices.reversed()) {
            if (originalAll[i].optNullableString("role") == "user") {
                tailStart = i
                break
            }
        }

        // Ступень 1: сжимаем длинные выводы инструментов старше N ходов.
        val stage1Result = compressOlderToolOutputs(
            messages = originalAll,
            tailStart = tailStart,
            olderThanUserTurns = compressToolsOlderThanTurns
        )
        val all = stage1Result.messages
        if (stage1Result.anyCompressed) {
            itemChars = IntArray(all.size) { all[it].toString().length }
            totalChars = 2 + itemChars.sum() + (all.size - 1).coerceAtLeast(0)
            if (totalChars <= budgetChars) {
                return JSONArray().apply { all.forEach { put(it) } }
            }
        }

        // Ступень 2: вытесняем старые сообщения/группы и подставляем компактное резюме.
        data class ToolGroup(val start: Int, val endInclusive: Int)

        val groups = mutableListOf<ToolGroup>()
        val inGroup = BooleanArray(all.size)
        var i = 0
        while (i < all.size) {
            val role = all[i].optNullableString("role")
            if (role == "assistant" && (all[i].optJSONArray("tool_calls")?.length() ?: 0) > 0) {
                var j = i + 1
                while (j < all.size && all[j].optNullableString("role") == "tool") j++
                if (j > i + 1) {
                    groups += ToolGroup(i, j - 1)
                    for (k in i until j) inGroup[k] = true
                }
                i = j
            } else {
                i++
            }
        }

        val keep = BooleanArray(all.size) { true }
        var keptCount = all.size
        var anyDropped = false

        fun dropIndex(idx: Int) {
            if (!keep[idx]) return
            keep[idx] = false
            totalChars -= itemChars[idx] + if (keptCount > 1) 1 else 0
            keptCount--
            anyDropped = true
        }

        i = 0
        while (i < all.size && totalChars > budgetChars) {
            val protected = i == 0 || (tailStart >= 0 && i >= tailStart)
            if (protected) {
                i++
                continue
            }

            if (inGroup[i]) {
                val group = groups.firstOrNull { it.start == i }
                if (group != null) {
                    val canDrop = (group.start..group.endInclusive).none {
                        it == 0 || (tailStart >= 0 && it >= tailStart)
                    }
                    if (canDrop) {
                        for (k in group.start..group.endInclusive) dropIndex(k)
                    }
                    i = group.endInclusive + 1
                    continue
                }
                // tool-ответ без своего assistant — битая история, убираем.
                dropIndex(i)
                i++
                continue
            }

            dropIndex(i)
            i++
        }

        if (!anyDropped) {
            return if (stage1Result.anyCompressed) {
                JSONArray().apply { all.forEach { put(it) } }
            } else {
                messages
            }
        }

        val dropped = all.indices.filter { !keep[it] }.map { all[it] }
        val summaryBudget = ((budgetChars - totalChars).coerceAtLeast(0)).coerceAtMost(2400)
        val summaryText = if (summaryBudget >= 320) {
            buildCompactHistorySummary(dropped, maxSummaryChars = summaryBudget - 80)
        } else {
            ""
        }

        return JSONArray().apply {
            var summaryInserted = false
            for (idx in all.indices) {
                if (keep[idx]) {
                    put(all[idx])
                    if (idx == 0 && !summaryInserted && summaryText.isNotBlank()) {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", summaryText)
                        })
                        summaryInserted = true
                    }
                }
            }
        }
    }

    internal data class ToolCompressionResult(
        val messages: List<JSONObject>,
        val anyCompressed: Boolean,
        val compressedCount: Int
    )

    /**
     * Ступень 1: сжимает длинные выводы инструментов старше [olderThanUserTurns] ходов
     * до компактной сводки (инструмент, путь/команда, статус, первые и последние строки).
     */
    internal fun compressOlderToolOutputs(
        messages: List<JSONObject>,
        tailStart: Int,
        olderThanUserTurns: Int = 2
    ): ToolCompressionResult {
        if (messages.isEmpty()) return ToolCompressionResult(messages, false, 0)

        // Собираем индексы user-сообщений, чтобы определить границу «старше N ходов».
        val userIndices = messages.indices.filter { idx ->
            idx > 0 && messages[idx].optNullableString("role") == "user"
        }
        val compressCutoff = when {
            userIndices.size > olderThanUserTurns -> userIndices[userIndices.size - olderThanUserTurns]
            tailStart > 0 -> tailStart
            else -> return ToolCompressionResult(messages, false, 0)
        }

        // Карта tool_call_id -> (toolName, targetHint) из assistant.tool_calls для информативной сводки.
        val callMeta = mutableMapOf<String, Pair<String, String>>()
        for (msg in messages) {
            if (msg.optNullableString("role") == "assistant") {
                val tcs = msg.optJSONArray("tool_calls") ?: continue
                for (k in 0 until tcs.length()) {
                    val tc = tcs.optJSONObject(k) ?: continue
                    val id = tc.optString("id").trim()
                    val fn = tc.optJSONObject("function") ?: continue
                    val name = fn.optString("name").substringAfterLast(':').trim()
                    val argsRaw = fn.optString("arguments").trim()
                    if (id.isNotEmpty() && name.isNotEmpty()) {
                        callMeta[id] = name to extractTargetHint(argsRaw)
                    }
                }
            }
        }

        var anyCompressed = false
        var compressedCount = 0
        val out = ArrayList<JSONObject>(messages.size)
        for (idx in messages.indices) {
            val msg = messages[idx]
            val role = msg.optNullableString("role")
            val isProtected = idx == 0 || idx >= compressCutoff || (tailStart >= 0 && idx >= tailStart)
            if (!isProtected && role == "tool") {
                val content = msg.optNullableString("content").orEmpty()
                val callId = msg.optNullableString("tool_call_id").orEmpty()
                val meta = callMeta[callId]
                val toolName = (msg.optNullableString("name")?.substringAfterLast(':')?.trim().orEmpty())
                    .ifBlank { meta?.first.orEmpty() }
                val shouldCompress = content.length > TOOL_OUTPUT_COMPRESS_MIN_CHARS &&
                    !content.startsWith("[Сжатый вывод ") &&
                    (toolName.isBlank() || toolName in VERBOSE_TOOL_NAMES || content.length > TOOL_OUTPUT_COMPRESS_MIN_CHARS * 2)

                if (shouldCompress) {
                    val compressed = summarizeToolOutput(
                        toolName = toolName.ifBlank { "tool" },
                        targetHint = meta?.second.orEmpty(),
                        rawOutput = content
                    )
                    if (compressed.length < content.length) {
                        val copy = JSONObject(msg.toString())
                        copy.put("content", compressed)
                        out.add(copy)
                        anyCompressed = true
                        compressedCount++
                        continue
                    }
                }
            }
            out.add(msg)
        }
        return ToolCompressionResult(out, anyCompressed, compressedCount)
    }

    internal fun summarizeToolOutput(
        toolName: String,
        targetHint: String,
        rawOutput: String
    ): String {
        val lines = rawOutput.lines()
        val resolvedPath = lines.firstOrNull { it.startsWith("resolved_path:") }
            ?.substringAfter("resolved_path:")?.trim().orEmpty()
        val target = targetHint.ifBlank { resolvedPath }
        val isError = rawOutput.contains("Ошибка", ignoreCase = true) ||
            rawOutput.contains("exit_code: ", ignoreCase = true) && !rawOutput.contains("exit_code: 0") ||
            rawOutput.startsWith("Error:", ignoreCase = true)
        val status = if (isError) "Ошибка" else "OK"

        val meaningful = lines.filter { it.isNotBlank() }
        val head = meaningful.take(TOOL_SUMMARY_HEAD_LINES).map { it.take(140) }
        val tail = if (meaningful.size > TOOL_SUMMARY_HEAD_LINES + TOOL_SUMMARY_TAIL_LINES) {
            meaningful.takeLast(TOOL_SUMMARY_TAIL_LINES).map { it.take(140) }
        } else {
            emptyList()
        }
        val skipped = (meaningful.size - head.size - tail.size).coerceAtLeast(0)

        return buildString {
            append("[Сжатый вывод ").append(toolName)
            if (target.isNotBlank()) append(" · ").append(target.take(90))
            append(" | статус: ").append(status)
            append(" | строк: ").append(lines.size)
            append(", символов: ").append(rawOutput.length)
            append("]\n")
            head.forEach { append(it).append('\n') }
            if (skipped > 0) {
                append("… (пропущено строк: ").append(skipped).append(") …\n")
            }
            tail.forEach { append(it).append('\n') }
        }.trim()
    }

    private fun extractTargetHint(argsJson: String): String {
        if (argsJson.isBlank()) return ""
        return try {
            val obj = JSONObject(argsJson)
            obj.optString("path").ifBlank {
                obj.optString("source_path").ifBlank {
                    obj.optString("url").ifBlank {
                        obj.optString("command").replace(Regex("\\s+"), " ").take(80)
                    }
                }
            }.trim()
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * Строит компактное детерминированное резюме вытесненных ранних сообщений сессии,
     * чтобы длинный диалог не терял цель задачи, список изменённых файлов и принятые решения.
     */
    fun buildCompactHistorySummary(
        droppedMessages: List<JSONObject>,
        maxSummaryChars: Int = 2400
    ): String {
        if (droppedMessages.isEmpty() || maxSummaryChars < 120) return ""
        val userGoals = mutableListOf<String>()
        val assistantNotes = mutableListOf<String>()
        val touchedTools = LinkedHashSet<String>()
        val modifiedFiles = LinkedHashSet<String>()

        for (msg in droppedMessages) {
            val role = msg.optNullableString("role").orEmpty()
            val rawContent = when (val c = msg.opt("content")) {
                is String -> c
                is JSONArray -> buildString {
                    for (k in 0 until c.length()) {
                        val part = c.optJSONObject(k) ?: continue
                        if (part.optString("type") == "text") {
                            append(part.optString("text")).append(' ')
                        }
                    }
                }
                else -> ""
            }.replace(Regex("\\s+"), " ").trim()

            when (role) {
                "user" -> if (rawContent.isNotBlank()) {
                    userGoals += rawContent.take(180)
                }
                "assistant" -> {
                    if (rawContent.isNotBlank() && !rawContent.startsWith("[Резюме") && !rawContent.startsWith("[Краткое резюме")) {
                        assistantNotes += rawContent.take(180)
                    }
                    val tc = msg.optJSONArray("tool_calls")
                    if (tc != null) {
                        for (k in 0 until tc.length()) {
                            val fn = tc.optJSONObject(k)?.optJSONObject("function") ?: continue
                            val name = fn.optString("name").substringAfterLast(':').trim()
                            if (name.isNotBlank()) {
                                touchedTools += name
                                if (name in MUTATING_FILE_TOOLS) {
                                    val hint = extractTargetHint(fn.optString("arguments"))
                                    if (hint.isNotBlank()) modifiedFiles += hint
                                }
                            }
                        }
                    }
                }
                "tool" -> {
                    val name = msg.optNullableString("name")?.substringAfterLast(':')?.trim().orEmpty()
                    if (name.isNotBlank()) touchedTools += name
                    if (name in MUTATING_FILE_TOOLS) {
                        val resolved = rawContent.substringAfter("resolved_path:", "").substringBefore(' ').trim()
                        if (resolved.isNotBlank()) modifiedFiles += resolved
                    }
                }
            }
        }

        if (userGoals.isEmpty() && assistantNotes.isEmpty() && touchedTools.isEmpty() && modifiedFiles.isEmpty()) return ""

        val built = buildString {
            append("[Краткое резюме ранних шагов сессии (${droppedMessages.size} сообщений сжато)]\n")
            if (userGoals.isNotEmpty()) {
                append("Запросы пользователя:\n")
                userGoals.take(5).forEach { append("- ").append(it).append("\n") }
            }
            if (modifiedFiles.isNotEmpty()) {
                append("Изменённые файлы: ")
                append(modifiedFiles.take(16).joinToString(", "))
                append("\n")
            }
            if (touchedTools.isNotEmpty()) {
                append("Использованные инструменты: ")
                append(touchedTools.take(12).joinToString(", "))
                append("\n")
            }
            if (assistantNotes.isNotEmpty()) {
                append("Принятые решения и выводы агента:\n")
                assistantNotes.takeLast(4).forEach { append("- ").append(it).append("\n") }
            }
        }.trim()

        return if (built.length <= maxSummaryChars) built else built.take(maxSummaryChars - 1).trimEnd() + "…"
    }
}
