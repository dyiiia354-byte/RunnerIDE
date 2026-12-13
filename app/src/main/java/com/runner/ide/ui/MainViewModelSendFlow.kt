package com.runner.ide.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.runner.ide.service.AgentExecutionService
import com.runner.ide.util.CrashReportManager
import com.runner.ide.util.DocumentExtractor
import com.runner.ide.util.HapticManager
import com.runner.ide.util.ImageUtils
import com.runner.ide.util.PrefatoryText
import com.runner.ide.util.SecretRedactor
import com.runner.ide.util.ProjectInstructionsGenerator
import com.runner.ide.util.TaskNotificationManager
import com.runner.ide.util.VoiceManager
import com.runner.ide.util.VoiceOption
import com.runner.ide.data.AIResponseResult
import com.runner.ide.data.AppSettings
import com.runner.ide.data.AppThemeMode
import com.runner.ide.data.InstructionProfile
import com.runner.ide.data.ChatAttachment
import com.runner.ide.data.ChatRepository
import com.runner.ide.data.DisclosureKind
import com.runner.ide.data.PrivacyAuditStore
import com.runner.ide.data.ColorSource
import com.runner.ide.data.ConnectionTestResult
import com.runner.ide.data.FileChange
import com.runner.ide.data.FileChangeKind
import com.runner.ide.data.GenerationMetrics
import com.runner.ide.data.ModelCatalog
import com.runner.ide.data.ModelInfo
import com.runner.ide.data.ModelRecommendations
import com.runner.ide.data.ProviderBalanceChecker
import com.runner.ide.data.ProviderBalanceResult
import com.runner.ide.data.UsageStore
import com.runner.ide.data.OpenAIClient
import com.runner.ide.data.Provider
import com.runner.ide.data.ProviderStore
import com.runner.ide.data.ReasoningEffort
import com.runner.ide.data.ReasoningEffortPolicy
import com.runner.ide.data.SelectedFile
import com.runner.ide.data.SettingsStore
import com.runner.ide.data.ThemeConfig
import com.runner.ide.data.ThemeStore
import com.runner.ide.data.ToolCall
import com.runner.ide.data.MemoryStore
import com.runner.ide.data.MemoryTopic
import com.runner.ide.data.SkillEntry
import com.runner.ide.data.SkillScope
import com.runner.ide.data.SkillsStore
import com.runner.ide.data.WebSource
import com.runner.ide.data.db.ActiveAgentRunEntity
import com.runner.ide.service.NotificationActionReceiver
import com.runner.ide.tools.McpClient
import com.runner.ide.tools.McpServerConfig
import com.runner.ide.data.db.ChatDatabase
import com.runner.ide.data.db.CustomCommandEntity
import com.runner.ide.data.db.MessageEntity
import com.runner.ide.data.db.MessageMatch
import com.runner.ide.data.db.SessionEntity
import com.runner.ide.tools.FileChangeTracker
import com.runner.ide.tools.RootChecker
import com.runner.ide.tools.ShizukuBridge
import com.runner.ide.tools.ShellLog
import com.runner.ide.tools.ShellPathParser
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.tools.ToolDispatcher
import com.runner.ide.tools.TrashStore
import com.runner.ide.tools.WebTools
import com.runner.ide.ui.commands.ChatMarkdownExporter
import com.runner.ide.ui.commands.CustomCommandValidation
import com.runner.ide.ui.commands.formatCommandCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume


