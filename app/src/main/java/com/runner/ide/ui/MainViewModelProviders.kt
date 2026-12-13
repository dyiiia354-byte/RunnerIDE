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
import com.runner.ide.data.isApiKeyOptional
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


internal fun MainViewModel.selectProviderImpl(providerId: String) {
    providerStore.setActiveProviderId(providerId)
    _activeProviderId.value = providerId
}

/** Выбор модели переключает и провайдера - одной операцией. */
internal fun MainViewModel.selectModelImpl(providerId: String, model: String) {
    val provider = _providers.value.firstOrNull { it.id == providerId } ?: return
    val modelId = model.trim()
    if (modelId.isBlank()) return

    // ID, введённый вручную, дописываем в список - иначе он потеряется
    // при следующем обновлении списка.
    val models = if (provider.models.any { it.id == modelId }) {
        provider.models
    } else {
        provider.models + ModelInfo(id = modelId)
    }

    _providers.value = providerStore.upsert(
        provider.copy(models = models, selectedModel = modelId)
    )
    providerStore.setActiveProviderId(providerId)
    _activeProviderId.value = providerId
}

/** Добавить или удалить модель из списка избранных. */
internal fun MainViewModel.toggleFavoriteModelImpl(providerId: String, modelId: String) {
    val key = "$providerId:$modelId"
    val current = _settings.value.favoriteModels.toMutableSet()
    if (current.contains(key) || current.contains(modelId)) {
        current.remove(key)
        current.remove(modelId)
    } else {
        current.add(key)
    }
    updateSettings(_settings.value.copy(favoriteModels = current))
}

/** Обновление списка по сохранённым ключу и Base URL провайдера. */
internal fun MainViewModel.refreshModelsImpl(providerId: String, onResult: (String) -> Unit = {}) {
    val provider = _providers.value.firstOrNull { it.id == providerId } ?: return
    fetchModels(providerId, provider.baseUrl, provider.apiKey, onResult)
}

/**
 * Загрузка списка моделей с явными baseUrl и ключом.
 * Нужна для авто-подгрузки: пользователь ещё не нажал «Сохранить»,
 * поэтому проверяем именно тот ключ, который он ввёл.
 */
internal fun MainViewModel.fetchModelsImpl(
    providerId: String,
    baseUrl: String,
    apiKey: String,
    onResult: (String) -> Unit = {}
) {
    if (baseUrl.isBlank() || (apiKey.isBlank() && !isApiKeyOptional(baseUrl, providerId))) {
        onResult("Нужны Base URL и API-ключ")
        return
    }

    _modelsLoadingFor.value = providerId
    viewModelScope.launch {
        val currentSettings = _settings.value
        val result = ModelCatalog.fetchModels(
            baseUrl = baseUrl,
            apiKey = apiKey,
            reverseProxyUrl = currentSettings.reverseProxyUrl,
            timeoutSeconds = currentSettings.connectTimeoutSeconds,
            customHeaders = currentSettings.customHeaders
        )

        result.onSuccess { models ->
            val provider = _providers.value.firstOrNull { it.id == providerId }
            if (provider != null) {
                val selected = provider.selectedModel
                    .takeIf { current -> models.any { it.id == current } }
                    ?: models.first().id
                _providers.value = providerStore.upsert(
                    provider.copy(models = models, selectedModel = selected)
                )
            }
            onResult("Моделей: ${models.size}")
        }.onFailure { error ->
            onResult("Не удалось загрузить модели: ${error.localizedMessage}")
        }

        _modelsLoadingFor.value = null
    }
}

internal fun MainViewModel.saveProviderImpl(provider: Provider) {
    _providers.value = providerStore.upsert(provider)
}

/** Проверка баланса только для провайдеров с официальным эндпоинтом. */
internal fun MainViewModel.checkProviderBalanceImpl(
    provider: Provider,
    onResult: (ProviderBalanceResult) -> Unit
) {
    viewModelScope.launch {
        val current = _settings.value
        onResult(
            ProviderBalanceChecker.check(
                provider = provider,
                timeoutSeconds = current.connectTimeoutSeconds,
                customHeaders = current.customHeaders,
                reverseProxyUrl = current.reverseProxyUrl
            )
        )
    }
}

