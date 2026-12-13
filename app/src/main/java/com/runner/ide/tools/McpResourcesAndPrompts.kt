package com.runner.ide.tools

import org.json.JSONArray
import org.json.JSONObject

/** Дескриптор ресурса внешнего MCP-сервера (`resources/list`). */
data class McpResourceDescriptor(
    val serverId: String,
    val serverName: String,
    val serverSlug: String,
    val uri: String,
    val name: String,
    val description: String = "",
    val mimeType: String = ""
)

/** Аргумент шаблона промпта внешнего MCP-сервера. */
data class McpPromptArgument(
    val name: String,
    val description: String = "",
    val required: Boolean = false
)

/** Дескриптор промпта внешнего MCP-сервера (`prompts/list`). */
data class McpPromptDescriptor(
    val serverId: String,
    val serverName: String,
    val serverSlug: String,
    val name: String,
    val description: String = "",
    val arguments: List<McpPromptArgument> = emptyList()
)

internal object McpResourcesAndPrompts {

    fun parseResourcesListResponse(
        server: McpServerConfig,
        rpcResponse: JSONObject
    ): List<McpResourceDescriptor> {
        rpcResponse.optJSONObject("error")?.let { err ->
            throw IllegalStateException(err.optString("message", "Ошибка JSON-RPC resources/list"))
        }
        val resultObj = rpcResponse.optJSONObject("result") ?: rpcResponse
        val arr = resultObj.optJSONArray("resources") ?: return emptyList()
        val list = ArrayList<McpResourceDescriptor>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val uri = obj.optString("uri").trim()
            if (uri.isEmpty()) continue
            val name = obj.optString("name").trim().ifBlank { uri }
            list += McpResourceDescriptor(
                serverId = server.id,
                serverName = server.name,
                serverSlug = server.slug,
                uri = uri,
                name = name,
                description = obj.optString("description").trim(),
                mimeType = obj.optString("mimeType").trim()
            )
        }
        return list
    }

    fun formatResourceReadResponse(
        server: McpServerConfig,
        uri: String,
        rpcResponse: JSONObject
    ): String {
        rpcResponse.optJSONObject("error")?.let { err ->
            return "Ошибка MCP [${server.name} resources/read]: ${err.optString("message", err.toString())}"
        }
        val resultObj = rpcResponse.optJSONObject("result") ?: return rpcResponse.toString()
        val contents = resultObj.optJSONArray("contents")
        if (contents == null || contents.length() == 0) {
            return "[Внешний MCP-ресурс: ${server.name} · $uri]\n(пусто)"
        }
        val body = buildString {
            for (i in 0 until contents.length()) {
                val item = contents.optJSONObject(i) ?: continue
                val mime = item.optString("mimeType").trim()
                val text = item.optString("text")
                val blob = item.optString("blob")
                if (isNotEmpty()) appendLine()
                when {
                    text.isNotEmpty() -> append(text)
                    blob.isNotEmpty() -> append("[Бинарный ресурс base64${if (mime.isNotEmpty()) " ($mime)" else ""}, ${blob.length} симв.]")
                    else -> append(item.toString())
                }
            }
        }
        return "[Внешний MCP-ресурс: ${server.name} · $uri]\n" + body.take(16_000)
    }

    fun parsePromptsListResponse(
        server: McpServerConfig,
        rpcResponse: JSONObject
    ): List<McpPromptDescriptor> {
        rpcResponse.optJSONObject("error")?.let { err ->
            throw IllegalStateException(err.optString("message", "Ошибка JSON-RPC prompts/list"))
        }
        val resultObj = rpcResponse.optJSONObject("result") ?: rpcResponse
        val arr = resultObj.optJSONArray("prompts") ?: return emptyList()
        val list = ArrayList<McpPromptDescriptor>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            if (name.isEmpty()) continue
            val argsJson = obj.optJSONArray("arguments")
            val args = ArrayList<McpPromptArgument>()
            if (argsJson != null) {
                for (j in 0 until argsJson.length()) {
                    val a = argsJson.optJSONObject(j) ?: continue
                    val argName = a.optString("name").trim()
                    if (argName.isEmpty()) continue
                    args += McpPromptArgument(
                        name = argName,
                        description = a.optString("description").trim(),
                        required = a.optBoolean("required", false)
                    )
                }
            }
            list += McpPromptDescriptor(
                serverId = server.id,
                serverName = server.name,
                serverSlug = server.slug,
                name = name,
                description = obj.optString("description").trim(),
                arguments = args
            )
        }
        return list
    }

    fun formatPromptGetResponse(
        server: McpServerConfig,
        promptName: String,
        rpcResponse: JSONObject
    ): String {
        rpcResponse.optJSONObject("error")?.let { err ->
            return "Ошибка MCP [${server.name} prompts/get]: ${err.optString("message", err.toString())}"
        }
        val resultObj = rpcResponse.optJSONObject("result") ?: return rpcResponse.toString()
        val desc = resultObj.optString("description").trim()
        val messages = resultObj.optJSONArray("messages")
        val body = buildString {
            if (desc.isNotEmpty()) {
                appendLine("Описание: $desc")
                appendLine()
            }
            if (messages != null && messages.length() > 0) {
                for (i in 0 until messages.length()) {
                    val m = messages.optJSONObject(i) ?: continue
                    val role = m.optString("role", "user")
                    val contentObj = m.optJSONObject("content")
                    val text = when {
                        contentObj != null -> contentObj.optString("text").ifBlank { contentObj.toString() }
                        else -> m.optString("content")
                    }
                    appendLine("[$role]: $text")
                }
            } else {
                append(resultObj.toString())
            }
        }
        return "[Внешний MCP-промпт: ${server.name} / $promptName]\n" + body.trim().take(16_000)
    }

    fun buildMcpBridgeToolSchemas(): List<JSONObject> = listOf(
        ToolDispatcher.createToolFunction(
            name = "mcp_list_resources",
            description = "Возвращает список доступных ресурсов (`resources/list`) со всех подключённых внешних MCP-серверов.",
            properties = JSONObject().apply {
                put("server", JSONObject().apply {
                    put("type", "string")
                    put("description", "Необязательный slug или имя MCP-сервера для фильтрации.")
                })
            },
            required = emptyList()
        ),
        ToolDispatcher.createToolFunction(
            name = "mcp_read_resource",
            description = "Читает содержимое ресурса (`resources/read`) с внешнего MCP-сервера по URI.",
            properties = JSONObject().apply {
                put("uri", JSONObject().apply {
                    put("type", "string")
                    put("description", "URI ресурса из mcp_list_resources (например, file:///... или postgres://...).")
                })
                put("server", JSONObject().apply {
                    put("type", "string")
                    put("description", "Необязательный slug или имя MCP-сервера, если URI есть на нескольких серверах.")
                })
            },
            required = listOf("uri")
        ),
        ToolDispatcher.createToolFunction(
            name = "mcp_list_prompts",
            description = "Возвращает список шаблонов промптов (`prompts/list`) и их аргументов со всех подключённых внешних MCP-серверов.",
            properties = JSONObject().apply {
                put("server", JSONObject().apply {
                    put("type", "string")
                    put("description", "Необязательный slug или имя MCP-сервера для фильтрации.")
                })
            },
            required = emptyList()
        ),
        ToolDispatcher.createToolFunction(
            name = "mcp_get_prompt",
            description = "Запрашивает развёрнутый шаблон промпта (`prompts/get`) с внешнего MCP-сервера с подстановкой аргументов.",
            properties = JSONObject().apply {
                put("name", JSONObject().apply {
                    put("type", "string")
                    put("description", "Имя промпта из mcp_list_prompts.")
                })
                put("server", JSONObject().apply {
                    put("type", "string")
                    put("description", "Необязательный slug или имя MCP-сервера.")
                })
                put("arguments", JSONObject().apply {
                    put("type", "object")
                    put("description", "Словарь строковых аргументов промпта.")
                })
            },
            required = listOf("name")
        )
    )
}
