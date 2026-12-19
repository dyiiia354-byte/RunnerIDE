package com.runner.ide.tools

import android.content.Context
import com.runner.ide.data.AIResponseResult
import com.runner.ide.data.AppSettings
import com.runner.ide.data.GenerationMetrics
import com.runner.ide.data.OpenAIClient
import com.runner.ide.data.Provider
import org.json.JSONArray
import org.json.JSONObject

/** Параметры запуска изолированного субагента. */
data class SubAgentRequest(
    val role: String,
    val task: String,
    val modelOverride: String?,
    val maxSteps: Int
)

/** Результат выполнения субагента, возвращаемый основному агенту. */
data class SubAgentResult(
    val role: String,
    val model: String,
    val stepsUsed: Int,
    val promptTokens: Int,
    val completionTokens: Int,
    val summary: String,
    val error: String? = null
) {
    fun formatForParent(): String = buildString {
        appendLine("[Субагент: $role | модель: $model | шагов: $stepsUsed | токенов: ${promptTokens + completionTokens}]")
        if (!error.isNullOrBlank()) {
            appendLine("Статус: ошибка — $error")
        }
        append(summary.ifBlank { "Субагент завершил работу без текстового вывода." })
    }
}

/**
 * Изолированный раннер субагентов (`spawn_subagent`) поверх [OpenAIClient].
 *
 * Субагент получает собственный короткий контекст, специализацию ([SubAgentRequest.role])
 * и строго безопасный read-only набор инструментов ([SAFE_SUBAGENT_TOOLS]),
 * без рекурсивного вызова `spawn_subagent` и без мутирующих операций.
 */
object SubAgentRunner {

    const val MIN_STEPS = 1
    const val DEFAULT_STEPS = 4
    const val MAX_STEPS = 8
    private const val SUBAGENT_CONTEXT_BUDGET_CHARS = 32_000

    /** Инструменты, доступные субагенту (только чтение и поиск, без рекурсии). */
    val SAFE_SUBAGENT_TOOLS: Set<String> = setOf(
        "list_dir",
        "read_file",
        "read_file_range",
        "search_files",
        "get_folder_summary",
        "get_storage_summary",
        "web_search",
        "web_fetch",
        "use_skill",
        "memory_read",
        "mcp_list_resources",
        "mcp_read_resource"
    )

    fun parseRequest(argsJson: String): SubAgentRequest {
        val obj = runCatching {
            if (argsJson.isBlank()) JSONObject() else JSONObject(argsJson)
        }.getOrDefault(JSONObject())

        val role = obj.optString("role", "").trim().ifBlank { "Исследователь кода" }.take(64)
        val task = obj.optString("task", "").trim()
        val model = obj.optString("model", "").trim().takeIf { it.isNotEmpty() }
        val steps = obj.optInt("max_steps", DEFAULT_STEPS).coerceIn(MIN_STEPS, MAX_STEPS)
        return SubAgentRequest(
            role = role,
            task = task,
            modelOverride = model,
            maxSteps = steps
        )
    }

