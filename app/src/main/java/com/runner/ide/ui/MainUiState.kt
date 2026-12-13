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


enum class MessageRole {
    USER,
    ASSISTANT,
    TOOL_EXECUTION,
    SYSTEM_INFO,
    /** Короткая реплика модели перед инструментами: «Сейчас проверю новости». */
    NARRATION,
    /** Карточка плана шагов: составляется до исполнения, ждёт подтверждения. */
    PLAN
}

/** Что предложить пользователю прямо в баннере. */
enum class MessageAction {
    OPEN_SETTINGS,
    OPEN_MODELS,
    GRANT_STORAGE,
    /** Сухой прогон закончился: запустить ту же задачу по-настоящему. */
    EXECUTE_DRY_RUN,
    /** Ошибка похожа на сетевую: предложить проверить соединение. */
    TEST_CONNECTION
}

/**
 * Решение пользователя по опасной операции.
 * selectedIds заполняется только для операций со списком объектов:
 * null означает «подтверждено целиком».
 * remember - пользователь попросил больше не спрашивать именно это действие.
 */
data class ConfirmationDecision(
    val approved: Boolean,
    val selectedIds: Set<String>? = null,
    val remember: Boolean = false
)

data class ConfirmationRequest(
    val id: String = UUID.randomUUID().toString(),
    val toolName: String,
    val title: String,
    val details: String,
    val warning: String,
    val preview: String = "",
    /** Файлы, которые можно снять галочкой. Пусто - дробить нечего. */
    val items: List<ToolDispatcher.ActionItem> = emptyList(),
    /**
     * Есть ли смысл предлагать «больше не спрашивать».
     *
     * Ложь, когда аргументы операции не опознать: пустая подпись склеила бы
     * в одно разрешение все вызовы инструмента, и галочка стала бы обещанием,
     * которого приложение не держит.
     */
    val canRemember: Boolean = true,
    val onDecision: (ConfirmationDecision) -> Unit
)

/** Интерактивный вопрос агента пользователю (инструмент `ask_user`). */
data class AskUserRequest(
    val id: String = UUID.randomUUID().toString(),
    val question: String,
    val options: List<String> = emptyList(),
    val allowCustom: Boolean = true,
    val allowSkip: Boolean = true,
    val onAnswer: (answer: String?, skipped: Boolean) -> Unit
)

/** Предупреждение о конфликте при откате задачи: пользователь правил файл вручную после агента. */
data class PendingRollbackConfirmation(
    val title: String,
    val conflicts: List<com.runner.ide.tools.TrashStore.RollbackConflict>,
    val onConfirm: () -> Unit
)

data class ConnectionTestState(
    val isTesting: Boolean = false,
    val result: ConnectionTestResult? = null
)

/**
 * План шагов на подтверждении у пользователя.
 * steps - распарсенные шаги, rawText - исходный текст модели.
 */
data class PlanProposal(
    val id: String = UUID.randomUUID().toString(),
    val steps: List<String>,
    val rawText: String,
    val onDecision: (Boolean) -> Unit
)

/** SharedPreferences для одноразовых first-run флагов (общий с настройками). */
internal const val STORAGE_PREFS = "runner_settings"

/** First-run диалог разрешений уже показывали. */
internal const val KEY_STORAGE_PROMPT_SHOWN = "storage_prompt_shown"

/** Маркер «инструменты не нужны» в ответе планировщика. */
internal const val NO_TOOLS_MARKER = "БЕЗ_ИНСТРУМЕНТОВ"

/** Потолок шагов в плане (лимит исполнения всё равно задаёт maxSteps). */
internal const val MAX_PLAN_STEPS = 30

/**
 * Сколько одинаковых вызовов ПОДРЯД терпим, прежде чем решить, что модель
 * зациклилась. Тексты «не повторяй операцию» в промпте - просьба к модели,
 * а не защита: без счётчика зациклившаяся модель просто выжигает maxSteps,
 * и пользователь видит «достигнут лимит» без причины.
 */
internal const val LOOP_REPEAT_LIMIT = 3

/**
 * Предел памяти для набора «недоверенных» строк за сессию. Набор живёт весь
 * сеанс и без предела рос бы с каждым прочитанным файлом. Держим последние:
 * актуальная защита не должна незаметно съедать память.
 */
internal const val UNTRUSTED_LINES_LIMIT = 2_000