/**
 * Подключение провайдера из мастера первого запуска.
 * Проверяет ключ через список моделей, сохраняет провайдера и сразу
 * выбирает рабочую модель, чтобы человек не остался с пустым списком.
 */
internal fun MainViewModel.connectProviderForOnboardingImpl(
    provider: Provider,
    baseUrl: String,
    apiKey: String,
    onResult: (Boolean, String) -> Unit
) {
    val cleanUrl = baseUrl.trim()
    val cleanKey = apiKey.trim()
    if (cleanUrl.isBlank()) {
        onResult(false, "Укажите Base URL")
        return
    }
    if (cleanKey.isBlank() && !isApiKeyOptional(cleanUrl, provider.id)) {
        onResult(false, "Вставьте API-ключ")
        return
    }

    _modelsLoadingFor.value = provider.id
    viewModelScope.launch {
        val currentSettings = _settings.value
        val result = ModelCatalog.fetchModels(
            baseUrl = cleanUrl,
            apiKey = cleanKey,
            reverseProxyUrl = currentSettings.reverseProxyUrl,
            timeoutSeconds = currentSettings.connectTimeoutSeconds,
            customHeaders = currentSettings.customHeaders
        )

        result.onSuccess { models ->
            if (models.isEmpty()) {
                onResult(false, "Провайдер не вернул ни одной модели")
                return@onSuccess
            }
            val selected = provider.selectedModel
                .takeIf { id -> models.any { it.id == id } }
                ?: ModelRecommendations.preferred(provider.id, models)
                ?: models.first().id
            _providers.value = providerStore.upsert(
                provider.copy(
                    apiKey = cleanKey,
                    baseUrl = cleanUrl,
                    models = models,
                    selectedModel = selected
                )
            )
            providerStore.setActiveProviderId(provider.id)
            _activeProviderId.value = provider.id
            onResult(true, "Найдено моделей: ${models.size}")
        }.onFailure { error ->
            onResult(false, onboardingConnectionMessage(error))
        }

        _modelsLoadingFor.value = null
    }
}

/** Мгновенная проверка соединения и ключа в мастере первого запуска с возвратом [ConnectionTestResult]. */
internal fun MainViewModel.testOnboardingConnectionImpl(
    baseUrl: String,
    apiKey: String,
    providerName: String,
    onResult: (ConnectionTestResult) -> Unit
) {
    val cleanUrl = baseUrl.trim()
    val cleanKey = apiKey.trim()
    if (cleanUrl.isBlank() || (cleanKey.isBlank() && !isApiKeyOptional(cleanUrl))) {
        onResult(
            ConnectionTestResult(
                isSuccess = false,
                isReachable = false,
                statusCode = null,
                latencyMs = 0L,
                message = if (cleanUrl.isBlank()) "Укажите Base URL" else "Вставьте API-ключ",
                targetEndpoint = cleanUrl
            )
        )
        return
    }
    viewModelScope.launch {
        val current = _settings.value
        val targetUrl = current.reverseProxyUrl.ifBlank { cleanUrl }
        val result = apiClient.testConnection(
            targetUrl = targetUrl,
            apiKey = cleanKey,
            timeoutSeconds = current.connectTimeoutSeconds,
            customHeaders = current.customHeaders,
            providerName = providerName.ifBlank { "API" }
        )
        onResult(result)
    }
}

internal fun MainViewModel.onboardingConnectionMessage(error: Throwable): String {
    return onboardingConnectionMessage(error.localizedMessage.orEmpty())
}

internal fun MainViewModel.onboardingConnectionMessage(raw: String): String {
    val lower = raw.lowercase()
    return when {
        "401" in raw -> "Ключ не подошёл. Проверьте, что он от этого провайдера."
        "403" in raw -> "Провайдер ограничил доступ. Проверьте ключ, регион или VPN."
        "429" in raw -> "Превышен лимит запросов. Подождите и попробуйте снова."
        "timeout" in lower || "таймаут" in lower ->
            "Провайдер не ответил. Проверьте интернет и адрес API."
        "tool" in lower && ("not supported" in lower || "unsupported" in lower ||
                "не поддерж" in lower) ->
            "Эта модель не принимает инструменты. Выберите другую."
        else -> "Не удалось подключиться: ${raw.ifBlank { "проверьте ключ и адрес" }}"
    }
}

