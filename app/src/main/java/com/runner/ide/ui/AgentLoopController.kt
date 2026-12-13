package com.runner.ide.ui

import androidx.lifecycle.viewModelScope
import com.runner.ide.util.PrefatoryText
import com.runner.ide.data.AIResponseResult
import com.runner.ide.data.GenerationMetrics
import com.runner.ide.data.OpenAIClient
import com.runner.ide.data.PrivacyAuditStore
import com.runner.ide.data.Provider
import com.runner.ide.data.ToolCall
import com.runner.ide.data.WebSource
import com.runner.ide.data.db.ActiveAgentRunEntity
import com.runner.ide.data.db.ChatDatabase
import com.runner.ide.data.db.MessageEntity
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.ui.commands.formatCommandCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID
import kotlin.coroutines.resume


/** Координатор агентского цикла, параллельных read-only батчей и fallback (Этап 3.1). */
object AgentLoopController

internal suspend fun MainViewModel.runAgentLoop(
    sessionId: String,
    provider: Provider,
    model: String,
    forceThinking: Boolean = false,
    actionableTurn: Boolean = false
) {
    val currentSettings = _settings.value
    val trackStats = currentSettings.showStats
    val turnStartedAt = System.currentTimeMillis()

    // Суммарные счётчики по всей задаче - уходят в плашку под финальным ответом
    var totalPromptTokens = 0
    var totalCompletionTokens = 0
    var step = 0
    currentRunTurnId = UUID.randomUUID().toString()
    currentRunStepIndex = 0
    currentRunCompletedToolsJson = "[]"
    currentRunPlanStep = "" 

    // Ответ этого хода. Плашку статистики вешаем именно на него, а не на
    // последний ASSISTANT всей ленты: при ошибке или выводе только тулов
    // тайминги прилипали к чужому, более старому сообщению.
    var turnAssistantId: String? = null

    // Детектор зацикливания: считаем ПОДРЯД идущие одинаковые вызовы
    // в этом ходе. Счётчик переживает шаги: модель, повторяющая вызов
    // через шаг, для пользователя ничем не лучше повторяющей подряд.
    var lastCallSignature: String? = null
    var repeatedCalls = 0
    var prefatoryNudges = 0
    var capabilityNudges = 0
    var toolsExecuted = 0

    // В Live один «шаг» модели обычно равен «посмотреть экран + одно действие»,
    // поэтому общий лимит быстро заканчивает задачу. Для Live используем
    // отдельный лимит, где 0 означает «без ограничения».
    val stepLimit = currentSettings.maxSteps

    var activeProvider = provider
    var activeModel = model
    val fallbackChain = providerStore.resolveFallbackChain(provider.id, _providers.value)
    val triedProviderIds = mutableSetOf(provider.id)

    while ((stepLimit <= 0 || step < stepLimit) && !stopRequested) {
        step++
        summarizeOlderContextIfNeeded(sessionId, activeProvider, activeModel, force = false)

        currentRunStepIndex = step
        _currentStatus.value = "Шаг $step · $activeModel"
        val ephemeral = isEphemeralSession(sessionId)
        PrivacyAuditStore.activeSessionId = sessionId
        PrivacyAuditStore.activeProviderLabel = activeProvider.name
        PrivacyAuditStore.activeIsIncognito = ephemeral
        val lastUserText = _messages.value.lastOrNull { it.role == MessageRole.USER }?.content?.take(300).orEmpty()
        if (!ephemeral) {
            withContext(Dispatchers.IO) {
                runCatching {
                    ChatDatabase.get(getApplication()).chatDao().upsertActiveAgentRun(
                        ActiveAgentRunEntity(
                            sessionId = sessionId,
                            userPrompt = lastUserText,
                            stepIndex = step,
                            statusText = "Шаг $step · $activeModel",
                            updatedAt = System.currentTimeMillis(),
                            turnId = currentRunTurnId,
                            completedToolCallsJson = currentRunCompletedToolsJson,
                            currentPlanStep = currentRunPlanStep,
                            status = ActiveAgentRunEntity.STATUS_RUNNING
                        )
                    )
                }
            }
        }
        _streamingReasoning.value = ""

        val metrics = GenerationMetrics()
        val modelStartedAt = System.currentTimeMillis()

        val result = apiClient.sendChatCompletion(
            baseUrl = activeProvider.baseUrl,
            apiKey = activeProvider.apiKey,
            modelName = activeModel,
            messages = conversationJson,
            reverseProxyUrl = currentSettings.reverseProxyUrl,
            connectTimeoutSeconds = currentSettings.connectTimeoutSeconds,
            responseTimeoutSeconds = currentSettings.responseTimeoutSeconds,
            customHeaders = currentSettings.customHeaders,
            temperature = currentSettings.temperature.toDouble(),
            maxTokens = currentSettings.maxOutputTokens,
            streaming = true,
            listener = object : OpenAIClient.StreamListener {
                override fun onTextDelta(delta: String) {
                    _streamingText.value = _streamingText.value + delta
                }

                override fun onReasoningDelta(delta: String) {
                    // Держим только хвост: блок живой, а память не должна
                    // расти от многотысячных рассуждений.
                    _streamingReasoning.value =
                        (_streamingReasoning.value + delta).takeLast(REASONING_LIVE_LIMIT)
                }

                override fun onToolCallStarted(name: String) {
                    _currentStatus.value = ToolDispatcher.actionTitle(name, "{}")
                }

                override fun onRetry(message: String, delayMillis: Long) {
                    // Запрос начнётся заново: частичный текст и размышления
                    // от предыдущей попытки не должны смешиваться с новыми.
                    _streamingText.value = ""
                    _streamingReasoning.value = ""
                    _currentStatus.value = "Повтор через ${delayMillis / 1000} с · $message"
                }
            },
            metrics = metrics,
            contextBudgetChars = currentSettings.contextBudgetChars,
            // Тип провайдера и признак официального хоста DeepSeek: от них
            // зависит, какие необязательные поля запроса безопасно слать.
            providerKind = activeProvider.kind,
            officialDeepSeekHost = activeProvider.isOfficialDeepSeekHost,
            // Объявляем только нужные инструменты: их схемы уходят в каждом
            // запросе и занимают заметную часть лимита токенов. null - все,
            // доступные в текущем режиме.
            toolNames = activeToolScope,
            // Стоп должен работать и во время паузы между ретраями,
            // иначе кнопка «висит», а запрос всё равно уходит повторно.
            shouldStop = { stopRequested },
            forceThinking = forceThinking,
            reasoningEffort = resolveTurnReasoningEffort(activeProvider, activeModel, forceThinking)
        )

        metrics.promptTokens?.let { totalPromptTokens += it }
        metrics.completionTokens?.let { totalCompletionTokens += it }
        val stepPromptTokens = metrics.promptTokens ?: 0
        val stepCompletionTokens = metrics.completionTokens ?: 0
        if (!ephemeral && stepPromptTokens + stepCompletionTokens > 0) {
            usageStore.record(
                provider = activeProvider,
                model = activeModel,
                sessionId = sessionId,
                promptTokens = stepPromptTokens,
                completionTokens = stepCompletionTokens
            )
        }

        val currentTaskTokens = totalPromptTokens + totalCompletionTokens
        if (currentSettings.maxTaskTokens > 0 && currentTaskTokens >= currentSettings.maxTaskTokens) {
            if (result is AIResponseResult.TextResult) {
                val cleanedReply = stripLeakedSystemPrompt(result.text)
                val reply = if (cleanedReply.isBlank() && result.text.isNotBlank()) {
                    null
                } else {
                    cleanedReply.ifBlank { "Готово." }
                }
                if (reply != null) {
                    if (PrefatoryText.isPrefatory(reply)) {
                        saveNarrationMessage(sessionId, reply)
                    } else {
                        turnAssistantId = saveAssistantMessage(
                            sessionId = sessionId,
                            text = reply,
                            reasoningText = metrics.reasoningText.takeIf { it.isNotBlank() },
                            reasoningMs = metrics.reasoningMillis.takeIf { it > 0L },
                            completionTokens = metrics.completionTokens,
                            tokensPerSecond = metrics.tokensPerSecond
                        )
                        if (_settings.value.autoSpeakResponses) {
                            voiceManager.speak(reply, turnAssistantId)
                        }
                    }
                    conversationJson.put(
                        JSONObject().apply {
                            put("role", "assistant")
                            put("content", reply)
                        }
                    )
                    persistContext(sessionId)
                }
                _streamingText.value = ""
            }
            hapticManager.onError(_settings.value)
            val budgetMessage = "Достигнут лимит токенов на задачу " +
                    "($currentTaskTokens из ${currentSettings.maxTaskTokens}). " +
                    "Выполнение приостановлено для экономии баланса."
            lastRunError = budgetMessage
            appendSystemInfo(budgetMessage, null)
            attachTurnStats(sessionId, turnStartedAt, totalPromptTokens, totalCompletionTokens, trackStats, turnAssistantId)
            return
        }

        when (result) {
            is AIResponseResult.Cancelled -> {
                turnAssistantId = finalizeStreamedText(sessionId, stopped = true) ?: turnAssistantId
                attachTurnStats(sessionId, turnStartedAt, totalPromptTokens, totalCompletionTokens, trackStats, turnAssistantId)
                return
            }

            is AIResponseResult.Error -> {
                val nextFallback = if (isFallbackTriggerError(result.message)) {
                    fallbackChain.firstOrNull { candidate ->
                        candidate.id !in triedProviderIds &&
                            candidate.isReady &&
                            candidate.activeModel.isNotBlank()
                    }
                } else {
                    null
                }
                if (nextFallback != null && !stopRequested) {
                    val failedProviderName = activeProvider.name
                    triedProviderIds += nextFallback.id
                    activeProvider = nextFallback
                    activeModel = nextFallback.activeModel
                    _streamingText.value = ""
                    _streamingReasoning.value = ""
                    val shortReason = result.message.lineSequence().firstOrNull().orEmpty().take(90)
                    appendSystemInfo(
                        "Провайдер $failedProviderName недоступен ($shortReason). " +
                            "Переключаюсь на резервный: ${nextFallback.name} ($activeModel).",
                        null
                    )
                    step = (step - 1).coerceAtLeast(0)
                    continue
                }

                turnAssistantId = finalizeStreamedText(sessionId, stopped = false) ?: turnAssistantId
                hapticManager.onError(_settings.value)
                lastRunError = result.message
                val action = when {
                    result.message.contains("401") || result.message.contains("API-ключ") ->
                        MessageAction.OPEN_SETTINGS
                    result.message.contains("400") || result.message.contains("404") ||
                            result.message.contains("модел") ->
                        MessageAction.OPEN_MODELS
                    else -> MessageAction.TEST_CONNECTION
                }
                appendSystemInfo(result.message, action)
                attachTurnStats(sessionId, turnStartedAt, totalPromptTokens, totalCompletionTokens, trackStats, turnAssistantId)
                return
            }

            is AIResponseResult.TextResult -> {
                // Некоторые провайдеры возвращают в ответе кусок своей
                // системной инструкции. В чат это попадать не должно.
                val cleanedReply = stripLeakedSystemPrompt(result.text)
                if (cleanedReply.isBlank() && result.text.isNotBlank()) {
                    _streamingText.value = ""
                    appendSystemInfo(
                        "Модель вернула служебную инструкцию вместо ответа. Повторите запрос.",
                        null
                    )
                    attachTurnStats(
                        sessionId, turnStartedAt, totalPromptTokens,
                        totalCompletionTokens, trackStats, turnAssistantId
                    )
                    return
                }
                val reply = cleanedReply.ifBlank { "Готово." }

                // «Сейчас посмотрю» без вызова инструмента — это не финал.
                // Просим модель продолжить, иначе пользователь получает
                // красивую фразу вместо результата.
                if (PrefatoryText.isPrefatory(reply)) {
                    _streamingText.value = ""
                    if (prefatoryNudges < MAX_PREFATORY_NUDGES) {
                        prefatoryNudges++
                        saveNarrationMessage(sessionId, reply)
                        conversationJson.put(
                            JSONObject().apply {
                                put("role", "assistant")
                                put("content", reply)
                            }
                        )
                        conversationJson.put(
                            JSONObject().apply {
                                put("role", "user")
                                put("content", PREFATORY_NUDGE_TEXT)
                            }
                        )
                        persistContext(sessionId)
                        continue
                    }

                    saveNarrationMessage(sessionId, reply)
                    appendSystemInfo(
                        "Модель написала, что сейчас что-то сделает, но не вызвала " +
                                "инструмент. Попробуйте повторить задачу или выбрать другую модель.",
                        null
                    )
                    attachTurnStats(
                        sessionId, turnStartedAt, totalPromptTokens,
                        totalCompletionTokens, trackStats, turnAssistantId
                    )
                    return
                }

                // Текстовый отказ без единого вызова инструмента — не финал.
                // Подсовываем карту возможностей и просим попробовать ещё раз.
                if (actionableTurn &&
                    toolsExecuted == 0 &&
                    (stepLimit <= 0 || step < stepLimit) &&
                    capabilityNudges < MAX_CAPABILITY_NUDGES &&
                    looksLikeCapabilityRefusal(reply)
                ) {
                    capabilityNudges++
                    _streamingText.value = ""
                    turnAssistantId = saveNarrationMessage(sessionId, reply) ?: turnAssistantId
                    conversationJson.put(
                        JSONObject().apply {
                            put("role", "assistant")
                            put("content", reply)
                        }
                    )
                    conversationJson.put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", CAPABILITY_NUDGE_TEXT)
                        }
                    )
                    persistContext(sessionId)
                    continue
                }

                turnAssistantId = saveAssistantMessage(
                    sessionId = sessionId,
                    text = reply,
                    reasoningText = metrics.reasoningText.takeIf { it.isNotBlank() },
                    reasoningMs = metrics.reasoningMillis.takeIf { it > 0L },
                    completionTokens = metrics.completionTokens,
                    tokensPerSecond = metrics.tokensPerSecond
                )
                _streamingText.value = ""
                if (_settings.value.autoSpeakResponses) {
                    voiceManager.speak(reply, turnAssistantId)
                }
                conversationJson.put(
                    JSONObject().apply {
                        put("role", "assistant")
                        put("content", reply)
                    }
                )
                persistContext(sessionId)
                attachTurnStats(sessionId, turnStartedAt, totalPromptTokens, totalCompletionTokens, trackStats, turnAssistantId)
                return
            }

            is AIResponseResult.ToolCallsResult -> {
                val preText = result.assistantMessageJson.optString("content")
                // Текст перед инструментами остаётся только репликой хода.
                // Вторую ASSISTANT-копию не создаём: именно она выглядела
                // как финальный ответ и получала кнопки копирования.
                val preTextId = if (preText.isNotBlank()) {
                    _streamingText.value = ""
                    saveNarrationMessage(sessionId, preText)
                } else {
                    null
                }
                if (preTextId != null) turnAssistantId = preTextId
                conversationJson.put(result.assistantMessageJson)
                persistContext(sessionId)

                val executed = mutableSetOf<Int>()
                var loopDetected = false
                var loopToolName = ""
                val approvedCalls = mutableListOf<IndexedToolCall>()

                result.toolCalls.forEachIndexed { index, call ->
                    if (loopDetected) return@forEachIndexed
                    // Подпись - имя плюс аргументы целиком: «list_dir Download»
                    // и «list_dir Documents» - разные вызовы, и повтором
                    // считается только полное совпадение.
                    val signature = call.name.substringAfterLast(":") + "\u0000" + call.arguments
                    if (signature == lastCallSignature) {
                        repeatedCalls++
                    } else {
                        lastCallSignature = signature
                        repeatedCalls = 1
                    }

                    // Лимит терпимости достигнут: вызов НЕ выполняем.
                    if (repeatedCalls >= LOOP_REPEAT_LIMIT) {
                        loopDetected = true
                        loopToolName = call.name.substringAfterLast(":")
                        return@forEachIndexed
                    }
                    approvedCalls += IndexedToolCall(index = index, call = call)
                }

                val batches = partitionToolCallBatches(
                    calls = approvedCalls,
                    confirmEveryStep = _settings.value.confirmEveryStep
                )
                for (batch in batches) {
                    if (stopRequested) break
                    if (batch.parallelReadOnly) {
                        executeParallelReadOnlyBatch(sessionId, batch.items)
                        batch.items.forEach { item ->
                            toolsExecuted++
                            executed += item.index
                        }
                    } else {
                        for (item in batch.items) {
                            if (stopRequested) break
                            executeToolCall(sessionId, item.call)
                            toolsExecuted++
                            executed += item.index
                        }
                    }
                }

                // Стоп посреди пачки тулов оставлял assistant с tool_calls без
                // ответов tool. Следующий запрос за такую историю провайдер
                // отклоняет (400), поэтому досылаем заглушки для невыполненных.
                closeUnansweredToolCalls(sessionId, result, executed)

                if (loopDetected) {
                    val loopMessage = "Обнаружено зацикливание: модель $repeatedCalls-й раз подряд " +
                            "вызывает '$loopToolName' с теми же аргументами. " +
                            "Задача остановлена, чтобы не выжигать лимит запросов. " +
                            "Переформулируйте запрос или уточните, что именно нужно."
                    lastRunError = loopMessage
                    appendSystemInfo(loopMessage, null)
                    attachTurnStats(
                        sessionId, turnStartedAt, totalPromptTokens,
                        totalCompletionTokens, trackStats, turnAssistantId
                    )
                    return
                }
            }
        }
    }

    if (stopRequested) {
        turnAssistantId = finalizeStreamedText(sessionId, stopped = true) ?: turnAssistantId
    } else if (stepLimit > 0) {
        val hint = "Увеличьте лимит в настройках агента."
        appendSystemInfo(
            "Достигнут лимит шагов ($stepLimit). $hint " +
                    "Можно также написать «продолжай», чтобы выполнить ещё один отрезок.",
            null
        )
    }
    attachTurnStats(sessionId, turnStartedAt, totalPromptTokens, totalCompletionTokens, trackStats, turnAssistantId)
}

