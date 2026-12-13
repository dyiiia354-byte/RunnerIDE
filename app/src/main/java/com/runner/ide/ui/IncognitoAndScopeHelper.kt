package com.runner.ide.ui

import androidx.lifecycle.viewModelScope
import com.runner.ide.data.ChatRepository
import com.runner.ide.data.DisclosureKind
import com.runner.ide.data.PrivacyAuditStore
import com.runner.ide.tools.ToolDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Координация временных (инкогнито) чатов и аудита раскрытия файлов для [MainViewModel].
 *
 * Временная сессия живёт только в оперативной памяти (ID начинается с `incognito_`),
 * не создаёт записей в Room, не пишет в постоянную память, а при закрытии чата,
 * переключении на другой чат или выходе из приложения физически удаляет все временные
 * копии картинок и документов из кэша и вычищает следы из [PrivacyAuditStore].
 */
object IncognitoAndScopeHelper {
    const val INCOGNITO_TITLE = "Временный чат (Инкогнито)"
}

internal fun MainViewModel.isEphemeralSession(sessionId: String? = _currentSessionId.value): Boolean =
    _isIncognito.value || ChatRepository.isIncognitoSessionId(sessionId)

internal fun MainViewModel.trackIncognitoTempPaths(paths: Collection<String>) {
    if (!_isIncognito.value && !ChatRepository.isIncognitoSessionId(_currentSessionId.value)) return
    paths.map { it.trim() }.filter { it.isNotEmpty() }.forEach { incognitoTempFiles.add(it) }
}

internal fun MainViewModel.cleanupIncognitoArtifacts() {
    val toDelete = incognitoTempFiles.toList()
    incognitoTempFiles.clear()
    toDelete.forEach { rawPath ->
        runCatching {
            val file = File(rawPath)
            if (file.exists() && file.isFile) {
                file.delete()
            }
        }
    }
    PrivacyAuditStore.purgeIncognito()
    PrivacyAuditStore.activeIsIncognito = false
    ToolDispatcher.incognitoModeActive = false
    _isIncognito.value = false
}

internal fun MainViewModel.startIncognitoChatImpl() {
    if (_isRunning.value) return
    viewModelScope.launch {
        sessionSwitchLock.withLock {
            if (_isRunning.value) return@withLock
            cleanupIncognitoArtifacts()
            val ephemeralId = "${ChatRepository.INCOGNITO_SESSION_PREFIX}${UUID.randomUUID()}"
            _isIncognito.value = true
            ToolDispatcher.incognitoModeActive = true
            PrivacyAuditStore.activeIsIncognito = true
            PrivacyAuditStore.activeSessionId = ephemeralId
            _currentSessionId.value = ephemeralId
            _currentSessionTitle.value = IncognitoAndScopeHelper.INCOGNITO_TITLE
            compactSummary = null
            dryRunActive = false
            dryRunBannerShown = false
            _streamingText.value = ""
            _streamingReasoning.value = ""
            _streamStartedAt.value = null
            _currentStatus.value = null
            _messages.value = emptyList()
            conversationJson = freshContext()
            _contextChars.value = currentContextChars()
        }
    }
}

internal fun MainViewModel.exitIncognitoChatImpl() {
    if (_isRunning.value) {
        stopGeneration()
    }
    viewModelScope.launch {
        sessionSwitchLock.withLock {
            withContext(Dispatchers.IO) {
                cleanupIncognitoArtifacts()
            }
            val next = repository.getRecentEmptySession()
                ?: repository.observeSessions().first().firstOrNull()
                ?: repository.createSession()
            loadSession(next.id)
        }
    }
}

internal fun MainViewModel.recordToolPrivacyDisclosureIfNeeded(
    sessionId: String,
    toolName: String,
    argsJson: String,
    output: String
) {
    val clean = toolName.substringAfterLast(":")
    if (clean != "read_file" && clean != "read_file_range") return
    val args = try {
        if (argsJson.isBlank()) JSONObject() else JSONObject(argsJson)
    } catch (_: Exception) {
        JSONObject()
    }
    val rawPath = output.lineSequence()
        .firstOrNull { it.startsWith("resolved_path:") }
        ?.removePrefix("resolved_path:")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: args.optString("path", "").trim()
    if (rawPath.isEmpty()) return

    val provider = activeProvider.value
    val targetUrl = _settings.value.reverseProxyUrl.ifBlank { provider?.baseUrl.orEmpty() }
    val range = if (clean == "read_file_range") {
        val s = args.optInt("start_line", 1)
        val e = args.optInt("end_line", s)
        "$s–$e"
    } else {
        null
    }
    PrivacyAuditStore.recordDisclosure(
        sessionId = sessionId,
        pathOrName = rawPath,
        kind = if (clean == "read_file_range") DisclosureKind.READ_FILE_RANGE else DisclosureKind.READ_FILE,
        charsSent = output.length,
        providerName = provider?.name.orEmpty(),
        endpointUrl = targetUrl,
        lineRange = range,
        isIncognito = isEphemeralSession(sessionId)
    )
}

internal fun MainViewModel.recordSendAttachmentsPrivacy(
    sessionId: String,
    cachedImagePaths: List<String>,
    preparedFiles: List<com.runner.ide.util.DocumentExtractor.PreparedAttachment>,
    providerName: String,
    baseUrl: String
) {
    val targetUrl = _settings.value.reverseProxyUrl.ifBlank { baseUrl }
    val incog = isEphemeralSession(sessionId)
    cachedImagePaths.forEach { imgPath ->
        PrivacyAuditStore.recordDisclosure(
            sessionId = sessionId,
            pathOrName = imgPath.substringAfterLast('/'),
            kind = DisclosureKind.IMAGE,
            charsSent = 1200,
            providerName = providerName,
            endpointUrl = targetUrl,
            isIncognito = incog
        )
    }
    preparedFiles.forEach { pf ->
        PrivacyAuditStore.recordDisclosure(
            sessionId = sessionId,
            pathOrName = pf.attachment.name,
            kind = DisclosureKind.ATTACHMENT,
            charsSent = pf.text.length,
            providerName = providerName,
            endpointUrl = targetUrl,
            isIncognito = incog
        )
    }
}