/**
 * Финальная проверка выбранной модели: маленький запрос с инструментами.
 * Нужен, потому что список моделей у OpenRouter открыт и без ключа,
 * а сам агент без tool calling работать не будет.
 */
internal fun MainViewModel.testOnboardingModelImpl(
    provider: Provider,
    model: String,
    onResult: (Boolean, String) -> Unit
) {
    viewModelScope.launch {
        val currentSettings = _settings.value
        val messages = JSONArray().put(
            JSONObject().apply {
                put("role", "user")
                put("content", "Ответь одним словом: ок")
            }
        )
        val result = apiClient.sendChatCompletion(
            baseUrl = provider.baseUrl,
            apiKey = provider.apiKey,
            modelName = model,
            messages = messages,
            reverseProxyUrl = currentSettings.reverseProxyUrl,
            connectTimeoutSeconds = currentSettings.connectTimeoutSeconds,
            responseTimeoutSeconds = currentSettings.responseTimeoutSeconds,
            customHeaders = currentSettings.customHeaders,
            temperature = 0.0,
            maxTokens = 8,
            streaming = false,
            withTools = true,
            providerKind = provider.kind,
            officialDeepSeekHost = provider.isOfficialDeepSeekHost,
            contextBudgetChars = 4_000
        )
        when (result) {
            is AIResponseResult.TextResult,
            is AIResponseResult.ToolCallsResult -> onResult(true, "Модель отвечает, инструменты подключены")
            is AIResponseResult.Error -> onResult(false, onboardingConnectionMessage(result.message))
            AIResponseResult.Cancelled -> onResult(false, "Проверка отменена")
        }
    }
}

internal fun MainViewModel.deleteProviderImpl(providerId: String) {
    _providers.value = providerStore.remove(providerId)
    _activeProviderId.value = providerStore.activeProviderId()
}

// --- Настройки ---


internal fun MainViewModel.setReasoningEffortImpl(effort: ReasoningEffort) {
    val previous = ReasoningEffort.fromApiValue(_settings.value.reasoningEffort)
    if (effort.isActive) {
        lastNonNoneEffort = effort
    } else if (previous != null && previous.isActive) {
        lastNonNoneEffort = previous
    }
    updateAppSettings { copy(reasoningEffort = effort.apiValue) }
}

internal fun MainViewModel.enableReasoningEffortImpl() {
    val resolved = ReasoningEffortPolicy.resolve(
        provider = activeProvider.value,
        savedEffort = _settings.value.reasoningEffort
    )
    val target = ReasoningEffortPolicy.preferredEnableEffort(resolved, lastNonNoneEffort) ?: return
    setReasoningEffort(target)
}

internal fun MainViewModel.resolveTurnReasoningEffort(
    provider: Provider,
    model: String,
    forceThinking: Boolean
): ReasoningEffort? {
    val currentSettings = _settings.value
    val resolved = ReasoningEffortPolicy.resolve(
        provider = provider,
        savedEffort = currentSettings.reasoningEffort,
        modelIdOverride = model
    )
    if (!resolved.isSupported) return null
    return when {
        forceThinking && resolved.activeEffort == ReasoningEffort.NONE ->
            ReasoningEffortPolicy.preferredEnableEffort(resolved, lastNonNoneEffort)
        else -> resolved.activeEffort
    }
}

internal fun MainViewModel.updateAppSettingsImpl(transform: AppSettings.() -> AppSettings) {
    updateSettings(_settings.value.transform())
}

internal fun MainViewModel.updateSettingsImpl(newSettings: AppSettings) {
    // Автономный режим без рабочей папки означал бы «вся память без
    // подтверждений»: сбрасываем флаг вместе с последней папкой, иначе
    // крестик «Сбросить папку» тихо снимал бы защиту со всех операций.
    val safeSettings = if (newSettings.defaultWorkingDir.isBlank() &&
        (newSettings.autoApproveInWorkingDir || newSettings.strictTaskScope)
    ) {
        newSettings.copy(autoApproveInWorkingDir = false, strictTaskScope = false)
    } else {
        newSettings
    }
    _settings.value = safeSettings
    settingsStore.save(safeSettings)
    ToolDispatcher.defaultWorkingDir = safeSettings.defaultWorkingDir
    ToolDispatcher.strictTaskScope = safeSettings.strictTaskScope
    voiceManager.setTtsParameters(safeSettings.ttsSpeed, safeSettings.ttsPitch, safeSettings.ttsVoiceName)
}