/**
 * Баннер после сухого прогона.
 *
 * Вызывается из `finally`, а не в конце [runAgentLoop]: обычный ответ выходит
 * из цикла раньше - из ветки TextResult, - и до кода после цикла дело не
 * доходит. Именно так прогон и заканчивается в большинстве случаев.
 */
internal fun MainViewModel.finishDryRunIfNeeded() {
    if (!dryRunActive || stopRequested) return
    if (dryRunBannerShown) return
    dryRunBannerShown = true
    appendSystemInfo(
        "Это был сухой прогон: файлы не тронуты. Проверьте, что агент собирается " +
                "сделать, и запустите выполнение.",
        MessageAction.EXECUTE_DRY_RUN
    )
}

/**
 * Запускает по-настоящему то, что только что прошло всухую.
 *
 * Повторяет ту же ветку, что кнопка «Заново»: контекст и лента обрезаются до
 * последнего сообщения пользователя, поэтому предпросмотр не дублируется
 * с реальным прогоном. Режим прогона при повторе не включается - иначе
 * кнопка зациклилась бы.
 */
internal fun MainViewModel.confirmDryRunImpl() {
    val lastUser = _messages.value.lastOrNull { it.role == MessageRole.USER } ?: return
    dryRunBannerShown = false
    dryRunActive = false
    retryFromUserMessage(lastUser.id)
}

