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


/**
 * Перечитывает корзину. Вызывается при открытии настроек: держать это
 * в наблюдателе незачем, содержимое меняется только по действию.
 */
internal fun MainViewModel.refreshTrashImpl() {
    viewModelScope.launch {
        _trashState.value = _trashState.value.copy(loading = true)
        val entries = withContext(Dispatchers.IO) { TrashStore.list() }
        _trashState.value = MainViewModel.TrashState(entries = entries, loading = false)
    }
}

/**
 * Уборка при старте: чистит просроченное и потерянные объекты.
 * Без неё корзина росла бы бесконечно, а срок хранения оставался бы
 * обещанием в настройках.
 */
internal fun MainViewModel.purgeTrashOnStartImpl() {
    viewModelScope.launch {
        val days = _settings.value.trashRetentionDays
        withContext(Dispatchers.IO) { TrashStore.purgeExpired(days) }
        refreshTrash()
    }
}

/**
 * Возвращает объект из корзины на исходное место.
 *
 * Сообщение об удалении помечается как отменённое: иначе кнопка «Отменить»
 * осталась бы на экране и после успешного возврата предлагала бы повторить
 * уже выполненное действие.
 */
internal fun MainViewModel.restoreFromTrashImpl(entryId: String) {
    viewModelScope.launch {
        val outcome = withContext(Dispatchers.IO) { TrashStore.restore(entryId) }
        val stillInTrash = withContext(Dispatchers.IO) {
            TrashStore.list().any { it.id == entryId }
        }

        val summary = when {
            outcome.restored == 0 && outcome.failed > 0 ->
                "Не удалось откатить операцию: файл недоступен " +
                        "или его не удалось записать (занят другим приложением)."
            outcome.renamedTo.isNotEmpty() ->
                "Возвращено объектов: ${outcome.restored}. " +
                        "Исходное место было занято, поэтому файл получил новое имя: " +
                        outcome.renamedTo.joinToString(", ")
            else -> "Возвращено объектов: ${outcome.restored}."
        }
        appendSystemInfo(summary, null)

        // Пока в записи что-то осталось, кнопка должна работать: остаток
        // пользователь вернёт вторым нажатием. Гасим её только когда
        // восстанавливать больше нечего.
        if (!stillInTrash) markTrashMessage(entryId)
        refreshTrash()
    }
}

/** Принимает правки последнего AI-чекпоинта и скрывает панель ревью. */
internal fun MainViewModel.acceptAiCheckpointImpl() {
    _activeAiCheckpoint.value = null
}

/**
 * Полностью откатывает группу изменений последнего AI-чекпоинта одним нажатием.
 */
internal fun MainViewModel.rollbackAiCheckpointImpl(
    force: Boolean = false,
    onCompleted: (TrashStore.RestoreOutcome) -> Unit = {}
) {
    val checkpoint = _activeAiCheckpoint.value ?: return
    viewModelScope.launch {
        if (!force) {
            val conflicts = withContext(Dispatchers.IO) {
                FileChangeTracker.detectCheckpointConflicts(checkpoint)
            }
            if (conflicts.isNotEmpty()) {
                _pendingRollbackConfirmation.value = PendingRollbackConfirmation(
                    title = "Файлы изменены вручную после хода агента",
                    conflicts = conflicts,
                    onConfirm = { rollbackAiCheckpoint(force = true, onCompleted = onCompleted) }
                )
                return@launch
            }
        }
        val outcome = withContext(Dispatchers.IO) {
            FileChangeTracker.rollbackTaskCheckpoint(checkpoint)
        }
        val remaining = withContext(Dispatchers.IO) {
            TrashStore.list().map { it.id }.toSet()
        }
        checkpoint.trashEntryIds
            .filter { it !in remaining }
            .forEach { markTrashMessage(it) }

        _activeAiCheckpoint.value = null
        refreshTrash()

        val summary = when {
            outcome.restored == 0 && outcome.failed > 0 ->
                "Не удалось откатить правки AI: файлы недоступны или были изменены."
            outcome.restored == 0 ->
                "Правки AI уже были отменены ранее."
            outcome.failed > 0 ->
                "Откачено операций AI: ${outcome.restored}, не удалось: ${outcome.failed}."
            else ->
                "Правки AI откачены (${outcome.restored})."
        }
        appendSystemInfo(summary, null)
        onCompleted(outcome)
    }
}

/**
 * Откатывает все файловые операции одного хода агента одной кнопкой
 * в обратном хронологическом порядке.
 */
