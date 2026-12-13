package com.runner.ide.data

import org.json.JSONObject

data class ToolCall(
    val id: String,
    val name: String,
    val arguments: String,
    val thoughtSignature: String? = null,
    val extraContent: JSONObject? = null
)

data class ConnectionTestResult(
    val isSuccess: Boolean,
    val isReachable: Boolean,
    val statusCode: Int?,
    val latencyMs: Long,
    val message: String,
    val targetEndpoint: String
)

/** Безопасное чтение строкового поля из org.json (JSON null -> null, а не строка "null"). */
internal fun JSONObject.optNullableString(key: String): String? {
    val raw = opt(key)
    return if (raw is String) raw else null
}

/**
 * Парсит строку кастомных заголовков.
 * Поддерживает два формата:
 * 1. JSON: { "Header-Name": "Value", ... }
 * 2. Построчный: Header-Name: Value
 */
fun parseCustomHeaders(raw: String): Map<String, String> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return emptyMap()

    // 1. Попытка разобрать как JSON
    if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
        try {
            val json = JSONObject(trimmed)
            val result = LinkedHashMap<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next().trim()
                val rawVal = json.opt(key)
                if (key.isNotEmpty() && rawVal != null && rawVal != JSONObject.NULL) {
                    result[key] = rawVal.toString()
                }
            }
            if (result.isNotEmpty()) return result
        } catch (_: Exception) {
            // Игнорируем ошибку и пробуем построчный разбор
        }
    }

    // 2. Построчный формат: "Header-Name: Value"
    val result = LinkedHashMap<String, String>()
    trimmed.lineSequence().forEach { line ->
        val lineTrimmed = line.trim()
        if (lineTrimmed.isEmpty() || lineTrimmed.startsWith("#") || lineTrimmed.startsWith("//")) {
            return@forEach
        }
        val colonIndex = lineTrimmed.indexOf(':')
        if (colonIndex > 0) {
            val name = lineTrimmed.substring(0, colonIndex).trim()
            val value = lineTrimmed.substring(colonIndex + 1).trim()
            if (name.isNotEmpty()) {
                result[name] = value
            }
        }
    }
    return result
}

sealed class AIResponseResult {
    data class TextResult(val text: String) : AIResponseResult()
    data class ToolCallsResult(
        val assistantMessageJson: JSONObject,
        val toolCalls: List<ToolCall>
    ) : AIResponseResult()

    /** retryable = true, если запрос можно безопасно повторить (ничего не успели показать). */
    /**
     * [optionalField] заполняется, когда провайдер пожаловался на неизвестное поле
     * запроса. Цикл отправки убирает это поле и повторяет запрос без него.
     */
    data class Error(
        val message: String,
        val retryable: Boolean = false,
        val optionalField: String? = null
    ) : AIResponseResult()

    /** Пользователь нажал «Стоп». Это не ошибка, показывать красным не нужно. */
    object Cancelled : AIResponseResult()
}

/**
 * Метрики одного обращения к модели. Живёт от начала запроса до его конца,
 * читается вызывающей стороной после возврата.
 */
class GenerationMetrics {

    @Volatile
    var promptTokens: Int? = null

    @Volatile
    var completionTokens: Int? = null

    /** Токены, записанные в кэш промпта (Anthropic cache_creation_input_tokens). */
    @Volatile
    var cacheCreationInputTokens: Int? = null

    /** Токены, прочитанные из кэша промпта (Anthropic cache_read_input_tokens / OpenAI cached_tokens). */
    @Volatile
    var cacheReadInputTokens: Int? = null

    @Volatile
    var reasoningText: String = ""

    @Volatile
    var reasoningMillis: Long = 0L

    @Volatile
    var finishReason: String? = null

    private var reasoningStartedAt = 0L
    private var reasoningEndedAt = 0L
    private val reasoningBuffer = StringBuilder()

    private var firstOutputAt = 0L
    private var lastOutputAt = 0L

    /** Сбрасывает накопленное состояние перед новой попыткой (retry / optional strip). */
    fun reset() {
        promptTokens = null
        completionTokens = null
        cacheCreationInputTokens = null
        cacheReadInputTokens = null
        reasoningText = ""
        reasoningMillis = 0L
        finishReason = null
        reasoningStartedAt = 0L
        reasoningEndedAt = 0L
        reasoningBuffer.setLength(0)
        firstOutputAt = 0L
        lastOutputAt = 0L
    }

    fun noteReasoning(delta: String, now: Long) {
        if (reasoningStartedAt == 0L) reasoningStartedAt = now
        reasoningEndedAt = now
        if (firstOutputAt == 0L) firstOutputAt = now
        if (now > lastOutputAt) lastOutputAt = now
        reasoningBuffer.append(delta)
    }

    fun noteContent(now: Long) {
        if (firstOutputAt == 0L) firstOutputAt = now
        if (now > lastOutputAt) lastOutputAt = now
    }

    /** Вызывается по завершении запроса — фиксирует размышления и их длительность. */
    fun finish() {
        reasoningText = reasoningBuffer.toString()
        reasoningMillis = if (reasoningStartedAt > 0L && reasoningEndedAt >= reasoningStartedAt) {
            reasoningEndedAt - reasoningStartedAt
        } else {
            0L
        }
    }

    /**
     * Скорость генерации: выходные токены (включая reasoning-токены) за время
     * от первого полученного токена (размышлений или текста) до последнего.
     */
    val tokensPerSecond: Double?
        get() {
            val tokens = completionTokens ?: return null
            if (firstOutputAt == 0L || lastOutputAt <= firstOutputAt) return null
            val seconds = (lastOutputAt - firstOutputAt) / 1000.0
            if (seconds < 0.15) return null
            return tokens / seconds
        }
}

