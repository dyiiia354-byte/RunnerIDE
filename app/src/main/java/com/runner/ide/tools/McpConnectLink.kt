package com.runner.ide.tools

import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

/** Разобранная конфигурация быстрого подключения к ПК-мосту MCP (из QR или ссылки). */
data class McpConnectConfig(
    val name: String,
    val url: String,
    val token: String?
)

/**
 * Парсер ссылок и QR-пейлоадов подключения к ПК-мосту MCP (`tools/pc-mcp-bridge.py`).
 *
 * Поддерживает форматы:
 * - `runner-mcp://connect?url=http%3A%2F%2F192.168.1.10%3A8765%2Fmcp&token=SECRET&name=MyPC`
 * - JSON: `{"url": "http://192.168.1.10:8765/mcp", "token": "SECRET", "name": "MyPC"}`
 * - Прямой URL: `http://192.168.1.10:8765/mcp`
 */
object McpConnectLink {

    const val SCHEME = "runner-mcp"

    fun parse(raw: String): Result<McpConnectConfig> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Пустая строка подключения."))
        }

        if (trimmed.startsWith("{")) {
            return runCatching {
                val obj = JSONObject(trimmed)
                val url = obj.optString("url", "").trim()
                val token = obj.optString("token", "").trim().takeIf { it.isNotEmpty() }
                val name = obj.optString("name", "").trim().ifBlank { defaultNameForUrl(url) }
                validateConfig(name, url, token)
            }
        }

        if (trimmed.startsWith("$SCHEME://", ignoreCase = true)) {
            return runCatching {
                val uri = URI(trimmed)
                val params = parseQuery(uri.rawQuery.orEmpty())
                val url = params["url"].orEmpty().trim()
                val token = params["token"]?.trim()?.takeIf { it.isNotEmpty() }
                val name = params["name"]?.trim().orEmpty().ifBlank { defaultNameForUrl(url) }
                validateConfig(name, url, token)
            }
        }

        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return runCatching {
                validateConfig(defaultNameForUrl(trimmed), trimmed, null)
            }
        }

        return Result.failure(
            IllegalArgumentException("Ожидается ссылка runner-mcp://connect?..., JSON из QR или URL http(s)://.")
        )
    }

    private fun validateConfig(name: String, url: String, token: String?): McpConnectConfig {
        val uri = runCatching { URI(url) }.getOrNull()
            ?: throw IllegalArgumentException("Некорректный URL сервера: $url")
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "http" && scheme != "https") {
            throw IllegalArgumentException("Поддерживаются только http:// и https:// URL.")
        }
        if (uri.host.isNullOrBlank()) {
            throw IllegalArgumentException("В URL не указан хост: $url")
        }
        return McpConnectConfig(
            name = name.take(40),
            url = url,
            token = token
        )
    }

    private fun defaultNameForUrl(url: String): String {
        val host = runCatching { URI(url).host }.getOrNull().orEmpty()
        return if (host.isNotBlank()) "PC ($host)" else "PC Bridge"
    }

    private fun parseQuery(rawQuery: String): Map<String, String> {
        if (rawQuery.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isBlank()) continue
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) pair.substring(0, eq) else pair
            val value = if (eq >= 0) pair.substring(eq + 1) else ""
            val decodedKey = runCatching { URLDecoder.decode(key, "UTF-8") }.getOrDefault(key)
            val decodedVal = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
            if (decodedKey.isNotEmpty()) {
                result[decodedKey] = decodedVal
            }
        }
        return result
    }
}
