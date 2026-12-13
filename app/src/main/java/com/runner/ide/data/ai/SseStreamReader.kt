package com.runner.ide.data

import com.runner.ide.util.CrashReportManager
import okhttp3.Call
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Достаёт текст размышлений из ответа провайдера. */
internal fun extractReasoningText(source: JSONObject): String? {
    source.optNullableString("reasoning_content")
        ?.takeIf { it.isNotEmpty() }
        ?.let { return it }
    source.optNullableString("reasoning")
        ?.takeIf { it.isNotEmpty() }
        ?.let { return it }

    val details = source.optJSONArray("reasoning_details") ?: return null
    val parts = mutableListOf<String>()
    for (index in 0 until details.length()) {
        val item = details.optJSONObject(index) ?: continue
        item.optNullableString("text")
            ?.takeIf { it.isNotEmpty() }
            ?.let { parts += it }
        item.optNullableString("summary")
            ?.takeIf { it.isNotEmpty() }
            ?.let { parts += it }
        val content = item.optJSONArray("content") ?: continue
        for (partIndex in 0 until content.length()) {
            val part = content.optJSONObject(partIndex) ?: continue
            part.optNullableString("text")
                ?.takeIf { it.isNotEmpty() }
                ?.let { parts += it }
        }
    }
    return parts.joinToString("").takeIf { it.isNotEmpty() }
}

/**
 * Обёртка над разбором SSE: заводит сторожа потока и превращает зависание
 * в обычную retryable-ошибку (если текст ещё не выведен), а не в вечное ожидание.
 */
