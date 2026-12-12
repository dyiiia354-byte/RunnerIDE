package com.runner.ide.tools

import android.content.Context
import com.runner.ide.data.SecureStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Конфигурация внешнего MCP-сервера (HTTP / Streamable HTTP / SSE JSON-RPC 2.0). */
data class McpServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val hasAuthToken: Boolean = false
) {
    /** Короткий slug для префикса инструментов `mcp__<slug>__<tool>`. */
    val slug: String
        get() = name.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_]+"), "_")
            .trim('_')
            .ifBlank { "server" }
            .take(24)
}

/** Инструмент, импортированный с внешнего MCP-сервера. */
data class McpToolDescriptor(
    val serverId: String,
    val serverName: String,
    val serverSlug: String,
    val remoteName: String,
    val description: String,
    val inputSchemaJson: String
) {
    /** Полное имя инструмента в ToolDispatcher с маркировкой внешнего MCP-источника. */
    val qualifiedToolName: String
        get() = "${McpClient.TOOL_PREFIX}${serverSlug}__${remoteName}"
}

/**
 * Базовый HTTP/SSE MCP-клиент (Model Context Protocol, JSON-RPC 2.0).
 *
 * - Хранит список серверов в SharedPreferences, а опциональные Bearer-токены — в [SecureStore].
 * - Выполняет handshake (`initialize`) и загрузку списка инструментов (`tools/list`).
 * - Вызывает удалённые инструменты (`tools/call`) и разбирает как JSON, так и SSE (`data: {...}`).
 * - Все импортированные MCP-инструменты маркируются как внешние/недоверенные.
 */
object McpClient {

    const val TOOL_PREFIX = "mcp__"

    private const val PREFS_NAME = "runner_mcp_servers"
    private const val KEY_SERVERS_JSON = "servers_json"
    private const val TOKEN_PREFIX = "mcp_token_"
    private const val PROTOCOL_VERSION = "2024-11-05"

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val rpcId = AtomicInteger(1)

    /** Кэш загруженных инструментов по serverId для быстрого подмешивания в ToolDispatcher. */
    private val cachedToolsByServer = ConcurrentHashMap<String, List<McpToolDescriptor>>()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun isMcpToolName(toolName: String): Boolean = toolName.startsWith(TOOL_PREFIX)

