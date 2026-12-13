package com.runner.ide.data

import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.util.CrashReportManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToLong

class OpenAIClient {

    /** Колбэки для живого вывода. Все методы необязательные. */
    interface StreamListener {
        fun onTextDelta(delta: String) {}
        fun onToolCallStarted(name: String) {}
        fun onRetry(message: String, delayMillis: Long) {}

        /**
         * Кусок размышлений thinking-модели. UI показывает его живьём,
         * чтобы долгое «думание» не выглядело как зависание.
         */
        fun onReasoningDelta(delta: String) {}
    }

    /**
     * Поддерживает ли эндпоинт stream_options.include_usage.
     *
     * У известных хостов это проверено один раз. У незнакомых (свои прокси и
     * шлюзы) выясняем опытом: пока попытки не исчерпаны, поле отправляется,
     * а после двух жалоб на неизвестный параметр больше не шлётся.
     */
    private fun streamUsageSupported(endpoint: String): Boolean {
        if (endpoint.isBlank()) return false
        if (isKnownStreamUsageHost(endpoint)) return true
        return (streamUsageFailures[endpoint] ?: 0) < STREAM_USAGE_PROBE_ATTEMPTS
    }

    /** Провайдер отказался от stream_options: считаем отказы по эндпоинту. */
    private fun noteStreamUsageRejected(endpoint: String) {
        if (endpoint.isNotBlank()) {
            streamUsageFailures[endpoint] = (streamUsageFailures[endpoint] ?: 0) + 1
        }
    }

    private fun supportsReasoningEffort(model: String): Boolean =
        OpenAIClient.supportsReasoningEffort(model)

    private fun supportsOpenRouterReasoning(model: String): Boolean =
        OpenAIClient.supportsOpenRouterReasoning(model)

    internal val client = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    internal fun clientWithTimeout(
        connectTimeoutSeconds: Int = 15,
        responseTimeoutSeconds: Int = 60
    ): OkHttpClient {
        val connectSec = connectTimeoutSeconds.coerceIn(5, 60).toLong()
        val readSec = responseTimeoutSeconds.coerceIn(10, 300).toLong()
        return client.newBuilder()
            .connectTimeout(connectSec, TimeUnit.SECONDS)
            .readTimeout(readSec, TimeUnit.SECONDS)
            .writeTimeout(connectSec.coerceAtLeast(30), TimeUnit.SECONDS)
            .build()
    }

    internal val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    internal val activeCalls = ConcurrentHashMap.newKeySet<Call>()

    /** Сколько раз эндпоинт отказался от stream_options. Живёт в памяти. */
    internal val streamUsageFailures = ConcurrentHashMap<String, Int>()

    /** Обрывает все текущие запросы. Стриминг прекращается сразу. */
    fun cancelActive() {
        val snapshot = activeCalls.toList()
        activeCalls.clear()
        snapshot.forEach { it.cancel() }
    }

