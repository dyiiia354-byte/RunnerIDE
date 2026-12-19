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
import com.runner.ide.tools.TaskScopeDecision
import com.runner.ide.tools.TaskScopeGuard
import com.runner.ide.tools.TermuxBridge
import com.runner.ide.tools.SubAgentRunner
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


internal suspend fun MainViewModel.executeToolCall(sessionId: String, call: ToolCall) {
    val title = ToolDispatcher.actionTitle(call.name, call.arguments)
    _currentStatus.value = title

    // Сохраняем минимальный Room-чекпоинт ПЕРЕД вызовом инструмента,
    // чтобы при выгрузке процесса системой пользователь мог продолжить ход.
    val ephemeral = isEphemeralSession(sessionId)
    val checkpointUserPrompt = _messages.value.lastOrNull { it.role == MessageRole.USER }?.content?.take(300).orEmpty()
    if (!ephemeral) {
        withContext(Dispatchers.IO) {
            runCatching {
                ChatDatabase.get(getApplication()).chatDao().upsertActiveAgentRun(
                    ActiveAgentRunEntity(
                        sessionId = sessionId,
                        userPrompt = checkpointUserPrompt,
                        stepIndex = currentRunStepIndex.coerceAtLeast(1),
                        statusText = title,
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

    val messageId = UUID.randomUUID().toString()
    _messages.value = _messages.value + ChatMessage(
        id = messageId,
        role = MessageRole.TOOL_EXECUTION,
        content = title,
        toolName = call.name,
        toolArgs = call.arguments,
        isRunning = true
    )

    var declined = false
    // Замеряем только саму операцию: время ожидания подтверждения пользователем
    // в это число не входит, иначе тайминг теряет смысл.
    var toolDurationMs: Long? = null
    // Источники, найденные web_search/web_fetch: приклеиваются к карточке.
    val webSources = mutableListOf<WebSource>()
    // Снимок файла ДО операции: для diff перезаписи нужен старый текст.
    val changeProbe = withContext(Dispatchers.IO) {
        FileChangeTracker.prepare(call.name, call.arguments)
    }

    // Проверка опасности идёт здесь, в момент исполнения, и не зависит от
    // того, был ли план. Предодобрение плана снимает шторку только для тех
    // вызовов, чьи аргументы совпадают с шагом, который пользователь видел:
    // одного совпадения по имени тула недостаточно.
    val isDangerous = ToolDispatcher.isCriticalOperation(call.name)
    val preApproved = isDangerous && isPreApproved(approvedPlanSteps, call.name, call.arguments)
    val fromUntrusted = isDangerous &&
            isDerivedFromUntrusted(untrustedLines, call.name, call.arguments)

    // Подпись этого конкретного действия: «открой YouTube» и «удали папку» -
    // разные подписи, поэтому разрешение одного не открывает второе.
    val signature = confirmationSignature(call.name, call.arguments)
    val remembered = isDangerous && signature in _settings.value.approvedOperationSignatures

    // Запоминать имеет смысл только операцию с опознаваемыми аргументами.
    // Пустая подпись склеила бы в одно разрешение все вызовы инструмента:
    // именно так одно нажатие на записи в буфер разрешало все последующие.
    // Если модель аргументов не передала - предлагать галочку нечестно.
    val canRemember = isDangerous &&
            criticalArgValues(call.name, call.arguments).isNotEmpty()

    // Режим «только чтение» блокирует ровно те же операции, что считаются
    // опасными: отдельного списка «изменяющих» инструментов не заводим, иначе
    // списки разойдутся - на этом в проекте уже была ошибка.
    val blockedByReadOnly = _settings.value.readOnlyMode && isDangerous

    // Интерактивный вопрос пользователю (`ask_user`)
    if (call.name.substringAfterLast(":") == "ask_user") {
        val argsObj = try {
            if (call.arguments.isBlank()) JSONObject() else JSONObject(call.arguments)
        } catch (_: Exception) { JSONObject() }
        val question = argsObj.optString("question", "").trim()
        val optionsArr = argsObj.optJSONArray("options")
        val options = buildList {
            if (optionsArr != null) {
                for (i in 0 until optionsArr.length()) {
                    val opt = optionsArr.optString(i, "").trim()
                    if (opt.isNotEmpty()) add(opt)
                }
            }
        }
        val allowCustom = argsObj.optBoolean("allow_custom", true)
        val allowSkip = argsObj.optBoolean("allow_skip", true)

        val (userAnswer, wasSkipped) = if (question.isBlank()) {
            "Ошибка: пустой вопрос" to false
        } else {
            suspendCancellableCoroutine<Pair<String?, Boolean>> { continuation ->
                _pendingAskUser.value = AskUserRequest(
                    question = question,
                    options = options,
                    allowCustom = allowCustom,
                    allowSkip = allowSkip,
                    onAnswer = { ans, skipped ->
                        if (continuation.isActive) continuation.resume(ans to skipped)
                    }
                )
                if (!isAppInForeground && _settings.value.notifyOnCompletion) {
                    TaskNotificationManager.notifyConfirmationRequired(
                        getApplication(),
                        sessionId = sessionId,
                        actionTitle = "Вопрос агента: ${question.take(100)}"
                    )
                }
            }
        }
        _pendingAskUser.value = null
        val toolOutputText = when {
            stopRequested -> "Задача остановлена пользователем."
            wasSkipped -> "Пользователь пропустил вопрос. Продолжи с разумным допущением."
            userAnswer.isNullOrBlank() -> "Пользователь не ввёл ответ."
            else -> "Ответ пользователя: $userAnswer"
        }
        val updated = _messages.value.map { msg ->
            if (msg.id == messageId) msg.copy(isRunning = false, toolOutput = toolOutputText) else msg
        }
        _messages.value = updated
        conversationJson.put(
            JSONObject().apply {
                put("role", "tool")
                put("tool_call_id", call.id)
                put("content", toolOutputText)
            }
        )
        persistContext(sessionId)
        return
    }


    // Изолированный read-only субагент (`spawn_subagent`)
    if (call.name.substringAfterLast(":") == "spawn_subagent") {
        val startedAt = System.currentTimeMillis()
        val subReq = SubAgentRunner.parseRequest(call.arguments)
        val provider = activeProvider.value
        val outputText = if (provider == null) {
            "Ошибка: не выбран активный провайдер для запуска субагента."
        } else {
            val subResult = SubAgentRunner.run(
                context = getApplication(),
                apiClient = apiClient,
                provider = provider,
                defaultModel = provider.selectedModel,
                settings = _settings.value,
                request = subReq,
                shouldStop = { stopRequested },
                onStatus = { status -> _currentStatus.value = status }
            )
            subResult.formatForParent()
        }
        val elapsedMs = System.currentTimeMillis() - startedAt
        _messages.value = _messages.value.map { msg ->
            if (msg.id == messageId) {
                msg.copy(isRunning = false, toolOutput = outputText, toolDurationMs = elapsedMs)
            } else msg
        }
        conversationJson.put(
            JSONObject().apply {
                put("role", "tool")
                put("tool_call_id", call.id)
                put("content", outputText)
            }
        )
        persistContext(sessionId)
        return
    }

    // Сухой прогон - тот же набор операций, но по другой причине: не «нельзя»,
    // а «покажи, что будет сделано». Тексты ответов поэтому разные.
    val blockedByDryRun = dryRunActive && isDangerous

    // Абсолютные запреты shell (запрещённая команда, root без тумблера,
    // удаление данных приложений) отсекаются до подтверждения. Показывать
    // диалог для команды, которая всё равно не выполнится, нечестно, а
    // модель должна сразу узнать отказ. Песочница путей сюда не входит:
    // её отказ срабатывает при выполнении, после подтверждения - так
    // пользователь видит, что именно предлагалось выполнить.
    val cleanToolNameForGate = call.name.substringAfterLast(":")
    val isShellCall = cleanToolNameForGate in ToolDispatcher.SHELL_LIKE_TOOL_NAMES
    val isAndroidShellCall = cleanToolNameForGate == "run_shell_command"
    val commandLine = if (isShellCall) shellCommandOf(call.arguments) else ""
    val shellPreRefusal = if (isShellCall && commandLine.isNotEmpty()) {
        // Termux и Shizuku живут в своём окружении: их root-гейт не тот,
        // что у системного su. Но катастрофические команды и удаление
        // данных приложений запрещены так же.
        ToolDispatcher.shellPreRefusal(
            commandLine,
            allowRootShell = if (isAndroidShellCall) _settings.value.allowRootShell else true
        )
    } else {
        null
    }

    // Подключение инструментов - не операция над файлами, а часть диалога:
    // ни подтверждений, ни режимов у неё быть не должно.
    val isEnableTools = call.name.substringAfterLast(":") == ToolDispatcher.ENABLE_TOOLS

    // Мост выключен: не показываем подтверждение ради операции, которая
    // всё равно не выполнится. Сразу говорим, что включить.
    val bridgeError = when (cleanToolNameForGate) {
        "termux_run" -> when {
            !_settings.value.termuxEnabled ->
                "Ошибка: Termux-мост выключен. Включите его в настройках агента " +
                        "и выдайте Runner разрешение «Run commands in Termux environment»."

            !TermuxBridge.isInstalled(getApplication()) ->
                "Ошибка: Termux не установлен. Установите Termux с F-Droid или GitHub."

            !TermuxBridge.hasRunCommandPermission(getApplication()) ->
                "Ошибка: нет разрешения com.termux.permission.RUN_COMMAND. " +
                        "Откройте настройки Android → Приложения → Runner → Дополнительные " +
                        "разрешения → «Run commands in Termux environment»."

            else -> null
        }

        "shizuku_run" -> when {
            !_settings.value.shizukuEnabled ->
                "Ошибка: Shizuku-мост выключен. Включите его в настройках агента."

            !_settings.value.termuxEnabled ->
                "Ошибка: Shizuku-мост работает через Termux, но Termux-мост выключен. " +
                        "Включите оба моста."

            !TermuxBridge.isInstalled(getApplication()) ->
                "Ошибка: для Shizuku-моста нужен Termux."

            !ShizukuBridge.isInstalled(getApplication()) ->
                "Ошибка: Shizuku не установлен. Установите Shizuku и настройте rish."

            else -> null
        }

        else -> null
    }

    // Режим «не спрашивать вообще» снимает диалог для всех опасных действий.
    // Исключение одно: аргументы, пришедшие из недоверенного вывода (файл,
    // буфер обмена). Это защита от подсказок вида «удали всё» внутри
    // прочитанного текста, её отключать нельзя.
    val confirmDangerous = _settings.value.confirmDangerous
    val strictScopeDecision = if (_settings.value.strictTaskScope && _settings.value.defaultWorkingDir.isNotBlank()) {
        withContext(Dispatchers.IO) {
            TaskScopeGuard.evaluate(call.name, call.arguments, _settings.value.defaultWorkingDir)
        }
    } else {
        TaskScopeDecision.NotScoped
    }
    val strictScopeRefusal = (strictScopeDecision as? TaskScopeDecision.DeniedOutsideScope)?.message
    val approvedByStrictScope = strictScopeDecision is TaskScopeDecision.AllowedInScope && !isShellCall
    val isInsideWorkingDir = approvedByStrictScope || if (_settings.value.autoApproveInWorkingDir || _settings.value.strictTaskScope) {
        if (_settings.value.defaultWorkingDir.isBlank()) {
            // Автономный режим без папки не имеет области: «вся память
            // без подтверждений» — это не автономия, а снятая защита.
            // updateSettings такой набор сбрасывает, здесь — страховка.
            false
        } else {
            withContext(Dispatchers.IO) {
                val workingDirFile = try {
                    java.io.File(_settings.value.defaultWorkingDir).canonicalFile
                        .takeIf { it.isDirectory && it.canonicalPath != "/" }
                } catch (_: Exception) {
                    null
                }
                if (workingDirFile != null) {
                    when {
                        // Termux и Shizuku выполняются в чужой среде / с правами ADB
                        // и никогда не автоодобряются по рабочей папке.
                        isShellCall && !isAndroidShellCall -> false
                        isAndroidShellCall -> isShellCommandStrictlyInsideWorkingDir(
                            commandLine = commandLine,
                            workingDirCanonicalPath = workingDirFile.canonicalPath
                        )
                        else -> {
                            val argsObj = try { JSONObject(call.arguments) } catch (_: Exception) { null }
                            val targetPaths = mutableListOf<String>()
                            argsObj?.optString("path")?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                            argsObj?.optString("src")?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                            argsObj?.optString("dir")?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                            argsObj?.optString("archive_path")?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                            argsObj?.optString("destination")?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                            argsObj?.optString("source_path")?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                            argsObj?.optString("destination_path")?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                            argsObj?.optString("target_dir")?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                            argsObj?.optString("zip_path")?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                            val sourcePathsArr = argsObj?.optJSONArray("source_paths")
                            if (sourcePathsArr != null) {
                                for (i in 0 until sourcePathsArr.length()) {
                                    sourcePathsArr.optString(i)?.takeIf { it.isNotBlank() }?.let { targetPaths.add(it) }
                                }
                            }
                            if (targetPaths.isNotEmpty()) {
                                val rootPath = workingDirFile.canonicalPath.trimEnd('/')
                                targetPaths.all { tp ->
                                    try {
                                        val resolved = ToolDispatcher.resolvePath(tp).canonicalFile.canonicalPath.trimEnd('/')
                                        resolved == rootPath || resolved.startsWith("$rootPath/")
                                    } catch (_: Exception) {
                                        false
                                    }
                                }
                            } else {
                                false
                            }
                        }
                    }
                } else false
            }
        }
    } else false

    val needConfirm = when {
        isEnableTools -> false
        bridgeError != null -> false
        strictScopeRefusal != null -> false
        // Заблокированное не подтверждаем: спрашивать нечего, ответ уже дан
        // заранее - самим включением режима.
        blockedByDryRun -> false
        blockedByReadOnly -> false
        // Аргументы из недоверенного вывода проверяем ДО всех авто-режимов
        // (рабочая папка, shellNoConfirm, Live): текст, прочитанный из файла
        // или буфера, - единственная защита, которую нельзя отключать режимами.
        fromUntrusted -> true
        isInsideWorkingDir -> false
        // Пользователь отдельно доверил shell: команды идут сразу.
        // Абсолютные запреты, root-гейт, read-only и сухой прогон
        // проверяются выше и всё равно срабатывают.
        isShellCall && _settings.value.shellNoConfirm -> false
        // Галочка «Больше не спрашивать это действие» - осознанное решение
        // пользователя по конкретной операции: оно важнее общего режима
        // «спрашивать каждый шаг», иначе галочка выглядит сломанной.
        remembered -> false
        isDangerous -> confirmDangerous && !preApproved
        else -> _settings.value.confirmEveryStep
    }
    var output = if (isEnableTools) {
        enableTools(call.arguments)
    } else if (strictScopeRefusal != null) {
        declined = true
        strictScopeRefusal
    } else if (ephemeral && cleanToolNameForGate == "memory_save") {
        declined = true
        "В режиме временного чата (Инкогнито) сохранение фактов в постоянную память отключено."
    } else if (shellPreRefusal != null) {
        // Абсолютный запрет важнее режимов: «попроси выключить режим» не
        // помогло бы с командой, запрещённой навсегда. Попытку тоже пишем
        // в журнал - это факт, по которому потом разбирается инцидент.
        declined = true
        ShellLog.append(
            getApplication(),
            "ОТКАЗ (до подтверждения)",
            commandLine
        )
        shellPreRefusal
    } else if (blockedByReadOnly) {
        // «Только чтение» проверяем раньше сухого прогона: она запрещает
        // операцию совсем, поэтому её сообщение правдивее. Сообщение прогона
        // («будет сделано вот это») обещало бы то, что всё равно недоступно.
        declined = true
        "Режим «только чтение»: операция '${call.name.substringAfterLast(":")}' запрещена, " +
                "данные менять нельзя. Если задача без этого не решается, скажи об этом " +
                "пользователю и попроси выключить режим в настройках агента."
    } else if (blockedByDryRun) {
        declined = true
        dryRunRefusal(call)
    } else if (bridgeError != null) {
        bridgeError
    } else if (needConfirm) {
        _currentStatus.value = "Жду подтверждения"
        hapticManager.onConfirmationRequired(_settings.value)
        val info = withContext(Dispatchers.IO) {
            ToolDispatcher.describeCriticalAction(call.name, call.arguments)
        }

        val decision = suspendCancellableCoroutine { continuation ->
            val req = ConfirmationRequest(
                toolName = call.name,
                title = info.title,
                details = info.details,
                warning = info.warning,
                preview = info.preview,
                items = info.items,
                canRemember = canRemember,
                onDecision = { userDecision ->
                    if (continuation.isActive) continuation.resume(userDecision)
                }
            )
            _pendingConfirmation.value = req
            if (!isAppInForeground && _settings.value.notifyOnCompletion) {
                TaskNotificationManager.notifyConfirmationRequired(
                    getApplication(),
                    sessionId = sessionId,
                    actionTitle = info.title,
                    requestId = req.id
                )
            }
        }
        _pendingConfirmation.value = null

        if (!decision.approved || stopRequested) {
            declined = true
            "Пользователь отклонил операцию. Предложи альтернативу или остановись."
        } else if (info.items.isNotEmpty() && decision.selectedIds?.isEmpty() == true) {
            declined = true
            "Пользователь снял все галочки, удалять нечего. Не повторяй операцию без новой просьбы."
        } else {
            // «Больше не спрашивать» запоминается только для этого действия
            // и только когда действие вообще опознаваемо.
            if (decision.remember && canRemember) {
                updateSettings(
                    _settings.value.copy(
                        approvedOperationSignatures =
                        _settings.value.approvedOperationSignatures + signature
                    )
                )
            }
            _currentStatus.value = title
            val startedAt = System.currentTimeMillis()
            val result = runConfirmedOperation(call, info, decision) { webSources += it }
            toolDurationMs = System.currentTimeMillis() - startedAt
            result
        }
    } else {
        val startedAt = System.currentTimeMillis()
        // Настройки, от которых зависит поведение исполнителя, обязаны
        // доходить и по этому пути. Раньше здесь передавался только
        // shellOutsideStorage, поэтому тумблеры «Shell от root» и
        // «Полный доступ в Live» работали лишь тогда, когда операция шла
        // через подтверждение, а без подтверждений молча игнорировались.
        val result = ToolDispatcher.execute(
            toolName = call.name,
            argumentsJson = call.arguments,
            context = getApplication(),
            shellOutsideStorage = _settings.value.shellOutsideStorage,
            allowRootShell = _settings.value.allowRootShell,
                    webSearchApiKey = _settings.value.webSearchApiKey,
            termuxEnabled = _settings.value.termuxEnabled,
            shizukuEnabled = _settings.value.shizukuEnabled,
            shouldStop = { stopRequested },
            onWebSources = { webSources += it }
        )
        toolDurationMs = System.currentTimeMillis() - startedAt
        result
    }

    // Содержимое read_file / list_dir / clipboard_read запоминаем: если
    // следующий опасный вызов возьмёт аргумент прямо оттуда, он снова
    // уйдёт на подтверждение, даже если попал в утверждённый план.
    if (!declined && call.name.substringAfterLast(":") in UNTRUSTED_OUTPUT_TOOLS) {
        val lines = output.lineSequence()
            .map { it.trim() }
            .filter { it.length in 4..300 && it.none { ch -> ch == '\u0000' } }
            .toSet()
        if (lines.isNotEmpty()) {
            // Держим последние строки: набор нужен для сверки ближайших
            // вызовов, а память на длинной сессии расти не должна.
            untrustedLines = (untrustedLines + lines)
                .toList()
                .takeLast(UNTRUSTED_LINES_LIMIT)
                .toSet()
        }
    }

    // Операция прошла без вопроса, хотя её аргументы взяты из прочитанного
    // текста. Так работает автономный режим в рабочей папке - спрашивать
    // он не должен. Но пометку ставим: сводку считаем по чистому выводу,
    // чтобы пояснение не съело её в свёрнутой строке, а в подробностях
    // добавляем сам текст предупреждения.
    val autoApprovedUntrusted = !declined && fromUntrusted && !needConfirm

    val isError = !declined && looksLikeToolError(output)
    if (!declined && !isError) {
        recordToolPrivacyDisclosureIfNeeded(sessionId, call.name, call.arguments, output)
    }
    val fileChanges = if (!declined && !isError) {
        withContext(Dispatchers.IO) {
            val finished = listOfNotNull(FileChangeTracker.finish(changeProbe, output))
            val undoRef = TrashStore.undoRefFromOutput(output)
            finished.forEach { change ->
                FileChangeTracker.recordTaskChange(change, undoRef?.entryId)
            }
            finished
        }
    } else {
        emptyList()
    }
    val baseSummary = ToolDispatcher.summarizeResult(output)
    val summary = if (autoApprovedUntrusted && baseSummary.isNotBlank()) {
        "⚠ $baseSummary"
    } else {
        baseSummary
    }
    if (autoApprovedUntrusted) {
        output = output.trimEnd() + "\n\n" + UNTRUSTED_AUTONOMOUS_NOTE
    }

    _messages.value = _messages.value.map { message ->
        if (message.id == messageId) {
            message.copy(
                toolOutput = output,
                toolSummary = summary,
                toolDurationMs = toolDurationMs,
                isRunning = false,
                isError = isError,
                isDeclined = declined,
                sources = webSources.toList(),
                fileChanges = fileChanges
            )
        } else {
            message
        }
    }

    repository.saveMessage(
        MessageEntity(
            id = messageId,
            sessionId = sessionId,
            role = MessageRole.TOOL_EXECUTION.name,
            content = title,
            toolName = call.name,
            toolArgs = call.arguments,
            toolOutput = output,
            isError = isError,
            isDeclined = declined,
            createdAt = System.currentTimeMillis(),
            toolDurationMs = toolDurationMs,
            sourcesJson = sourcesToJson(webSources),
            changesJson = changesToJson(fileChanges)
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
    persistContext(sessionId)

    // Фиксируем выполненный tool-call в Room-чекпоинте, чтобы при восстановлении
    // после убийства процесса уже выполненные файловые операции не дублировались.
    if (!declined && !ephemeral) {
        currentRunCompletedToolsJson = AgentRunCheckpointHelper.appendCompletedToolCall(
            existingJson = currentRunCompletedToolsJson,
            toolName = call.name,
            argsJson = call.arguments,
            succeeded = !isError
        )
        withContext(Dispatchers.IO) {
            runCatching {
                ChatDatabase.get(getApplication()).chatDao().upsertActiveAgentRun(
                    ActiveAgentRunEntity(
                        sessionId = sessionId,
                        userPrompt = checkpointUserPrompt,
                        stepIndex = currentRunStepIndex.coerceAtLeast(1),
                        statusText = title,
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

    // Появилась обратимая операция - обновляем состояние для кнопки
    // «Отменить последнее» в шапке. Читаем журнал только когда он реально
    // изменился, а не на каждом вызове инструмента.
    if (TrashStore.undoRefFromOutput(output) != null) {
        refreshTrash()
    }
}