    suspend fun run(
        context: Context,
        apiClient: OpenAIClient,
        provider: Provider,
        defaultModel: String,
        settings: AppSettings,
        request: SubAgentRequest,
        shouldStop: () -> Boolean,
        onStatus: (String) -> Unit
    ): SubAgentResult {
        val modelName = request.modelOverride?.takeIf { it.isNotBlank() } ?: defaultModel
        if (request.task.isBlank()) {
            return SubAgentResult(
                role = request.role,
                model = modelName,
                stepsUsed = 0,
                promptTokens = 0,
                completionTokens = 0,
                summary = "",
                error = "Не передан параметр task для субагента."
            )
        }

        val workingDirNote = ToolDispatcher.defaultWorkingDir.takeIf { it.isNotBlank() }
            ?.let { "\nРабочая папка проекта: $it" }
            .orEmpty()

        val systemPrompt = buildString {
            appendLine("Ты — специализированный субагент Runner IDE в роли «${request.role}».")
            appendLine("Твоя задача: выполнить поручение главного агента, используя только доступные read-only инструменты.")
            appendLine("Не придумывай содержимое файлов — проверяй через read_file / read_file_range / search_files.")
            appendLine("В финальном ответе дай плотный, структурированный отчёт с конкретными путями, строками и выводами.")
            if (workingDirNote.isNotEmpty()) appendLine(workingDirNote)
        }

        val messages = JSONArray().apply {
            put(JSONObject().apply {
                put("role", "system")
                put("content", systemPrompt)
            })
            put(JSONObject().apply {
                put("role", "user")
                put("content", request.task)
            })
        }

        var promptTokens = 0
        var completionTokens = 0
        var lastText = ""
        var stepsUsed = 0

        for (step in 1..request.maxSteps) {
            if (shouldStop()) {
                return SubAgentResult(
                    role = request.role,
                    model = modelName,
                    stepsUsed = stepsUsed,
                    promptTokens = promptTokens,
                    completionTokens = completionTokens,
                    summary = lastText,
                    error = "Остановлено пользователем."
                )
            }
            stepsUsed = step
            onStatus("Субагент «${request.role}» · шаг $step/${request.maxSteps}")

            val metrics = GenerationMetrics()
            val response = apiClient.sendChatCompletion(
                baseUrl = provider.baseUrl,
                apiKey = provider.apiKey,
                modelName = modelName,
                messages = messages,
                reverseProxyUrl = settings.reverseProxyUrl,
                connectTimeoutSeconds = settings.connectTimeoutSeconds,
                responseTimeoutSeconds = settings.responseTimeoutSeconds,
                customHeaders = settings.customHeaders,
                temperature = settings.temperature.toDouble(),
                maxTokens = settings.maxOutputTokens,
                streaming = false,
                metrics = metrics,
                withTools = true,
                toolNames = SAFE_SUBAGENT_TOOLS,
                liveMode = false,
                contextBudgetChars = SUBAGENT_CONTEXT_BUDGET_CHARS,
                providerKind = provider.kind
            )

            promptTokens += metrics.promptTokens.coerceAtLeast(0)
            completionTokens += metrics.completionTokens.coerceAtLeast(0)

            when (response) {
                is AIResponseResult.Error -> {
                    return SubAgentResult(
                        role = request.role,
                        model = modelName,
                        stepsUsed = stepsUsed,
                        promptTokens = promptTokens,
                        completionTokens = completionTokens,
                        summary = lastText,
                        error = response.message
                    )
                }

                is AIResponseResult.Text -> {
                    lastText = response.content.trim()
                    return SubAgentResult(
                        role = request.role,
                        model = modelName,
                        stepsUsed = stepsUsed,
                        promptTokens = promptTokens,
                        completionTokens = completionTokens,
                        summary = lastText
                    )
                }

                is AIResponseResult.ToolCalls -> {
                    if (response.text.isNotBlank()) {
                        lastText = response.text.trim()
                    }
                    val callsJson = JSONArray()
                    response.calls.forEach { tc ->
                        callsJson.put(JSONObject().apply {
                            put("id", tc.id)
                            put("type", "function")
                            put("function", JSONObject().apply {
                                put("name", tc.name)
                                put("arguments", tc.arguments)
                            })
                        })
                    }
                    messages.put(JSONObject().apply {
                        put("role", "assistant")
                        put("content", response.text)
                        put("tool_calls", callsJson)
                    })

                    for (tc in response.calls) {
                        if (shouldStop()) break
                        val cleanName = tc.name.substringAfterLast(":")
                        val toolOutput = if (cleanName !in SAFE_SUBAGENT_TOOLS) {
                            "Отказ: инструмент '$cleanName' недоступен субагенту (разрешены только read-only инструменты)."
                        } else {
                            ToolDispatcher.execute(
                                toolName = cleanName,
                                argumentsJson = tc.arguments,
                                context = context,
                                webSearchApiKey = settings.webSearchApiKey
                            ).take(12_000)
                        }
                        messages.put(JSONObject().apply {
                            put("role", "tool")
                            put("tool_call_id", tc.id)
                            put("content", toolOutput)
                        })
                    }
                }
            }
        }

        return SubAgentResult(
            role = request.role,
            model = modelName,
            stepsUsed = stepsUsed,
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            summary = lastText.ifBlank {
                "Достигнут лимит шагов субагента (${request.maxSteps}) без финального резюме."
            }
        )
    }
}