    suspend fun sendChatCompletion(
        baseUrl: String,
        apiKey: String,
        modelName: String,
        messages: JSONArray,
        reverseProxyUrl: String = "",
        timeoutSeconds: Int = 60,
        connectTimeoutSeconds: Int = 15,
        responseTimeoutSeconds: Int = timeoutSeconds,
        customHeaders: String = "",
        temperature: Double = 0.2,
        maxTokens: Int = 0,
        streaming: Boolean = true,
        listener: StreamListener? = null,
        metrics: GenerationMetrics? = null,
        /** false — планировочный запрос без тулов: модель отвечает только текстом. */
        withTools: Boolean = true,
        /**
         * Какие именно инструменты объявить в запросе. `null` — все, доступные
         * в текущем режиме.
         */
        toolNames: Set<String>? = null,
        /**
         * Включён ли Live-режим. Инструменты управления экраном (`ui_*`)
         * объявляются только при нём.
         */
        liveMode: Boolean = false,
        /** Бюджет контекста в символах: старые реплики отбрасываются, чтобы не упереться в лимит. */
        contextBudgetChars: Int = DEFAULT_CONTEXT_BUDGET_CHARS,
        /**
         * Тип провайдера. Решает, какие необязательные поля запроса ему можно
         * слать, вместо угадывания по подстроке в URL.
         */
        providerKind: ProviderKind = ProviderKind.OPENAI_COMPATIBLE,
        /**
         * Base URL ведёт на официальный api.deepseek.com. Только там можно
         * выключить thinking: у сторонних прокси это поле не из OpenAI-схемы
         * и строгий сервер ответит 400.
         */
        officialDeepSeekHost: Boolean = false,
        /**
         * Проверка «пользователь нажал Стоп». Нужна внутри пауз между ретраями:
         * без неё кнопка не реагирует до конца ожидания, а запрос всё равно уходит.
         */
        shouldStop: () -> Boolean = { false },
        /**
         * Режим «Думать»: включить thinking у DeepSeek и reasoning_effort
         * у моделей OpenAI, если они это поддерживают.
         */
        forceThinking: Boolean = false,
        /**
         * Явный уровень Reasoning Effort для моделей с его поддержкой.
         * null — использовать прежнее поведение (forceThinking / liveMode / дефолт провайдера).
         */
        reasoningEffort: ReasoningEffort? = null
    ): AIResponseResult = withContext(Dispatchers.IO) {
        val effectiveBaseUrl = baseUrl.ifBlank { "https://openrouter.ai/api/v1" }
        val isAnthropic = AnthropicMessagesAdapter.isAnthropicRequest(
            baseUrl = effectiveBaseUrl,
            reverseProxyUrl = reverseProxyUrl,
            providerKind = providerKind
        )
        val keyOptional = isApiKeyOptional(reverseProxyUrl.ifBlank { effectiveBaseUrl })
        if (apiKey.isBlank() && !keyOptional) {
            return@withContext AIResponseResult.Error(
                "API ключ не задан. Открой настройки и укажи ключ провайдера."
            )
        }

        val endpoint = if (isAnthropic) {
            AnthropicMessagesAdapter.resolveMessagesEndpoint(effectiveBaseUrl, reverseProxyUrl)
        } else {
            resolveChatEndpoint(effectiveBaseUrl, reverseProxyUrl)
        }
        val endpointHost = extractHost(endpoint)
        val baseHost = extractHost(effectiveBaseUrl)
        val hasReverseProxy = reverseProxyUrl.isNotBlank()

        // Тип провайдера определяется по ProviderKind и точному хосту, но НЕ по имени модели:
        // иначе при вызове Gemini через OpenRouter/шлюзы ключ утекал в x-goog-api-key,
        // а в запросы подмешивался Google-специфичный thought_signature.
        val isGemini = providerKind == ProviderKind.GEMINI ||
                endpointHost == "generativelanguage.googleapis.com" ||
                baseHost == "generativelanguage.googleapis.com"

        val effectiveModel = modelName.removePrefix("models/").trim().ifBlank {
            when {
                isAnthropic -> "claude-sonnet-4-5"
                isGemini -> "gemini-4-hydrogen"
                else -> "openai/gpt-oss-120b"
            }
        }

        val isOpenRouterHost = !hasReverseProxy &&
                (endpointHost == "openrouter.ai" || endpointHost.endsWith(".openrouter.ai"))
        val isDirectOfficialDeepSeek = !hasReverseProxy &&
                providerKind == ProviderKind.DEEPSEEK &&
                (officialDeepSeekHost || endpointHost == "api.deepseek.com")

        // Параметры, которые провайдер может не знать. При жалобе на неизвестное
        // поле убираем его и повторяем сразу, не тратя попытку ретрая.
        var allowStreamUsage = streamUsageSupported(endpoint)
        var allowTemperature = true
        // Не отправляем max_tokens и max_completion_tokens одновременно:
        // OpenAI o1/o3/o4/gpt-5 отклоняют max_tokens, старые шлюзы — max_completion_tokens.
        var maxTokensParam: String? = when {
            maxTokens <= 0 -> null
            supportsReasoningEffort(effectiveModel) -> "max_completion_tokens"
            else -> "max_tokens"
        }
        var triedMaxTokensFallback = false
        var allowThinking = isDirectOfficialDeepSeek || isAnthropic
        var allowReasoning = true
        var allowReasoningEffort = true
        var allowTools = withTools
        var optionalStripped = 0

        var forceSkipValidator = false
        var signatureFallback = false
        var attempt = 0
        val stallTimeoutMs = computeStreamingWatchdogTimeoutMs(responseTimeoutSeconds)
        val rateLimitBaseHost = baseHost.takeIf { it.isNotBlank() }

        while (attempt <= MAX_RETRIES) {
            if (shouldStop()) return@withContext AIResponseResult.Cancelled

            val sanitizedMessages = ContextBudgetManager.sanitizeMessages(messages, isGemini, forceSkipValidator)
            // Старые реплики отбрасываем до отправки: иначе длинная сессия
            // упирается в лимит модели и падает с 400 без пути восстановления.
            val contextMessages = ContextBudgetManager.trimMessagesToBudget(sanitizedMessages, contextBudgetChars)
            val sentOptionalParams = LinkedHashSet<String>()

            fun buildBody(): JSONObject = JSONObject().apply {
                put("model", effectiveModel.removePrefix("models/"))
                put("messages", contextMessages)
                if (allowTools) {
                    val tools = ToolDispatcher.getToolsJson(toolNames)
                    if (tools.length() > 0) {
                        put("tools", tools)
                        put("tool_choice", "auto")
                        sentOptionalParams += "tools"
                        sentOptionalParams += "tool_choice"
                    }
                }
                if (allowTemperature) {
                    val cleanTemp = (temperature * 100.0).roundToLong() / 100.0
                    put("temperature", cleanTemp)
                    sentOptionalParams += "temperature"
                }
                val activeMaxTokensKey = maxTokensParam
                if (activeMaxTokensKey != null && maxTokens > 0) {
                    put(activeMaxTokensKey, maxTokens)
                    sentOptionalParams += activeMaxTokensKey
                }
                if (streaming) {
                    put("stream", true)
                    if (allowStreamUsage) {
                        put("stream_options", JSONObject().put("include_usage", true))
                        sentOptionalParams += "stream_options"
                    }
                }
                val reasoningDecision = resolveRequestReasoning(
                    isDirectOfficialDeepSeek = isDirectOfficialDeepSeek,
                    allowThinking = allowThinking,
                    isOpenRouterHost = isOpenRouterHost,
                    allowReasoning = allowReasoning,
                    allowReasoningEffort = allowReasoningEffort,
                    endpointHost = endpointHost,
                    effectiveModel = effectiveModel,
                    allowTools = allowTools,
                    liveMode = liveMode,
                    forceThinking = forceThinking,
                    reasoningEffort = reasoningEffort
                )
                reasoningDecision.deepSeekThinkingEnabled?.let { enabled ->
                    put("thinking", JSONObject().put("type", if (enabled) "enabled" else "disabled"))
                    sentOptionalParams += "thinking"
                }
                reasoningDecision.openRouterEffort?.let { effort ->
                    put("reasoning", JSONObject().put("effort", effort))
                    sentOptionalParams += "reasoning"
                }
                reasoningDecision.reasoningEffort?.let { effort ->
                    put("reasoning_effort", effort)
                    sentOptionalParams += "reasoning_effort"
                }
            }

            val toolsForRequest = if (allowTools) {
                ToolDispatcher.getToolsJson(toolNames).takeIf { it.length() > 0 }
            } else {
                null
            }

            val requestBody: JSONObject = if (isAnthropic) {
                val prepared = AnthropicMessagesAdapter.buildRequestBody(
                    model = effectiveModel,
                    messages = contextMessages,
                    tools = toolsForRequest,
                    temperature = temperature,
                    allowTemperature = allowTemperature,
                    maxTokens = maxTokens,
                    streaming = streaming,
                    enablePromptCaching = true,
                    allowThinking = allowThinking,
                    forceThinking = forceThinking,
                    reasoningEffort = reasoningEffort
                )
                sentOptionalParams.addAll(prepared.sentOptionalParams)
                prepared.body
            } else {
                buildBody()
            }
            val parsedCustomHeaders = parseCustomHeaders(customHeaders)
            val requestBodyStr = requestBody.toString()
            val request = try {
                val requestBuilder = Request.Builder()
                    .url(endpoint)
                    .addHeader("Content-Type", "application/json")

                if (isAnthropic) {
                    AnthropicMessagesAdapter.applyAuthHeaders(requestBuilder, apiKey)
                } else {
                    if (apiKey.isNotBlank()) {
                        requestBuilder.addHeader("Authorization", "Bearer ${apiKey.trim()}")
                    }
                    requestBuilder
                        .addHeader("HTTP-Referer", "https://github.com/ArddMobX/Runner")
                        .addHeader("X-Title", "Runner Android Agent")
                    if (isGemini && apiKey.isNotBlank()) {
                        requestBuilder.addHeader("x-goog-api-key", apiKey.trim())
                    }
                }

                parsedCustomHeaders.forEach { (name, value) ->
                    requestBuilder.header(name, value)
                }

                requestBuilder
                    .post(requestBodyStr.toRequestBody(jsonMediaType))
                    .build()
            } catch (e: IllegalArgumentException) {
                return@withContext AIResponseResult.Error(
                    "Некорректный URL, API-ключ или заголовки запроса: ${e.localizedMessage ?: endpoint}"
                )
            }

            val inspectorMeta = InspectorCallMeta(
                providerName = PrivacyAuditStore.activeProviderLabel.ifBlank { endpointHost },
                modelName = effectiveModel,
                method = "POST",
                url = endpoint,
                requestHeaders = request.headers.toMultimap().mapValues { it.value.joinToString(", ") },
                requestBody = requestBodyStr,
                explicitSecrets = buildList {
                    if (apiKey.isNotBlank()) add(apiKey.trim())
                    parsedCustomHeaders.values.filter { it.isNotBlank() }.forEach { add(it) }
                }
            )

            if (shouldStop()) return@withContext AIResponseResult.Cancelled

            val call = clientWithTimeout(connectTimeoutSeconds, responseTimeoutSeconds).newCall(request)
            activeCalls.add(call)
            val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
                if (cause != null) call.cancel()
            }
            metrics?.reset()
            CrashReportManager.log("API", "Запрос $effectiveModel, попытка ${attempt + 1}")
            try {
                val fallback = signatureFallback || (isGemini && attempt > 0)
                val result = when {
                    isAnthropic && streaming -> AnthropicMessagesAdapter.executeStreaming(
                        client = this@OpenAIClient,
                        call = call,
                        listener = listener,
                        metrics = metrics,
                        stallTimeoutMs = stallTimeoutMs,
                        sentOptionalParams = sentOptionalParams,
                        rateLimitBaseHost = rateLimitBaseHost,
                        inspectorMeta = inspectorMeta
                    )
                    isAnthropic -> AnthropicMessagesAdapter.executeBlocking(
                        client = this@OpenAIClient,
                        call = call,
                        metrics = metrics,
                        sentOptionalParams = sentOptionalParams,
                        rateLimitBaseHost = rateLimitBaseHost,
                        inspectorMeta = inspectorMeta
                    )
                    streaming -> executeStreaming(
                        call = call,
                        listener = listener,
                        signatureFallback = fallback,
                        metrics = metrics,
                        stallTimeoutMs = stallTimeoutMs,
                        sentOptionalParams = sentOptionalParams,
                        rateLimitBaseHost = rateLimitBaseHost,
                        inspectorMeta = inspectorMeta
                    )
                    else -> executeBlocking(
                        call = call,
                        signatureFallback = fallback,
                        metrics = metrics,
                        sentOptionalParams = sentOptionalParams,
                        rateLimitBaseHost = rateLimitBaseHost,
                        inspectorMeta = inspectorMeta
                    )
                }

                if (result is AIResponseResult.Error && result.optionalField != null &&
                    optionalStripped < MAX_OPTIONAL_STRIPS
                ) {
                    var changed = false
                    when (result.optionalField) {
                        "stream_options" -> if (allowStreamUsage) {
                            allowStreamUsage = false
                            noteStreamUsageRejected(endpoint)
                            changed = true
                        }
                        "temperature" -> if (allowTemperature) {
                            allowTemperature = false
                            changed = true
                        }
                        "max_tokens" -> if (maxTokensParam == "max_tokens") {
                            maxTokensParam = if (!triedMaxTokensFallback) {
                                triedMaxTokensFallback = true
                                "max_completion_tokens"
                            } else {
                                null
                            }
                            changed = true
                        }
                        "max_completion_tokens" -> if (maxTokensParam == "max_completion_tokens") {
                            maxTokensParam = if (!triedMaxTokensFallback) {
                                triedMaxTokensFallback = true
                                "max_tokens"
                            } else {
                                null
                            }
                            changed = true
                        }
                        "thinking" -> if (allowThinking) {
                            allowThinking = false
                            changed = true
                        }
                        "reasoning" -> if (allowReasoning) {
                            allowReasoning = false
                            changed = true
                        }
                        "reasoning_effort" -> if (allowReasoningEffort) {
                            allowReasoningEffort = false
                            changed = true
                        }
                        "tools", "tool_choice" -> if (allowTools) {
                            allowTools = false
                            changed = true
                        }
                    }
                    if (changed) {
                        optionalStripped++
                        continue
                    }
                }

                if (result is AIResponseResult.Error && result.retryable && attempt < MAX_RETRIES) {
                    if (result.message.contains("thought_signature", ignoreCase = true)) {
                        forceSkipValidator = true
                        signatureFallback = true
                    }
                    attempt++
                    val pause = backoffMillis(attempt)
                    val retryText = if (result.message.contains("429")) {
                        "Лимит запросов, ожидаю снятия ограничения"
                    } else {
                        result.message
                    }
                    listener?.onRetry(retryText, pause)
                    if (waitForRetry(pause, shouldStop)) return@withContext AIResponseResult.Cancelled
                    continue
                }
                return@withContext result
            } catch (e: CancellationException) {
                call.cancel()
                throw e
            } catch (e: IOException) {
                if (call.isCanceled() || shouldStop()) return@withContext AIResponseResult.Cancelled
                if (attempt < MAX_RETRIES) {
                    attempt++
                    val pause = backoffMillis(attempt)
                    listener?.onRetry("Сеть недоступна, повтор через ${pause / 1000} с", pause)
                    if (waitForRetry(pause, shouldStop)) return@withContext AIResponseResult.Cancelled
                    continue
                }
                return@withContext AIResponseResult.Error(
                    "Сетевая ошибка: ${e.localizedMessage ?: "не удалось подключиться к серверу"}"
                )
            } catch (e: JSONException) {
                return@withContext AIResponseResult.Error(
                    "Ответ сервера не распознан (битый JSON). Повторите запрос."
                )
            } catch (e: Exception) {
                return@withContext AIResponseResult.Error(
                    "Ошибка обработки ответа: ${e.localizedMessage ?: "неизвестный сбой"}"
                )
            } finally {
                cancelHandle?.dispose()
                activeCalls.remove(call)
            }
        }