internal fun MainViewModel.rollbackTurnOperationsImpl(
    entryIds: List<String>,
    force: Boolean = false,
    onCompleted: (TrashStore.RestoreOutcome) -> Unit = {}
) {
    val uniqueIds = entryIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (uniqueIds.isEmpty()) return
    viewModelScope.launch {
        if (!force) {
            val conflicts = withContext(Dispatchers.IO) {
                TrashStore.detectConflicts(uniqueIds)
            }
            if (conflicts.isNotEmpty()) {
                _pendingRollbackConfirmation.value = PendingRollbackConfirmation(
                    title = "Файлы изменены вручную после хода агента",
                    conflicts = conflicts,
                    onConfirm = { rollbackTurnOperations(uniqueIds, force = true, onCompleted = onCompleted) }
                )
                return@launch
            }
        }
        val outcome = withContext(Dispatchers.IO) {
            var restored = 0
            var failed = 0
            val renamedTo = mutableListOf<String>()
            uniqueIds.asReversed().forEach { id ->
                val res = TrashStore.restore(id)
                restored += res.restored
                failed += res.failed
                renamedTo += res.renamedTo
            }
            TrashStore.RestoreOutcome(restored, failed, renamedTo)
        }
        val remaining = withContext(Dispatchers.IO) {
            TrashStore.list().map { it.id }.toSet()
        }
        uniqueIds
            .filter { it !in remaining }
            .forEach { markTrashMessage(it) }

        refreshTrash()

        val summary = when {
            outcome.restored == 0 && outcome.failed > 0 ->
                "Не удалось откатить шаг: файлы недоступны или уже изменены."
            outcome.restored == 0 ->
                "Операции этого шага уже были отменены ранее."
            outcome.failed > 0 ->
                "Откат шага: возвращено ${outcome.restored}, не удалось: ${outcome.failed}."
            outcome.renamedTo.isNotEmpty() ->
                "Шаг откачен (${outcome.restored}). Часть файлов получила новое имя: " +
                    outcome.renamedTo.joinToString(", ")
            else ->
                "Шаг полностью откачен (операций: ${outcome.restored})."
        }
        appendSystemInfo(summary, null)
        onCompleted(outcome)
    }
}

/** Ручное сжатие контекста текущего чата из шапки или экрана расхода. */
internal fun MainViewModel.compressContextNowImpl() {
    if (_isRunning.value || _isCompressingContext.value) return
    val sessionId = _currentSessionId.value ?: return
    val provider = activeProvider.value ?: return
    val model = provider.activeModel
    viewModelScope.launch {
        _isCompressingContext.value = true
        try {
            val compressed = summarizeOlderContextIfNeeded(
                sessionId = sessionId,
                provider = provider,
                model = model,
                force = true
            )
            if (!compressed) {
                appendSystemInfo("Контекст уже достаточно компактен — сжимать пока нечего.", null)
            }
        } finally {
            _isCompressingContext.value = false
        }
    }
}

/**
 * Сжимает ранние ходы сессии в компактное резюме, когда объём контекста
 * приближается к лимиту (78%+) или при ручном вызове [force].
 */
