package com.runner.ide.data

import org.json.JSONArray
import org.json.JSONObject

internal object ContextBudgetManager {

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
     * 1. system-сообщение остаётся всегда;
     * 2. хвост диалога (от последнего сообщения пользователя) сохраняется целиком;
     * 3. assistant с tool_calls и его ответы tool — неделимая группа.
     */
    fun trimMessagesToBudget(messages: JSONArray, budgetChars: Int): JSONArray {
        if (budgetChars <= 0 || messages.length() <= 1) return messages

        val all = (0 until messages.length()).mapNotNull { messages.optJSONObject(it) }
        if (all.size != messages.length()) return messages

        // Предвычисляем длину каждого элемента один раз: избегаем O(N^2) пересериализации
        // и считаем именно символы (budgetChars), а не UTF-8 байты (не режем кириллицу вдвое).
        val itemChars = IntArray(all.size) { all[it].toString().length }
        var totalChars = 2 + itemChars.sum() + (all.size - 1).coerceAtLeast(0)
        if (totalChars <= budgetChars) return messages

        // Последнее сообщение пользователя: всё от него и до конца — неприкосновенно.
        var tailStart = -1
        for (i in all.indices.reversed()) {
            if (all[i].optNullableString("role") == "user") {
                tailStart = i
                break
            }
        }

        // Границы групп tool_calls: ведущий assistant и следующие за ним tool-ответы.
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

        if (!anyDropped) return messages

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

    /**
     * Строит компактное детерминированное резюме вытесненных ранних сообщений сессии,
     * чтобы длинный диалог не терял цель задачи и список уже затронутых файлов.
     */
    fun buildCompactHistorySummary(
        droppedMessages: List<JSONObject>,
        maxSummaryChars: Int = 2400
    ): String {
        if (droppedMessages.isEmpty() || maxSummaryChars < 120) return ""
        val userGoals = mutableListOf<String>()
        val assistantNotes = mutableListOf<String>()
        val touchedTools = LinkedHashSet<String>()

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
                    if (rawContent.isNotBlank() && !rawContent.startsWith("[Резюме")) {
                        assistantNotes += rawContent.take(180)
                    }
                    val tc = msg.optJSONArray("tool_calls")
                    if (tc != null) {
                        for (k in 0 until tc.length()) {
                            val fn = tc.optJSONObject(k)?.optJSONObject("function") ?: continue
                            val name = fn.optString("name").substringAfterLast(':').trim()
                            if (name.isNotBlank()) touchedTools += name
                        }
                    }
                }
                "tool" -> {
                    val name = msg.optNullableString("name")?.substringAfterLast(':')?.trim().orEmpty()
                    if (name.isNotBlank()) touchedTools += name
                }
            }
        }

        if (userGoals.isEmpty() && assistantNotes.isEmpty() && touchedTools.isEmpty()) return ""

        val built = buildString {
            append("[Краткое резюме ранних шагов сессии (${droppedMessages.size} сообщений сжато)]\n")
            if (userGoals.isNotEmpty()) {
                append("Запросы пользователя:\n")
                userGoals.take(5).forEach { append("- ").append(it).append("\n") }
            }
            if (touchedTools.isNotEmpty()) {
                append("Использованные инструменты: ")
                append(touchedTools.take(12).joinToString(", "))
                append("\n")
            }
            if (assistantNotes.isNotEmpty()) {
                append("Ключевые выводы агента:\n")
                assistantNotes.takeLast(4).forEach { append("- ").append(it).append("\n") }
            }
        }.trim()

        return if (built.length <= maxSummaryChars) built else built.take(maxSummaryChars - 1).trimEnd() + "…"
    }
}