        AIResponseResult.Error("Превышено количество попыток запроса к API.")
    }

    /** Экспоненциальная пауза 3-6-10 с: лимит успевает отпустить, ожидание терпимое. */
    private fun backoffMillis(attempt: Int): Long =
        (3000L * (1L shl (attempt - 1))).coerceAtMost(10_000L)

    internal fun resolveChatEndpoint(baseUrl: String, reverseProxyUrl: String): String {
        val target = com.runner.ide.util.UrlSanitizer.sanitizeBaseUrl(
            if (reverseProxyUrl.isNotBlank()) reverseProxyUrl else baseUrl
        )
        return when {
            target.endsWith("/chat/completions") -> target
            target.endsWith("/v1") -> "$target/chat/completions"
            else -> "$target/chat/completions"
        }
    }

    /**
     * Проверка связи с прокси или официальным API.
     */
    suspend fun testConnection(
        targetUrl: String,
        apiKey: String = "",
        timeoutSeconds: Int = 15,
        customHeaders: String = "",
        providerName: String = ""
    ): ConnectionTestResult = performTestConnection(
        targetUrl = targetUrl,
        apiKey = apiKey,
        timeoutSeconds = timeoutSeconds,
        customHeaders = customHeaders,
        providerName = providerName
    )

    internal fun captureRateLimits(response: Response, providerBaseHost: String?) {
        val headers = response.headers
        fun intHeader(name: String): Int? =
            headers[name]?.trim()?.toIntOrNull()

        val info = RateLimitInfo(
            remainingRequests = intHeader("x-ratelimit-remaining-requests"),
            limitRequests = intHeader("x-ratelimit-limit-requests"),
            resetRequests = headers["x-ratelimit-reset-requests"]?.trim(),
            remainingTokens = intHeader("x-ratelimit-remaining-tokens"),
            limitTokens = intHeader("x-ratelimit-limit-tokens"),
            resetTokens = headers["x-ratelimit-reset-tokens"]?.trim()
        )
        if (info.hasAny) {
            val requestHost = response.request.url.host
            RateLimitStore.update(requestHost, info)
            if (!providerBaseHost.isNullOrBlank() && !providerBaseHost.equals(requestHost, ignoreCase = true)) {
                RateLimitStore.update(providerBaseHost, info)
            }
        }
    }

    /**
     * Ожидание между ретраями с проверкой «пользователь нажал Стоп».
     * Обычный delay здесь не годится: Stop не отменяет корутину (иначе не
     * сохранить уже сгенерированный текст), значит проверять надо самим.
     */
    private suspend fun waitForRetry(totalMs: Long, shouldStop: () -> Boolean): Boolean {
        var waited = 0L
        while (waited < totalMs) {
            if (shouldStop()) return true
            val tick = minOf(RETRY_TICK_MS, totalMs - waited)
            delay(tick)
            waited += tick
        }
        return shouldStop()
    }

    internal companion object {
        const val MAX_RETRIES = 3
        const val DONE_SENTINEL = "[DONE]"
        const val GEMINI_THOUGHT_SIGNATURE_BYPASS = "skip_thought_signature_validator"

        /** Сколько необязательных полей разрешено убрать в одном запросе. */
        const val MAX_OPTIONAL_STRIPS = 4

        /** Сколько раз пробуем stream_options у незнакомого провайдера. */
        const val STREAM_USAGE_PROBE_ATTEMPTS = 2

        /** Лимит буфера для fallback-разбора non-SSE JSON-ответа. */
        const val NON_SSE_FALLBACK_MAX_CHARS = 512_000

        /**
         * Поля, которые разрешено убирать по жалобе провайдера. Белый список:
         * более специфичные имена стоят первыми (max_completion_tokens до max_tokens,
         * reasoning_effort до reasoning).
         */
        val OPTIONAL_PARAM_NAMES = listOf(
            "stream_options",
            "max_completion_tokens",
            "max_tokens",
            "reasoning_effort",
            "reasoning",
            "temperature",
            "thinking",
            "tool_choice",
            "tools"
        )

        /** Хосты, про которые точно известно, что stream_options они принимают. */
        val KNOWN_STREAM_USAGE_HOSTS = listOf(
            "openai.com", "groq.com", "openrouter.ai", "deepseek.com", "googleapis.com"
        )

        const val DEFAULT_CONTEXT_BUDGET_CHARS = 600_000
        const val RETRY_TICK_MS = 120L

        internal fun buildCompactHistorySummary(
            droppedMessages: List<JSONObject>,
            maxSummaryChars: Int = 2400
        ): String = ContextBudgetManager.buildCompactHistorySummary(droppedMessages, maxSummaryChars)

        internal fun isKnownStreamUsageHost(endpoint: String): Boolean =
            OpenAIProviderRules.isKnownStreamUsageHost(endpoint)

        internal fun nextToolCallSlotKey(existingKeys: Collection<Int>): Int =
            OpenAIProviderRules.nextToolCallSlotKey(existingKeys)

        internal fun computeStreamingWatchdogTimeoutMs(responseTimeoutSeconds: Int): Long =
            OpenAIProviderRules.computeStreamingWatchdogTimeoutMs(responseTimeoutSeconds)

        internal fun resolvePingUrl(target: String): String =
            OpenAIProviderRules.resolvePingUrl(target)

        internal fun detectUnknownFieldFromText(
            text: String,
            sentOptionalParams: Set<String>
        ): String? = OpenAIProviderRules.detectUnknownFieldFromText(text, sentOptionalParams)

        internal fun supportsReasoningEffort(model: String): Boolean =
            OpenAIProviderRules.supportsReasoningEffort(model)

        internal fun supportsOpenRouterReasoning(model: String): Boolean =
            OpenAIProviderRules.supportsOpenRouterReasoning(model)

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
        ): OpenAIProviderRules.RequestReasoningDecision = OpenAIProviderRules.resolveRequestReasoning(
            isDirectOfficialDeepSeek = isDirectOfficialDeepSeek,
            allowThinking = allowThinking,
            isOpenRouterHost = isOpenRouterHost,
            allowReasoning = allowReasoning,
            allowReasoningEffort = allowReasoningEffort,
            endpointHost = endpointHost,
            effectiveModel = effectiveModel,
            allowTools = allowTools,
            liveMode = liveMode,
            forceThinking = forceThinking,
            reasoningEffort = reasoningEffort
        )

        internal fun classifyHttpError(
            code: Int,
            details: String?,
            host: String,
            unknownField: String?
        ): AIResponseResult.Error = OpenAIProviderRules.classifyHttpError(
            code = code,
            details = details,
            host = host,
            unknownField = unknownField
        )
    }
}
