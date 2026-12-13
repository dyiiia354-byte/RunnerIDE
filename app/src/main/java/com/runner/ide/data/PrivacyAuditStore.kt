package com.runner.ide.data

import com.runner.ide.util.SecretRedactor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Категория источника данных, отправленных внешнему AI-провайдеру. */
enum class DisclosureKind(val label: String) {
    READ_FILE("Чтение файла"),
    READ_FILE_RANGE("Диапазон строк файла"),
    ATTACHMENT("Вложение документа"),
    IMAGE("Изображение (Vision)"),
    PROJECT_INSTRUCTIONS("Инструкции проекта (RUNNER.md)"),
    MCP_RESOURCE("Внешний ресурс MCP")
}

/** Запись аудита Панели приватности: какой файл/ресурс и какого объёма ушёл в контекст провайдера. */
data class DisclosedContextItem(
    val id: String = UUID.randomUUID().toString(),
    val sessionId: String,
    val pathOrName: String,
    val kind: DisclosureKind,
    val lineRange: String? = null,
    val charsSent: Int,
    val providerName: String,
    val endpointHost: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isIncognito: Boolean = false
)

/** Запись Инспектора запросов: замаскированный сырой HTTP-запрос и ответ провайдера. */
data class InspectedApiExchange(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val providerName: String,
    val modelName: String,
    val protocol: String,
    val method: String,
    val url: String,
    val maskedRequestHeaders: Map<String, String>,
    val maskedRequestBody: String,
    val statusCode: Int?,
    val durationMs: Long,
    val maskedResponseHeaders: Map<String, String>,
    val maskedRawResponse: String,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val cacheReadTokens: Int? = null,
    val cacheWriteTokens: Int? = null,
    val isIncognito: Boolean = false
)

/** Разбивка текущего контекста диалога по категориям для Панели приватности. */
data class ContextPrivacyBreakdown(
    val systemChars: Int,
    val filesAndToolsChars: Int,
    val dialogChars: Int,
    val totalChars: Int,
    val estimatedTokens: Int,
    val uniqueFilesCount: Int,
    val uniqueHosts: List<String>
)

/**
 * In-memory хранилище Инспектора запросов и Панели приватности.
 *
 * - Хранит данные исключительно в оперативной памяти (сырые промпты и ответы никогда не пишутся на диск).
 * - Обязательно маскирует API-ключи, токены и секретные заголовки до сохранения записи.
 * - При выходе из временного (инкогнито) чата все связанные записи мгновенно вычищаются через [purgeIncognito].
 */
object PrivacyAuditStore {

    const val MAX_EXCHANGES = 25
    const val MAX_DISCLOSURES = 160
    private const val MAX_BODY_SNAPSHOT_CHARS = 48_000

    private val lock = Any()

    private val SENSITIVE_HEADER_KEYWORDS = listOf(
        "authorization",
        "api-key",
        "apikey",
        "token",
        "secret",
        "password",
        "cookie",
        "cf-access-client-secret"
    )

    private val anthropicKeyPattern = Regex("""\bsk-ant-[A-Za-z0-9_\-]{10,}""")
    private val base64DataUriPattern = Regex("""data:image/[A-Za-z0-9.+-]+;base64,[A-Za-z0-9+/=]{120,}""")

    private val _exchanges = MutableStateFlow<List<InspectedApiExchange>>(emptyList())
    val exchanges: StateFlow<List<InspectedApiExchange>> = _exchanges.asStateFlow()

    private val _disclosures = MutableStateFlow<List<DisclosedContextItem>>(emptyList())
    val disclosures: StateFlow<List<DisclosedContextItem>> = _disclosures.asStateFlow()

    /** Контекст текущего активного запроса (прокидывается из ViewModel перед вызовом клиента). */
    @Volatile
    var activeSessionId: String = ""

    @Volatile
    var activeProviderLabel: String = ""

    @Volatile
    var activeIsIncognito: Boolean = false