/** Выбрать активный профиль инструкций */
internal fun MainViewModel.selectInstructionProfileImpl(profileId: String) {
    val current = _settings.value
    val targetProfile = current.instructionProfiles.firstOrNull { it.id == profileId }
    val newInstructions = targetProfile?.instructions ?: current.userInstructions
    val newSettings = current.copy(
        activeInstructionProfileId = profileId,
        userInstructions = newInstructions
    )
    updateSettings(newSettings)
}

/** Обновить текст инструкций текущего активного профиля */
internal fun MainViewModel.updateActiveProfileInstructionsImpl(instructions: String) {
    val current = _settings.value
    val updatedProfiles = current.instructionProfiles.map { profile ->
        if (profile.id == current.activeInstructionProfileId) {
            profile.copy(instructions = instructions)
        } else {
            profile
        }
    }
    val newSettings = current.copy(
        instructionProfiles = updatedProfiles,
        userInstructions = instructions
    )
    updateSettings(newSettings)
}

/** Создать новый пользовательский профиль инструкций */
internal fun MainViewModel.addInstructionProfileImpl(title: String, instructions: String) {
    val current = _settings.value
    val id = "profile_" + System.currentTimeMillis()
    val newProfile = InstructionProfile(
        id = id,
        title = title.trim().ifBlank { "Мой профиль" },
        instructions = instructions.trim(),
        isBuiltIn = false
    )
    val updatedProfiles = current.instructionProfiles + newProfile
    val newSettings = current.copy(
        instructionProfiles = updatedProfiles,
        activeInstructionProfileId = id,
        userInstructions = newProfile.instructions
    )
    updateSettings(newSettings)
}

/** Удалить пользовательский профиль инструкций */
internal fun MainViewModel.deleteInstructionProfileImpl(profileId: String) {
    val current = _settings.value
    val updatedProfiles = current.instructionProfiles.filterNot { it.id == profileId && !it.isBuiltIn }
    val newActiveId = if (current.activeInstructionProfileId == profileId) {
        AppSettings.DEFAULT_PROFILE_ID
    } else {
        current.activeInstructionProfileId
    }
    val newInstructions = updatedProfiles.firstOrNull { it.id == newActiveId }?.instructions.orEmpty()
    val newSettings = current.copy(
        instructionProfiles = updatedProfiles,
        activeInstructionProfileId = newActiveId,
        userInstructions = newInstructions
    )
    updateSettings(newSettings)
}

/**
 * Сбрасывает настройки приложения к заводским значениям,
 * сохраняя статус согласия с дисклеймером. API-ключи и чаты не затрагиваются.
 */
internal fun MainViewModel.resetSettingsToDefaultImpl() {
    val currentDisclaimer = _settings.value.disclaimerAccepted
    val defaultSettings = AppSettings(disclaimerAccepted = currentDisclaimer)
    updateSettings(defaultSettings)
}

internal fun MainViewModel.setThemeModeImpl(mode: AppThemeMode) {
    viewModelScope.launch { themeStore.updateThemeMode(mode) }
}


internal fun MainViewModel.setColorSourceImpl(source: ColorSource) {
    viewModelScope.launch { themeStore.updateColorSource(source) }
}

internal fun MainViewModel.setCustomSeedColorImpl(color: Int) {
    viewModelScope.launch { themeStore.updateCustomSeedColor(color) }
}

internal fun MainViewModel.setAmoledImpl(isAmoled: Boolean) {
    viewModelScope.launch { themeStore.updateAmoled(isAmoled) }
}

/**
 * Проверка связи: пингует заданный reverse proxy или официальный baseUrl активного провайдера
 * с учётом настроенного таймаута и кастомных заголовков.
 */
