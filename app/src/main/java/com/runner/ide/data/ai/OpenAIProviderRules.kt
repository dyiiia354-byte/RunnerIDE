package com.runner.ide.data

import okhttp3.Call
import org.json.JSONObject
internal object OpenAIProviderRules {

    internal fun isKnownStreamUsageHost(endpoint: String): Boolean {
        val host = extractHost(endpoint)
        if (host.isEmpty()) return false
        return OpenAIClient.KNOWN_STREAM_USAGE_HOSTS.any { known ->
            host == known || host.endsWith(".$known")
        }
    }

    internal fun nextToolCallSlotKey(existingKeys: Collection<Int>): Int =
        (existingKeys.maxOrNull() ?: -1) + 1

    internal fun computeStreamingWatchdogTimeoutMs(responseTimeoutSeconds: Int): Long {
        val userMs = responseTimeoutSeconds.coerceIn(10, 300).toLong() * 1000L
        return maxOf(DEFAULT_STREAM_STALL_TIMEOUT_MS, userMs)
    }

    internal fun resolvePingUrl(target: String): String {
        val trimmed = target.trim().trimEnd('/')
        return when {
            trimmed.endsWith("/chat/completions") ->
                trimmed.removeSuffix("/chat/completions") + "/models"
            trimmed.endsWith("/v1/messages") ->
                trimmed.removeSuffix("/messages") + "/models"
            trimmed.endsWith("/messages") ->
                trimmed.removeSuffix("/messages") + "/v1/models"
            trimmed.endsWith("/models") -> trimmed
            trimmed.endsWith("/v1") -> "$trimmed/models"
            trimmed.endsWith("/openai") -> "$trimmed/models"
            extractHost(trimmed) == "api.anthropic.com" -> "$trimmed/v1/models"
            !trimmed.contains("/models") -> "$trimmed/models"
            else -> trimmed
        }
    }

    internal fun detectUnknownFieldFromText(
        text: String,
        sentOptionalParams: Set<String>
    ): String? {
        if (sentOptionalParams.isEmpty()) return null
        val lowered = text.lowercase()

        if ("tools" in sentOptionalParams && (
                    lowered.contains("tools are not supported") ||
                            lowered.contains("tool calling is not supported") ||
                            lowered.contains("function calling is not supported") ||
                            (lowered.contains("tools") && lowered.contains("multimodal"))
                    )
        ) {
            return "tools"
        }

        if ("reasoning_effort" in sentOptionalParams && lowered.contains("reasoning_effort") &&
            (lowered.contains("not supported") || lowered.contains("unsupported") ||
                    lowered.contains("invalid") || lowered.contains("unknown"))
        ) {
            return "reasoning_effort"
        }
        if ("reasoning" in sentOptionalParams && lowered.contains("reasoning") &&
            (lowered.contains("not supported") || lowered.contains("unsupported") ||
                    lowered.contains("invalid") || lowered.contains("unknown"))
        ) {
            return "reasoning"
        }

        val isParamError = lowered.contains("unknown name") ||
                lowered.contains("unknown parameter") ||
                lowered.contains("unsupported parameter") ||
                lowered.contains("unsupported value") ||
                lowered.contains("invalid parameter") ||
                lowered.contains("is not supported") ||
                lowered.contains("unrecognized") ||
                lowered.contains("unexpected")

        if (!isParamError) return null

        return OpenAIClient.OPTIONAL_PARAM_NAMES.firstOrNull { param ->
            param in sentOptionalParams && lowered.contains(param)
        }
    }

    internal data class RequestReasoningDecision(
        val deepSeekThinkingEnabled: Boolean? = null,
        val openRouterEffort: String? = null,
        val reasoningEffort: String? = null
    )

    private val OPENAI_O_SERIES_PREFIX = Regex("""^o[134](?:$|[-._])""")