/** Сколько символов живых размышлений держать для UI. */
internal const val REASONING_LIVE_LIMIT = 4_000

/** Предел длины реплики-нарратива в ленте. */
internal const val NARRATION_MAX_CHARS = 1_200

/** Добавка к системному промпту на один ход с включённым «Думать». */
internal const val THINKING_TURN_NOTE =
    "РЕЖИМ «ДУМАТЬ»: продумай задачу тщательно, проверь свои выводы и результаты инструментов. " +
            "Не выводи служебные рассуждения в ответ, если пользователь их не просил."

/** Потолок инструкций проекта из RUNNER.md, которые попадают в системный промпт. */
internal const val MAX_PROJECT_INSTRUCTIONS_CHARS = 8_000

/** Потолок длины сводки при /compact. */
internal const val COMPACT_SUMMARY_MAX_TOKENS = 4_000

/** Начало системного сообщения со сводкой после /compact. */
internal const val COMPACT_SUMMARY_MARKER = "Сводка предыдущего диалога"

/** Сколько раз просим модель продолжить, если она закончила ход обещанием. */
internal const val MAX_PREFATORY_NUDGES = 2

/** Подсказка модели после служебного «сейчас посмотрю» без вызова инструмента. */
internal const val PREFATORY_NUDGE_TEXT =
    "СЛУЖЕБНАЯ ПРОВЕРКА: продолжай выполнение задачи. Предыдущий ответ был только " +
            "обещанием действия. Вызови нужный инструмент или дай окончательный результат."

/** Сколько раз просим модель не сдаваться после текстового отказа без инструментов. */
internal const val MAX_CAPABILITY_NUDGES = 1

internal const val CAPABILITY_NUDGE_TEXT =
    "СЛУЖЕБНАЯ ПРОВЕРКА: ты ответил отказом, но не вызвал ни одного инструмента. " +
            "Посмотри блок «СОСТОЯНИЕ УСТРОЙСТВА» и список доступных инструментов. " +
            "Попробуй другой законный способ: другой инструмент, другой путь, shell, поиск " +
            "Если действительно нужен доступ, назови конкретный тумблер или " +
            "разрешение. Не повторяй общий отказ."

internal val CAPABILITY_REFUSAL_MARKERS = listOf(
    "нет доступа", "не имею доступа", "нет прав", "не могу", "не умею",
    "не поддерживается", "невозможно", "не разрешено", "не удалось",
    "access denied", "not supported", "cannot", "can't"
)

internal val ACTIONABLE_PROMPT_HINTS = listOf(
    "открой", "запусти", "включи", "выключи", "найди", "поищи", "проверь",
    "посмотри", "сделай", "создай", "напиши", "удали", "перемести", "скопируй",
    "установи", "скачай", "почини", "исправь", "собери", "настрой", "выполни",
    "покажи", "позвони", "набери", "отправь", "скинь", "прочитай", "разбери",
    "проанализируй", "сравни", "сгенерируй", "термукс", "termux", "shell", "команд",
    "файл", "папк", "скрипт", "сценарий", "ролик", "видео"
)


data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: MessageRole,
    val content: String,
    val imageUris: List<String> = emptyList(),
    /** Прикреплённые документы: PDF, DOCX, таблицы, текст и код. */
    val attachments: List<ChatAttachment> = emptyList(),
    val toolName: String? = null,
    val toolArgs: String? = null,
    val toolOutput: String? = null,
    /** Короткая сводка результата: «143 файла», «2.4 ГБ». */
    val toolSummary: String? = null,
    val isRunning: Boolean = false,
    val isError: Boolean = false,
    val isDeclined: Boolean = false,
    val action: MessageAction? = null,
    val timestamp: Long = System.currentTimeMillis(),
    /** Источники веб-поиска: показываются строкой под карточкой инструмента. */
    val sources: List<WebSource> = emptyList(),
    /** Файловые изменения шага: карточки «создан/изменён/удалён». */
    val fileChanges: List<FileChange> = emptyList(),
    /** Полное время ответа агента на задачу. */
    val durationMs: Long? = null,
    /** Время работы конкретного инструмента. */
    val toolDurationMs: Long? = null,
    /** Размышления thinking-модели - показываются под катом. */
    val reasoningText: String? = null,
    val reasoningMs: Long? = null,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val tokensPerSecond: Double? = null
)