internal fun MainViewModel.testConnectionImpl() {
    if (_connectionTestState.value.isTesting) return
    val currentSettings = _settings.value
    val provider = activeProvider.value
    val providerName = provider?.name.orEmpty().ifBlank { "API" }
    val targetUrl = currentSettings.reverseProxyUrl.ifBlank {
        provider?.baseUrl.orEmpty()
    }
    if (targetUrl.isBlank()) {
        _connectionTestState.value = ConnectionTestState(
            isTesting = false,
            result = ConnectionTestResult(
                isSuccess = false,
                isReachable = false,
                statusCode = null,
                latencyMs = 0L,
                message = "Укажите адрес прокси или настройте провайдера $providerName",
                targetEndpoint = ""
            )
        )
        return
    }

    val apiKey = provider?.apiKey.orEmpty()
    val timeout = currentSettings.connectTimeoutSeconds
    val customHeaders = currentSettings.customHeaders

    _connectionTestState.value = ConnectionTestState(isTesting = true)
    viewModelScope.launch {
        val result = apiClient.testConnection(
            targetUrl = targetUrl,
            apiKey = apiKey,
            timeoutSeconds = timeout,
            customHeaders = customHeaders,
            providerName = providerName
        )
        _connectionTestState.value = ConnectionTestState(isTesting = false, result = result)
    }
}

internal fun MainViewModel.clearConnectionTestResultImpl() {
    _connectionTestState.value = ConnectionTestState()
}

// --- Агент ---

internal fun MainViewModel.resolveConfirmationImpl(
    confirmed: Boolean,
    selectedIds: Set<String>? = null,
    remember: Boolean = false
) {
    val current = _pendingConfirmation.value
    _pendingConfirmation.value = null
    current?.onDecision?.invoke(ConfirmationDecision(confirmed, selectedIds, remember))
}

internal fun MainViewModel.resolveAskUserImpl(answer: String?, skipped: Boolean = false) {
    val current = _pendingAskUser.value
    _pendingAskUser.value = null
    current?.onAnswer?.invoke(answer?.trim(), skipped)
}

internal fun MainViewModel.dismissInterruptedRunImpl() {
    val run = _interruptedRun.value ?: return
    _interruptedRun.value = null
    viewModelScope.launch(Dispatchers.IO) {
        runCatching { ChatDatabase.get(getApplication()).chatDao().deleteActiveAgentRun(run.sessionId) }
    }
}

internal fun MainViewModel.resumeInterruptedRunImpl() {
    val run = _interruptedRun.value ?: return
    _interruptedRun.value = null
    viewModelScope.launch {
        runCatching {
            withContext(Dispatchers.IO) {
                ChatDatabase.get(getApplication()).chatDao().deleteActiveAgentRun(run.sessionId)
            }
        }
        openSession(run.sessionId)
        sendMessage(AgentRunCheckpointHelper.buildResumePrompt(run))
    }
}

// --- Скиллы SKILL.md (Этап 2.1) ---

internal fun MainViewModel.refreshSkillsImpl() {
    viewModelScope.launch(Dispatchers.IO) {
        _skills.value = SkillsStore.loadAll(getApplication(), _settings.value.defaultWorkingDir.ifBlank { null })
    }
}

internal fun MainViewModel.setSkillEnabledImpl(skillId: String, enabled: Boolean) {
    SkillsStore.setSkillEnabled(getApplication(), skillId, enabled)
    refreshSkills()
}

internal fun MainViewModel.saveSkillImpl(
    name: String,
    description: String,
    body: String,
    scope: SkillScope
): Result<SkillEntry> {
    val res = SkillsStore.saveSkill(
        context = getApplication(),
        name = name,
        description = description,
        body = body,
        scope = scope,
        workspaceRoot = _settings.value.defaultWorkingDir.ifBlank { null }
    )
    if (res.isSuccess) refreshSkills()
    return res
}

internal fun MainViewModel.deleteSkillImpl(skill: SkillEntry) {
    SkillsStore.deleteSkill(getApplication(), skill)
    refreshSkills()
}

internal fun MainViewModel.importSkillFromUriImpl(uri: android.net.Uri): Result<Int> = runCatching {
    val app = getApplication<android.app.Application>()
    val resolver = app.contentResolver
    val fileName = resolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
    } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "SKILL.md"

    val workspace = _settings.value.defaultWorkingDir.ifBlank { null }
    if (fileName.endsWith(".zip", ignoreCase = true)) {
        val tmpZip = java.io.File(app.cacheDir, "import_${System.currentTimeMillis()}.zip")
        try {
            resolver.openInputStream(uri)?.use { input ->
                tmpZip.outputStream().use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Не удалось открыть архив")
            val imported = SkillsStore.importFromZipFile(app, tmpZip, SkillScope.GLOBAL, workspace).getOrThrow()
            refreshSkills()
            imported.size
        } finally {
            tmpZip.delete()
        }
    } else {
        val content = resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: throw IllegalStateException("Не удалось прочитать файл")
        SkillsStore.importFromMarkdownContent(app, fileName, content, SkillScope.GLOBAL, workspace).getOrThrow()
        refreshSkills()
        1
    }
}