internal suspend fun MainViewModel.summarizeOlderContextIfNeeded(
    sessionId: String,
    provider: Provider,
    model: String,
    force: Boolean = false
): Boolean {
    val budget = _settings.value.contextBudgetChars
    if (budget <= 0) return false
    val currentChars = currentContextChars()
    _contextChars.value = currentChars
    val thresholdFraction = _settings.value.contextCompressionThresholdPercent.coerceIn(50, 95) / 100.0
    val threshold = (budget * thresholdFraction).toInt()
    if (!force && currentChars < threshold) return false

    val total = conversationJson.length()
    if (total <= 4) return false

    // Находим границу «свежего хвоста» — сохраняем последние ~2 хода пользователя целиком.
    val userIndices = (1 until total).filter { idx ->
        conversationJson.optJSONObject(idx)?.optString("role") == "user"
    }
    val keepFrom = when {
        userIndices.size >= 3 -> userIndices[userIndices.size - 2]
        userIndices.size == 2 -> userIndices.last()
        else -> return false
    }
    if (keepFrom <= 1) return false

    val olderMessages = (1 until keepFrom).mapNotNull { conversationJson.optJSONObject(it) }
    if (olderMessages.isEmpty()) return false

    val localSummary = OpenAIClient.buildCompactHistorySummary(olderMessages, maxSummaryChars = 2400)
    var summaryText = localSummary

    // Пробуем получить ещё более точное резюме от модели, если провайдер готов.
    if (provider.isReady && model.isNotBlank() && !stopRequested) {
        val promptSource = buildString {
            append("Кратко (до 10 пунктов) суммируй раннюю историю диалога для продолжения работы. ")
            append("Сохрани: главную цель пользователя, принятые решения, изменённые файлы и открытые вопросы. ")
            append("Без вводных слов.\n\n")
            append(localSummary.ifBlank {
                olderMessages.take(20).joinToString("\n") {
                    "${it.optString("role")}: ${it.optString("content").take(250)}"
                }
            })
        }
        val summaryMessages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", "Ты сжимаешь историю AI-IDE сессии в компактное техническое резюме на русском языке.")
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", promptSource)
            })
        }
        val aiSummary = try {
            apiClient.sendChatCompletion(
                baseUrl = provider.baseUrl,
                apiKey = provider.apiKey,
                modelName = model,
                messages = summaryMessages,
                reverseProxyUrl = _settings.value.reverseProxyUrl,
                connectTimeoutSeconds = _settings.value.connectTimeoutSeconds.coerceAtMost(20),
                responseTimeoutSeconds = _settings.value.responseTimeoutSeconds.coerceAtMost(45),
                customHeaders = _settings.value.customHeaders,
                temperature = 0.1,
                maxTokens = 600,
                streaming = false,
                withTools = false,
                providerKind = provider.kind,
                officialDeepSeekHost = provider.isOfficialDeepSeekHost,
                shouldStop = { stopRequested }
            )
        } catch (_: Exception) {
            null
        }
        if (aiSummary is AIResponseResult.TextResult && aiSummary.text.isNotBlank()) {
            summaryText = "[Резюме ранних шагов сессии (${olderMessages.size} сообщений сжато)]\n" +
                aiSummary.text.trim().take(2400)
        }
    }

    if (summaryText.isBlank()) return false

    val rebuilt = JSONArray()
    rebuilt.put(conversationJson.getJSONObject(0))
    rebuilt.put(JSONObject().apply {
        put("role", "system")
        put("content", summaryText)
    })
    for (idx in keepFrom until total) {
        rebuilt.put(conversationJson.getJSONObject(idx))
    }

    val beforeChars = currentChars
    conversationJson = rebuilt
    persistContext(sessionId)
    val afterChars = _contextChars.value
    val savedPct = if (beforeChars > 0) {
        (((beforeChars - afterChars).coerceAtLeast(0) * 100) / beforeChars)
    } else 0
    appendSystemInfo(
        "Контекст сжат: ${olderMessages.size} ранних сообщений объединены в резюме (−$savedPct%).",
        null
    )
    return true
}

/** Откатывает весь журнал: и удаления, и перемещения. */
internal fun MainViewModel.restoreAllFromTrashImpl() {
    viewModelScope.launch {
        val outcome = withContext(Dispatchers.IO) { TrashStore.restoreAll() }

        // Помечаем все сообщения, чьи записи ушли из журнала.
        val remaining = withContext(Dispatchers.IO) { TrashStore.list().map { it.id }.toSet() }
        _messages.value
            .mapNotNull { message ->
                TrashStore.trashIdFromOutput(message.toolOutput)
                    ?.takeIf { it !in remaining }
            }
            .forEach { markTrashMessage(it) }

        val renamedNote = if (outcome.renamedTo.isNotEmpty()) {
            " Часть файлов получила новое имя: исходные места были заняты."
        } else {
            ""
        }
        appendSystemInfo("Восстановлено объектов: ${outcome.restored}.$renamedNote", null)
        refreshTrash()
    }
}

/**
 * Удаляет удалённое безвозвратно и стирает журнал.
 *
 * Объекты перемещений не трогаются - они стоят на своих новых местах,
 * теряется только возможность откатить эти перемещения. Формулировка
 * сообщения это проговаривает: иначе легко решить, что «очистить» вернёт
 * или удалит и перемещённое тоже.
 */
internal fun MainViewModel.emptyTrashImpl() {
    viewModelScope.launch {
        val freed = withContext(Dispatchers.IO) { TrashStore.empty() }
        appendSystemInfo(
            "Корзина очищена безвозвратно, освобождено ${ToolDispatcher.formatFileSize(freed)}. " +
                    "Перемещённые файлы остались на своих местах, но откатить их больше нельзя.",
            null
        )
        refreshTrash()
    }
}

/** Переписывает вывод инструмента, чтобы кнопка отмены погасла. */
internal suspend fun MainViewModel.markTrashMessage(entryId: String) {
    val target = _messages.value.firstOrNull { message ->
        TrashStore.trashIdFromOutput(message.toolOutput) == entryId
    } ?: return

    val updated = target.copy(
        toolOutput = TrashStore.markRestored(target.toolOutput.orEmpty(), entryId)
    )
    _messages.value = _messages.value.map { if (it.id == updated.id) updated else it }
    _currentSessionId.value?.let { sessionId ->
        repository.saveMessage(updated.toEntity(sessionId))
    }
}