internal fun OpenAIClient.executeStreaming(
    call: Call,
    listener: OpenAIClient.StreamListener?,
    signatureFallback: Boolean,
    metrics: GenerationMetrics?,
    stallTimeoutMs: Long,
    sentOptionalParams: Set<String>,
    rateLimitBaseHost: String?,
    inspectorMeta: InspectorCallMeta? = null
): AIResponseResult {
    val watchdog = StreamWatchdog(stallTimeoutMs)
    val emitted = AtomicBoolean(false)
    watchdog.start(call)
    CrashReportManager.log("API", "Стрим начат")
    try {
        val result = executeStreamingInner(
            call = call,
            listener = listener,
            signatureFallback = signatureFallback,
            metrics = metrics,
            watchdog = watchdog,
            emitted = emitted,
            sentOptionalParams = sentOptionalParams,
            rateLimitBaseHost = rateLimitBaseHost,
            inspectorMeta = inspectorMeta
        )
        if (watchdog.stalled) {
            CrashReportManager.log(
                "API",
                "Поток завис: ${stallTimeoutMs / 1000} с без полезных данных"
            )
            return AIResponseResult.Error(
                "Модель не отвечает уже ${stallTimeoutMs / 1000} с.",
                retryable = !emitted.get()
            )
        }
        CrashReportManager.log("API", "Стрим завершён: ${result::class.simpleName}")
        return result
    } catch (e: IOException) {
        if (watchdog.stalled) {
            CrashReportManager.log(
                "API",
                "Поток завис: ${stallTimeoutMs / 1000} с без полезных данных"
            )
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

/** Разбирает SSE-поток: content уходит в UI по мере поступления, tool_calls склеиваются по index/id. */
internal fun OpenAIClient.executeStreamingInner(
    call: Call,
    listener: OpenAIClient.StreamListener?,
    signatureFallback: Boolean,
    metrics: GenerationMetrics?,
    watchdog: StreamWatchdog,
    emitted: AtomicBoolean,
    sentOptionalParams: Set<String>,
    rateLimitBaseHost: String?,
    inspectorMeta: InspectorCallMeta? = null
): AIResponseResult {
    val content = StringBuilder()
    val rawReasoningContent = StringBuilder()
    val toolCallSlots = sortedMapOf<Int, ToolCallAccumulator>()
    val startedAt = System.currentTimeMillis()
    val rawTranscript = StringBuilder()
    var statusCode: Int? = null
    var respHeaders: Map<String, String> = emptyMap()

    fun recordInspect(rawBodyOverride: String? = null) {
        if (inspectorMeta == null) return
        PrivacyAuditStore.recordExchange(
            providerName = inspectorMeta.providerName,
            modelName = inspectorMeta.modelName,
            protocol = "OpenAI Compatible",
            method = inspectorMeta.method,
            url = inspectorMeta.url,
            requestHeaders = inspectorMeta.requestHeaders,
            requestBody = inspectorMeta.requestBody,
            statusCode = statusCode,
            durationMs = System.currentTimeMillis() - startedAt,
            responseHeaders = respHeaders,
            rawResponse = rawBodyOverride ?: rawTranscript.toString(),
            explicitSecrets = inspectorMeta.explicitSecrets,
            promptTokens = metrics?.promptTokens,
            completionTokens = metrics?.completionTokens,
            cacheReadTokens = metrics?.cacheReadInputTokens,
            cacheWriteTokens = metrics?.cacheCreationInputTokens
        )
    }

    call.execute().use { response ->
        statusCode = response.code
        respHeaders = response.headers.toMultimap().mapValues { it.value.joinToString(", ") }
        captureRateLimits(response, rateLimitBaseHost)
        if (!response.isSuccessful) {
            val errorBody = response.body?.string().orEmpty()
            recordInspect(errorBody)
            return withEmitted(
                httpError(response.code, errorBody, call, sentOptionalParams),
                emitted.get()
            )
        }

        val responseBody = response.body
            ?: return AIResponseResult.Error("Пустой ответ от сервера.").also { recordInspect("") }

        // Если прокси/провайдер проигнорировал stream=true и вернул обычный JSON (HTTP 200),
        // разбираем его напрямую, вместо того чтобы молча получить «пустой ответ».
        val contentType = response.header("Content-Type").orEmpty().lowercase()
        if (contentType.contains("json") && !contentType.contains("text/event-stream")) {
            val jsonText = responseBody.string()
            val parsed = parseBlockingJson(
                responseBody = jsonText,
                signatureFallback = signatureFallback,
                metrics = metrics,
                listener = listener,
                emitted = emitted
            )
            recordInspect(jsonText)
            return parsed
        }

        val source = responseBody.source()
        val eventData = StringBuilder()
        val nonSseBuffer = StringBuilder()
        var sawSseData = false

        fun processChunk(chunk: JSONObject): AIResponseResult? {
            // OpenRouter и часть прокси присылают ошибку отдельным SSE-чанком без choices.
            val streamErrorObj = chunk.optJSONObject("error")
            val streamErrorText = when {
                streamErrorObj != null -> streamErrorObj.optNullableString("message")
                    ?.takeIf { it.isNotBlank() }
                    ?: streamErrorObj.toString()
                else -> chunk.optNullableString("error")?.takeIf { it.isNotBlank() }
            }
            if (!streamErrorText.isNullOrBlank()) {
                val code = streamErrorObj?.optInt("code", 0) ?: 0
                val prefix = if (code > 0) "Ошибка провайдера ($code)" else "Ошибка провайдера"
                return AIResponseResult.Error("$prefix: $streamErrorText")
            }

            // Чанк с usage приходит отдельно и с пустым choices — читаем до разбора choices
            val usage = chunk.optJSONObject("usage")
            if (usage != null && metrics != null) {
                val prompt = usage.optInt("prompt_tokens", 0)
                if (prompt > 0) metrics.promptTokens = prompt
                val completion = usage.optInt("completion_tokens", 0)
                if (completion > 0) {
                    metrics.completionTokens = completion
                }
                val cached = usage.optJSONObject("prompt_tokens_details")?.optInt("cached_tokens", 0) ?: 0
                if (cached > 0) metrics.cacheReadInputTokens = cached
            }
            if (usage != null) watchdog.touch()

            val choices = chunk.optJSONArray("choices") ?: return null
            val choice0 = choices.optJSONObject(0) ?: return null
            val choiceFinishReason = choice0.optNullableString("finish_reason")?.takeIf { it.isNotBlank() }
            if (choiceFinishReason != null) {
                metrics?.finishReason = choiceFinishReason
            }

            val delta = choice0.optJSONObject("delta") ?: return null
            val now = System.currentTimeMillis()

            // Сохраняем сырой reasoning_content (нужен DeepSeek Thinking Mode для echo в tool_calls)
            delta.optNullableString("reasoning_content")?.takeIf { it.isNotEmpty() }?.let {
                rawReasoningContent.append(it)
            }

            val reasoningPiece = extractReasoningText(delta)
            if (reasoningPiece != null) {
                metrics?.noteReasoning(reasoningPiece, now)
                listener?.onReasoningDelta(reasoningPiece)
                watchdog.touch()
            }

            delta.optNullableString("content")?.takeIf { it.isNotEmpty() }?.let { piece ->
                metrics?.noteContent(now)
                content.append(piece)
                emitted.set(true)
                listener?.onTextDelta(piece)
                watchdog.touch()
            }

            val deltaExtra = delta.optJSONObject("extra_content")
                ?: choice0.optJSONObject("extra_content")
                ?: chunk.optJSONObject("extra_content")

            val deltaSig = delta.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                ?: delta.optNullableString("thoughtSignature")?.takeIf { it.isNotBlank() }
                ?: deltaExtra?.optJSONObject("google")?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                ?: deltaExtra?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }

            val deltaToolCalls = delta.optJSONArray("tool_calls")
            if (deltaToolCalls != null) {
                watchdog.touch()
                for (index in 0 until deltaToolCalls.length()) {
                    val item = deltaToolCalls.optJSONObject(index) ?: continue
                    val hasIndex = item.has("index") && !item.isNull("index")
                    val itemIndex = if (hasIndex) item.optInt("index", -1) else -1
                    val itemId = item.optNullableString("id")?.takeIf { it.isNotBlank() }

                    val accumulator = when {
                        itemIndex >= 0 -> toolCallSlots.getOrPut(itemIndex) { ToolCallAccumulator() }
                        itemId != null -> {
                            toolCallSlots.values.firstOrNull { it.id == itemId }
                                ?: toolCallSlots.getOrPut(OpenAIClient.nextToolCallSlotKey(toolCallSlots.keys)) {
                                    ToolCallAccumulator()
                                }
                        }
                        toolCallSlots.isNotEmpty() -> toolCallSlots.values.last()
                        else -> toolCallSlots.getOrPut(0) { ToolCallAccumulator() }
                    }

                    if (itemId != null && accumulator.id.isBlank()) {
                        accumulator.id = itemId
                    }

                    val function = item.optJSONObject("function")
                    if (function != null) {
                        function.optNullableString("name")?.takeIf { it.isNotBlank() }?.let { name ->
                            if (accumulator.name.isBlank()) {
                                accumulator.name = name
                                listener?.onToolCallStarted(name)
                            }
                        }
                        extractStreamingArgsDelta(function)?.let { argsDelta ->
                            accumulator.arguments.append(argsDelta)
                        }
                    }

                    val itemExtra = item.optJSONObject("extra_content") ?: deltaExtra
                    if (itemExtra != null) {
                        accumulator.extraContent = itemExtra
                        val sig = itemExtra.optJSONObject("google")?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                            ?: itemExtra.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                        if (sig != null) {
                            accumulator.thoughtSignature = sig
                        }
                    }

                    val itemSig = item.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                        ?: item.optNullableString("thoughtSignature")?.takeIf { it.isNotBlank() }
                        ?: deltaSig
                    if (itemSig != null) {
                        accumulator.thoughtSignature = itemSig
                    }
                }
            } else if (deltaSig != null && toolCallSlots.isNotEmpty()) {
                toolCallSlots.values.last().thoughtSignature = deltaSig
                if (deltaExtra != null) {
                    toolCallSlots.values.last().extraContent = deltaExtra
                }
            }
            return null
        }

        fun flushEventData(): AIResponseResult? {
            if (eventData.isEmpty()) return null
            val payload = eventData.toString().trim()
            eventData.setLength(0)
            if (payload.isEmpty() || payload == OpenAIClient.DONE_SENTINEL) return null
            val chunk = try {
                JSONObject(payload)
            } catch (_: Exception) {
                return null
            }
            return processChunk(chunk)
        }

        while (true) {
            val line = source.readUtf8Line() ?: break
            if (rawTranscript.length < 36_000) {
                rawTranscript.append(line).append('\n')
            }
            if (line.isEmpty()) {
                flushEventData()?.let { return it }
                continue
            }
            if (line.startsWith(":")) continue

            if (line.startsWith("data:")) {
                sawSseData = true
                val piece = line.substring(5).removePrefix(" ")
                if (piece.trim() == OpenAIClient.DONE_SENTINEL) {
                    flushEventData()?.let { return it }
                    break
                }
                if (eventData.isNotEmpty()) eventData.append('\n')
                eventData.append(piece)

                // Поддерживаем и стандартный многострочный SSE (с пустой строкой-разделителем),
                // и прокси, шлющие `data: {...}` подряд без пустых строк.
                val candidate = eventData.toString().trim()
                if (candidate.startsWith("{") && candidate.endsWith("}")) {
                    val parsed = try {
                        JSONObject(candidate)
                    } catch (_: Exception) {
                        null
                    }
                    if (parsed != null) {
                        eventData.setLength(0)
                        processChunk(parsed)?.let { return it }
                    }
                }
            } else if (!sawSseData && nonSseBuffer.length < OpenAIClient.NON_SSE_FALLBACK_MAX_CHARS) {
                nonSseBuffer.append(line).append('\n')
            }
        }

        flushEventData()?.let { return it }

        // Если сервер вернул JSON без Content-Type: application/json и без SSE `data:`
        if (!sawSseData && nonSseBuffer.isNotBlank()) {
            val raw = nonSseBuffer.toString().trim()
            if (raw.startsWith("{")) {
                val parsed = parseBlockingJson(
                    responseBody = raw,
                    signatureFallback = signatureFallback,
                    metrics = metrics,
                    listener = listener,
                    emitted = emitted
                )
                recordInspect(raw)
                return parsed
            }
        }
    }

    metrics?.finish()
    recordInspect()

    if (toolCallSlots.isEmpty()) {
        val text = content.toString()
        return if (text.isBlank()) {
            if (metrics?.finishReason == "length") {
                AIResponseResult.Error(
                    "Модель израсходовала лимит вывода на размышления и не оставила текста. " +
                            "Увеличь лимит вывода или выключи «Думать».",
                    retryable = false
                )
            } else {
                AIResponseResult.Error("Модель вернула пустой ответ.", retryable = !emitted.get())
            }
        } else {
            AIResponseResult.TextResult(text)
        }
    }
    return buildToolCallResult(
        text = content.toString(),
        slots = toolCallSlots,
        signatureFallback = signatureFallback,
        reasoningContent = rawReasoningContent.toString().takeIf { it.isNotEmpty() }
    )
}

internal fun OpenAIClient.executeBlocking(
    call: Call,
    signatureFallback: Boolean,
    metrics: GenerationMetrics?,
    sentOptionalParams: Set<String>,
    rateLimitBaseHost: String?,
    inspectorMeta: InspectorCallMeta? = null
): AIResponseResult {
    val startedAt = System.currentTimeMillis()
    call.execute().use { response ->
        captureRateLimits(response, rateLimitBaseHost)
        val responseBody = response.body?.string().orEmpty()
        val respHeaders = response.headers.toMultimap().mapValues { it.value.joinToString(", ") }
        if (!response.isSuccessful) {
            inspectorMeta?.let { meta ->
                PrivacyAuditStore.recordExchange(
                    providerName = meta.providerName,
                    modelName = meta.modelName,
                    protocol = "OpenAI Compatible",
                    method = meta.method,
                    url = meta.url,
                    requestHeaders = meta.requestHeaders,
                    requestBody = meta.requestBody,
                    statusCode = response.code,
                    durationMs = System.currentTimeMillis() - startedAt,
                    responseHeaders = respHeaders,
                    rawResponse = responseBody,
                    explicitSecrets = meta.explicitSecrets
                )
            }
            return httpError(response.code, responseBody, call, sentOptionalParams)
        }
        val parsed = parseBlockingJson(
            responseBody = responseBody,
            signatureFallback = signatureFallback,
            metrics = metrics,
            listener = null,
            emitted = null
        )
        inspectorMeta?.let { meta ->
            PrivacyAuditStore.recordExchange(
                providerName = meta.providerName,
                modelName = meta.modelName,
                protocol = "OpenAI Compatible",
                method = meta.method,
                url = meta.url,
                requestHeaders = meta.requestHeaders,
                requestBody = meta.requestBody,
                statusCode = response.code,
                durationMs = System.currentTimeMillis() - startedAt,
                responseHeaders = respHeaders,
                rawResponse = responseBody,
                explicitSecrets = meta.explicitSecrets,
                promptTokens = metrics?.promptTokens,
                completionTokens = metrics?.completionTokens,
                cacheReadTokens = metrics?.cacheReadInputTokens,
                cacheWriteTokens = metrics?.cacheCreationInputTokens
            )
        }
        return parsed
    }
}

internal fun OpenAIClient.parseBlockingJson(
    responseBody: String,
    signatureFallback: Boolean,
    metrics: GenerationMetrics?,
    listener: OpenAIClient.StreamListener?,
    emitted: AtomicBoolean?
): AIResponseResult {
    val json = JSONObject(responseBody)

    val errObj = json.optJSONObject("error")
    val errText = when {
        errObj != null -> errObj.optNullableString("message")?.takeIf { it.isNotBlank() } ?: errObj.toString()
        else -> json.optNullableString("error")?.takeIf { it.isNotBlank() }
    }
    if (!errText.isNullOrBlank()) {
        val code = errObj?.optInt("code", 0) ?: 0
        val prefix = if (code > 0) "Ошибка провайдера ($code)" else "Ошибка провайдера"
        return AIResponseResult.Error("$prefix: $errText")
    }

    val choices = json.optJSONArray("choices")
    if (choices == null || choices.length() == 0) {
        return AIResponseResult.Error("Получен пустой ответ от модели.")
    }

    json.optJSONObject("usage")?.let { usage ->
        if (metrics != null) {
            val prompt = usage.optInt("prompt_tokens", 0)
            if (prompt > 0) metrics.promptTokens = prompt
            val completion = usage.optInt("completion_tokens", 0)
            if (completion > 0) metrics.completionTokens = completion
        }
    }

    val choice0 = choices.getJSONObject(0)
    choice0.optNullableString("finish_reason")?.takeIf { it.isNotBlank() }?.let {
        metrics?.finishReason = it
    }
    val message = choice0.getJSONObject("message")

    val reasoning = extractReasoningText(message)
    if (reasoning != null) {
        val now = System.currentTimeMillis()
        metrics?.noteReasoning(reasoning, now)
        listener?.onReasoningDelta(reasoning)
    }
    metrics?.finish()

    val toolCallsJson = message.optJSONArray("tool_calls")
    val messageExtra = message.optJSONObject("extra_content")
    val messageSig = messageExtra?.optJSONObject("google")?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
        ?: messageExtra?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
        ?: message.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }

    if (toolCallsJson != null && toolCallsJson.length() > 0) {
        val calls = mutableListOf<ToolCall>()
        var firstSig: String? = messageSig

        for (index in 0 until toolCallsJson.length()) {
            val item = toolCallsJson.getJSONObject(index)
            val function = item.getJSONObject("function")

            var sig = item.optJSONObject("extra_content")?.optJSONObject("google")?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                ?: item.optJSONObject("extra_content")?.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                ?: item.optNullableString("thought_signature")?.takeIf { it.isNotBlank() }
                ?: messageSig

            if (sig.isNullOrBlank() && signatureFallback) {
                sig = OpenAIClient.GEMINI_THOUGHT_SIGNATURE_BYPASS
            }
            if (firstSig == null && !sig.isNullOrBlank()) {
                firstSig = sig
            }

            if (!sig.isNullOrBlank()) {
                val extra = item.optJSONObject("extra_content") ?: JSONObject()
                val google = extra.optJSONObject("google") ?: JSONObject()
                google.put("thought_signature", sig)
                extra.put("google", google)
                item.put("extra_content", extra)
                item.put("thought_signature", sig)
            }

            val callId = item.optNullableString("id").orEmpty()
                .ifBlank { "call_${System.currentTimeMillis()}_$index" }
            item.put("id", callId)

            val toolName = function.getString("name")
            listener?.onToolCallStarted(toolName)

            calls.add(
                ToolCall(
                    id = callId,
                    name = toolName,
                    arguments = functionArgsToString(function),
                    thoughtSignature = sig,
                    extraContent = item.optJSONObject("extra_content")
                )
            )
        }

        if (firstSig != null && !message.has("extra_content")) {
            message.put(
                "extra_content",
                JSONObject().put("google", JSONObject().put("thought_signature", firstSig))
            )
        }

        return AIResponseResult.ToolCallsResult(message, calls)
    }

    val text = message.optNullableString("content").orEmpty()
    if (text.isBlank()) {
        return if (metrics?.finishReason == "length") {
            AIResponseResult.Error(
                "Модель израсходовала лимит вывода на размышления и не оставила текста. " +
                        "Увеличь лимит вывода или выключи «Думать».",
                retryable = false
            )
        } else {
            AIResponseResult.Error("Модель вернула пустой ответ.", retryable = true)
        }
    }
    if (listener != null) {
        emitted?.set(true)
        listener.onTextDelta(text)
    }
    return AIResponseResult.TextResult(text)
}

/**
 * Извлекает дельту аргументов из SSE-чанка без порчи пробельных токенов
 * (`" "`, `"\n"`, `"    "`) и буквального токена `"{}"`.
 */
internal fun extractStreamingArgsDelta(function: JSONObject): String? {
    return when (val args = function.opt("arguments")) {
        is String -> args.takeIf { it.isNotEmpty() }
        is JSONObject, is JSONArray -> args.toString()
        else -> null
    }
}

/**
 * Аргументы полного (нестримингового) вызова в строку: Gemini иногда отдаёт
 * arguments объектом, а не строкой — приводим к JSON-строке вместо потери.
 */
internal fun functionArgsToString(function: JSONObject): String {
    return when (val args = function.opt("arguments")) {
        is String -> args.ifBlank { "{}" }
        is JSONObject, is JSONArray -> args.toString()
        else -> "{}"
    }
}

internal fun OpenAIClient.buildToolCallResult(
    text: String,
    slots: Map<Int, ToolCallAccumulator>,
    signatureFallback: Boolean,
    reasoningContent: String? = null
): AIResponseResult {
    val calls = mutableListOf<ToolCall>()
    val jsonCalls = JSONArray()
    var firstSig: String? = null

    slots.forEach { (slot, accumulator) ->
        val name = accumulator.name
        if (name.isBlank()) return@forEach
        val id = accumulator.id.ifBlank { "call_${System.currentTimeMillis()}_$slot" }
        val arguments = accumulator.arguments.toString().ifBlank { "{}" }

        var sig = accumulator.thoughtSignature
        if (sig.isNullOrBlank() && signatureFallback) {
            sig = OpenAIClient.GEMINI_THOUGHT_SIGNATURE_BYPASS
        }
        if (firstSig == null && !sig.isNullOrBlank()) {
            firstSig = sig
        }

        val extra = accumulator.extraContent ?: if (!sig.isNullOrBlank()) {
            JSONObject().put("google", JSONObject().put("thought_signature", sig))
        } else null

        calls.add(
            ToolCall(
                id = id,
                name = name,
                arguments = arguments,
                thoughtSignature = sig,
                extraContent = extra
            )
        )

        val callJson = JSONObject().apply {
            put("id", id)
            put("type", "function")
            put(
                "function",
                JSONObject().apply {
                    put("name", name)
                    put("arguments", arguments)
                }
            )
            if (extra != null) {
                put("extra_content", extra)
            }
            if (!sig.isNullOrBlank()) {
                put("thought_signature", sig)
            }
        }
        jsonCalls.put(callJson)
    }

    if (calls.isEmpty()) {
        return AIResponseResult.Error("Модель запросила инструмент без имени.")
    }

    val assistantMessage = JSONObject().apply {
        put("role", "assistant")
        put("content", text)
        put("tool_calls", jsonCalls)
        if (!reasoningContent.isNullOrEmpty()) {
            put("reasoning_content", reasoningContent)
        }
        if (firstSig != null) {
            put(
                "extra_content",
                JSONObject().put("google", JSONObject().put("thought_signature", firstSig))
            )
        }
    }
    return AIResponseResult.ToolCallsResult(assistantMessage, calls)
}

internal class ToolCallAccumulator {
    var id: String = ""
    var name: String = ""
    val arguments = StringBuilder()
    var extraContent: JSONObject? = null
    var thoughtSignature: String? = null
}

/**
 * Сторож SSE-потока.
 *
 * OkHttp-таймаут следит за байтами, а не за смыслом: провайдер может слать
 * пустые keepalive-строки, и соединение будет жить вечно, пока модель молчит.
 * Использует монотонный `System.nanoTime()` и уважает пользовательский `responseTimeoutSeconds`.
 */
internal class StreamWatchdog(private val stallTimeoutMs: Long) {

    @Volatile
    private var lastEventNanos: Long = System.nanoTime()

    @Volatile
    var stalled: Boolean = false
        private set

    private var future: ScheduledFuture<*>? = null

    fun start(call: Call) {
        val timeoutNanos = TimeUnit.MILLISECONDS.toNanos(stallTimeoutMs)
        future = streamWatchdogExecutor.scheduleWithFixedDelay(
            {
                if (System.nanoTime() - lastEventNanos > timeoutNanos) {
                    stalled = true
                    call.cancel()
                }
            },
            STREAM_WATCHDOG_TICK_MS,
            STREAM_WATCHDOG_TICK_MS,
            TimeUnit.MILLISECONDS
        )
    }

    /** Отметить полезное событие: поток жив, даже если это только reasoning. */
    fun touch() {
        lastEventNanos = System.nanoTime()
    }

    fun stop() {
        future?.cancel(false)
        future = null
    }
}

internal const val DEFAULT_STREAM_STALL_TIMEOUT_MS = 90_000L
private const val STREAM_WATCHDOG_TICK_MS = 5_000L

private val streamWatchdogExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
    Thread(runnable, "runner-stream-watchdog").apply { isDaemon = true }
}