    fun loadServers(context: Context): List<McpServerConfig> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SERVERS_JSON, null) ?: return emptyList()
        return parseServersJson(raw)
    }

    fun saveServers(context: Context, servers: List<McpServerConfig>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SERVERS_JSON, serializeServersJson(servers)).apply()
    }

    fun addOrUpdateServer(
        context: Context,
        config: McpServerConfig,
        authToken: String? = null
    ): List<McpServerConfig> {
        val list = loadServers(context).toMutableList()
        val normalized = config.copy(
            name = config.name.trim().ifBlank { "MCP" },
            url = config.url.trim(),
            hasAuthToken = !authToken.isNullOrBlank() || (authToken == null && config.hasAuthToken)
        )
        val idx = list.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) list[idx] = normalized else list.add(normalized)
        saveServers(context, list)
        if (authToken != null) {
            if (authToken.isBlank()) {
                SecureStore.removeSecret(context, TOKEN_PREFIX + normalized.id)
            } else {
                SecureStore.putSecret(context, TOKEN_PREFIX + normalized.id, authToken.trim())
            }
        }
        return list
    }

    fun deleteServer(context: Context, serverId: String): List<McpServerConfig> {
        val updated = loadServers(context).filterNot { it.id == serverId }
        saveServers(context, updated)
        SecureStore.removeSecret(context, TOKEN_PREFIX + serverId)
        cachedToolsByServer.remove(serverId)
        return updated
    }

    fun getCachedTools(): List<McpToolDescriptor> =
        cachedToolsByServer.values.flatten()

    fun findCachedTool(qualifiedName: String): McpToolDescriptor? =
        cachedToolsByServer.values.asSequence().flatten().firstOrNull { it.qualifiedToolName == qualifiedName }

    internal fun setCachedToolsForTest(serverId: String, tools: List<McpToolDescriptor>) {
        cachedToolsByServer[serverId] = tools
    }

    internal fun clearCacheForTest() {
        cachedToolsByServer.clear()
    }

    internal fun serializeServersJson(servers: List<McpServerConfig>): String {
        val arr = JSONArray()
        for (s in servers) {
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("url", s.url)
                    put("enabled", s.enabled)
                    put("hasAuthToken", s.hasAuthToken)
                }
            )
        }
        return arr.toString()
    }

    internal fun parseServersJson(raw: String): List<McpServerConfig> = try {
        val arr = JSONArray(raw)
        val list = ArrayList<McpServerConfig>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val url = obj.optString("url").trim()
            if (url.isEmpty()) continue
            list.add(
                McpServerConfig(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = obj.optString("name").ifBlank { "MCP" },
                    url = url,
                    enabled = obj.optBoolean("enabled", true),
                    hasAuthToken = obj.optBoolean("hasAuthToken", false)
                )
            )
        }
        list
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * Подключается ко всем включённым MCP-серверам и обновляет кэш их инструментов.
     */
    suspend fun refreshAllEnabledServers(context: Context): Map<String, Result<List<McpToolDescriptor>>> {
        val servers = loadServers(context)
        val results = LinkedHashMap<String, Result<List<McpToolDescriptor>>>()
        val activeIds = servers.filter { it.enabled }.map { it.id }.toSet()
        cachedToolsByServer.keys.filter { it !in activeIds }.forEach { cachedToolsByServer.remove(it) }

        for (server in servers) {
            if (!server.enabled) continue
            val token = SecureStore.getSecret(context, TOKEN_PREFIX + server.id)
            val res = fetchTools(server, token)
            results[server.id] = res
            res.onSuccess { cachedToolsByServer[server.id] = it }
        }
        return results
    }

    /** Загружает список инструментов с конкретного MCP-сервера (`initialize` + `tools/list`). */
    suspend fun fetchTools(
        server: McpServerConfig,
        authToken: String? = null
    ): Result<List<McpToolDescriptor>> = withContext(Dispatchers.IO) {
        runCatching {
            require(server.url.startsWith("http://") || server.url.startsWith("https://")) {
                "URL MCP-сервера должен начинаться с http:// или https://"
            }
            // 1. Handshake initialize (некоторые простые серверы его не требуют, поэтому игнорируем soft-ошибку)
            runCatching {
                val initParams = JSONObject().apply {
                    put("protocolVersion", PROTOCOL_VERSION)
                    put("capabilities", JSONObject())
                    put(
                        "clientInfo",
                        JSONObject().apply {
                            put("name", "RunnerIDE")
                            put("version", "2.0")
                        }
                    )
                }
                sendRpc(server.url, "initialize", initParams, authToken)
            }

            // 2. Запрос tools/list
            val listResp = sendRpc(server.url, "tools/list", JSONObject(), authToken)
            val tools = parseToolsListResponse(server, listResp)
            cachedToolsByServer[server.id] = tools
            tools
        }
    }

    /** Вызывает инструмент на внешнем MCP-сервере (`tools/call`). */
    suspend fun callTool(
        context: Context,
        qualifiedToolName: String,
        argumentsJson: String
    ): String = withContext(Dispatchers.IO) {
        val descriptor = findCachedTool(qualifiedToolName)
            ?: return@withContext "Ошибка MCP: инструмент $qualifiedToolName не найден в кэше. Обновите список MCP-инструментов в настройках."
        val server = loadServers(context).firstOrNull { it.id == descriptor.serverId && it.enabled }
            ?: return@withContext "Ошибка MCP: сервер «${descriptor.serverName}» отключён или удалён."
        val token = SecureStore.getSecret(context, TOKEN_PREFIX + server.id)

        try {
            val argsObj = if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
            val params = JSONObject().apply {
                put("name", descriptor.remoteName)
                put("arguments", argsObj)
            }
            val resp = sendRpc(server.url, "tools/call", params, token)
            formatToolCallResponse(descriptor, resp)
        } catch (e: Exception) {
            "Ошибка MCP [${descriptor.serverName}/${descriptor.remoteName}]: ${e.message ?: "сбой вызова"}"
        }
    }

    internal fun parseToolsListResponse(
        server: McpServerConfig,
        rpcResponse: JSONObject
    ): List<McpToolDescriptor> {
        rpcResponse.optJSONObject("error")?.let { err ->
            throw IllegalStateException(err.optString("message", "Ошибка JSON-RPC tools/list"))
        }
        val resultObj = rpcResponse.optJSONObject("result") ?: rpcResponse
        val arr = resultObj.optJSONArray("tools") ?: return emptyList()
        val list = ArrayList<McpToolDescriptor>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val remoteName = obj.optString("name").trim()
            if (remoteName.isEmpty()) continue
            val desc = obj.optString("description").trim()
            val schema = obj.optJSONObject("inputSchema") ?: JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject())
            }
            list.add(
                McpToolDescriptor(
                    serverId = server.id,
                    serverName = server.name,
                    serverSlug = server.slug,
                    remoteName = remoteName,
                    description = desc.ifBlank { "Внешний инструмент MCP (${server.name})" },
                    inputSchemaJson = schema.toString()
                )
            )
        }
        return list
    }

    internal fun formatToolCallResponse(
        descriptor: McpToolDescriptor,
        rpcResponse: JSONObject
    ): String {
        rpcResponse.optJSONObject("error")?.let { err ->
            return "Ошибка MCP [${descriptor.serverName}/${descriptor.remoteName}]: ${err.optString("message", err.toString())}"
        }
        val result = rpcResponse.optJSONObject("result") ?: return rpcResponse.toString()
        val isError = result.optBoolean("isError", false)
        val contentArr = result.optJSONArray("content")
        val text = if (contentArr != null && contentArr.length() > 0) {
            buildString {
                for (i in 0 until contentArr.length()) {
                    val item = contentArr.optJSONObject(i) ?: continue
                    val part = item.optString("text").ifBlank { item.toString() }
                    if (isNotEmpty()) appendLine()
                    append(part)
                }
            }
        } else {
            result.toString()
        }
        val prefix = if (isError) {
            "[Внешний MCP: ${descriptor.serverName} — ОШИБКА]\n"
        } else {
            "[Внешний MCP: ${descriptor.serverName} / ${descriptor.remoteName}]\n"
        }
        return prefix + text.take(16_000)
    }

    /** Извлекает JSON-RPC ответ из обычного JSON или SSE-потока (`data: {...}`). */
    internal fun extractJsonFromHttpOrSse(rawBody: String): JSONObject {
        val trimmed = rawBody.trim()
        if (trimmed.startsWith("{")) {
            return JSONObject(trimmed)
        }
        val dataLines = trimmed.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("data:") }
            .map { it.removePrefix("data:").trim() }
            .filter { it.startsWith("{") }
            .toList()
        if (dataLines.isNotEmpty()) {
            return JSONObject(dataLines.last())
        }
        throw IllegalStateException("MCP-сервер вернул нераспознанный ответ: ${trimmed.take(160)}")
    }

    private fun sendRpc(
        url: String,
        method: String,
        params: JSONObject,
        authToken: String?
    ): JSONObject {
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", rpcId.getAndIncrement())
            put("method", method)
            put("params", params)
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA))
        if (!authToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer ${authToken.trim()}")
        }
        client.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(200)}")
            }
            return extractJsonFromHttpOrSse(raw)
        }
    }
}
