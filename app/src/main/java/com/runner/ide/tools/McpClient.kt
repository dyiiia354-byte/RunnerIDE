package com.runner.ide.tools

import android.content.Context
import com.runner.ide.data.DisclosureKind
import com.runner.ide.data.PrivacyAuditStore
import com.runner.ide.data.SecureStore
import com.runner.ide.data.parseCustomHeaders
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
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

/** Конфигурация внешнего MCP-сервера (Streamable HTTP / SSE JSON-RPC 2.0). */
data class McpServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val hasAuthToken: Boolean = false,
    /** Заданы ли кастомные HTTP-заголовки (например, Cloudflare Access / прокси) в Keystore. */
    val hasCustomHeaders: Boolean = false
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
 * Streamable HTTP / SSE MCP-клиент (Model Context Protocol `2025-03-26`, совместим с `2024-11-05`).
 *
 * - Поддерживает `Mcp-Session-Id` (захват при `initialize`, отправка на последующих вызовах
 *   и автопереинициализация при истечении сессии HTTP 404).
 * - Хранит Bearer-токены и кастомные HTTP-заголовки (Cloudflare Access и др.) в [SecureStore].
 * - Поддерживает `tools/list`, `tools/call`, `resources/list`, `resources/read`, `prompts/list`, `prompts/get`.
 */
object McpClient {

    const val TOOL_PREFIX = "mcp__"
    const val PROTOCOL_VERSION = "2025-03-26"
    const val MCP_SESSION_HEADER = "Mcp-Session-Id"

    private const val PREFS_NAME = "runner_mcp_servers"
    private const val KEY_SERVERS_JSON = "servers_json"
    private const val TOKEN_PREFIX = "mcp_token_"
    private const val HEADERS_PREFIX = "mcp_headers_"

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    private val rpcId = AtomicInteger(1)

    private val cachedToolsByServer = ConcurrentHashMap<String, List<McpToolDescriptor>>()
    private val cachedResourcesByServer = ConcurrentHashMap<String, List<McpResourceDescriptor>>()
    private val cachedPromptsByServer = ConcurrentHashMap<String, List<McpPromptDescriptor>>()
    private val sessionIdByServer = ConcurrentHashMap<String, String>()

    private class McpSessionExpiredException(message: String) : RuntimeException(message)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun isMcpToolName(toolName: String): Boolean = toolName.startsWith(TOOL_PREFIX)

    fun getSessionId(serverId: String): String? = sessionIdByServer[serverId]

    internal fun setSessionIdForTest(serverId: String, sessionId: String?) {
        if (sessionId.isNullOrBlank()) sessionIdByServer.remove(serverId)
        else sessionIdByServer[serverId] = sessionId.trim()
    }

    internal fun extractSessionIdFromHeaders(headers: Headers): String? {
        headers[MCP_SESSION_HEADER]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        val matchName = headers.names().firstOrNull { it.equals(MCP_SESSION_HEADER, ignoreCase = true) }
        return matchName?.let { headers[it]?.trim()?.takeIf { s -> s.isNotEmpty() } }
    }

