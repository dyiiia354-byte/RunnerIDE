package com.runner.ide.data

import com.runner.ide.util.CrashReportManager
import com.runner.ide.util.UrlSanitizer
import okhttp3.Call
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToLong

/**
 * Нативный адаптер Anthropic Messages API (`/v1/messages`, версия `2023-06-01`)
 * с поддержкой Prompt Caching (`cache_control: {"type": "ephemeral"}`),
 * Extended Thinking (`thinking.budget_tokens`), мультимодальных изображений и SSE-стриминга.
 *
 * Конвертирует внутренний формат сообщений/инструментов Runner IDE в схему Anthropic
 * и возвращает стандартный [AIResponseResult], полностью совместимый с циклом агента и Room.
 */
internal object AnthropicMessagesAdapter {

    const val ANTHROPIC_VERSION = "2023-06-01"
    private const val DEFAULT_MAX_TOKENS = 8192
    private const val MAX_CACHE_BREAKPOINTS = 4

    data class PreparedAnthropicRequest(
        val body: JSONObject,
        val sentOptionalParams: Set<String>,
        val thinkingEnabled: Boolean
    )

    private class AnthropicToolSlot(
        var id: String,
        var name: String
    ) {
        val partialJson = StringBuilder()
    }

    fun isAnthropicRequest(
        baseUrl: String,
        reverseProxyUrl: String,
        providerKind: ProviderKind
    ): Boolean {
        val effectiveUrl = if (reverseProxyUrl.isNotBlank()) reverseProxyUrl else baseUrl
        val host = extractHost(effectiveUrl)
        val trimmed = effectiveUrl.trim().trimEnd('/')
        if (trimmed.endsWith("/chat/completions")) return false
        return providerKind == ProviderKind.ANTHROPIC ||
            host == "api.anthropic.com" ||
            trimmed.endsWith("/v1/messages") ||
            trimmed.endsWith("/messages")
    }

    fun isAnthropicHostOrUrl(url: String): Boolean {
        val host = extractHost(url)
        val trimmed = url.trim().trimEnd('/')
        return host == "api.anthropic.com" ||
            trimmed.endsWith("/v1/messages") ||
            trimmed.endsWith("/messages")
    }

    fun resolveMessagesEndpoint(baseUrl: String, reverseProxyUrl: String): String {
        val target = UrlSanitizer.sanitizeBaseUrl(
            if (reverseProxyUrl.isNotBlank()) reverseProxyUrl else baseUrl
        )
        return when {
            target.endsWith("/v1/messages") || target.endsWith("/messages") -> target
            target.endsWith("/v1") -> "$target/messages"
            else -> "$target/v1/messages"
        }
    }