    /** Маскирует отдельное секретное значение (оставляет только короткий безопасный маркер). */
    fun maskSecretValue(secret: String): String {
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length < 12) return "***REDACTED***"
        return "${trimmed.take(3)}***${trimmed.takeLast(2)}"
    }

    /** Маскирует чувствительные HTTP-заголовки и любые переданные [explicitSecrets]. */
    fun maskHeaders(
        headers: Map<String, String>,
        explicitSecrets: Collection<String> = emptyList()
    ): Map<String, String> {
        if (headers.isEmpty()) return emptyMap()
        val cleanSecrets = explicitSecrets.map { it.trim() }.filter { it.length >= 4 }.distinct()
        val masked = LinkedHashMap<String, String>(headers.size)
        for ((name, rawValue) in headers) {
            val lower = name.lowercase()
            val isSensitiveHeader = SENSITIVE_HEADER_KEYWORDS.any { kw -> lower.contains(kw) }
            val value = if (isSensitiveHeader) {
                when {
                    rawValue.startsWith("Bearer ", ignoreCase = true) ->
                        "Bearer " + maskSecretValue(rawValue.substring(7))
                    rawValue.startsWith("Basic ", ignoreCase = true) ->
                        "Basic ***REDACTED***"
                    else -> maskSecretValue(rawValue)
                }
            } else {
                scrubText(rawValue, cleanSecrets)
            }
            masked[name] = value
        }
        return masked
    }

    /** Маскирует секреты и сжимает гигантские base64-картинки в теле запроса/ответа. */
    fun maskBodyText(
        raw: String,
        explicitSecrets: Collection<String> = emptyList(),
        maxChars: Int = MAX_BODY_SNAPSHOT_CHARS
    ): String {
        if (raw.isEmpty()) return ""
        val cleanSecrets = explicitSecrets.map { it.trim() }.filter { it.length >= 4 }.distinct()
        val withoutHugeImages = base64DataUriPattern.replace(raw) { m ->
            val header = m.value.substringBefore(",")
            "$header,<base64_image_${m.value.length}_chars>"
        }
        val capped = if (withoutHugeImages.length > maxChars) {
            withoutHugeImages.take(maxChars) + "\n… [обрезано ${withoutHugeImages.length - maxChars} симв.]"
        } else {
            withoutHugeImages
        }
        return scrubText(capped, cleanSecrets)
    }

    private fun scrubText(input: String, explicitSecrets: List<String>): String {
        var out = input
        for (secret in explicitSecrets) {
            if (out.contains(secret)) {
                out = out.replace(secret, "***REDACTED***")
            }
        }
        out = anthropicKeyPattern.replace(out, "sk-ant-...***")
        return SecretRedactor.redact(out)
    }

    fun recordExchange(
        providerName: String,
        modelName: String,
        protocol: String,
        method: String,
        url: String,
        requestHeaders: Map<String, String>,
        requestBody: String,
        statusCode: Int?,
        durationMs: Long,
        responseHeaders: Map<String, String> = emptyMap(),
        rawResponse: String,
        explicitSecrets: Collection<String> = emptyList(),
        promptTokens: Int? = null,
        completionTokens: Int? = null,
        cacheReadTokens: Int? = null,
        cacheWriteTokens: Int? = null,
        isIncognito: Boolean = activeIsIncognito
    ): InspectedApiExchange {
        val entry = InspectedApiExchange(
            providerName = providerName.ifBlank { extractHost(url).ifBlank { "API" } },
            modelName = modelName,
            protocol = protocol,
            method = method,
            url = scrubText(url, explicitSecrets.map { it.trim() }.filter { it.length >= 4 }),
            maskedRequestHeaders = maskHeaders(requestHeaders, explicitSecrets),
            maskedRequestBody = maskBodyText(requestBody, explicitSecrets),
            statusCode = statusCode,
            durationMs = durationMs.coerceAtLeast(0L),
            maskedResponseHeaders = maskHeaders(responseHeaders, explicitSecrets),
            maskedRawResponse = maskBodyText(rawResponse, explicitSecrets),
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            cacheReadTokens = cacheReadTokens,
            cacheWriteTokens = cacheWriteTokens,
            isIncognito = isIncognito
        )
        synchronized(lock) {
            _exchanges.value = (listOf(entry) + _exchanges.value).take(MAX_EXCHANGES)
        }
        return entry
    }

    fun recordDisclosure(
        sessionId: String,
        pathOrName: String,
        kind: DisclosureKind,
        charsSent: Int,
        providerName: String,
        endpointUrl: String,
        lineRange: String? = null,
        isIncognito: Boolean = activeIsIncognito
    ): DisclosedContextItem {
        val cleanPath = pathOrName.trim()
        val host = extractHost(endpointUrl).ifBlank { "local" }
        val item = DisclosedContextItem(
            sessionId = sessionId,
            pathOrName = cleanPath,
            kind = kind,
            lineRange = lineRange?.takeIf { it.isNotBlank() },
            charsSent = charsSent.coerceAtLeast(0),
            providerName = providerName.ifBlank { host },
            endpointHost = host,
            isIncognito = isIncognito
        )
        synchronized(lock) {
            _disclosures.value = (listOf(item) + _disclosures.value).take(MAX_DISCLOSURES)
        }
        return item
    }

    /** Вычисляет структуру текущего контекста для Панели приватности. */
    fun analyzeConversationContext(
        conversationJson: JSONArray,
        sessionId: String? = null
    ): ContextPrivacyBreakdown {
        var systemChars = 0
        var filesAndToolsChars = 0
        var dialogChars = 0

        for (i in 0 until conversationJson.length()) {
            val msg = conversationJson.optJSONObject(i) ?: continue
            val role = msg.optString("role")
            val contentLen = estimateMessageContentChars(msg)
            when (role) {
                "system" -> systemChars += contentLen
                "tool" -> filesAndToolsChars += contentLen
                "user" -> {
                    val rawText = msg.opt("content")?.toString().orEmpty()
                    if (rawText.contains("--- Содержимое приложенных файлов ---") ||
                        rawText.contains("data:image/")
                    ) {
                        filesAndToolsChars += contentLen
                    } else {
                        dialogChars += contentLen
                    }
                }
                else -> dialogChars += contentLen
            }
        }

        val total = systemChars + filesAndToolsChars + dialogChars
        val relevant = _disclosures.value.filter { sessionId.isNullOrBlank() || it.sessionId == sessionId }
        val uniqueFiles = relevant.map { it.pathOrName }.filter { it.isNotBlank() }.distinct().size
        val uniqueHosts = relevant.map { it.endpointHost }.filter { it.isNotBlank() }.distinct()

        return ContextPrivacyBreakdown(
            systemChars = systemChars,
            filesAndToolsChars = filesAndToolsChars,
            dialogChars = dialogChars,
            totalChars = total,
            estimatedTokens = (total / 3.8).toInt(),
            uniqueFilesCount = uniqueFiles,
            uniqueHosts = uniqueHosts
        )
    }

    private fun estimateMessageContentChars(msg: JSONObject): Int {
        val content = msg.opt("content")
        val contentChars = when (content) {
            is String -> content.length
            is JSONArray -> {
                var sum = 0
                for (i in 0 until content.length()) {
                    val part = content.optJSONObject(i) ?: continue
                    sum += part.optString("text").length
                    if (part.optString("type") == "image_url") sum += 1200
                }
                sum
            }
            else -> 0
        }
        val toolCallsChars = msg.optJSONArray("tool_calls")?.toString()?.length ?: 0
        return contentChars + toolCallsChars
    }

    /** Удаляет все записи временных (инкогнито) сессий при закрытии инкогнито-чата. */
    fun purgeIncognito() {
        synchronized(lock) {
            _exchanges.value = _exchanges.value.filterNot { it.isIncognito }
            _disclosures.value = _disclosures.value.filterNot { it.isIncognito }
        }
    }

    fun clearExchanges() {
        synchronized(lock) { _exchanges.value = emptyList() }
    }

    fun clearDisclosures() {
        synchronized(lock) { _disclosures.value = emptyList() }
    }

    fun clearAll() {
        synchronized(lock) {
            _exchanges.value = emptyList()
            _disclosures.value = emptyList()
        }
    }
}