// --- Постоянная память по темам (Этап 2.4) ---

internal fun MainViewModel.refreshMemoryTopicsImpl() {
    viewModelScope.launch(Dispatchers.IO) {
        _memoryTopics.value = MemoryStore.listTopics(getApplication())
    }
}

internal fun MainViewModel.saveMemoryTopicImpl(topic: String, content: String): Result<MemoryTopic> {
    val res = MemoryStore.saveTopic(getApplication(), topic, content, append = false)
    if (res.isSuccess) refreshMemoryTopics()
    return res
}

internal fun MainViewModel.deleteMemoryTopicImpl(topic: String) {
    MemoryStore.deleteTopic(getApplication(), topic)
    refreshMemoryTopics()
}

// --- MCP-серверы (Этап 2.5) ---

internal fun MainViewModel.refreshMcpServersImpl() {
    _mcpServers.value = McpClient.loadServers(getApplication())
    _mcpToolsCount.value = McpClient.getCachedTools().size
}

internal fun MainViewModel.saveMcpServerImpl(
    config: McpServerConfig,
    authToken: String? = null,
    customHeaders: String? = null
) {
    _mcpServers.value = McpClient.addOrUpdateServer(getApplication(), config, authToken, customHeaders)
    syncMcpTools()
}

internal fun MainViewModel.deleteMcpServerImpl(serverId: String) {
    _mcpServers.value = McpClient.deleteServer(getApplication(), serverId)
    _mcpToolsCount.value = McpClient.getCachedTools().size
}

internal fun MainViewModel.syncMcpToolsImpl(onComplete: ((Int, String?) -> Unit)? = null) {
    viewModelScope.launch {
        val results = McpClient.refreshAllEnabledServers(getApplication())
        val count = McpClient.getCachedTools().size
        _mcpToolsCount.value = count
        val firstErr = results.values.firstOrNull { it.isFailure }?.exceptionOrNull()?.message
        onComplete?.invoke(count, firstErr)
    }
}

// --- Share-sheet (Этап 2.5) ---

internal fun MainViewModel.receiveSharedContentImpl(text: String) {
    val clean = text.trim()
    if (clean.isNotEmpty()) {
        _pendingSharedDraft.value = clean
    }
}

internal fun MainViewModel.consumeSharedDraftImpl(): String? {
    val value = _pendingSharedDraft.value
    _pendingSharedDraft.value = null
    return value
}


/**
 * Решение пользователя по плану шагов.
 *
 * Отклонение плана останавливает ход. Раньше задача после отказа просто
 * исполнялась без плана, то есть кнопка «Отклонить» ничего не отклоняла.
 */
internal fun MainViewModel.resolvePlanImpl(approved: Boolean) {
    val current = _pendingPlan.value
    _pendingPlan.value = null
    if (!approved && current != null) {
        stopRequested = true
        _currentStatus.value = "Останавливаю"
        apiClient.cancelActive()
    }
    current?.onDecision?.invoke(approved)
}

internal fun MainViewModel.stopGenerationImpl() {
    stopRequested = true
    voiceManager.stopSpeaking()
    // Обрыв текущего HTTP-запроса.
    apiClient.cancelActive()
    // Корутину хода намеренно НЕ отменяем. Отмена может прервать запись
    // ответа инструмента в историю, а assistant с tool_calls без ответа
    // провайдер отклоняет. Вместо этого флаг stopRequested проверяется в
    // цикле агента, а паузы между ретраями опрашиваются через shouldStop.
    // Разблокировать ожидание решения по плану и подтверждению опасного действия:
    // дальше проверка stopRequested остановит цикл.
    resolvePlan(false)
    resolveConfirmation(false)
    _currentStatus.value = "Останавливаю"
}