/**
 * Дописывает в ответ этого хода общее время пайплайна и суммарные токены.
 * [assistantMessageId] - id ответа, созданного в текущем ходе. Если его нет
 * (ход закончился только выводом инструментов), плашку не вешаем вовсе:
 * раньше статистика прилипала к последнему ASSISTANT во всей ленте, то есть
 * к ответу предыдущего хода.
 */
internal suspend fun MainViewModel.attachTurnStats(
    sessionId: String,
    turnStartedAt: Long,
    promptTokens: Int,
    completionTokens: Int,
    enabled: Boolean,
    assistantMessageId: String? = null
) {
    if (!enabled) return

    val target = assistantMessageId?.let { id -> _messages.value.firstOrNull { it.id == id } }
        ?: return
    val updated = target.copy(
        durationMs = System.currentTimeMillis() - turnStartedAt,
        promptTokens = promptTokens.takeIf { it > 0 },
        completionTokens = completionTokens.takeIf { it > 0 }
    )

    _messages.value = _messages.value.map { if (it.id == updated.id) updated else it }
    repository.saveMessage(updated.toEntity(sessionId))
}

/**
 * Досылает заглушки tool-ответов для вызовов, которые не успели выполниться.
 *
 * Без этого остановка посреди пачки инструментов оставляла в истории
 * assistant с tool_calls и без ответов на часть из них. Провайдер такой
 * диалог отклоняет, и следующий запрос падал с 400.
 */