    fun loadServers(context: Context): List<McpServerConfig> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SERVERS_JSON, null) ?: return emptyList()
        return parseServersJson(raw)
    }

    fun saveServers(context: Context, servers: List<McpServerConfig>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SERVERS_JSON, serializeServersJson(servers)).apply()
    }

    fun getCustomHeadersRaw(context: Context, serverId: String): String =
        SecureStore.getSecret(context, HEADERS_PREFIX + serverId).orEmpty()

    fun addOrUpdateServer(
        context: Context,
        config: McpServerConfig,
        authToken: String? = null,
        customHeaders: String? = null
    ): List<McpServerConfig> {
        val list = loadServers(context).toMutableList()
        val hasToken = when {
            authToken == null -> config.hasAuthToken
            authToken.isBlank() -> false
            else -> true
        }
        val hasHeaders = when {
            customHeaders == null -> config.hasCustomHeaders
            customHeaders.isBlank() -> false
            else -> true
        }
        val normalized = config.copy(
            name = config.name.trim().ifBlank { "MCP" },
            url = config.url.trim(),
            hasAuthToken = hasToken,
            hasCustomHeaders = hasHeaders
        )
        val idx = list.indexOfFirst { it.id == normalized.id }
        if (idx >= 0) list[idx] = normalized else list.add(normalized)
        saveServers(context, list)

        if (authToken != null) {
            if (authToken.isBlank()) SecureStore.removeSecret(context, TOKEN_PREFIX + normalized.id)
            else SecureStore.putSecret(context, TOKEN_PREFIX + normalized.id, authToken.trim())
        }
        if (customHeaders != null) {
            if (customHeaders.isBlank()) SecureStore.removeSecret(context, HEADERS_PREFIX + normalized.id)
            else SecureStore.putSecret(context, HEADERS_PREFIX + normalized.id, customHeaders.trim())
        }
        // При изменении параметров сервера сбрасываем активный Mcp-Session-Id для чистого handshake
        sessionIdByServer.remove(normalized.id)
        return list
    }

    fun deleteServer(context: Context, serverId: String): List<McpServerConfig> {
        val updated = loadServers(context).filterNot { it.id == serverId }
        saveServers(context, updated)
        SecureStore.removeSecret(context, TOKEN_PREFIX + serverId)
        SecureStore.removeSecret(context, HEADERS_PREFIX + serverId)
        cachedToolsByServer.remove(serverId)
        cachedResourcesByServer.remove(serverId)
        cachedPromptsByServer.remove(serverId)
        sessionIdByServer.remove(serverId)
        return updated
    }

    fun getCachedTools(): List<McpToolDescriptor> =
        cachedToolsByServer.values.flatten()

    fun getCachedResources(): List<McpResourceDescriptor> =
        cachedResourcesByServer.values.flatten()

    fun getCachedPrompts(): List<McpPromptDescriptor> =
        cachedPromptsByServer.values.flatten()

    fun findCachedTool(qualifiedName: String): McpToolDescriptor? =
        cachedToolsByServer.values.asSequence().flatten().firstOrNull { it.qualifiedToolName == qualifiedName }

    internal fun setCachedToolsForTest(serverId: String, tools: List<McpToolDescriptor>) {
        cachedToolsByServer[serverId] = tools
    }

    internal fun setCachedResourcesForTest(serverId: String, resources: List<McpResourceDescriptor>) {
        cachedResourcesByServer[serverId] = resources
    }

    internal fun setCachedPromptsForTest(serverId: String, prompts: List<McpPromptDescriptor>) {
        cachedPromptsByServer[serverId] = prompts
    }

    internal fun clearCacheForTest() {
        cachedToolsByServer.clear()
        cachedResourcesByServer.clear()
        cachedPromptsByServer.clear()
        sessionIdByServer.clear()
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
                    put("hasCustomHeaders", s.hasCustomHeaders)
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
                    hasAuthToken = obj.optBoolean("hasAuthToken", false),
                    hasCustomHeaders = obj.optBoolean("hasCustomHeaders", false)
                )
            )
        }
        list
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * Подключается ко всем включённым MCP-серверам и обновляет кэш их инструментов, ресурсов и промптов.
     */
    suspend fun refreshAllEnabledServers(context: Context): Map<String, Result<List<McpToolDescriptor>>> {
        val servers = loadServers(context)
        val results = LinkedHashMap<String, Result<List<McpToolDescriptor>>>()
        val activeIds = servers.filter { it.enabled }.map { it.id }.toSet()
        cachedToolsByServer.keys.filter { it !in activeIds }.forEach { cachedToolsByServer.remove(it) }
        cachedResourcesByServer.keys.filter { it !in activeIds }.forEach { cachedResourcesByServer.remove(it) }
        cachedPromptsByServer.keys.filter { it !in activeIds }.forEach { cachedPromptsByServer.remove(it) }

        for (server in servers) {
            if (!server.enabled) continue
            val token = SecureStore.getSecret(context, TOKEN_PREFIX + server.id)
            val headers = SecureStore.getSecret(context, HEADERS_PREFIX + server.id)
            val res = fetchTools(server, token, headers)
            results[server.id] = res
            res.onSuccess { cachedToolsByServer[server.id] = it }
            // Мягко опрашиваем resources/list и prompts/list (не все серверы их реализуют)
            fetchResources(server, token, headers).onSuccess { cachedResourcesByServer[server.id] = it }
            fetchPrompts(server, token, headers).onSuccess { cachedPromptsByServer[server.id] = it }
        }
        return results
    }

    /** Загружает список инструментов с конкретного MCP-сервера (`initialize` + `tools/list`). */
    suspend fun fetchTools(
        server: McpServerConfig,
        authToken: String? = null,
        customHeaders: String? = null
    ): Result<List<McpToolDescriptor>> = withContext(Dispatchers.IO) {
        runCatching {
            validateServerUrl(server.url)
            ensureInitialized(server, authToken, customHeaders, forceReinit = false)
            val listResp = sendRpcWithSessionRetry(server, "tools/list", JSONObject(), authToken, customHeaders)
            val tools = parseToolsListResponse(server, listResp)
            cachedToolsByServer[server.id] = tools
            tools
        }
    }

    /** Загружает список ресурсов с MCP-сервера (`resources/list`). */
    suspend fun fetchResources(
        server: McpServerConfig,
        authToken: String? = null,
        customHeaders: String? = null
    ): Result<List<McpResourceDescriptor>> = withContext(Dispatchers.IO) {
        runCatching {
            validateServerUrl(server.url)
            ensureInitialized(server, authToken, customHeaders, forceReinit = false)
            val resp = sendRpcWithSessionRetry(server, "resources/list", JSONObject(), authToken, customHeaders)
            val resources = McpResourcesAndPrompts.parseResourcesListResponse(server, resp)
            cachedResourcesByServer[server.id] = resources
            resources
        }
    }

    /** Загружает список промптов с MCP-сервера (`prompts/list`). */
    suspend fun fetchPrompts(
        server: McpServerConfig,
        authToken: String? = null,
        customHeaders: String? = null
    ): Result<List<McpPromptDescriptor>> = withContext(Dispatchers.IO) {
        runCatching {
            validateServerUrl(server.url)
            ensureInitialized(server, authToken, customHeaders, forceReinit = false)
            val resp = sendRpcWithSessionRetry(server, "prompts/list", JSONObject(), authToken, customHeaders)
            val prompts = McpResourcesAndPrompts.parsePromptsListResponse(server, resp)
            cachedPromptsByServer[server.id] = prompts
            prompts
        }
    }

    /** Читает ресурс с внешнего MCP-сервера (`resources/read`). */
    suspend fun readResource(
        context: Context,
        uri: String,
        serverFilter: String = ""
    ): String = withContext(Dispatchers.IO) {
        val cleanUri = uri.trim()
        if (cleanUri.isEmpty()) return@withContext "Ошибка MCP: укажите URI ресурса."
        val enabledServers = loadServers(context).filter { it.enabled }
        val matchedCached = getCachedResources().firstOrNull { res ->
            res.uri == cleanUri && (serverFilter.isBlank() || matchesServer(res.serverSlug, res.serverName, serverFilter))
        }
        val server = when {
            matchedCached != null -> enabledServers.firstOrNull { it.id == matchedCached.serverId }
            serverFilter.isNotBlank() -> enabledServers.firstOrNull { matchesServer(it.slug, it.name, serverFilter) }
            enabledServers.size == 1 -> enabledServers.first()
            else -> enabledServers.firstOrNull()
        } ?: return@withContext "Ошибка MCP: активный MCP-сервер для ресурса '$cleanUri' не найден."

        val token = SecureStore.getSecret(context, TOKEN_PREFIX + server.id)
        val headers = SecureStore.getSecret(context, HEADERS_PREFIX + server.id)
        try {
            val params = JSONObject().put("uri", cleanUri)
            val resp = sendRpcWithSessionRetry(server, "resources/read", params, token, headers)
            val formatted = McpResourcesAndPrompts.formatResourceReadResponse(server, cleanUri, resp)
            PrivacyAuditStore.recordDisclosure(
                sessionId = PrivacyAuditStore.activeSessionId,
                pathOrName = "${server.name}: $cleanUri",
                kind = DisclosureKind.MCP_RESOURCE,
                charsSent = formatted.length,
                providerName = PrivacyAuditStore.activeProviderLabel,
                endpointUrl = server.url
            )
            formatted
        } catch (e: Exception) {
            "Ошибка MCP [${server.name} resources/read]: ${e.message ?: "сбой чтения ресурса"}"
        }
    }

    /** Запрашивает шаблон промпта с внешнего MCP-сервера (`prompts/get`). */
    suspend fun getPrompt(
        context: Context,
        promptName: String,
        argumentsObj: JSONObject = JSONObject(),
        serverFilter: String = ""
    ): String = withContext(Dispatchers.IO) {
        val cleanName = promptName.trim()
        if (cleanName.isEmpty()) return@withContext "Ошибка MCP: укажите имя промпта (name)."
        val enabledServers = loadServers(context).filter { it.enabled }
        val matchedCached = getCachedPrompts().firstOrNull { p ->
            p.name == cleanName && (serverFilter.isBlank() || matchesServer(p.serverSlug, p.serverName, serverFilter))
        }
        val server = when {
            matchedCached != null -> enabledServers.firstOrNull { it.id == matchedCached.serverId }
            serverFilter.isNotBlank() -> enabledServers.firstOrNull { matchesServer(it.slug, it.name, serverFilter) }
            enabledServers.size == 1 -> enabledServers.first()
            else -> enabledServers.firstOrNull()
        } ?: return@withContext "Ошибка MCP: активный MCP-сервер для промпта '$cleanName' не найден."

        val token = SecureStore.getSecret(context, TOKEN_PREFIX + server.id)
        val headers = SecureStore.getSecret(context, HEADERS_PREFIX + server.id)
        try {
            val params = JSONObject().apply {
                put("name", cleanName)
                if (argumentsObj.length() > 0) put("arguments", argumentsObj)
            }
            val resp = sendRpcWithSessionRetry(server, "prompts/get", params, token, headers)
            McpResourcesAndPrompts.formatPromptGetResponse(server, cleanName, resp)
        } catch (e: Exception) {
            "Ошибка MCP [${server.name} prompts/get]: ${e.message ?: "сбой получения промпта"}"
        }
    }

    private fun matchesServer(slug: String, name: String, filter: String): Boolean {
        val f = filter.trim().lowercase()
        return slug.equals(f, ignoreCase = true) || name.trim().equals(f, ignoreCase = true)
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
        val headers = SecureStore.getSecret(context, HEADERS_PREFIX + server.id)

        try {
            val argsObj = if (argumentsJson.isBlank()) JSONObject() else JSONObject(argumentsJson)
            val params = JSONObject().apply {
                put("name", descriptor.remoteName)
                put("arguments", argsObj)
            }
            val resp = sendRpcWithSessionRetry(server, "tools/call", params, token, headers)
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

    private fun validateServerUrl(url: String) {
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "URL MCP-сервера должен начинаться с http:// или https://"
        }
    }

    private fun ensureInitialized(
        server: McpServerConfig,
        authToken: String?,
        customHeaders: String?,
        forceReinit: Boolean
    ) {
        if (!forceReinit && sessionIdByServer.containsKey(server.id)) return
        if (forceReinit) sessionIdByServer.remove(server.id)
        runCatching {
            val initParams = JSONObject().apply {
                put("protocolVersion", PROTOCOL_VERSION)
                put("capabilities", JSONObject())
                put(
                    "clientInfo",
                    JSONObject().apply {
                        put("name", "RunnerIDE")
                        put("version", "2.1")
                    }
                )
            }
            sendRpc(server, "initialize", initParams, authToken, customHeaders, isNotification = false)
            sendRpc(server, "notifications/initialized", JSONObject(), authToken, customHeaders, isNotification = true)
        }
    }

    private fun sendRpcWithSessionRetry(
        server: McpServerConfig,
        method: String,
        params: JSONObject,
        authToken: String?,
        customHeaders: String?
    ): JSONObject {
        return try {
            sendRpc(server, method, params, authToken, customHeaders, isNotification = false)
        } catch (_: McpSessionExpiredException) {
            // Сессия Streamable HTTP истекла (HTTP 404 при переданном Mcp-Session-Id):
            // переинициализируем handshake и повторяем запрос ровно 1 раз.
            ensureInitialized(server, authToken, customHeaders, forceReinit = true)
            sendRpc(server, method, params, authToken, customHeaders, isNotification = false)
        }
    }

    private fun sendRpc(
        server: McpServerConfig,
        method: String,
        params: JSONObject,
        authToken: String?,
        customHeaders: String?,
        isNotification: Boolean
    ): JSONObject {
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            if (!isNotification) {
                put("id", rpcId.getAndIncrement())
            }
            put("method", method)
            if (params.length() > 0 || !isNotification) {
                put("params", params)
            }
        }
        val activeSessionId = sessionIdByServer[server.id]
        val reqBuilder = Request.Builder()
            .url(server.url)
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")

        if (!authToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer ${authToken.trim()}")
        }
        if (!activeSessionId.isNullOrBlank()) {
            reqBuilder.header(MCP_SESSION_HEADER, activeSessionId)
        }
        if (!customHeaders.isNullOrBlank()) {
            parseCustomHeaders(customHeaders).forEach { (name, value) ->
                reqBuilder.header(name, value)
            }
        }
        reqBuilder.post(payload.toString().toRequestBody(JSON_MEDIA))

        client.newCall(reqBuilder.build()).execute().use { resp ->
            extractSessionIdFromHeaders(resp.headers)?.let { newSid ->
                sessionIdByServer[server.id] = newSid
            }
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 404 && !activeSessionId.isNullOrBlank() && method != "initialize") {
                sessionIdByServer.remove(server.id)
                throw McpSessionExpiredException("MCP session expired (404)")
            }
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(200)}")
            }
            if (isNotification || resp.code == 202 || resp.code == 204 || raw.isBlank()) {
                return JSONObject()
            }
            return extractJsonFromHttpOrSse(raw)
        }
    }
}
