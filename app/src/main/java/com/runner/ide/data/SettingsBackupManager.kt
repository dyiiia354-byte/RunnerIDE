package com.runner.ide.data

import android.content.Context
import android.net.Uri
import com.runner.ide.data.db.ChatDatabase
import com.runner.ide.data.db.CustomCommandEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Снимок пользовательской конфигурации для переноса между устройствами.
 * Содержит настройки, провайдеров (с API-ключами), память и пользовательские команды.
 */
data class BackupPayload(
    val formatVersion: Int = CURRENT_FORMAT_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val settings: AppSettings = AppSettings(),
    val providers: List<Provider> = emptyList(),
    val activeProviderId: String = "",
    val fallbackProviderIds: List<String> = emptyList(),
    val memoryTopics: Map<String, String> = emptyMap(),
    val customCommands: List<BackupCustomCommand> = emptyList()
) {
    companion object {
        const val CURRENT_FORMAT_VERSION = 1
    }
}

/** Сериализуемое представление пользовательской slash-команды. */
data class BackupCustomCommand(
    val id: String,
    val name: String,
    val description: String = "",
    val prompt: String,
    val argsHint: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

/** Результат импорта зашифрованного бэкапа. */
data class BackupImportSummary(
    val providersCount: Int,
    val memoryTopicsCount: Int,
    val customCommandsCount: Int,
    val settingsRestored: Boolean
)

/**
 * Зашифрованный экспорт и импорт настроек Runner IDE (JSON + AES-256-GCM + PBKDF2-HMAC-SHA256).
 *
 * При `allowBackup=false` переезд на новое устройство требует заново вводить API-ключи,
 * провайдеров, системные инструкции, память и команды. Этот менеджер упаковывает всё в
 * один зашифрованный файл `.runnerbackup`, защищённый мастер-паролем пользователя.
 */
object SettingsBackupManager {

    const val BACKUP_FILE_EXTENSION = ".runnerbackup"
    const val BACKUP_MIME_TYPE = "application/octet-stream"
    const val MIN_PASSWORD_LENGTH = 6

    private const val ENVELOPE_MAGIC = "RUNNER_IDE_BACKUP_V1"
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val KDF_ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"

    private val secureRandom = SecureRandom()

    /** Шифрует произвольный JSON-текст бэкапа мастер-паролем в формат зашифрованного конверта. */
    fun encryptPayload(plainJson: String, password: String): String {
        require(password.length >= MIN_PASSWORD_LENGTH) {
            "Пароль должен содержать минимум $MIN_PASSWORD_LENGTH символов"
        }
        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val key = deriveKey(password, salt)

        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val aad = ENVELOPE_MAGIC.toByteArray(Charsets.UTF_8)
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))

        val encoder = Base64.getEncoder()
        return JSONObject().apply {
            put("magic", ENVELOPE_MAGIC)
            put("kdf", KDF_ALGORITHM)
            put("iterations", KDF_ITERATIONS)
            put("salt", encoder.encodeToString(salt))
            put("iv", encoder.encodeToString(iv))
            put("ciphertext", encoder.encodeToString(ciphertext))
        }.toString(2)
    }

    /** Расшифровывает конверт бэкапа мастер-паролем. При неверном пароле или порче данных бросает исключение. */
    fun decryptPayload(encryptedEnvelope: String, password: String): String {
        require(password.isNotEmpty()) { "Введите пароль для расшифровки бэкапа" }
        val root = try {
            JSONObject(encryptedEnvelope)
        } catch (e: Exception) {
            throw IllegalArgumentException("Файл не является корректным бэкапом Runner IDE", e)
        }
        val magic = root.optString("magic", "")
        require(magic == ENVELOPE_MAGIC) {
            "Неподдерживаемый формат файла бэкапа"
        }
        val iterations = root.optInt("iterations", KDF_ITERATIONS).coerceIn(10_000, 1_000_000)
        val decoder = Base64.getDecoder()
        val salt = try {
            decoder.decode(root.getString("salt"))
        } catch (e: Exception) {
            throw IllegalArgumentException("Файл бэкапа повреждён (некорректная соль)", e)
        }
        val iv = try {
            decoder.decode(root.getString("iv"))
        } catch (e: Exception) {
            throw IllegalArgumentException("Файл бэкапа повреждён (некорректный IV)", e)
        }
        val ciphertext = try {
            decoder.decode(root.getString("ciphertext"))
        } catch (e: Exception) {
            throw IllegalArgumentException("Файл бэкапа повреждён (некорректные данные)", e)
        }
        if (salt.isEmpty() || iv.size != IV_BYTES || ciphertext.size < (GCM_TAG_BITS / 8)) {
            throw IllegalArgumentException("Файл бэкапа повреждён или усечён")
        }

        val key = deriveKey(password, salt, iterations)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(ENVELOPE_MAGIC.toByteArray(Charsets.UTF_8))
        val plainBytes = try {
            cipher.doFinal(ciphertext)
        } catch (e: Exception) {
            throw IllegalArgumentException("Неверный пароль или файл бэкапа повреждён", e)
        }
        return String(plainBytes, Charsets.UTF_8)
    }

    /** Сериализует [BackupPayload] в JSON-строку. */
    fun serializePayload(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("formatVersion", payload.formatVersion)
        root.put("exportedAt", payload.exportedAt)
        root.put("activeProviderId", payload.activeProviderId)
        root.put("fallbackProviderIds", JSONArray(payload.fallbackProviderIds))
        root.put("settings", serializeSettings(payload.settings))

        val providersArr = JSONArray()
        payload.providers.forEach { p ->
            providersArr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("baseUrl", p.baseUrl)
                put("apiKey", p.apiKey)
                put("selectedModel", p.selectedModel)
                put("models", JSONArray().apply {
                    p.models.forEach { m ->
                        put(JSONObject().apply {
                            put("id", m.id)
                            put("name", m.name)
                        })
                    }
                })
            })
        }
        root.put("providers", providersArr)

        val memoryObj = JSONObject()
        payload.memoryTopics.forEach { (topic, content) ->
            memoryObj.put(topic, content)
        }
        root.put("memoryTopics", memoryObj)

        val commandsArr = JSONArray()
        payload.customCommands.forEach { cmd ->
            commandsArr.put(JSONObject().apply {
                put("id", cmd.id)
                put("name", cmd.name)
                put("description", cmd.description)
                put("prompt", cmd.prompt)
                put("argsHint", cmd.argsHint)
                put("createdAt", cmd.createdAt)
                put("updatedAt", cmd.updatedAt)
            })
        }
        root.put("customCommands", commandsArr)

        return root.toString()
    }

    /** Десериализует [BackupPayload] из JSON-строки. */
    fun deserializePayload(json: String): BackupPayload {
        val root = JSONObject(json)
        val version = root.optInt("formatVersion", 1)
        val exportedAt = root.optLong("exportedAt", 0L)
        val activeProviderId = root.optString("activeProviderId", "")
        val fallbackIds = mutableListOf<String>()
        root.optJSONArray("fallbackProviderIds")?.let { arr ->
            for (i in 0 until arr.length()) {
                val id = arr.optString(i, "")
                if (id.isNotBlank()) fallbackIds.add(id)
            }
        }

        val settings = root.optJSONObject("settings")?.let { deserializeSettings(it) } ?: AppSettings()

        val providers = mutableListOf<Provider>()
        root.optJSONArray("providers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isBlank()) continue
                val models = mutableListOf<ModelInfo>()
                obj.optJSONArray("models")?.let { mArr ->
                    for (j in 0 until mArr.length()) {
                        val mObj = mArr.optJSONObject(j) ?: continue
                        val mId = mObj.optString("id", "").trim()
                        if (mId.isNotBlank()) {
                            models.add(ModelInfo(id = mId, name = mObj.optString("name", mId)))
                        }
                    }
                }
                providers.add(
                    Provider(
                        id = id,
                        name = obj.optString("name", id),
                        baseUrl = obj.optString("baseUrl", ""),
                        apiKey = obj.optString("apiKey", ""),
                        models = models,
                        selectedModel = obj.optString("selectedModel", "")
                    )
                )
            }
        }

        val memoryTopics = linkedMapOf<String, String>()
        root.optJSONObject("memoryTopics")?.let { memObj ->
            val keys = memObj.keys()
            while (keys.hasNext()) {
                val topic = keys.next()
                memoryTopics[topic] = memObj.optString(topic, "")
            }
        }

        val commands = mutableListOf<BackupCustomCommand>()
        root.optJSONArray("customCommands")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                val name = obj.optString("name", "").trim()
                val prompt = obj.optString("prompt", "")
                if (id.isNotBlank() && name.isNotBlank()) {
                    commands.add(
                        BackupCustomCommand(
                            id = id,
                            name = name,
                            description = obj.optString("description", ""),
                            prompt = prompt,
                            argsHint = obj.optString("argsHint", ""),
                            createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        }

        return BackupPayload(
            formatVersion = version,
            exportedAt = exportedAt,
            settings = settings,
            providers = providers,
            activeProviderId = activeProviderId,
            fallbackProviderIds = fallbackIds,
            memoryTopics = memoryTopics,
            customCommands = commands
        )
    }

    /** Собирает текущий снимок из всех локальных хранилищ приложения и шифрует его. */
    suspend fun createEncryptedBackup(context: Context, password: String): String = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val settings = SettingsStore(appContext).load()
        val providerStore = ProviderStore(appContext)
        val providers = providerStore.loadProviders()
        val activeId = providerStore.activeProviderId()
        val fallbackIds = providerStore.fallbackProviderIds()
        val memory = MemoryStore.listTopics(appContext).associate { it.topic to it.content }
        val commands = ChatDatabase.get(appContext).chatDao().observeCustomCommands().first().map {
            BackupCustomCommand(
                id = it.id,
                name = it.name,
                description = it.description,
                prompt = it.prompt,
                argsHint = it.argsHint,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt
            )
        }
        val payload = BackupPayload(
            settings = settings,
            providers = providers,
            activeProviderId = activeId,
            fallbackProviderIds = fallbackIds,
            memoryTopics = memory,
            customCommands = commands
        )
        encryptPayload(serializePayload(payload), password)
    }

    /** Экспортирует зашифрованный бэкап в выбранный пользователем [Uri]. */
    suspend fun exportToUri(context: Context, uri: Uri, password: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encrypted = createEncryptedBackup(context, password)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(encrypted.toByteArray(Charsets.UTF_8))
                } ?: error("Не удалось открыть файл для записи")
            }
        }

    /** Импортирует и применяет зашифрованный бэкап из выбранного [Uri]. */
    suspend fun importFromUri(context: Context, uri: Uri, password: String): Result<BackupImportSummary> =
        withContext(Dispatchers.IO) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                } ?: error("Не удалось прочитать файл бэкапа")
                restoreEncryptedBackup(context, raw, password)
            }
        }

    /** Расшифровывает и применяет бэкап ко всем локальным хранилищам приложения. */
    suspend fun restoreEncryptedBackup(
        context: Context,
        encryptedEnvelope: String,
        password: String
    ): BackupImportSummary = withContext(Dispatchers.IO) {
        val plainJson = decryptPayload(encryptedEnvelope, password)
        val payload = deserializePayload(plainJson)
        val appContext = context.applicationContext

        SettingsStore(appContext).save(payload.settings)

        val providerStore = ProviderStore(appContext)
        if (payload.providers.isNotEmpty()) {
            providerStore.saveProviders(payload.providers)
        }
        if (payload.activeProviderId.isNotBlank()) {
            providerStore.setActiveProviderId(payload.activeProviderId)
        }
        providerStore.setFallbackProviderIds(payload.fallbackProviderIds)

        payload.memoryTopics.forEach { (topic, content) ->
            MemoryStore.saveTopic(appContext, topic, content, append = false)
        }

        val dao = ChatDatabase.get(appContext).chatDao()
        payload.customCommands.forEach { cmd ->
            dao.upsertCustomCommand(
                CustomCommandEntity(
                    id = cmd.id,
                    name = cmd.name,
                    description = cmd.description,
                    prompt = cmd.prompt,
                    argsHint = cmd.argsHint,
                    createdAt = cmd.createdAt,
                    updatedAt = cmd.updatedAt
                )
            )
        }

        BackupImportSummary(
            providersCount = payload.providers.size,
            memoryTopicsCount = payload.memoryTopics.size,
            customCommandsCount = payload.customCommands.size,
            settingsRestored = true
        )
    }

    private fun deriveKey(password: String, salt: ByteArray, iterations: Int = KDF_ITERATIONS): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
        val encoded = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(encoded, "AES")
    }

    private fun serializeSettings(s: AppSettings): JSONObject = JSONObject().apply {
        put("userInstructions", s.userInstructions)
        put("temperature", s.temperature.toDouble())
        put("maxSteps", s.maxSteps)
        put("reverseProxyUrl", s.reverseProxyUrl)
        put("connectTimeoutSeconds", s.connectTimeoutSeconds)
        put("responseTimeoutSeconds", s.responseTimeoutSeconds)
        put("customHeaders", s.customHeaders)
        put("webSearchApiKey", s.webSearchApiKey)
        put("textScale", s.textScale.toDouble())
        put("showToolDetails", s.showToolDetails)
        put("showStats", s.showStats)
        put("motionEnabled", s.motionEnabled)
        put("accessibilityEnhanced", s.accessibilityEnhanced)
        put("chatClassicLook", s.chatClassicLook)
        put("planningEnabled", s.planningEnabled)
        put("confirmEveryStep", s.confirmEveryStep)
        put("confirmDangerous", s.confirmDangerous)
        put("readOnlyMode", s.readOnlyMode)
        put("dryRunFirst", s.dryRunFirst)
        put("pruneTools", s.pruneTools)
        put("shellOutsideStorage", s.shellOutsideStorage)
        put("shellNoConfirm", s.shellNoConfirm)
        put("termuxEnabled", s.termuxEnabled)
        put("shizukuEnabled", s.shizukuEnabled)
        put("allowRootShell", s.allowRootShell)
        put("contextBudgetChars", s.contextBudgetChars)
        put("contextCompressionThresholdPercent", s.contextCompressionThresholdPercent)
        put("trashRetentionDays", s.trashRetentionDays)
        put("autoSpeakResponses", s.autoSpeakResponses)
        put("keepScreenOnWhileRunning", s.keepScreenOnWhileRunning)
        put("defaultWorkingDir", s.defaultWorkingDir)
        put("autoApproveInWorkingDir", s.autoApproveInWorkingDir)
        put("strictTaskScope", s.strictTaskScope)
        put("sendOnEnter", s.sendOnEnter)
        put("notifyOnCompletion", s.notifyOnCompletion)
        put("secureScreenMode", s.secureScreenMode)
        put("hideNotificationPreviews", s.hideNotificationPreviews)
        put("favoriteModels", JSONArray(s.favoriteModels.toList()))
        put("maxOutputTokens", s.maxOutputTokens)
        put("maxTaskTokens", s.maxTaskTokens)
        put("activeInstructionProfileId", s.activeInstructionProfileId)
        put("instructionProfiles", JSONArray().apply {
            s.instructionProfiles.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("title", p.title)
                    put("instructions", p.instructions)
                    put("isBuiltIn", p.isBuiltIn)
                })
            }
        })
        put("ttsSpeed", s.ttsSpeed.toDouble())
        put("ttsPitch", s.ttsPitch.toDouble())
        put("ttsVoiceName", s.ttsVoiceName)
        put("hapticEnabled", s.hapticEnabled)
        put("hapticIntensity", s.hapticIntensity)
        put("hapticOnSend", s.hapticOnSend)
        put("hapticOnComplete", s.hapticOnComplete)
        put("hapticOnConfirm", s.hapticOnConfirm)
        put("hapticOnError", s.hapticOnError)
        put("terminalAmbientEnabled", s.terminalAmbientEnabled)
        put("showPromptSuggestions", s.showPromptSuggestions)
        put("showFollowUpSuggestions", s.showFollowUpSuggestions)
        put("customPromptSuggestions", JSONArray(s.customPromptSuggestions))
        put("reasoningEffort", s.reasoningEffort)
    }

    private fun deserializeSettings(o: JSONObject): AppSettings {
        val d = AppSettings()
        val favModels = mutableSetOf<String>()
        o.optJSONArray("favoriteModels")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "")
                if (item.isNotBlank()) favModels.add(item)
            }
        }
        val profiles = mutableListOf<InstructionProfile>()
        o.optJSONArray("instructionProfiles")?.let { arr ->
            for (i in 0 until arr.length()) {
                val pObj = arr.optJSONObject(i) ?: continue
                val id = pObj.optString("id", "")
                if (id.isNotBlank()) {
                    profiles.add(
                        InstructionProfile(
                            id = id,
                            title = pObj.optString("title", id),
                            instructions = pObj.optString("instructions", ""),
                            isBuiltIn = pObj.optBoolean("isBuiltIn", false)
                        )
                    )
                }
            }
        }
        val customSuggestions = mutableListOf<String>()
        o.optJSONArray("customPromptSuggestions")?.let { arr ->
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "")
                if (item.isNotBlank()) customSuggestions.add(item)
            }
        }
        return d.copy(
            userInstructions = o.optString("userInstructions", d.userInstructions),
            temperature = o.optDouble("temperature", d.temperature.toDouble()).toFloat(),
            maxSteps = o.optInt("maxSteps", d.maxSteps),
            reverseProxyUrl = o.optString("reverseProxyUrl", d.reverseProxyUrl),
            connectTimeoutSeconds = o.optInt("connectTimeoutSeconds", d.connectTimeoutSeconds),
            responseTimeoutSeconds = o.optInt("responseTimeoutSeconds", d.responseTimeoutSeconds),
            customHeaders = o.optString("customHeaders", d.customHeaders),
            webSearchApiKey = o.optString("webSearchApiKey", d.webSearchApiKey),
            textScale = o.optDouble("textScale", d.textScale.toDouble()).toFloat(),
            showToolDetails = o.optBoolean("showToolDetails", d.showToolDetails),
            showStats = o.optBoolean("showStats", d.showStats),
            motionEnabled = o.optBoolean("motionEnabled", d.motionEnabled),
            accessibilityEnhanced = o.optBoolean("accessibilityEnhanced", d.accessibilityEnhanced),
            chatClassicLook = o.optBoolean("chatClassicLook", d.chatClassicLook),
            planningEnabled = o.optBoolean("planningEnabled", d.planningEnabled),
            confirmEveryStep = o.optBoolean("confirmEveryStep", d.confirmEveryStep),
            confirmDangerous = o.optBoolean("confirmDangerous", d.confirmDangerous),
            readOnlyMode = o.optBoolean("readOnlyMode", d.readOnlyMode),
            dryRunFirst = o.optBoolean("dryRunFirst", d.dryRunFirst),
            pruneTools = o.optBoolean("pruneTools", d.pruneTools),
            shellOutsideStorage = o.optBoolean("shellOutsideStorage", d.shellOutsideStorage),
            shellNoConfirm = o.optBoolean("shellNoConfirm", d.shellNoConfirm),
            termuxEnabled = o.optBoolean("termuxEnabled", d.termuxEnabled),
            shizukuEnabled = o.optBoolean("shizukuEnabled", d.shizukuEnabled),
            allowRootShell = o.optBoolean("allowRootShell", d.allowRootShell),
            contextBudgetChars = o.optInt("contextBudgetChars", d.contextBudgetChars),
            contextCompressionThresholdPercent = o.optInt("contextCompressionThresholdPercent", d.contextCompressionThresholdPercent).coerceIn(50, 95),
            trashRetentionDays = o.optInt("trashRetentionDays", d.trashRetentionDays),
            autoSpeakResponses = o.optBoolean("autoSpeakResponses", d.autoSpeakResponses),
            keepScreenOnWhileRunning = o.optBoolean("keepScreenOnWhileRunning", d.keepScreenOnWhileRunning),
            defaultWorkingDir = o.optString("defaultWorkingDir", d.defaultWorkingDir),
            autoApproveInWorkingDir = o.optBoolean("autoApproveInWorkingDir", d.autoApproveInWorkingDir),
            strictTaskScope = o.optBoolean("strictTaskScope", d.strictTaskScope),
            sendOnEnter = o.optBoolean("sendOnEnter", d.sendOnEnter),
            notifyOnCompletion = o.optBoolean("notifyOnCompletion", d.notifyOnCompletion),
            secureScreenMode = o.optBoolean("secureScreenMode", d.secureScreenMode),
            hideNotificationPreviews = o.optBoolean("hideNotificationPreviews", d.hideNotificationPreviews),
            favoriteModels = favModels,
            maxOutputTokens = o.optInt("maxOutputTokens", d.maxOutputTokens),
            maxTaskTokens = o.optInt("maxTaskTokens", d.maxTaskTokens),
            activeInstructionProfileId = o.optString("activeInstructionProfileId", d.activeInstructionProfileId),
            instructionProfiles = profiles.ifEmpty { d.instructionProfiles },
            ttsSpeed = o.optDouble("ttsSpeed", d.ttsSpeed.toDouble()).toFloat(),
            ttsPitch = o.optDouble("ttsPitch", d.ttsPitch.toDouble()).toFloat(),
            ttsVoiceName = o.optString("ttsVoiceName", d.ttsVoiceName),
            hapticEnabled = o.optBoolean("hapticEnabled", d.hapticEnabled),
            hapticIntensity = o.optInt("hapticIntensity", d.hapticIntensity),
            hapticOnSend = o.optBoolean("hapticOnSend", d.hapticOnSend),
            hapticOnComplete = o.optBoolean("hapticOnComplete", d.hapticOnComplete),
            hapticOnConfirm = o.optBoolean("hapticOnConfirm", d.hapticOnConfirm),
            hapticOnError = o.optBoolean("hapticOnError", d.hapticOnError),
            terminalAmbientEnabled = o.optBoolean("terminalAmbientEnabled", d.terminalAmbientEnabled),
            showPromptSuggestions = o.optBoolean("showPromptSuggestions", d.showPromptSuggestions),
            showFollowUpSuggestions = o.optBoolean("showFollowUpSuggestions", d.showFollowUpSuggestions),
            customPromptSuggestions = customSuggestions,
            reasoningEffort = o.optString("reasoningEffort", d.reasoningEffort)
        )
    }
}
