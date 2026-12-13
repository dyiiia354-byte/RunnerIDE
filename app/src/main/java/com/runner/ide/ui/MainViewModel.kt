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


@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {

    internal val providerStore = ProviderStore(application)
    internal val settingsStore = SettingsStore(application)
    internal val usageStore = UsageStore.get(application)
    internal val repository = ChatRepository(ChatDatabase.get(application).chatDao())
    val usageEvents = usageStore.events
    internal val apiClient = OpenAIClient()
    val voiceManager = VoiceManager(application)
    val hapticManager = HapticManager(application)

    /** Идентификатор владельца задач: у чата и у плавающего ассистента он свой. */
    internal val taskOwnerId = UUID.randomUUID().toString()

    // --- Провайдеры ---

    internal val _providers = MutableStateFlow(providerStore.loadProviders())
    val providers: StateFlow<List<Provider>> = _providers.asStateFlow()

    internal val _activeProviderId = MutableStateFlow(providerStore.activeProviderId())
    val activeProviderId: StateFlow<String> = _activeProviderId.asStateFlow()

    val activeProvider: StateFlow<Provider?> =
        combine(_providers, _activeProviderId) { list, id ->
            list.firstOrNull { it.id == id } ?: list.firstOrNull()
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            _providers.value.firstOrNull { it.id == _activeProviderId.value }
                ?: _providers.value.firstOrNull()
        )

    /** id провайдера, для которого сейчас тянется список моделей. */
    internal val _modelsLoadingFor = MutableStateFlow<String?>(null)
    val modelsLoadingFor: StateFlow<String?> = _modelsLoadingFor.asStateFlow()

    // --- Настройки ---

    internal val _settings = MutableStateFlow(settingsStore.load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    internal val _connectionTestState = MutableStateFlow(ConnectionTestState())
    val connectionTestState: StateFlow<ConnectionTestState> = _connectionTestState.asStateFlow()

    // --- Тема (Material You / DataStore) ---

    internal val themeStore = ThemeStore(application)
    val themeConfig: StateFlow<ThemeConfig> = themeStore.themeFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        ThemeConfig()
    )

    // --- История чатов ---

    internal val _sessionsQuery = MutableStateFlow("")
    val sessionsQuery: StateFlow<String> = _sessionsQuery.asStateFlow()

    val sessions: StateFlow<List<SessionEntity>> = _sessionsQuery
        .flatMapLatest { query -> repository.observeSessions(query) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Свои команды из настроек. Нужны и чату, и экрану редактирования. */
    val customCommands: StateFlow<List<CustomCommandEntity>> =
        repository.observeCustomCommands()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /**
     * Сниппеты совпадений для списка чатов: поиск идёт и по содержимому
     * сообщений, поэтому без сниппета непонятно, почему чат попал в выдачу.
     * По одной строке на сессию - самое свежее совпадение.
     */
    val searchSnippets: StateFlow<Map<String, String>> = _sessionsQuery
        .flatMapLatest { query ->
            val trimmed = query.trim()
            if (trimmed.isEmpty()) {
                flowOf(emptyMap())
            } else {
                flow {
                    val matches = repository.findMessageMatches(trimmed)
                    emit(buildSnippets(matches, trimmed))
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    internal val _currentSessionId = MutableStateFlow<String?>(null)
    val currentSessionId: StateFlow<String?> = _currentSessionId.asStateFlow()

    internal val _currentSessionTitle = MutableStateFlow("")
    val currentSessionTitle: StateFlow<String> = _currentSessionTitle.asStateFlow()

    /** Активен ли временный (инкогнито) чат без записи истории в БД и с автоудалением вложений. */
    internal val _isIncognito = MutableStateFlow(false)
    val isIncognito: StateFlow<Boolean> = _isIncognito.asStateFlow()
    internal val incognitoTempFiles = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    // --- Диалог ---

    internal val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    /** Текст, который модель печатает прямо сейчас. */
    internal val _streamingText = MutableStateFlow("")

    /**
     * В UI отдаём не каждый SSE-токен, а срез раз в 50 мс. Иначе Compose
     * перепарсивает весь Markdown на каждую дельту и текст дёргается.
     * Внутри ViewModel остаётся полный [_streamingText] без задержек.
     */
    val streamingText: StateFlow<String> = _streamingText
        .sample(50)
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** Живые размышления текущего шага: показываются, пока модель думает. */
    internal val _streamingReasoning = MutableStateFlow("")
    val streamingReasoning: StateFlow<String> = _streamingReasoning
        .sample(80)
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    /** Начало текущего хода: по нему UI считает прошедшее время. */
    internal val _streamStartedAt = MutableStateFlow<Long?>(null)
    val streamStartedAt: StateFlow<Long?> = _streamStartedAt.asStateFlow()

    internal val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    internal val _currentStatus = MutableStateFlow<String?>(null)
    val currentStatus: StateFlow<String?> = _currentStatus.asStateFlow()

    // --- Голос и синтез речи (STT / TTS) ---
    val isListening: StateFlow<Boolean> = voiceManager.isListening
    val rmsLevel: StateFlow<Float> = voiceManager.rmsLevel
    val isSpeaking: StateFlow<Boolean> = voiceManager.isSpeaking
    val activeUtteranceId: StateFlow<String?> = voiceManager.activeUtteranceId

    fun isVoiceRecognitionAvailable(): Boolean = voiceManager.isRecognitionAvailable()

    fun startVoiceInput(
        onPartialResult: (String) -> Unit = {},
        onFinalResult: (String) -> Unit,
        onError: (String) -> Unit = {}
    ) {
        voiceManager.startListening(onPartialResult, onFinalResult, onError)
    }

    fun stopVoiceInput() {
        voiceManager.stopListening()
    }

    fun toggleSpeakMessage(messageId: String, text: String) {
        if (voiceManager.activeUtteranceId.value == messageId && voiceManager.isSpeaking.value) {
            voiceManager.stopSpeaking()
        } else {
            voiceManager.speak(text, messageId)
        }
    }

    val availableVoices: StateFlow<List<VoiceOption>> = voiceManager.availableVoices

    fun previewTtsVoice(text: String = "Привет! Это проверка голоса в Runner.") {
        voiceManager.previewVoice(text)
    }

    fun testHaptic(intensity: Int) {
        hapticManager.testVibration(intensity)
    }

    fun testHaptic3Seconds(intensity: Int) {
        hapticManager.testVibration3Seconds(intensity)
    }

    fun stopHapticTest() {
        hapticManager.stopVibration()
    }

    fun stopSpeaking() {
        voiceManager.stopSpeaking()
    }

    /** Приложение находится на переднем плане. */
    @Volatile
    internal var isAppInForeground: Boolean = true

    fun setAppInForeground(inForeground: Boolean) {
        isAppInForeground = inForeground
        if (inForeground) {
            TaskNotificationManager.cancelAll(getApplication())
        } else {
            if (_settings.value.notifyOnCompletion) {
                val pendingConf = _pendingConfirmation.value
                val pendingP = _pendingPlan.value
                val currentSession = _currentSessionId.value
                if (pendingConf != null) {
                    TaskNotificationManager.notifyConfirmationRequired(
                        getApplication(),
                        sessionId = currentSession,
                        actionTitle = pendingConf.title
                    )
                } else if (pendingP != null) {
                    TaskNotificationManager.notifyConfirmationRequired(
                        getApplication(),
                        sessionId = currentSession,
                        actionTitle = "Утверждение плана действий"
                    )
                }
            }
        }
    }

    internal fun maybeNotifyTaskCompleted(sessionId: String) {
        if (isAppInForeground || !_settings.value.notifyOnCompletion || stopRequested) return

        val sessionTitle = _currentSessionTitle.value.ifBlank {
            sessions.value.firstOrNull { it.id == sessionId }?.title
        }
        val error = lastRunError
        if (error != null) {
            TaskNotificationManager.notifyTaskFailed(
                getApplication(),
                sessionId = sessionId,
                sessionTitle = sessionTitle,
                errorText = error
            )
            return
        }

        val lastAssistantMsg = _messages.value.lastOrNull { it.role == MessageRole.ASSISTANT }?.content
        TaskNotificationManager.notifyTaskCompleted(
            getApplication(),
            sessionId = sessionId,
            sessionTitle = sessionTitle,
            previewText = lastAssistantMsg
        )
    }

    internal val _pendingConfirmation = MutableStateFlow<ConfirmationRequest?>(null)
    val pendingConfirmation: StateFlow<ConfirmationRequest?> = _pendingConfirmation.asStateFlow()

    internal val _pendingAskUser = MutableStateFlow<AskUserRequest?>(null)
    val pendingAskUser: StateFlow<AskUserRequest?> = _pendingAskUser.asStateFlow()

    internal val _interruptedRun = MutableStateFlow<ActiveAgentRunEntity?>(null)
    val interruptedRun: StateFlow<ActiveAgentRunEntity?> = _interruptedRun.asStateFlow()

    internal val _pendingRollbackConfirmation = MutableStateFlow<PendingRollbackConfirmation?>(null)
    val pendingRollbackConfirmation: StateFlow<PendingRollbackConfirmation?> = _pendingRollbackConfirmation.asStateFlow()

    /** Внутреннее состояние текущего хода для Room-чекпоинта прерванной задачи. */
    @Volatile
    internal var currentRunTurnId: String = ""
    @Volatile
    internal var currentRunStepIndex: Int = 0
    @Volatile
    internal var currentRunCompletedToolsJson: String = "[]"
    @Volatile
    internal var currentRunPlanStep: String = "" 

    internal val _skills = MutableStateFlow<List<SkillEntry>>(emptyList())
    val skills: StateFlow<List<SkillEntry>> = _skills.asStateFlow()

    internal val _memoryTopics = MutableStateFlow<List<MemoryTopic>>(emptyList())
    val memoryTopics: StateFlow<List<MemoryTopic>> = _memoryTopics.asStateFlow()

    internal val _mcpServers = MutableStateFlow<List<McpServerConfig>>(emptyList())
    val mcpServers: StateFlow<List<McpServerConfig>> = _mcpServers.asStateFlow()

    internal val _mcpToolsCount = MutableStateFlow(0)
    val mcpToolsCount: StateFlow<Int> = _mcpToolsCount.asStateFlow()

    internal val _pendingSharedDraft = MutableStateFlow<String?>(null)
    val pendingSharedDraft: StateFlow<String?> = _pendingSharedDraft.asStateFlow()


    /** План шагов, ожидающий решения пользователя (null - нет ожидания). */
    internal val _pendingPlan = MutableStateFlow<PlanProposal?>(null)
    val pendingPlan: StateFlow<PlanProposal?> = _pendingPlan.asStateFlow()

    /**
     * Шаги утверждённого плана. После кнопки «Утвердить» (и для безопасного
     * плана, исполняемого молча) шторка не показывается только тем вызовам,
     * чьи аргументы совпадают с шагом, который пользователь видел на экране.
     * Сбрасывается при каждом новом сообщении и при перезапуске хода.
     */
    internal var approvedPlanSteps: List<PlanStep>? = null

    /**
     * Строки из последнего недоверенного вывода (read_file, list_dir,
     * clipboard_read). Если аргумент следующего опасного вызова целиком
     * совпадает с такой строкой, значит значение пришло из файла или буфера,
     * а не от пользователя: такую операцию подтверждаем руками, даже если
     * она попала в утверждённый план. Это барьер против prompt injection.
     */
    internal var untrustedLines: Set<String> = emptySet()

    // --- Сухой прогон и область инструментов ---

    /**
     * Идёт сухой прогон: операции, меняющие состояние, не выполняются, а
     * описываются. Флаг живёт один ход и не сохраняется - после перезапуска
     * приложение не должно «застрять» в предпросмотре.
     */
    @Volatile
    internal var dryRunActive = false

    /** Последняя задача прошла всухую, баннер уже показан. Живёт один ход. */
    internal var dryRunBannerShown = false

    /** Инструменты, подключённые моделью в этом ходу через `enable_tools`. */
    internal val enabledToolNames = mutableSetOf<String>()

    /**
     * Набор инструментов, объявляемый в запросе. `null` - все.
     *
     * Сужаем только когда план уже назвал нужные инструменты: тогда состав
     * известен, и урезание ничего не ломает. Без плана шлём всё - иначе модель
     * упрётся в отсутствие нужного тула на середине задачи.
     */
    internal var activeToolScope: Set<String>? = null

    internal val _hasStoragePermission = MutableStateFlow(false)
    val hasStoragePermission: StateFlow<Boolean> = _hasStoragePermission.asStateFlow()

    internal val _hasAudioPermission = MutableStateFlow(false)
    val hasAudioPermission: StateFlow<Boolean> = _hasAudioPermission.asStateFlow()

    /** Занято/всего для виджета хранилища на пустом экране (null - не удалось прочитать). */
    internal val _storageStats = MutableStateFlow<ToolDispatcher.StorageStats?>(null)
    val storageStats: StateFlow<ToolDispatcher.StorageStats?> = _storageStats.asStateFlow()

    /** Версия приложения для нижней панели шторки. */
    val appVersion: String = try {
        val pm = getApplication<Application>().packageManager
        val pkg = getApplication<Application>().packageName
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
        info.versionName ?: ""
    } catch (e: Exception) {
        ""
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            _storageStats.value = ToolDispatcher.getStorageStats()
        }
    }

    // --- Корзина и журнал перемещений ---

    /**
     * Состояние журнала для настроек. Пересчитывается по требованию, а не
     * наблюдается: содержимое меняется только действиями пользователя.
     */
    data class TrashState(
        val entries: List<TrashStore.TrashEntry> = emptyList(),
        val loading: Boolean = false
    ) {
        val count: Int get() = entries.size

        /** Удаления: объекты лежат в корзине и занимают её место. */
        val deletions: List<TrashStore.TrashEntry>
            get() = entries.filter { it.kind == TrashStore.EntryKind.DELETE }

        /** Перемещения: объекты стоят на новых местах, место занимает не корзина. */
        val moves: List<TrashStore.TrashEntry> get() = entries.filter { it.isMove }

        /** Перезаписи: в корзине лежит прежняя версия файла. */
        val overwrites: List<TrashStore.TrashEntry> get() = entries.filter { it.isOverwrite }

        val totalBytes: Long get() = entries.sumOf { it.totalBytes }
        val deletedFileCount: Int get() = deletions.sumOf { it.fileCount }
    }

    internal val _trashState = MutableStateFlow(TrashState())
    val trashState: StateFlow<TrashState> = _trashState.asStateFlow()

    internal val _activeAiCheckpoint = MutableStateFlow<FileChangeTracker.TaskCheckpoint?>(null)
    val activeAiCheckpoint: StateFlow<FileChangeTracker.TaskCheckpoint?> = _activeAiCheckpoint.asStateFlow()

    internal val _fallbackProviderIds = MutableStateFlow(providerStore.fallbackProviderIds())
    val fallbackProviderIds: StateFlow<List<String>> = _fallbackProviderIds.asStateFlow()

    internal val _contextChars = MutableStateFlow(0)
    val contextChars: StateFlow<Int> = _contextChars.asStateFlow()

    internal val _isCompressingContext = MutableStateFlow(false)
    val isCompressingContext: StateFlow<Boolean> = _isCompressingContext.asStateFlow()

    fun toggleFallbackProvider(providerId: String) {
        val current = _fallbackProviderIds.value
        val updated = if (providerId in current) {
            current.filterNot { it == providerId }
        } else {
            current + providerId
        }
        setFallbackProviderIds(updated)
    }

    fun setFallbackProviderIds(ids: List<String>) {
        providerStore.setFallbackProviderIds(ids)
        _fallbackProviderIds.value = providerStore.fallbackProviderIds()
    }

    fun refreshContextChars() {
        _contextChars.value = currentContextChars()
    }


    internal var conversationJson = JSONArray()

    /** Сводка после /compact, живёт в сессии и подмешивается к system prompt. */
    internal var compactSummary: String? = null

    @Volatile
    internal var stopRequested = false

    /**
     * Текст последней ошибки хода. Нужен уведомлению в фоне: иначе на упавшую
     * задачу приходит «Задача выполнена» с последним ответом ассистента.
     */
    @Volatile
    internal var lastRunError: String? = null

    /** First-run диалог «Выдать разрешения»: показывается один раз при входе без прав. */
    internal val _showStoragePrompt = MutableStateFlow(false)
    val showStoragePrompt: StateFlow<Boolean> = _showStoragePrompt.asStateFlow()

    /**
     * Сериализует переключение сессий.
     *
     * Объявлен ДО init осознанно: корутина из init на Main.immediate
     * стартует сразу и обращается к этому полю. Если объявить его ниже,
     * конструктор ещё не успевает создать Mutex, и получается NPE.
     */
    internal val sessionSwitchLock = Mutex()

    /** Сессия, которую попросили открыть явно: init не должен её перебить. */
    @Volatile
    internal var explicitSessionRequest: String? = null

    init {
        ToolDispatcher.defaultWorkingDir = _settings.value.defaultWorkingDir
        ToolDispatcher.strictTaskScope = _settings.value.strictTaskScope
        voiceManager.setTtsParameters(_settings.value.ttsSpeed, _settings.value.ttsPitch, _settings.value.ttsVoiceName)
        checkAllPermissions()
        maybeShowStoragePrompt()
        // Уборка корзины при запуске: срок хранения, выставленный в настройках,
        // иначе оставался бы только обещанием в интерфейсе.
        purgeTrashOnStart()
        // Старые скриншоты, фото камеры и картинки удалённых чатов.
        viewModelScope.launch(Dispatchers.IO) {
            val referencedPaths = runCatching { repository.loadReferencedCachePaths() }.getOrNull()
            ImageUtils.purgeCacheOlderThan(getApplication(), protectedPaths = referencedPaths)
        }
        // Кнопка «Стоп» в уведомлении должна останавливать ЖИВУЮ ViewModel.
        // Обработчик регистрируется под своим идентификатором: у плавающего
        // ассистента своя ViewModel, и общая переменная перезаписывалась ею.
        AgentExecutionService.registerStopHandler(taskOwnerId) { stopGeneration() }
        NotificationActionReceiver.registerConfirmationHandler(taskOwnerId) { reqId, approved ->
            val current = _pendingConfirmation.value ?: return@registerConfirmationHandler
            if (reqId.isNullOrBlank() || current.id == reqId) {
                resolveConfirmation(confirmed = approved)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            _skills.value = SkillsStore.loadAll(getApplication(), _settings.value.defaultWorkingDir.ifBlank { null })
            _memoryTopics.value = MemoryStore.listTopics(getApplication())
            _mcpServers.value = McpClient.loadServers(getApplication())
            if (_mcpServers.value.any { it.enabled }) {
                runCatching { McpClient.refreshAllEnabledServers(getApplication()) }
                _mcpToolsCount.value = McpClient.getCachedTools().size
            }
            val interrupted = runCatching {
                ChatDatabase.get(getApplication()).chatDao().getLatestActiveAgentRun()
            }.getOrNull()
            if (interrupted != null) {
                _interruptedRun.value = interrupted
            }
        }
        viewModelScope.launch {
            _currentStatus.collect { status ->
                if (_isRunning.value && !status.isNullOrBlank()) {
                    AgentExecutionService.updateStatus(getApplication(), status)
                }
            }
        }
        viewModelScope.launch {
            sessionSwitchLock.withLock {
                // Пока читали БД, мог прийти явный запрос: deep link из
                // уведомления или старт плавающего ассистента. Он важнее
                // стартовой сессии — второй чат поверх него открывать нельзя.
                if (explicitSessionRequest != null) return@withLock
                val empty = repository.getRecentEmptySession()
                val session = empty ?: repository.observeSessions().first().firstOrNull() ?: repository.createSession()
                loadSession(session.id)
            }
        }
    }

    // --- Доступы ---

    fun checkStoragePermission() {
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                getApplication(),
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        _hasStoragePermission.value = granted
        // Право выдали на системном экране - first-run диалог больше не нужен.
        if (granted) {
            _showStoragePrompt.value = false
            refreshStorageStats()
        }
    }

    fun checkAllPermissions() {
        checkStoragePermission()
        val app = getApplication<Application>()
        _hasAudioPermission.value = ContextCompat.checkSelfPermission(
            app,
            android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /** Закрыть first-run диалог (в т.ч. кнопкой «Позже»). Больше не показываем. */
    fun dismissStoragePrompt() {
        _showStoragePrompt.value = false
        settingsStore.markStoragePromptShown()
    }

    internal fun maybeShowStoragePrompt() {
        val shown = settingsStore.isStoragePromptShown()
        if (!_hasStoragePermission.value && !shown) {
            _showStoragePrompt.value = true
        }
    }

    // --- Сессии ---


    internal var lastNonNoneEffort: ReasoningEffort? = null


    override fun onCleared() {
        super.onCleared()
        cleanupIncognitoArtifacts()
        // Снимаем обработчик «Стоп»: статическая карта не должна держать
        // уничтоженную ViewModel, иначе кнопка в уведомлении будет бить в неё.
        AgentExecutionService.unregisterStopHandler(taskOwnerId)
        NotificationActionReceiver.unregisterConfirmationHandler(taskOwnerId)
        voiceManager.destroy()
        apiClient.cancelActive()
    }


    // --- Trash, Rollback & Context Compression (MainViewModelTrashAndContext.kt) ---
    fun refreshTrash() = refreshTrashImpl()
    fun purgeTrashOnStart() = purgeTrashOnStartImpl()
    fun restoreFromTrash(entryId: String) = restoreFromTrashImpl(entryId)
    fun acceptAiCheckpoint() = acceptAiCheckpointImpl()
    fun rollbackAiCheckpoint(force: Boolean = false, onCompleted: (TrashStore.RestoreOutcome) -> Unit = {}) = rollbackAiCheckpointImpl(force, onCompleted)
    fun rollbackTurnOperations(entryIds: List<String>, force: Boolean = false, onCompleted: (TrashStore.RestoreOutcome) -> Unit = {}) = rollbackTurnOperationsImpl(entryIds, force, onCompleted)
    fun confirmPendingRollback() {
        val pending = _pendingRollbackConfirmation.value ?: return
        _pendingRollbackConfirmation.value = null
        pending.onConfirm()
    }
    fun dismissPendingRollback() {
        _pendingRollbackConfirmation.value = null
    }
    fun compressContextNow() = compressContextNowImpl()
    fun restoreAllFromTrash() = restoreAllFromTrashImpl()
    fun emptyTrash() = emptyTrashImpl()

    // --- Session Management (ChatSessionManager.kt) ---
    fun setSessionsQuery(query: String) = setSessionsQueryImpl(query)
    fun openSession(sessionId: String) = openSessionImpl(sessionId)
    fun startNewChat() = startNewChatImpl()
    fun startIncognitoChat() = startIncognitoChatImpl()
    fun exitIncognitoChat() = exitIncognitoChatImpl()
    fun cleanupIncognitoOnExit() = cleanupIncognitoArtifacts()
    fun deleteSession(sessionId: String) = deleteSessionImpl(sessionId)
    fun renameSession(sessionId: String, title: String) = renameSessionImpl(sessionId, title)
    suspend fun saveCustomCommand(id: String?, name: String, description: String, prompt: String, argsHint: String): String? = saveCustomCommandImpl(id, name, description, prompt, argsHint)
    fun deleteCustomCommand(id: String) = deleteCustomCommandImpl(id)
    fun buildChatMarkdown(): String = buildChatMarkdownImpl()
    fun createProjectInstructions() = createProjectInstructionsImpl()
    fun forkCurrentChat() = forkCurrentChatImpl()
    fun compactContext(focus: String = "") = compactContextImpl(focus)
    fun togglePinSession(sessionId: String, pinned: Boolean) = togglePinSessionImpl(sessionId, pinned)

    // --- Providers, Settings, Skills, Memory & MCP (MainViewModelProviders.kt) ---
    fun selectProvider(providerId: String) = selectProviderImpl(providerId)
    fun selectModel(providerId: String, model: String) = selectModelImpl(providerId, model)
    fun toggleFavoriteModel(providerId: String, modelId: String) = toggleFavoriteModelImpl(providerId, modelId)
    fun refreshModels(providerId: String, onResult: (String) -> Unit = {}) = refreshModelsImpl(providerId, onResult)
    fun fetchModels(providerId: String, baseUrl: String, apiKey: String, onResult: (String) -> Unit = {}) = fetchModelsImpl(providerId, baseUrl, apiKey, onResult)
    fun saveProvider(provider: Provider) = saveProviderImpl(provider)
    fun checkProviderBalance(provider: Provider, onResult: (ProviderBalanceResult) -> Unit) = checkProviderBalanceImpl(provider, onResult)
    fun connectProviderForOnboarding(provider: Provider, baseUrl: String, apiKey: String, onResult: (Boolean, String) -> Unit) = connectProviderForOnboardingImpl(provider, baseUrl, apiKey, onResult)
    fun testOnboardingConnection(baseUrl: String, apiKey: String, providerName: String, onResult: (ConnectionTestResult) -> Unit) = testOnboardingConnectionImpl(baseUrl, apiKey, providerName, onResult)
    fun testOnboardingModel(provider: Provider, model: String, onResult: (Boolean, String) -> Unit) = testOnboardingModelImpl(provider, model, onResult)
    fun deleteProvider(providerId: String) = deleteProviderImpl(providerId)
    fun setReasoningEffort(effort: ReasoningEffort) = setReasoningEffortImpl(effort)
    fun enableReasoningEffort() = enableReasoningEffortImpl()
    fun updateAppSettings(transform: AppSettings.() -> AppSettings) = updateAppSettingsImpl(transform)
    fun updateSettings(newSettings: AppSettings) = updateSettingsImpl(newSettings)
    fun selectInstructionProfile(profileId: String) = selectInstructionProfileImpl(profileId)
    fun updateActiveProfileInstructions(instructions: String) = updateActiveProfileInstructionsImpl(instructions)
    fun addInstructionProfile(title: String, instructions: String) = addInstructionProfileImpl(title, instructions)
    fun deleteInstructionProfile(profileId: String) = deleteInstructionProfileImpl(profileId)
    fun resetSettingsToDefault() = resetSettingsToDefaultImpl()
    fun setThemeMode(mode: AppThemeMode) = setThemeModeImpl(mode)
    fun setColorSource(source: ColorSource) = setColorSourceImpl(source)
    fun setCustomSeedColor(color: Int) = setCustomSeedColorImpl(color)
    fun setAmoled(isAmoled: Boolean) = setAmoledImpl(isAmoled)
    fun testConnection() = testConnectionImpl()
    fun clearConnectionTestResult() = clearConnectionTestResultImpl()
    fun resolveConfirmation(confirmed: Boolean, selectedIds: Set<String>? = null, remember: Boolean = false) = resolveConfirmationImpl(confirmed, selectedIds, remember)
    fun resolveAskUser(answer: String?, skipped: Boolean = false) = resolveAskUserImpl(answer, skipped)
    fun dismissInterruptedRun() = dismissInterruptedRunImpl()
    fun resumeInterruptedRun() = resumeInterruptedRunImpl()
    fun refreshSkills() = refreshSkillsImpl()
    fun setSkillEnabled(skillId: String, enabled: Boolean) = setSkillEnabledImpl(skillId, enabled)
    fun saveSkill(name: String, description: String, body: String, scope: SkillScope): Result<SkillEntry> = saveSkillImpl(name, description, body, scope)
    fun deleteSkill(skill: SkillEntry) = deleteSkillImpl(skill)
    fun importSkillFromUri(uri: android.net.Uri): Result<Int> = importSkillFromUriImpl(uri)
    fun refreshMemoryTopics() = refreshMemoryTopicsImpl()
    fun saveMemoryTopic(topic: String, content: String): Result<MemoryTopic> = saveMemoryTopicImpl(topic, content)
    fun deleteMemoryTopic(topic: String) = deleteMemoryTopicImpl(topic)
    fun refreshMcpServers() = refreshMcpServersImpl()
    fun saveMcpServer(config: McpServerConfig, authToken: String? = null, customHeaders: String? = null) = saveMcpServerImpl(config, authToken, customHeaders)
    fun deleteMcpServer(serverId: String) = deleteMcpServerImpl(serverId)
    fun syncMcpTools(onComplete: ((Int, String?) -> Unit)? = null) = syncMcpToolsImpl(onComplete)
    fun receiveSharedContent(text: String) = receiveSharedContentImpl(text)
    fun consumeSharedDraft(): String? = consumeSharedDraftImpl()
    fun resolvePlan(approved: Boolean) = resolvePlanImpl(approved)
    fun stopGeneration() = stopGenerationImpl()

    // --- Send & Plan Flow (MainViewModelSendFlow.kt) ---
    fun sendMessage(prompt: String, images: List<Uri> = emptyList(), forceSearch: Boolean = false, forceThinking: Boolean = false, forcePlan: Boolean = false, files: List<SelectedFile> = emptyList()) = sendMessageImpl(prompt, images, forceSearch, forceThinking, forcePlan, files)
    fun retryFromUserMessage(messageId: String, forceSearch: Boolean = false, forceThinking: Boolean = false) = retryFromUserMessageImpl(messageId, forceSearch, forceThinking)

    // --- Agent Loop Coordinator (AgentLoopController.kt) ---
    fun confirmDryRun() = confirmDryRunImpl()

    // --- Context & Prompt Helpers (MainViewModelStreamingAndPrompt.kt) ---
    fun currentContextChars(): Int = currentContextCharsImpl()
    fun currentToolSummaries(): List<ToolDispatcher.ToolSummary> = currentToolSummariesImpl()
    fun availableToolCount(): Int = availableToolCountImpl()
}