    /**
     * Модель понимает reasoning_effort. Проверка по имени, а не по провайдеру:
     * один и тот же GPT приходит и с OpenAI, и через прокси/агрегаторы.
     */
    internal fun supportsReasoningEffort(model: String): Boolean {
        val name = model.substringAfterLast('/').lowercase()
        return name.startsWith("gpt-5") ||
            name.startsWith("gpt-6") ||
            OPENAI_O_SERIES_PREFIX.containsMatchIn(name)
    }

    /**
     * Модель через OpenRouter умеет reasoning. Список по именам, а не по
     * провайдеру: OpenRouter отдаёт десятки чужих моделей.
     */
    internal fun supportsOpenRouterReasoning(model: String): Boolean {
        val name = model.substringAfterLast('/').lowercase()
        return name.startsWith("deepseek") ||
            name.startsWith("gpt-5") ||
            name.startsWith("gpt-6") ||
            OPENAI_O_SERIES_PREFIX.containsMatchIn(name) ||
            name.startsWith("gemini-2.5") ||
            name.startsWith("gemini-3") ||
            name.startsWith("gemini-4") ||
            name.startsWith("claude") ||
            name.startsWith("grok") ||
            name.startsWith("qwen3") ||
            name.startsWith("qwen4") ||
            name.startsWith("glm-4.5") ||
            name.startsWith("glm-4.6") ||
            name.startsWith("glm-4.7") ||
            name.startsWith("glm-5") ||
            name.startsWith("nemotron-3") ||
            name.startsWith("kimi-k2") ||
            name.startsWith("kimi-k3") ||
            name.startsWith("minimax-m")
    }

    /**
     * Чистая функция расчёта полей reasoning / reasoning_effort / thinking для тела запроса.
     */
    internal fun resolveRequestReasoning(
        isDirectOfficialDeepSeek: Boolean,
        allowThinking: Boolean,
        isOpenRouterHost: Boolean,
        allowReasoning: Boolean,
        allowReasoningEffort: Boolean,
        endpointHost: String,
        effectiveModel: String,
        allowTools: Boolean,
        liveMode: Boolean,
        forceThinking: Boolean,
        reasoningEffort: ReasoningEffort?
    ): RequestReasoningDecision {
        val deepSeekThinking = if (isDirectOfficialDeepSeek && allowThinking) {
            forceThinking || (reasoningEffort != null && reasoningEffort != ReasoningEffort.NONE)
        } else {
            null
        }

        val normalized = effectiveModel.substringAfterLast('/').lowercase()
        val isOpenAiGpt6WithTools = endpointHost == "api.openai.com" &&
            allowTools &&
            (normalized == "gpt-6-luna" || normalized == "gpt-6-sol")

        if (reasoningEffort != null) {
            return when {
                isOpenRouterHost -> {
                    if (allowReasoning) {
                        RequestReasoningDecision(
                            deepSeekThinkingEnabled = deepSeekThinking,
                            openRouterEffort = reasoningEffort.apiValue
                        )
                    } else {
                        RequestReasoningDecision(deepSeekThinkingEnabled = deepSeekThinking)
                    }
                }
                allowReasoningEffort && !isDirectOfficialDeepSeek -> {
                    val effectiveApiValue = if (isOpenAiGpt6WithTools) {
                        ReasoningEffort.NONE.apiValue
                    } else {
                        reasoningEffort.apiValue
                    }
                    RequestReasoningDecision(
                        deepSeekThinkingEnabled = deepSeekThinking,
                        reasoningEffort = effectiveApiValue
                    )
                }
                else -> RequestReasoningDecision(deepSeekThinkingEnabled = deepSeekThinking)
            }
        }

        return when {
            forceThinking -> when {
                isOpenRouterHost -> if (allowReasoning && supportsOpenRouterReasoning(effectiveModel)) {
                    RequestReasoningDecision(
                        deepSeekThinkingEnabled = deepSeekThinking,
                        openRouterEffort = "high"
                    )
                } else {
                    RequestReasoningDecision(deepSeekThinkingEnabled = deepSeekThinking)
                }
                allowReasoningEffort && supportsReasoningEffort(effectiveModel) -> {
                    val effort = if (isOpenAiGpt6WithTools) "none" else "high"
                    RequestReasoningDecision(
                        deepSeekThinkingEnabled = deepSeekThinking,
                        reasoningEffort = effort
                    )
                }
                else -> RequestReasoningDecision(deepSeekThinkingEnabled = deepSeekThinking)
            }
            liveMode -> when {
                isOpenRouterHost -> if (allowReasoning && supportsOpenRouterReasoning(effectiveModel)) {
                    RequestReasoningDecision(
                        deepSeekThinkingEnabled = deepSeekThinking,
                        openRouterEffort = "low"
                    )
                } else {
                    RequestReasoningDecision(deepSeekThinkingEnabled = deepSeekThinking)
                }
                allowReasoningEffort && supportsReasoningEffort(effectiveModel) -> {
                    val effort = if (isOpenAiGpt6WithTools) "none" else "low"
                    RequestReasoningDecision(
                        deepSeekThinkingEnabled = deepSeekThinking,
                        reasoningEffort = effort
                    )
                }
                else -> RequestReasoningDecision(deepSeekThinkingEnabled = deepSeekThinking)
            }
            isOpenAiGpt6WithTools && allowReasoningEffort -> RequestReasoningDecision(
                deepSeekThinkingEnabled = deepSeekThinking,
                reasoningEffort = "none"
            )
            else -> RequestReasoningDecision(deepSeekThinkingEnabled = deepSeekThinking)
        }
    }