internal fun MainViewModel.sendMessageImpl(
    prompt: String,
    images: List<Uri> = emptyList(),
    forceSearch: Boolean = false,
    forceThinking: Boolean = false,
    forcePlan: Boolean = false,
    files: List<SelectedFile> = emptyList()
) {
    val text = prompt.trim()
    if (text.isEmpty() && images.isEmpty() && files.isEmpty()) return
    if (_isRunning.value) return

    hapticManager.onSendMessage(_settings.value)

    val provider = activeProvider.value
    if (provider == null || !provider.isReady) {
        appendSystemInfo(
            "Не задан API-ключ провайдера. Добавьте его в настройках, иначе модель не ответит.",
            MessageAction.OPEN_SETTINGS
        )
        return
    }

    val model = provider.activeModel
    if (model.isBlank()) {
        appendSystemInfo(
            "У провайдера ${provider.name} не выбрана модель.",
            MessageAction.OPEN_MODELS
        )
        return
    }

    checkStoragePermission()
    if (!_hasStoragePermission.value) {
        appendSystemInfo(
            "Нет доступа ко всем файлам: инструменты работы с файлами не сработают.",
            MessageAction.GRANT_STORAGE
        )
    }

    val sessionId = _currentSessionId.value
    if (sessionId == null) {
        viewModelScope.launch {
            try {
                val session = repository.createSession()
                loadSession(session.id)
                sendMessage(prompt, images, forceSearch, forceThinking, forcePlan, files)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CrashReportManager.setLastError("Не удалось создать чат: ${e.stackTraceToString()}")
                appendSystemInfo(
                    "Не удалось открыть чат: ${e.message ?: e.javaClass.simpleName}.",
                    null
                )
            }
        }
        return
    }

    stopRequested = false
    lastRunError = null
    approvedPlanSteps = null
    untrustedLines = emptySet()
    // Состояние сухого прогона и область инструментов - на один ход.
    enabledToolNames.clear()
    activeToolScope = null
    dryRunBannerShown = false
    val effectiveText = when {
        text.isNotBlank() -> text.trim()
        images.isNotEmpty() -> "Что на этом изображении?"
        else -> "Посмотри приложенные файлы."
    }
    // Прогон всухую включаем только для задач, которые выглядят как
    // изменяющие данные: он удваивает расход запросов, и тратить его
    // на чтение бессмысленно. Эвристика та же, что решает про план.
    dryRunActive = _settings.value.dryRunFirst && (forcePlan || shouldPlan(effectiveText))
    val userMessageId = UUID.randomUUID().toString()
    val now = System.currentTimeMillis()
    val isFirstUserMessage = _messages.value.none { it.role == MessageRole.USER }

    val pendingImageUris = images.map { it.toString() }
    val pendingAttachments = files.map { file ->
        ChatAttachment(
            path = file.uri.toString(),
            name = file.name,
            mime = file.mime,
            sizeBytes = file.sizeBytes
        )
    }

    _messages.value = _messages.value + ChatMessage(
        id = userMessageId,
        role = MessageRole.USER,
        content = effectiveText,
        imageUris = pendingImageUris,
        attachments = pendingAttachments,
        timestamp = now
    )
    _isRunning.value = true
    _streamStartedAt.value = now
    _streamingReasoning.value = ""
    AgentExecutionService.start(getApplication(), "Runner выполняет задачу…")
            _streamingText.value = ""

    viewModelScope.launch {
        try {
            // Файлы и изображения читаются/копируются в фоне: PDF или тяжёлые
            // фото не должны подвешивать интерфейс. Пока идёт разбор, в статусе
            // честно написано, чем занят агент.
            _currentStatus.value = when {
                files.isNotEmpty() -> "Читаю файлы"
                images.isNotEmpty() -> "Обрабатываю изображения"
                else -> null
            }
            val cachedImagePaths = if (images.isEmpty()) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) {
                    images.mapNotNull { uri ->
                        ImageUtils.copyToInternalCache(getApplication(), uri)
                    }
                }
            }
            val preparedFiles = if (files.isEmpty()) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) {
                    files.map { DocumentExtractor.prepare(getApplication(), it) }
                }
            }
            _currentStatus.value = null
            val finalAttachments = preparedFiles.map { it.attachment }
            trackIncognitoTempPaths(cachedImagePaths + finalAttachments.map { it.path })
            recordSendAttachmentsPrivacy(sessionId, cachedImagePaths, preparedFiles, provider.name, provider.baseUrl)
            if (preparedFiles.isNotEmpty() || images.isNotEmpty()) {
                _messages.value = _messages.value.map { message ->
                    if (message.id == userMessageId) {
                        message.copy(
                            imageUris = cachedImagePaths,
                            attachments = finalAttachments
                        )
                    } else {
                        message
                    }
                }
            }
            val fileContext = buildAttachmentContext(preparedFiles)
            val modelText = withAttachmentContext(effectiveText, fileContext)

            repository.saveMessage(
                MessageEntity(
                    id = userMessageId,
                    sessionId = sessionId,
                    role = MessageRole.USER.name,
                    content = effectiveText,
                    imageUris = ChatRepository.encodeImageUris(cachedImagePaths),
                    attachmentsJson = attachmentsToJson(finalAttachments),
                    createdAt = now
                )
            )
            if (isFirstUserMessage) {
                val rawTitle = effectiveText.replace('\n', ' ').take(ChatRepository.MAX_TITLE_LENGTH)
                val title = rawTitle
                repository.renameSession(sessionId, title)
                _currentSessionTitle.value = title
            }
            repository.updateSessionModel(sessionId, model)

            // Системный промпт пересобираем перед каждым ходом: настройки
            // могли измениться посреди сессии, а контекст хранится в базе.
            val turnEffort = resolveTurnReasoningEffort(provider, model, forceThinking)
            val addThinkingNote = forceThinking || (turnEffort?.isDeep == true)
            refreshSystemPrompt(if (addThinkingNote) THINKING_TURN_NOTE else "")

            val pdfPageImages = preparedFiles.flatMap { it.pageImages }
            if (cachedImagePaths.isNotEmpty() || pdfPageImages.isNotEmpty()) {
                val encodedUserImages = if (cachedImagePaths.isEmpty()) {
                    emptyList()
                } else {
                    withContext(Dispatchers.IO) {
                        cachedImagePaths.mapNotNull { path ->
                            ImageUtils.compressAndEncodeImage(getApplication(), path)
                        }
                    }
                }
                val contentArray = JSONArray().apply {
                    put(JSONObject().apply {
                        put("type", "text")
                        put("text", modelText)
                    })
                    for (base64Data in encodedUserImages) {
                        put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", base64Data)
                            })
                        })
                    }
                    // Сканы PDF без текстового слоя отправляем как страницы.
                    for (image in pdfPageImages) {
                        put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply {
                                put("url", image)
                            })
                        })
                    }
                }
                conversationJson.put(
                    JSONObject().apply {
                        put("role", "user")
                        put("content", contentArray)
                    }
                )
            } else {
                conversationJson.put(
                    JSONObject().apply {
                        put("role", "user")
                        put("content", modelText)
                    }
                )
            }
            persistContext(sessionId)

            if (forceSearch) {
                performForcedSearch(sessionId, effectiveText)
                if (stopRequested) {
                    finalizeStreamedText(sessionId, stopped = true)
                    return@launch
                }
            }

            // Планирование: сначала план шагов + подтверждение, потом исполнение.
            // Слабым моделям (Flash Lite и подобные) это сильно поднимает надёжность.
            // На приветствия и смолл-ток планировщик не триггерим вообще.
            // Во время сухого прогона план не нужен: сам прогон и есть предпросмотр,
            // а лишний запрос расходует тот же лимит.
            // /plan - явная просьба пользователя, поэтому он важнее и
            // эвристики, и выключенного планировщика, и сухого прогона.
            val shouldRequestPlan = forcePlan || shouldPlan(effectiveText)
            val planNote = if (shouldRequestPlan &&
                (forcePlan || (!dryRunActive && _settings.value.planningEnabled))
            ) {
                requestPlanApproval(sessionId, provider, model)
            } else {
                null
            }
            if (stopRequested) {
                finalizeStreamedText(sessionId, stopped = true)
                return@launch
            }
            if (planNote != null) {
                conversationJson.put(
                    JSONObject().apply {
                        put("role", "user")
                        put("content", planNote)
                    }
                )
                persistContext(sessionId)
            }

            // Состав инструментов известен только после утверждения плана.
            updateToolScope()
            if (activeToolScope != null) {
                refreshSystemPrompt(if (addThinkingNote) THINKING_TURN_NOTE else "")
            }

            _activeAiCheckpoint.value = null
            FileChangeTracker.beginTaskCheckpoint()
            runAgentLoop(
                sessionId,
                provider,
                model,
                forceThinking,
                actionableTurn = looksActionable(effectiveText)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Незакрытое исключение в корутине viewModelScope роняет всё
            // приложение. Превращаем его в понятное сообщение, а стек
            // оставляем в отчёте о сбое для разбора.
            val errMsg = "Задача прервалась из-за ошибки: ${e.message ?: e.javaClass.simpleName}."
            lastRunError = errMsg
            CrashReportManager.setLastError("Сбой выполнения: ${e.stackTraceToString()}")
            hapticManager.onError(_settings.value)
            appendSystemInfo(
                "$errMsg Подробности сохранены в отчёте о сбое (Настройки → Диагностика).",
                MessageAction.TEST_CONNECTION
            )
        } finally {
            val finishedCheckpoint = FileChangeTracker.finishTaskCheckpoint()
            if (finishedCheckpoint != null &&
                (finishedCheckpoint.changes.isNotEmpty() || finishedCheckpoint.hasRevertibleChanges)
            ) {
                _activeAiCheckpoint.value = finishedCheckpoint
            }
            finishDryRunIfNeeded()
            dryRunActive = false
            _isRunning.value = false
            _currentStatus.value = null
            _streamingText.value = ""
            _streamingReasoning.value = ""
            _streamStartedAt.value = null
            apiClient.cancelActive()
            // Задача завершилась: служба гасится только если других задач не осталось.
            AgentExecutionService.release(getApplication())
            if (!stopRequested) {
                hapticManager.onTaskComplete(_settings.value)
            }
            maybeNotifyTaskCompleted(sessionId)
        }
    }
}