    fun applyAuthHeaders(builder: Request.Builder, apiKey: String) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isNotEmpty()) {
            builder.header("x-api-key", cleanKey)
        }
        builder.header("anthropic-version", ANTHROPIC_VERSION)
    }

    fun supportsExtendedThinking(model: String): Boolean {
        val lower = model.lowercase().trim()
        return lower.contains("claude-3-7") ||
            lower.contains("claude-3.7") ||
            lower.contains("claude-4") ||
            lower.contains("claude-5") ||
            lower.contains("sonnet-4") ||
            lower.contains("opus-4") ||
            lower.contains("haiku-4") ||
            lower.contains("sonnet-5") ||
            lower.contains("opus-5")
    }

    private fun ephemeralCacheControl(): JSONObject =
        JSONObject().put("type", "ephemeral")

    /**
     * Строит JSON-тело для `POST /v1/messages` с расстановкой до 4 точек `cache_control`:
     * 1) системный промпт (инструкции + RUNNER.md + память),
     * 2) список инструментов (встроенные + MCP),
     * 3) предпоследний пользовательский ход (стабильный префикс истории),
     * 4) последний пользовательский ход / результаты инструментов (кэш между шагами агента).
     */
    fun buildRequestBody(
        model: String,
        messages: JSONArray,
        tools: JSONArray?,
        temperature: Double,
        allowTemperature: Boolean,
        maxTokens: Int,
        streaming: Boolean,
        enablePromptCaching: Boolean = true,
        allowThinking: Boolean = true,
        forceThinking: Boolean = false,
        reasoningEffort: ReasoningEffort? = null
    ): PreparedAnthropicRequest {
        val sentOptional = LinkedHashSet<String>()
        var cacheBreakpointsUsed = 0

        // 1. Системные сообщения -> top-level массив system
        val systemBlocks = mutableListOf<JSONObject>()
        // 2. Диалоговые сообщения -> строго чередующиеся user / assistant
        val mergedTurns = mutableListOf<Pair<String, MutableList<JSONObject>>>()

        fun appendTurnBlocks(role: String, blocks: List<JSONObject>) {
            if (blocks.isEmpty()) return
            val last = mergedTurns.lastOrNull()
            if (last != null && last.first == role) {
                last.second.addAll(blocks)
            } else {
                mergedTurns += role to blocks.toMutableList()
            }
        }

        for (i in 0 until messages.length()) {
            val msg = messages.optJSONObject(i) ?: continue
            when (msg.optString("role")) {
                "system" -> {
                    val text = extractPlainTextFromContent(msg.opt("content")).trim()
                    if (text.isNotEmpty()) {
                        systemBlocks += JSONObject()
                            .put("type", "text")
                            .put("text", text)
                    }
                }
                "user" -> {
                    val blocks = convertUserContentToBlocks(msg.opt("content"))
                    appendTurnBlocks("user", blocks)
                }
                "assistant" -> {
                    val blocks = convertAssistantMessageToBlocks(msg)
                    appendTurnBlocks("assistant", blocks)
                }
                "tool" -> {
                    val callId = msg.optString("tool_call_id").trim().ifBlank { "toolu_unknown_$i" }
                    val toolText = extractPlainTextFromContent(msg.opt("content"))
                    val resultBlock = JSONObject()
                        .put("type", "tool_result")
                        .put("tool_use_id", callId)
                        .put("content", toolText)
                    appendTurnBlocks("user", listOf(resultBlock))
                }
            }
        }

        if (mergedTurns.isEmpty() || mergedTurns.first().first != "user") {
            mergedTurns.add(
                0,
                "user" to mutableListOf(JSONObject().put("type", "text").put("text", "Продолжай."))
            )
        }

        // Конвертация схем инструментов OpenAI -> Anthropic
        val anthropicTools = mutableListOf<JSONObject>()
        if (tools != null) {
            for (i in 0 until tools.length()) {
                val fn = tools.optJSONObject(i)?.optJSONObject("function") ?: continue
                val name = fn.optString("name").trim()
                if (name.isEmpty()) continue
                val desc = fn.optString("description")
                val schema = fn.optJSONObject("parameters")
                    ?: JSONObject().put("type", "object").put("properties", JSONObject())
                anthropicTools += JSONObject().apply {
                    put("name", name)
                    if (desc.isNotBlank()) put("description", desc)
                    put("input_schema", JSONObject(schema.toString()))
                }
            }
        }

        // Расстановка точек Prompt Caching (строго не более 4 блоков cache_control)
        if (enablePromptCaching) {
            if (systemBlocks.isNotEmpty() && cacheBreakpointsUsed < MAX_CACHE_BREAKPOINTS) {
                systemBlocks.last().put("cache_control", ephemeralCacheControl())
                cacheBreakpointsUsed++
            }
            if (anthropicTools.isNotEmpty() && cacheBreakpointsUsed < MAX_CACHE_BREAKPOINTS) {
                anthropicTools.last().put("cache_control", ephemeralCacheControl())
                cacheBreakpointsUsed++
            }
            val userTurnIndices = mergedTurns.indices.filter { mergedTurns[it].first == "user" }
            if (userTurnIndices.size >= 2 && cacheBreakpointsUsed < MAX_CACHE_BREAKPOINTS) {
                val prevIdx = userTurnIndices[userTurnIndices.size - 2]
                mergedTurns[prevIdx].second.lastOrNull()?.let { block ->
                    block.put("cache_control", ephemeralCacheControl())
                    cacheBreakpointsUsed++
                }
            }
            if (userTurnIndices.isNotEmpty() && cacheBreakpointsUsed < MAX_CACHE_BREAKPOINTS) {
                val lastIdx = userTurnIndices.last()
                mergedTurns[lastIdx].second.lastOrNull()?.let { block ->
                    block.put("cache_control", ephemeralCacheControl())
                    cacheBreakpointsUsed++
                }
            }
        }

        // Extended Thinking
        val thinkingActive = allowThinking &&
            supportsExtendedThinking(model) &&
            (forceThinking || reasoningEffort?.isActive == true)
        val thinkingBudget = when (reasoningEffort) {
            ReasoningEffort.MINIMAL, ReasoningEffort.LOW -> 2048
            ReasoningEffort.HIGH -> 8192
            ReasoningEffort.XHIGH, ReasoningEffort.MAX -> 16_000
            else -> 4096
        }
        val effectiveMaxTokens = when {
            thinkingActive -> {
                val requested = if (maxTokens > 0) maxTokens else DEFAULT_MAX_TOKENS
                maxOf(requested, thinkingBudget + 2048)
            }
            maxTokens > 0 -> maxTokens
            else -> DEFAULT_MAX_TOKENS
        }

        val body = JSONObject().apply {
            put("model", model.removePrefix("models/"))
            put("max_tokens", effectiveMaxTokens)
            if (systemBlocks.isNotEmpty()) {
                put("system", JSONArray().apply { systemBlocks.forEach { put(it) } })
            }
            put(
                "messages",
                JSONArray().apply {
                    for ((role, blocks) in mergedTurns) {
                        put(
                            JSONObject()
                                .put("role", role)
                                .put("content", JSONArray().apply { blocks.forEach { put(it) } })
                        )
                    }
                }
            )
            if (anthropicTools.isNotEmpty()) {
                put("tools", JSONArray().apply { anthropicTools.forEach { put(it) } })
                put("tool_choice", JSONObject().put("type", "auto"))
                sentOptional += "tools"
                sentOptional += "tool_choice"
            }
            if (thinkingActive) {
                put(
                    "thinking",
                    JSONObject()
                        .put("type", "enabled")
                        .put("budget_tokens", thinkingBudget)
                )
                sentOptional += "thinking"
            } else if (allowTemperature) {
                val cleanTemp = ((temperature * 100.0).roundToLong() / 100.0).coerceIn(0.0, 1.0)
                put("temperature", cleanTemp)
                sentOptional += "temperature"
            }
            if (streaming) {
                put("stream", true)
            }
        }

        return PreparedAnthropicRequest(
            body = body,
            sentOptionalParams = sentOptional,
            thinkingEnabled = thinkingActive
        )
    }

    private fun extractPlainTextFromContent(raw: Any?): String = when (raw) {
        is String -> raw
        is JSONArray -> buildString {
            for (i in 0 until raw.length()) {
                val item = raw.optJSONObject(i) ?: continue
                val txt = item.optNullableString("text")
                if (!txt.isNullOrEmpty()) {
                    if (isNotEmpty()) append('\n')
                    append(txt)
                }
            }
        }
        else -> ""
    }

    private fun convertUserContentToBlocks(raw: Any?): List<JSONObject> {
        if (raw is String) {
            val text = raw.ifBlank { " " }
            return listOf(JSONObject().put("type", "text").put("text", text))
        }
        if (raw is JSONArray) {
            val blocks = mutableListOf<JSONObject>()
            for (i in 0 until raw.length()) {
                val part = raw.optJSONObject(i) ?: continue
                when (part.optString("type")) {
                    "text" -> {
                        val txt = part.optString("text")
                        if (txt.isNotEmpty()) {
                            blocks += JSONObject().put("type", "text").put("text", txt)
                        }
                    }
                    "image_url" -> {
                        val url = part.optJSONObject("image_url")?.optString("url").orEmpty()
                        parseDataUriImageBlock(url)?.let { blocks += it }
                    }
                }
            }
            if (blocks.isNotEmpty()) return blocks
        }
        return listOf(JSONObject().put("type", "text").put("text", " "))
    }

    private fun parseDataUriImageBlock(url: String): JSONObject? {
        if (!url.startsWith("data:image/", ignoreCase = true)) return null
        val comma = url.indexOf(',')
        if (comma <= 0) return null
        val meta = url.substring(5, comma) // image/jpeg;base64
        val mediaType = meta.substringBefore(';').trim().lowercase()
        val data = url.substring(comma + 1).trim()
        if (mediaType.isEmpty() || data.isEmpty()) return null
        return JSONObject()
            .put("type", "image")
            .put(
                "source",
                JSONObject()
                    .put("type", "base64")
                    .put("media_type", mediaType)
                    .put("data", data)
            )
    }

    private fun convertAssistantMessageToBlocks(msg: JSONObject): List<JSONObject> {
        val blocks = mutableListOf<JSONObject>()
        val text = extractPlainTextFromContent(msg.opt("content"))
        if (text.isNotBlank()) {
            blocks += JSONObject().put("type", "text").put("text", text)
        }
        val toolCalls = msg.optJSONArray("tool_calls")
        if (toolCalls != null) {
            for (i in 0 until toolCalls.length()) {
                val tc = toolCalls.optJSONObject(i) ?: continue
                val id = tc.optString("id").trim().ifBlank { "toolu_${UUID.randomUUID().toString().take(12)}" }
                val fn = tc.optJSONObject("function") ?: continue
                val name = fn.optString("name").trim()
                if (name.isEmpty()) continue
                val rawArgs = fn.optString("arguments").trim()
                val inputObj = try {
                    if (rawArgs.isEmpty()) JSONObject() else JSONObject(rawArgs)
                } catch (_: Exception) {
                    JSONObject()
                }
                blocks += JSONObject()
                    .put("type", "tool_use")
                    .put("id", id)
                    .put("name", name)
                    .put("input", inputObj)
            }
        }
        return blocks
    }

    fun executeStreaming(
        client: OpenAIClient,
        call: Call,
        listener: OpenAIClient.StreamListener?,
        metrics: GenerationMetrics?,
        stallTimeoutMs: Long,
        sentOptionalParams: Set<String>,
        rateLimitBaseHost: String?,
        inspectorMeta: InspectorCallMeta? = null
    ): AIResponseResult {
        val watchdog = StreamWatchdog(stallTimeoutMs)
        val emitted = AtomicBoolean(false)
        val startedAt = System.currentTimeMillis()
        val rawTranscript = StringBuilder()
        var statusCode: Int? = null
        var respHeaders: Map<String, String> = emptyMap()
        watchdog.start(call)
        try {
            val result = call.execute().use { response ->
                statusCode = response.code
                respHeaders = response.headers.toMultimap().mapValues { it.value.joinToString(", ") }
                client.captureRateLimits(response, rateLimitBaseHost)
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string().orEmpty()
                    rawTranscript.append(errorBody)
                    return@use client.withEmitted(
                        client.httpError(response.code, errorBody, call, sentOptionalParams),
                        emitted.get()
                    )
                }
                val body = response.body ?: return@use AIResponseResult.Error("Пустой ответ от Anthropic API.")
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("json") && !contentType.contains("text/event-stream")) {
                    val jsonText = body.string()
                    rawTranscript.append(jsonText)
                    return@use parseBlockingJson(jsonText, metrics, listener, emitted)
                }

                val source = body.source()
                val textOut = StringBuilder()
                val toolSlots = sortedMapOf<Int, AnthropicToolSlot>()
                var baseInputTokens = 0
                var cacheWriteTokens = 0
                var cacheReadTokens = 0

                fun processEventJson(eventObj: JSONObject): AIResponseResult? {
                    when (eventObj.optString("type")) {
                        "error" -> {
                            val err = eventObj.optJSONObject("error")
                            val msg = err?.optNullableString("message") ?: eventObj.toString()
                            return AIResponseResult.Error("Ошибка Anthropic: $msg")
                        }
                        "message_start" -> {
                            val usage = eventObj.optJSONObject("message")?.optJSONObject("usage")
                            if (usage != null) {
                                baseInputTokens = usage.optInt("input_tokens", 0)
                                cacheWriteTokens = usage.optInt("cache_creation_input_tokens", 0)
                                cacheReadTokens = usage.optInt("cache_read_input_tokens", 0)
                                metrics?.cacheCreationInputTokens = cacheWriteTokens.takeIf { it > 0 }
                                metrics?.cacheReadInputTokens = cacheReadTokens.takeIf { it > 0 }
                                val totalIn = baseInputTokens + cacheWriteTokens + cacheReadTokens
                                if (totalIn > 0) metrics?.promptTokens = totalIn
                                val outTok = usage.optInt("output_tokens", 0)
                                if (outTok > 0) metrics?.completionTokens = outTok
                                watchdog.touch()
                            }
                        }
                        "content_block_start" -> {
                            val idx = eventObj.optInt("index", 0)
                            val block = eventObj.optJSONObject("content_block") ?: return null
                            val now = System.currentTimeMillis()
                            when (block.optString("type")) {
                                "tool_use" -> {
                                    val id = block.optString("id").ifBlank { "toolu_$idx" }
                                    val name = block.optString("name")
                                    val slot = AnthropicToolSlot(id = id, name = name)
                                    val initialInput = block.optJSONObject("input")
                                    if (initialInput != null && initialInput.length() > 0) {
                                        slot.partialJson.append(initialInput.toString())
                                    }
                                    toolSlots[idx] = slot
                                    if (name.isNotBlank()) listener?.onToolCallStarted(name)
                                    watchdog.touch()
                                }
                                "text" -> {
                                    val t = block.optString("text")
                                    if (t.isNotEmpty()) {
                                        metrics?.noteContent(now)
                                        textOut.append(t)
                                        emitted.set(true)
                                        listener?.onTextDelta(t)
                                        watchdog.touch()
                                    }
                                }
                                "thinking" -> {
                                    val th = block.optString("thinking")
                                    if (th.isNotEmpty()) {
                                        metrics?.noteReasoning(th, now)
                                        listener?.onReasoningDelta(th)
                                        watchdog.touch()
                                    }
                                }
                            }
                        }
                        "content_block_delta" -> {
                            val idx = eventObj.optInt("index", 0)
                            val delta = eventObj.optJSONObject("delta") ?: return null
                            val now = System.currentTimeMillis()
                            when (delta.optString("type")) {
                                "text_delta" -> {
                                    val piece = delta.optString("text")
                                    if (piece.isNotEmpty()) {
                                        metrics?.noteContent(now)
                                        textOut.append(piece)
                                        emitted.set(true)
                                        listener?.onTextDelta(piece)
                                        watchdog.touch()
                                    }
                                }
                                "thinking_delta" -> {
                                    val piece = delta.optString("thinking")
                                    if (piece.isNotEmpty()) {
                                        metrics?.noteReasoning(piece, now)
                                        listener?.onReasoningDelta(piece)
                                        watchdog.touch()
                                    }
                                }
                                "input_json_delta" -> {
                                    val partial = delta.optString("partial_json")
                                    val slot = toolSlots.getOrPut(idx) { AnthropicToolSlot("toolu_$idx", "") }
                                    slot.partialJson.append(partial)
                                    watchdog.touch()
                                }
                            }
                        }
                        "message_delta" -> {
                            val delta = eventObj.optJSONObject("delta")
                            val stopReason = delta?.optNullableString("stop_reason")
                            if (!stopReason.isNullOrBlank()) {
                                metrics?.finishReason = mapStopReason(stopReason)
                            }
                            val usage = eventObj.optJSONObject("usage")
                            if (usage != null) {
                                val outTok = usage.optInt("output_tokens", 0)
                                if (outTok > 0) metrics?.completionTokens = outTok
                                watchdog.touch()
                            }
                        }
                    }
                    return null
                }

                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (rawTranscript.length < 36_000) {
                        rawTranscript.append(line).append('\n')
                    }
                    if (!line.startsWith("data:")) continue
                    val payload = line.substring(5).trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue
                    val obj = try {
                        JSONObject(payload)
                    } catch (_: Exception) {
                        null
                    } ?: continue
                    processEventJson(obj)?.let { return@use it }
                }

                metrics?.finish()
                finalizeAnthropicTurn(textOut.toString(), toolSlots.values.toList(), metrics)
            }

            recordInspectedIfPresent(inspectorMeta, statusCode, startedAt, respHeaders, rawTranscript.toString(), metrics)
            if (watchdog.stalled) {
                CrashReportManager.log("API", "Anthropic поток завис: ${stallTimeoutMs / 1000} с")
                return AIResponseResult.Error(
                    "Модель не отвечает уже ${stallTimeoutMs / 1000} с.",
                    retryable = !emitted.get()
                )
            }
            return result
        } catch (e: IOException) {
            recordInspectedIfPresent(inspectorMeta, statusCode, startedAt, respHeaders, "IOException: ${e.message}", metrics)
            if (watchdog.stalled) {
                return AIResponseResult.Error(
                    "Модель не отвечает уже ${stallTimeoutMs / 1000} с.",
                    retryable = !emitted.get()
                )
            }
            throw e
        } finally {
            watchdog.stop()
        }
    }

    fun executeBlocking(
        client: OpenAIClient,
        call: Call,
        metrics: GenerationMetrics?,
        sentOptionalParams: Set<String>,
        rateLimitBaseHost: String?,
        inspectorMeta: InspectorCallMeta? = null
    ): AIResponseResult {
        val startedAt = System.currentTimeMillis()
        call.execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val respHeaders = response.headers.toMultimap().mapValues { it.value.joinToString(", ") }
            client.captureRateLimits(response, rateLimitBaseHost)
            if (!response.isSuccessful) {
                recordInspectedIfPresent(inspectorMeta, response.code, startedAt, respHeaders, raw, metrics)
                return client.httpError(response.code, raw, call, sentOptionalParams)
            }
            val parsed = parseBlockingJson(raw, metrics, listener = null, emitted = null)
            recordInspectedIfPresent(inspectorMeta, response.code, startedAt, respHeaders, raw, metrics)
            return parsed
        }
    }

    internal fun parseBlockingJson(
        responseBody: String,
        metrics: GenerationMetrics?,
        listener: OpenAIClient.StreamListener? = null,
        emitted: AtomicBoolean? = null
    ): AIResponseResult {
        val root = JSONObject(responseBody)
        if (root.optString("type") == "error" || root.has("error")) {
            val msg = root.optJSONObject("error")?.optNullableString("message") ?: responseBody.take(240)
            return AIResponseResult.Error("Ошибка Anthropic: $msg")
        }
        val usage = root.optJSONObject("usage")
        if (usage != null && metrics != null) {
            val baseIn = usage.optInt("input_tokens", 0)
            val cacheWrite = usage.optInt("cache_creation_input_tokens", 0)
            val cacheRead = usage.optInt("cache_read_input_tokens", 0)
            metrics.cacheCreationInputTokens = cacheWrite.takeIf { it > 0 }
            metrics.cacheReadInputTokens = cacheRead.takeIf { it > 0 }
            val totalIn = baseIn + cacheWrite + cacheRead
            if (totalIn > 0) metrics.promptTokens = totalIn
            val outTok = usage.optInt("output_tokens", 0)
            if (outTok > 0) metrics.completionTokens = outTok
        }
        root.optNullableString("stop_reason")?.let { metrics?.finishReason = mapStopReason(it) }

        val contentArr = root.optJSONArray("content") ?: JSONArray()
        val textBuilder = StringBuilder()
        val slots = mutableListOf<AnthropicToolSlot>()
        val now = System.currentTimeMillis()

        for (i in 0 until contentArr.length()) {
            val block = contentArr.optJSONObject(i) ?: continue
            when (block.optString("type")) {
                "thinking" -> {
                    val th = block.optString("thinking")
                    if (th.isNotEmpty()) {
                        metrics?.noteReasoning(th, now)
                        listener?.onReasoningDelta(th)
                    }
                }
                "text" -> {
                    val t = block.optString("text")
                    if (t.isNotEmpty()) {
                        metrics?.noteContent(now)
                        textBuilder.append(t)
                        emitted?.set(true)
                        listener?.onTextDelta(t)
                    }
                }
                "tool_use" -> {
                    val id = block.optString("id").ifBlank { "toolu_$i" }
                    val name = block.optString("name")
                    val inputObj = block.optJSONObject("input") ?: JSONObject()
                    val slot = AnthropicToolSlot(id, name).apply {
                        partialJson.append(inputObj.toString())
                    }
                    slots += slot
                    if (name.isNotBlank()) listener?.onToolCallStarted(name)
                }
            }
        }
        metrics?.finish()
        return finalizeAnthropicTurn(textBuilder.toString(), slots, metrics)
    }

    private fun finalizeAnthropicTurn(
        text: String,
        slots: List<AnthropicToolSlot>,
        metrics: GenerationMetrics?
    ): AIResponseResult {
        val validSlots = slots.filter { it.name.isNotBlank() }
        if (validSlots.isEmpty()) {
            if (text.isBlank()) {
                return if (metrics?.finishReason == "length") {
                    AIResponseResult.Error("Ответ оборвался из-за лимита max_tokens.")
                } else {
                    AIResponseResult.Error("Модель вернула пустой ответ.")
                }
            }
            return AIResponseResult.TextResult(text)
        }

        val toolCalls = validSlots.map { slot ->
            val argsStr = slot.partialJson.toString().trim().ifBlank { "{}" }
            ToolCall(
                id = slot.id.ifBlank { "toolu_${UUID.randomUUID().toString().take(10)}" },
                name = slot.name,
                arguments = argsStr
            )
        }
        val toolCallsJson = JSONArray().apply {
            toolCalls.forEach { tc ->
                put(
                    JSONObject()
                        .put("id", tc.id)
                        .put("type", "function")
                        .put(
                            "function",
                            JSONObject()
                                .put("name", tc.name)
                                .put("arguments", tc.arguments)
                        )
                )
            }
        }
        val assistantMsg = JSONObject().apply {
            put("role", "assistant")
            put("content", text.ifBlank { JSONObject.NULL })
            put("tool_calls", toolCallsJson)
        }
        return AIResponseResult.ToolCallsResult(
            assistantMessageJson = assistantMsg,
            toolCalls = toolCalls
        )
    }

    private fun mapStopReason(anthropicReason: String): String = when (anthropicReason) {
        "max_tokens" -> "length"
        "tool_use" -> "tool_calls"
        else -> "stop"
    }

    private fun recordInspectedIfPresent(
        meta: InspectorCallMeta?,
        statusCode: Int?,
        startedAt: Long,
        respHeaders: Map<String, String>,
        rawResponse: String,
        metrics: GenerationMetrics?
    ) {
        if (meta == null) return
        PrivacyAuditStore.recordExchange(
            providerName = meta.providerName,
            modelName = meta.modelName,
            protocol = "Anthropic Messages",
            method = meta.method,
            url = meta.url,
            requestHeaders = meta.requestHeaders,
            requestBody = meta.requestBody,
            statusCode = statusCode,
            durationMs = System.currentTimeMillis() - startedAt,
            responseHeaders = respHeaders,
            rawResponse = rawResponse,
            explicitSecrets = meta.explicitSecrets,
            promptTokens = metrics?.promptTokens,
            completionTokens = metrics?.completionTokens,
            cacheReadTokens = metrics?.cacheReadInputTokens,
            cacheWriteTokens = metrics?.cacheCreationInputTokens
        )
    }
}

/** Метаданные HTTP-вызова для записи в [PrivacyAuditStore] (Инспектор запросов). */
internal data class InspectorCallMeta(
    val providerName: String,
    val modelName: String,
    val method: String,
    val url: String,
    val requestHeaders: Map<String, String>,
    val requestBody: String,
    val explicitSecrets: List<String>
)