    internal fun classifyHttpError(
        code: Int,
        details: String?,
        host: String,
        unknownField: String?
    ): AIResponseResult.Error {
        val isThoughtSignatureError =
            details?.contains("thought_signature", ignoreCase = true) == true

        return when {
            unknownField != null -> AIResponseResult.Error(
                "Провайдер не принял параметр «$unknownField». " +
                        "Запрос повторяется без него.",
                optionalField = unknownField,
                retryable = true
            )
            // Gemini возвращает HTTP 400 при ошибке thought_signature — проверяем ДО общей ветки 400!
            isThoughtSignatureError -> AIResponseResult.Error(
                "Ошибка API ($code): ${details ?: "требуется thought_signature"}",
                retryable = true
            )
            code == 400 && details != null ->
                AIResponseResult.Error("Ошибка запроса (400): $details")
            code == 400 ->
                AIResponseResult.Error("Ошибка запроса (400): сервер не принял параметры вызова. Проверьте модель и параметры в настройках.")
            code == 401 -> AIResponseResult.Error(
                "Ошибка авторизации (401) на $host. Ключ не подошёл этому провайдеру: " +
                        "проверьте, что он от этого сервиса, а не от другого, и что Base URL совпадает."
            )
            code == 402 -> AIResponseResult.Error(
                if (details != null) "Недостаточно средств (402): $details"
                else "Недостаточно средств на балансе провайдера (402)."
            )
            code == 403 -> AIResponseResult.Error(
                if (details != null) "Доступ запрещён (403): $details"
                else "Доступ запрещён (403). Проверьте ключ и доступ модели."
            )
            code == 404 -> AIResponseResult.Error(
                if (details != null) "Эндпоинт или модель не найдены (404): $details"
                else "Эндпоинт или модель не найдены (404). Проверьте Base URL и модель."
            )
            code == 429 -> AIResponseResult.Error(
                if (details != null) "Лимит запросов (429): $details"
                else "Лимит запросов исчерпан (429). Повторите запрос через несколько секунд.",
                retryable = true
            )
            code in 500..599 -> AIResponseResult.Error(
                if (details != null) "Ошибка сервера ($code): $details"
                else "Ошибка сервера ($code): временный сбой провайдера, повторите запрос",
                retryable = true
            )
            details != null -> AIResponseResult.Error("Ошибка API ($code): $details")
            else -> AIResponseResult.Error("Ошибка сервера ($code): ответ не распознан, повторите запрос")
        }
    }
}