internal suspend fun MainViewModel.closeUnansweredToolCalls(
    sessionId: String,
    result: AIResponseResult.ToolCallsResult,
    executedIndexes: Set<Int>
) {
    // Индексы, а не id: у части провайдеров id вызова пустой, и два вызова
    // одного инструмента дали бы одинаковый ключ.
    var added = false
    result.toolCalls.forEachIndexed { index, call ->
        if (index in executedIndexes) return@forEachIndexed
        conversationJson.put(
            JSONObject().apply {
                put("role", "tool")
                put("tool_call_id", call.id)
                put("name", call.name)
                put("content", "Операция не выполнена: пользователь остановил генерацию.")
            }
        )
        added = true
    }
    if (added) persistContext(sessionId)
}

/**
 * Выполняет подтверждённую операцию. Если это удаление папки и пользователь
 * снял часть галочек, удаляем только выбранные файлы, а саму папку не трогаем.
 */
internal suspend fun MainViewModel.runConfirmedOperation(
    call: ToolCall,
    info: ToolDispatcher.CriticalActionInfo,
    decision: ConfirmationDecision,
    onWebSources: (List<WebSource>) -> Unit = {}
): String {
    val cleanName = call.name.substringAfterLast(":")
    val allIds = info.items.map { it.id }
    val selected = decision.selectedIds

    if (cleanName == "delete_file" &&
        allIds.isNotEmpty() &&
        selected != null &&
        selected.size < allIds.size
    ) {
        return ToolDispatcher.deleteSelectedFiles(allIds.filter { it in selected })
    }
    return ToolDispatcher.execute(
        toolName = call.name,
        argumentsJson = call.arguments,
        context = getApplication(),
        shellOutsideStorage = _settings.value.shellOutsideStorage,
        allowRootShell = _settings.value.allowRootShell,
        webSearchApiKey = _settings.value.webSearchApiKey,
        termuxEnabled = _settings.value.termuxEnabled,
        shizukuEnabled = _settings.value.shizukuEnabled,
        shouldStop = { stopRequested },
        onWebSources = onWebSources
    )
}

