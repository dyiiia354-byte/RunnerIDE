package com.runner.ide.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/**
 * Проверка связи с прокси или официальным API.
 * Замеряет пинг (latency), проверяет доступность хоста и валидность ключа/заголовков.
 */
internal suspend fun OpenAIClient.performTestConnection(
    targetUrl: String,
    apiKey: String = "",
    timeoutSeconds: Int = 15,
    customHeaders: String = "",
    providerName: String = ""
): ConnectionTestResult = withContext(Dispatchers.IO) {
    val cleanUrl = com.runner.ide.util.UrlSanitizer.sanitizeBaseUrl(targetUrl)
    val providerPrefix = if (providerName.isNotBlank()) "$providerName: " else ""
    if (cleanUrl.isBlank()) {
        return@withContext ConnectionTestResult(
            isSuccess = false,
            isReachable = false,
            statusCode = null,
            latencyMs = 0L,
            message = "${providerPrefix}Адрес не указан",
            targetEndpoint = ""
        )
    }

    val testEndpoint = OpenAIClient.resolvePingUrl(cleanUrl)
    val parsedHeaders = parseCustomHeaders(customHeaders)
    val timeoutSec = timeoutSeconds.coerceIn(5, 120).toLong()

    val testClient = client.newBuilder()
        .connectTimeout(timeoutSec.coerceAtMost(30), TimeUnit.SECONDS)
        .readTimeout(timeoutSec, TimeUnit.SECONDS)
        .writeTimeout(timeoutSec.coerceAtMost(30), TimeUnit.SECONDS)
        .callTimeout(timeoutSec + 2, TimeUnit.SECONDS)
        .build()

    val request = try {
        val requestBuilder = Request.Builder()
            .url(testEndpoint)
            .get()
            .addHeader("Accept", "application/json")
            .addHeader("HTTP-Referer", "https://github.com/ArddMobX/Runner")
            .addHeader("X-Title", "Runner Android Agent")

        if (AnthropicMessagesAdapter.isAnthropicHostOrUrl(cleanUrl) ||
            extractHost(testEndpoint) == "api.anthropic.com"
        ) {
            AnthropicMessagesAdapter.applyAuthHeaders(requestBuilder, apiKey)
        } else if (apiKey.isNotBlank()) {
            val cleanKey = apiKey.trim()
            requestBuilder.addHeader("Authorization", "Bearer $cleanKey")
            if (extractHost(testEndpoint) == "generativelanguage.googleapis.com") {
                requestBuilder.addHeader("x-goog-api-key", cleanKey)
            }
        }

        parsedHeaders.forEach { (name, value) ->
            requestBuilder.header(name, value)
        }
        requestBuilder.build()
    } catch (e: Exception) {
        return@withContext ConnectionTestResult(
            isSuccess = false,
            isReachable = false,
            statusCode = null,
            latencyMs = 0L,
            message = "${providerPrefix}Некорректный адрес URL или заголовки: ${e.localizedMessage ?: cleanUrl}",
            targetEndpoint = testEndpoint
        )
    }

    val call = testClient.newCall(request)
    val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
        if (cause != null) call.cancel()
    }
    val start = System.currentTimeMillis()
    try {
        call.execute().use { response ->
            val latencyMs = System.currentTimeMillis() - start
            val code = response.code

            when {
                code in 200..299 -> ConnectionTestResult(
                    isSuccess = true,
                    isReachable = true,
                    statusCode = code,
                    latencyMs = latencyMs,
                    message = "${providerPrefix}Подключено · $code OK · $latencyMs мс",
                    targetEndpoint = testEndpoint
                )
                code == 401 -> ConnectionTestResult(
                    isSuccess = false,
                    isReachable = true,
                    statusCode = code,
                    latencyMs = latencyMs,
                    message = "${providerPrefix}Сервер ответил ($latencyMs мс) · 401 Unauthorized (проверьте ключ)",
                    targetEndpoint = testEndpoint
                )
                code == 402 -> ConnectionTestResult(
                    isSuccess = false,
                    isReachable = true,
                    statusCode = code,
                    latencyMs = latencyMs,
                    message = "${providerPrefix}Сервер ответил ($latencyMs мс) · 402 Недостаточно средств на балансе",
                    targetEndpoint = testEndpoint
                )
                code == 403 -> ConnectionTestResult(
                    isSuccess = false,
                    isReachable = true,
                    statusCode = code,
                    latencyMs = latencyMs,
                    message = "${providerPrefix}Сервер ответил ($latencyMs мс) · 403 Forbidden (доступ ограничен)",
                    targetEndpoint = testEndpoint
                )
                code == 404 -> ConnectionTestResult(
                    isSuccess = false,
                    isReachable = true,
                    statusCode = code,
                    latencyMs = latencyMs,
                    message = "${providerPrefix}Сервер отвечает, но эндпоинт не найден (404). " +
                            "Проверьте Base URL: возможно, он указан без /v1 или с лишним путём.",
                    targetEndpoint = testEndpoint
                )
                code == 405 -> ConnectionTestResult(
                    isSuccess = false,
                    isReachable = true,
                    statusCode = code,
                    latencyMs = latencyMs,
                    message = "${providerPrefix}Сервер доступен, но метод не поддерживается (405). " +
                            "Проверьте адрес: он должен указывать на OpenAI-совместимый эндпоинт.",
                    targetEndpoint = testEndpoint
                )
                code == 429 -> ConnectionTestResult(
                    isSuccess = false,
                    isReachable = true,
                    statusCode = code,
                    latencyMs = latencyMs,
                    message = "${providerPrefix}Сервер ответил ($latencyMs мс) · 429 Превышен лимит запросов",
                    targetEndpoint = testEndpoint
                )
                code == 451 -> ConnectionTestResult(
                    isSuccess = false,
                    isReachable = true,
                    statusCode = code,
                    latencyMs = latencyMs,
                    message = "${providerPrefix}Сервер ответил ($latencyMs мс) · 451 Доступ ограничен по региону",
                    targetEndpoint = testEndpoint
                )
                else -> ConnectionTestResult(
                    isSuccess = false,
                    isReachable = true,
                    statusCode = code,
                    latencyMs = latencyMs,
                    message = "${providerPrefix}Сервер ответил ошибкой · HTTP $code · $latencyMs мс",
                    targetEndpoint = testEndpoint
                )
            }
        }
    } catch (e: CancellationException) {
        call.cancel()
        throw e
    } catch (e: java.net.SocketTimeoutException) {
        val latencyMs = System.currentTimeMillis() - start
        ConnectionTestResult(
            isSuccess = false,
            isReachable = false,
            statusCode = null,
            latencyMs = latencyMs,
            message = "${providerPrefix}Таймаут ($timeoutSeconds с), сервер не ответил",
            targetEndpoint = testEndpoint
        )
    } catch (e: java.net.UnknownHostException) {
        ConnectionTestResult(
            isSuccess = false,
            isReachable = false,
            statusCode = null,
            latencyMs = 0L,
            message = "Ошибка DNS: хост не найден (${e.message ?: "недоступен"})",
            targetEndpoint = testEndpoint
        )
    } catch (e: java.net.ConnectException) {
        ConnectionTestResult(
            isSuccess = false,
            isReachable = false,
            statusCode = null,
            latencyMs = 0L,
            message = "Соединение отклонено сервером",
            targetEndpoint = testEndpoint
        )
    } catch (e: javax.net.ssl.SSLException) {
        ConnectionTestResult(
            isSuccess = false,
            isReachable = false,
            statusCode = null,
            latencyMs = 0L,
            message = "Ошибка SSL/TLS: ${e.localizedMessage ?: "не доверенный сертификат"}",
            targetEndpoint = testEndpoint
        )
    } catch (e: IOException) {
        val latencyMs = System.currentTimeMillis() - start
        ConnectionTestResult(
            isSuccess = false,
            isReachable = false,
            statusCode = null,
            latencyMs = latencyMs,
            message = "Сетевая ошибка: ${e.localizedMessage ?: "сбой соединения"}",
            targetEndpoint = testEndpoint
        )
    } catch (e: Exception) {
        ConnectionTestResult(
            isSuccess = false,
            isReachable = false,
            statusCode = null,
            latencyMs = 0L,
            message = "Ошибка: ${e.localizedMessage ?: "неизвестный сбой"}",
            targetEndpoint = testEndpoint
        )
    } finally {
        cancelHandle?.dispose()
    }
}