internal fun OpenAIClient.httpError(
    code: Int,
    body: String,
    call: Call,
    sentOptionalParams: Set<String>
): AIResponseResult {
    if (call.isCanceled()) return AIResponseResult.Cancelled

    // Сырой JSON/HTML в плашку чата не вываливаем — только понятный текст.
    val details = try {
        val json = JSONObject(body)
        val errorObj = json.optJSONObject("error")
        val mainMsg = errorObj?.optNullableString("message")?.takeIf { it.isNotBlank() }
            ?: json.optNullableString("message")?.takeIf { it.isNotBlank() }
            ?: json.optNullableString("error")?.takeIf { it.isNotBlank() }
            ?: errorObj?.optNullableString("error")?.takeIf { it.isNotBlank() }
            ?: json.optNullableString("detail")?.takeIf { it.isNotBlank() }
            ?: errorObj?.optNullableString("detail")?.takeIf { it.isNotBlank() }
            ?: json.optJSONArray("detail")?.let { arr ->
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val d = arr.optJSONObject(i)
                    val msg = d?.optNullableString("msg") ?: (arr.opt(i) as? String)
                    if (!msg.isNullOrBlank()) list.add(msg)
                }
                if (list.isNotEmpty()) list.joinToString("; ") else null
            }
            ?: json.optNullableString("error_description")?.takeIf { it.isNotBlank() }
            ?: json.optNullableString("msg")?.takeIf { it.isNotBlank() }

        val violations = errorObj?.optJSONArray("details")?.let { arr ->
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val d = arr.optJSONObject(i) ?: continue
                val fv = d.optJSONArray("fieldViolations") ?: continue
                for (j in 0 until fv.length()) {
                    val v = fv.optJSONObject(j) ?: continue
                    val desc = v.optNullableString("description")?.takeIf { it.isNotBlank() }
                        ?: v.optNullableString("field")
                    if (!desc.isNullOrBlank()) list.add(desc)
                }
            }
            if (list.isNotEmpty()) list.joinToString("; ") else null
        }

        when {
            mainMsg != null && violations != null && !mainMsg.contains(violations) -> "$mainMsg ($violations)"
            mainMsg != null -> mainMsg
            violations != null -> violations
            else -> null
        }
    } catch (_: Exception) {
        null
    } ?: body.take(300).trim().takeIf {
        it.isNotBlank() && !it.startsWith("<")
    }?.let { raw ->
        raw.removePrefix("{").removeSuffix("}").trim()
    }

    val unknownField = if (code == 400) extractUnknownField(body, sentOptionalParams) else null
    return OpenAIProviderRules.classifyHttpError(
        code = code,
        details = details,
        host = call.request().url.host,
        unknownField = unknownField
    )
}

/** Если часть ответа уже показана, повторять запрос нельзя — текст задвоится. */
internal fun OpenAIClient.withEmitted(result: AIResponseResult, emitted: Boolean): AIResponseResult =
    if (emitted && result is AIResponseResult.Error) result.copy(retryable = false) else result

/**
 * Достаёт из тела ошибки имя поля, которое провайдер не знает.
 * Возвращается только имя из белого списка, которое реально отправлялось в запросе.
 */
internal fun OpenAIClient.extractUnknownField(body: String, sentOptionalParams: Set<String>): String? {
    val text = try {
        val json = JSONObject(body)
        val error = json.optJSONObject("error") ?: json
        val message = error.optNullableString("message").orEmpty()
        val details = error.optJSONArray("details")
        buildString {
            append(message)
            if (details != null) {
                for (i in 0 until details.length()) {
                    append(' ')
                    append(details.optJSONObject(i)?.toString().orEmpty())
                }
            }
        }
    } catch (_: Exception) {
        body
    }
    return OpenAIProviderRules.detectUnknownFieldFromText(text, sentOptionalParams)
}