/**
 * Выполняет пачку безопасных read-only инструментов параллельно через [coroutineScope]/[async],
 * сохраняя исходный порядок сообщений, tool_call_id и контекста модели.
 */
internal suspend fun MainViewModel.executeParallelReadOnlyBatch(
    sessionId: String,
    items: List<IndexedToolCall>
) {
    if (items.isEmpty()) return
    _currentStatus.value = "Параллельно: ${items.size} операций чтения"

    data class Placeholder(
        val call: ToolCall,
        val messageId: String,
        val title: String
    )

    data class BatchOutcome(
        val placeholder: Placeholder,
        val output: String,
        val durationMs: Long,
        val webSources: List<WebSource>
    )

    val placeholders = items.map { item ->
        val title = ToolDispatcher.actionTitle(item.call.name, item.call.arguments)
        Placeholder(
            call = item.call,
            messageId = UUID.randomUUID().toString(),
            title = title
        )
    }

    _messages.value = _messages.value + placeholders.map { p ->
        ChatMessage(
            id = p.messageId,
            role = MessageRole.TOOL_EXECUTION,
            content = p.title,
            toolName = p.call.name,
            toolArgs = p.call.arguments,
            isRunning = true
        )
    }

    val currentSettings = _settings.value
    val outcomes = coroutineScope {
        placeholders.map { placeholder ->
            async(Dispatchers.IO) {
                val webSources = mutableListOf<WebSource>()
                val startedAt = System.currentTimeMillis()
                val output = ToolDispatcher.execute(
                    toolName = placeholder.call.name,
                    argumentsJson = placeholder.call.arguments,
                    context = getApplication(),
                    shellOutsideStorage = currentSettings.shellOutsideStorage,
                    allowRootShell = currentSettings.allowRootShell,
                    webSearchApiKey = currentSettings.webSearchApiKey,
                    termuxEnabled = currentSettings.termuxEnabled,
                    shizukuEnabled = currentSettings.shizukuEnabled,
                    shouldStop = { stopRequested },
                    onWebSources = { webSources += it }
                )
                val durationMs = System.currentTimeMillis() - startedAt
                BatchOutcome(
                    placeholder = placeholder,
                    output = output,
                    durationMs = durationMs,
                    webSources = webSources.toList()
                )
            }
        }.awaitAll()
    }

    // Коммитим результаты строго в исходном порядке tool_call_id
    for (outcome in outcomes) {
        val call = outcome.placeholder.call
        val output = outcome.output
        if (call.name.substringAfterLast(":") in UNTRUSTED_OUTPUT_TOOLS) {
            val lines = output.lineSequence()
                .map { it.trim() }
                .filter { it.length in 4..300 && it.none { ch -> ch == '\u0000' } }
                .toSet()
            if (lines.isNotEmpty()) {
                untrustedLines = (untrustedLines + lines)
                    .toList()
                    .takeLast(UNTRUSTED_LINES_LIMIT)
                    .toSet()
            }
        }

        val isError = looksLikeToolError(output)
        val summary = ToolDispatcher.summarizeResult(output)

        _messages.value = _messages.value.map { message ->
            if (message.id == outcome.placeholder.messageId) {
                message.copy(
                    toolOutput = output,
                    toolSummary = summary,
                    toolDurationMs = outcome.durationMs,
                    isRunning = false,
                    isError = isError,
                    isDeclined = false,
                    sources = outcome.webSources,
                    fileChanges = emptyList()
                )
            } else {
                message
            }
        }

        repository.saveMessage(
            MessageEntity(
                id = outcome.placeholder.messageId,
                sessionId = sessionId,
                role = MessageRole.TOOL_EXECUTION.name,
                content = outcome.placeholder.title,
                toolName = call.name,
                toolArgs = call.arguments,
                toolOutput = output,
                isError = isError,
                isDeclined = false,
                createdAt = System.currentTimeMillis(),
                toolDurationMs = outcome.durationMs,
                sourcesJson = sourcesToJson(outcome.webSources),
                changesJson = ""
            )
        )

        conversationJson.put(
            JSONObject().apply {
                put("role", "tool")
                put("tool_call_id", call.id)
                put("name", call.name)
                put("content", output)
            }
        )
    }
    persistContext(sessionId)
}