/**
 * Фаза планирования: одним дешёвым нетуловым запросом просим модель разложить
 * задачу на шаги, показываем план карточкой и ждём решения пользователя.
 *
 * Возвращает текст для подстановки в контекст (утверждённый план) или null:
 * null = исполнять цикл как обычно без плана (план выключен, не нужен,
 * не распознан, отклонён или остановка).
 */
/**
 * «Заново»: убирает ответ на указанное сообщение пользователя и запускает
 * генерацию ещё раз. Контекст диалога обрезается до того же места, иначе
 * модель получила бы историю, которой в ленте уже нет.
 */
internal fun MainViewModel.retryFromUserMessageImpl(
    messageId: String,
    forceSearch: Boolean = false,
    forceThinking: Boolean = false
) {
    if (_isRunning.value) return

    val target = _messages.value.firstOrNull { it.id == messageId } ?: return
    if (target.role != MessageRole.USER) return

    val provider = activeProvider.value
    if (provider == null || !provider.isReady) {
        appendSystemInfo(
            "Не задан API-ключ провайдера. Добавьте его в настройках, иначе модель не ответит.",
            MessageAction.OPEN_SETTINGS
        )
        return
    }
    val model = provider.activeModel
    if (model.isBlank()) {
        appendSystemInfo(
            "У провайдера ${provider.name} не выбрана модель.",
            MessageAction.OPEN_MODELS
        )
        return
    }

    val sessionId = _currentSessionId.value ?: return
    val index = _messages.value.indexOfFirst { it.id == messageId }
    if (index < 0) return

    _messages.value = _messages.value.take(index + 1)
    stopRequested = false
    lastRunError = null
    approvedPlanSteps = null
    untrustedLines = emptySet()
    // Область инструментов - на один ход: при повторе план заново не
    // запрашивается, значит сужать набор нечем и незачем.
    enabledToolNames.clear()
    activeToolScope = null
    dryRunActive = false
    dryRunBannerShown = false
    _streamingText.value = ""
    _isRunning.value = true
    _streamStartedAt.value = System.currentTimeMillis()
    _streamingReasoning.value = ""
    AgentExecutionService.start(getApplication(), "Повтор задачи…")

    viewModelScope.launch {
        try {
            repository.deleteMessagesAfter(sessionId, target.timestamp)
            // В контексте у сообщения с файлами текст вложений стоит после
            // реплики. Восстанавливаем его тем же способом, иначе повтор
            // не найдёт сообщение и добавит дубль.
            val retryFiles = if (target.attachments.isEmpty()) {
                emptyList()
            } else {
                withContext(Dispatchers.IO) {
                    target.attachments.map {
                        DocumentExtractor.prepareStored(getApplication(), it)
                    }
                }
            }
            val retryContext = buildAttachmentContext(retryFiles)
            trimContextToUser(withAttachmentContext(target.content, retryContext))
            val retryEffort = resolveTurnReasoningEffort(provider, model, forceThinking)
            val addThinkingNote = forceThinking || (retryEffort?.isDeep == true)
            refreshSystemPrompt(if (addThinkingNote) THINKING_TURN_NOTE else "")
            persistContext(sessionId)
            repository.updateSessionModel(sessionId, model)
            if (forceSearch) {
                performForcedSearch(sessionId, target.content)
                if (stopRequested) {
                    return@launch
                }
            }
            _activeAiCheckpoint.value = null
            FileChangeTracker.beginTaskCheckpoint()
            runAgentLoop(
                sessionId,
                provider,
                model,
                forceThinking,
                actionableTurn = looksActionable(target.content)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errMsg = "Задача прервалась из-за ошибки: ${e.message ?: e.javaClass.simpleName}."
            lastRunError = errMsg
            CrashReportManager.setLastError("Сбой выполнения: ${e.stackTraceToString()}")
            hapticManager.onError(_settings.value)
            appendSystemInfo(
                "$errMsg Подробности сохранены в отчёте о сбое (Настройки → Диагностика).",
                MessageAction.TEST_CONNECTION
            )
        } finally {
            val finishedCheckpoint = FileChangeTracker.finishTaskCheckpoint()
            if (finishedCheckpoint != null &&
                (finishedCheckpoint.changes.isNotEmpty() || finishedCheckpoint.hasRevertibleChanges)
            ) {
                _activeAiCheckpoint.value = finishedCheckpoint
            }
            finishDryRunIfNeeded()
            dryRunActive = false
            _isRunning.value = false
            _currentStatus.value = null
            _streamingText.value = ""
            _streamingReasoning.value = ""
            _streamStartedAt.value = null
            apiClient.cancelActive()
            // Задача завершилась: служба гасится только если других задач не осталось.
            AgentExecutionService.release(getApplication())
            if (!stopRequested) {
                hapticManager.onTaskComplete(_settings.value)
            }
            maybeNotifyTaskCompleted(sessionId)
        }
    }
}

/**
 * Обрезает контекст по последнему совпадению с текстом пользователя.
 * Ищем с конца: при повторе одного и того же сообщения (кнопка «Заново»)
 * поиск с начала обрезал бы историю не по тому месту и ломал диалог.
 */
/**
 * Текст пользовательского сообщения независимо от формы content:
 * обычная строка или мультимодальный массив с текстовой частью.
 */
internal fun MainViewModel.userMessageText(item: JSONObject): String {
    return when (val content = item.opt("content")) {
        is String -> content
        is JSONArray -> {
            for (i in 0 until content.length()) {
                val part = content.optJSONObject(i) ?: continue
                if (part.optString("type") == "text") {
                    return part.optString("text")
                }
            }
            ""
        }
        else -> ""
    }
}

internal fun MainViewModel.trimContextToUser(text: String) {
    var lastMatch = -1
    for (i in 0 until conversationJson.length()) {
        val item = conversationJson.optJSONObject(i) ?: continue
        if (item.optString("role") != "user") continue
        // Сравниваем сам текст, а не сериализованный JSON: у сообщений
        // с картинками content — массив, а переводы строк и кавычки
        // в JSON экранированы, и поиск подстрокой промахивался.
        if (userMessageText(item) == text) {
            lastMatch = i
        }
    }
    if (lastMatch < 0) {
        // После /compact старых сообщений в контексте уже нет, но повтор
        // должен работать: оставляем сводку и добавляем запрос заново.
        conversationJson.put(
            JSONObject().apply {
                put("role", "user")
                put("content", text)
            }
        )
        return
    }

    val trimmed = JSONArray()
    for (i in 0..lastMatch) {
        conversationJson.optJSONObject(i)?.let { trimmed.put(it) }
    }
    conversationJson = trimmed
}

internal suspend fun MainViewModel.requestPlanApproval(
    sessionId: String,
    provider: Provider,
    model: String
): String? {
    val currentSettings = _settings.value
    _currentStatus.value = "Составляю план"

    // Короткие уточнения («самая жирная по весу?») планируем в контексте:
    // отдаём хвост диалога (user/assistant/tool), иначе план слепой
    // и уводит исполнение в анализ несоответствующих файлов.
    // conversationJson уже заканчивается текущим сообщением пользователя.
    val planningMessages = JSONArray().apply {
        put(
            JSONObject().apply {
                put("role", "system")
                put(
                    "content",
                    PLAN_SYSTEM_PROMPT
                )
            }
        )
        val start = maxOf(0, conversationJson.length() - PLAN_HISTORY_TAIL)
        for (i in start until conversationJson.length()) {
            conversationJson.optJSONObject(i)?.let { put(JSONObject(it.toString())) }
        }
    }

    val metrics = GenerationMetrics()
    val result = apiClient.sendChatCompletion(
        baseUrl = provider.baseUrl,
        apiKey = provider.apiKey,
        modelName = model,
        messages = planningMessages,
        reverseProxyUrl = currentSettings.reverseProxyUrl,
        connectTimeoutSeconds = currentSettings.connectTimeoutSeconds,
        responseTimeoutSeconds = currentSettings.responseTimeoutSeconds,
        customHeaders = currentSettings.customHeaders,
        // Детерминированный план: строгий формат важнее креативности.
        temperature = 0.1,
        maxTokens = currentSettings.maxOutputTokens,
        streaming = false,
        metrics = metrics,
        withTools = false,
        providerKind = provider.kind,
        officialDeepSeekHost = provider.isOfficialDeepSeekHost
    )

    val planPromptTokens = metrics.promptTokens ?: 0
    val planCompletionTokens = metrics.completionTokens ?: 0
    if (planPromptTokens + planCompletionTokens > 0) {
        usageStore.record(provider, model, sessionId, planPromptTokens, planCompletionTokens)
    }

    val planText = when (result) {
        is AIResponseResult.TextResult -> result.text.trim()
        is AIResponseResult.Cancelled -> return null
        is AIResponseResult.Error -> {
            // Ошибка планировщика в чат не выводится: молча переходим к прямому выполнению.
            return null
        }
        is AIResponseResult.ToolCallsResult -> {
            // Без тулов этого быть не должно; fallback - свободный режим.
            return null
        }
    }

    if (planText.isBlank()) return null
    if (planText.contains(NO_TOOLS_MARKER)) return null

    // Критерий успеха нужен Live-задаче: по нему модель проверяет,
    // что результат действительно достигнут, прежде чем вызвать ui_finish.
    val successCriteria = planText.lineSequence()
        .map { it.trim() }
        .firstOrNull { it.contains("Критерий успеха", ignoreCase = true) }
        ?.substringAfter(':', "")
        ?.trim()
        .orEmpty()

    val stepLines = extractPlanStepLines(planText)
    // План не распознан: в чат ничего не выводим, исполняемся напрямую.
    if (stepLines.isEmpty()) {
        return null
    }
    val planSteps = parsePlanSteps(stepLines)

    val planMessageId = UUID.randomUUID().toString()
    val planMessage = ChatMessage(
        id = planMessageId,
        role = MessageRole.PLAN,
        content = planText
    )
    _messages.value = _messages.value + planMessage
    repository.saveMessage(
        MessageEntity(
            id = planMessageId,
            sessionId = sessionId,
            role = MessageRole.PLAN.name,
            content = planText,
            createdAt = System.currentTimeMillis()
        )
    )

    fun planNoteText(): String = buildString {
        append("План по шагам (не пропускай шаги, не выдумывай свои инструменты):\n")
        stepLines.forEachIndexed { i, step -> append("${i + 1}. $step\n") }
        if (successCriteria.isNotBlank()) {
            append("Критерий успеха: $successCriteria\n")
        }
    }

    // В автономном режиме (autoApproveInWorkingDir) сформированный план передаётся на исполнение сразу.
    // В Live-режиме тоже: приложение уже свёрнуто, карточку плана пользователь
    // не увидит, а задача встанет намертво. Защита там другая - подтверждения
    // действий на плавающей карточке.
    val needsApproval = !_settings.value.autoApproveInWorkingDir &&
            planSteps.any { ToolDispatcher.isCriticalOperation(it.tool) }
    if (!needsApproval) {
        approvedPlanSteps = planSteps
        return planNoteText()
    }

    _currentStatus.value = "Жду подтверждения плана"
    hapticManager.onConfirmationRequired(_settings.value)
    val approved = suspendCancellableCoroutine { continuation ->
        _pendingPlan.value = PlanProposal(
            id = planMessageId,
            steps = stepLines,
            rawText = planText,
            onDecision = { decision ->
                if (continuation.isActive) continuation.resume(decision)
            }
        )
        if (!isAppInForeground && _settings.value.notifyOnCompletion) {
            TaskNotificationManager.notifyConfirmationRequired(
                getApplication(),
                sessionId = sessionId,
                actionTitle = "Утверждение плана действий"
            )
        }
    }
    _pendingPlan.value = null

    return if (approved && !stopRequested) {
        // Одобрены ровно те шаги, которые пользователь видел на экране.
        // Вызов с тем же именем, но другими аргументами, снова спросит.
        approvedPlanSteps = planSteps
        buildString {
            append("Утверждённый пользователем план, строго следуй ему по шагам ")
            append("(не пропускай шаги, не выдумывай свои инструменты):\n")
            stepLines.forEachIndexed { i, step -> append("${i + 1}. $step\n") }
            if (successCriteria.isNotBlank()) {
                append("Критерий успеха: $successCriteria\n")
            }
        }
    } else {
        null
    }
}

/** Строки вида "1. ..." / "1) ..." - остальное игнорируем. */
internal fun MainViewModel.extractPlanStepLines(text: String): List<String> {
    val stepRegex = Regex("""^\s*\d+[.)]\s*(.+?)\s*$""")
    return text.lines()
        .mapNotNull { line -> stepRegex.find(line)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() } }
        .take(MAX_PLAN_STEPS)
}

