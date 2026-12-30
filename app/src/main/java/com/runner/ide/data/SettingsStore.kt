package com.runner.ide.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Единый DataStore для UI-настроек и поведенческих флагов приложения.
 *
 * Выполняет одноразовую автоматическую миграцию из устаревших SharedPreferences
 * (`runner_settings`, `runner_prefs`, `runner_permissions`, `runner_skills_prefs`)
 * без потери пользовательских данных. Секретные значения (`customHeaders`,
 * `webSearchApiKey`) шифруются через [SecureStore] (Android Keystore AES-256-GCM).
 */
val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "runner_settings_ds",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    produceMigrations = { context ->
        listOf(
            SharedPreferencesMigration(context, SettingsStore.PREFS_NAME),
            SharedPreferencesMigration(
                context = context,
                sharedPreferencesName = "runner_prefs",
                keysToMigrate = setOf(SettingsStore.KEY_LEGACY_PROXY)
            ),
            SharedPreferencesMigration(
                context = context,
                sharedPreferencesName = "runner_permissions",
                keysToMigrate = setOf(SettingsStore.KEY_INITIAL_PERMISSIONS_REQUESTED)
            ),
            SharedPreferencesMigration(
                context = context,
                sharedPreferencesName = "runner_skills_prefs",
                keysToMigrate = setOf(SettingsStore.KEY_DISABLED_SKILL_IDS)
            )
        )
    }
)

class SettingsStore(context: Context) {

    private val dataStore = context.applicationContext.settingsDataStore

    val settingsFlow: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                Log.w(TAG, "Ошибка чтения SettingsStore DataStore, используется пустой снимок", exception)
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> decodeSettings(prefs) }

    fun load(): AppSettings = runBlocking(Dispatchers.IO) {
        val prefs = readPreferencesSnapshot()
        val storedProxy = prefs[P_PROXY]
        val legacyProxy = prefs[P_LEGACY_PROXY].orEmpty()
        val rawSteps = prefs[P_MAX_STEPS] ?: AppSettings.DEFAULT_MAX_STEPS
        val maxStepsMigrated = prefs[P_MIGRATED_MAX_STEPS_V2] ?: false
        val effectiveSteps = resolveMaxStepsMigration(rawSteps, maxStepsMigrated)

        val needsProxyMigration = storedProxy == null && legacyProxy.isNotBlank()
        if (needsProxyMigration || !maxStepsMigrated) {
            safeEdit { mutable ->
                if (needsProxyMigration) {
                    mutable[P_PROXY] = legacyProxy
                    mutable.remove(P_LEGACY_PROXY)
                }
                if (!maxStepsMigrated) {
                    if (effectiveSteps != rawSteps) mutable[P_MAX_STEPS] = effectiveSteps
                    mutable[P_MIGRATED_MAX_STEPS_V2] = true
                }
            }
        }

        decodeSettings(prefs)
    }

    fun save(settings: AppSettings) = runBlocking(Dispatchers.IO) {
        val encryptedHeaders = if (settings.customHeaders.isBlank()) {
            null
        } else {
            SecureStore.encrypt(settings.customHeaders)
        }
        val profilesArray = JSONArray()
        for (profile in settings.instructionProfiles) {
            val obj = JSONObject().apply {
                put("id", profile.id)
                put("title", profile.title)
                put("instructions", profile.instructions)
                put("isBuiltIn", profile.isBuiltIn)
            }
            profilesArray.put(obj)
        }

        safeEdit { prefs ->
            prefs[P_ACTIVE_PROFILE_ID] = settings.activeInstructionProfileId
            prefs[P_INSTRUCTION_PROFILES] = profilesArray.toString()
            prefs[P_PROMPT] = settings.effectiveInstructions
            prefs[P_TEMPERATURE] = settings.temperature
            prefs[P_MAX_STEPS] = settings.maxSteps
            prefs[P_MIGRATED_MAX_STEPS_V2] = true
            prefs[P_PROXY] = settings.reverseProxyUrl
            prefs[P_CONNECT_TIMEOUT] = settings.connectTimeoutSeconds
            prefs[P_RESPONSE_TIMEOUT] = settings.responseTimeoutSeconds
            prefs.remove(P_TIMEOUT)
            prefs.remove(P_LEGACY_PROXY)
            prefs[P_TEXT_SCALE] = settings.textScale
            prefs[P_SHOW_TOOL_DETAILS] = settings.showToolDetails
            prefs[P_SHOW_STATS] = settings.showStats
            prefs[P_MOTION_ENABLED] = settings.motionEnabled
            prefs[P_ACCESSIBILITY_ENHANCED] = settings.accessibilityEnhanced
            prefs[P_CHAT_CLASSIC_LOOK] = settings.chatClassicLook
            prefs[P_DISCLAIMER_ACCEPTED] = settings.disclaimerAccepted
            prefs[P_ONBOARDING_COMPLETED] = settings.onboardingCompleted
            prefs[P_PLANNING_ENABLED] = settings.planningEnabled
            prefs[P_CONFIRM_EVERY_STEP] = settings.confirmEveryStep
            prefs[P_CONFIRM_DANGEROUS] = settings.confirmDangerous
            prefs[P_READ_ONLY_MODE] = settings.readOnlyMode
            prefs[P_DRY_RUN_FIRST] = settings.dryRunFirst
            prefs[P_PRUNE_TOOLS] = settings.pruneTools
            prefs[P_APPROVED_SIGNATURES] = HashSet(settings.approvedOperationSignatures)
            prefs[P_SHELL_OUTSIDE_STORAGE] = settings.shellOutsideStorage
            prefs[P_SHELL_NO_CONFIRM] = settings.shellNoConfirm
            prefs[P_TERMUX_ENABLED] = settings.termuxEnabled
            prefs[P_SHIZUKU_ENABLED] = settings.shizukuEnabled
            prefs[P_ALLOW_ROOT_SHELL] = settings.allowRootShell
            prefs[P_CONTEXT_BUDGET] = settings.contextBudgetChars
            prefs[P_CONTEXT_COMPRESSION_THRESHOLD] = settings.contextCompressionThresholdPercent.coerceIn(50, 95)
            prefs[P_TRASH_RETENTION_DAYS] = settings.trashRetentionDays
            prefs[P_AUTO_SPEAK] = settings.autoSpeakResponses
            prefs[P_KEEP_SCREEN_ON] = settings.keepScreenOnWhileRunning
            prefs[P_DEFAULT_WORKING_DIR] = settings.defaultWorkingDir
            prefs[P_AUTO_APPROVE_IN_WORKING_DIR] = settings.autoApproveInWorkingDir
            prefs[P_STRICT_TASK_SCOPE] = settings.strictTaskScope
            prefs[P_SEND_ON_ENTER] = settings.sendOnEnter
            prefs[P_NOTIFY_ON_COMPLETION] = settings.notifyOnCompletion
            prefs[P_SECURE_SCREEN_MODE] = settings.secureScreenMode
            prefs[P_HIDE_NOTIFICATION_PREVIEWS] = settings.hideNotificationPreviews
            prefs[P_FAVORITE_MODELS] = HashSet(settings.favoriteModels)
            prefs[P_MAX_OUTPUT_TOKENS] = settings.maxOutputTokens
            prefs[P_MAX_TASK_TOKENS] = settings.maxTaskTokens
            prefs[P_TTS_SPEED] = settings.ttsSpeed
            prefs[P_TTS_PITCH] = settings.ttsPitch
            prefs[P_TTS_VOICE_NAME] = settings.ttsVoiceName
            prefs[P_HAPTIC_ENABLED] = settings.hapticEnabled
            prefs[P_HAPTIC_INTENSITY] = settings.hapticIntensity
            prefs[P_HAPTIC_ON_SEND] = settings.hapticOnSend
            prefs[P_HAPTIC_ON_COMPLETE] = settings.hapticOnComplete
            prefs[P_HAPTIC_ON_CONFIRM] = settings.hapticOnConfirm
            prefs[P_HAPTIC_ON_ERROR] = settings.hapticOnError
            prefs[P_TERMINAL_AMBIENT] = settings.terminalAmbientEnabled
            prefs[P_MIGRATED_TERMINAL_AMBIENT_V1] = true
            prefs[P_SHOW_PROMPT_SUGGESTIONS] = settings.showPromptSuggestions
            prefs[P_SHOW_FOLLOW_UP_SUGGESTIONS] = settings.showFollowUpSuggestions
            prefs[P_COMPLETION_SOUND_ENABLED] = settings.completionSoundEnabled
            prefs[P_CUSTOM_SUGGESTIONS] = JSONArray(settings.customPromptSuggestions).toString()
            prefs[P_REASONING_EFFORT] = settings.reasoningEffort

            if (encryptedHeaders != null) {
                prefs[P_CUSTOM_HEADERS_ENCRYPTED] = encryptedHeaders
                prefs.remove(P_CUSTOM_HEADERS)
            } else if (settings.customHeaders.isBlank()) {
                prefs.remove(P_CUSTOM_HEADERS)
                prefs.remove(P_CUSTOM_HEADERS_ENCRYPTED)
            } else {
                prefs[P_CUSTOM_HEADERS] = settings.customHeaders
                prefs.remove(P_CUSTOM_HEADERS_ENCRYPTED)
            }

            if (settings.webSearchApiKey.isBlank()) {
                prefs.remove(P_WEB_SEARCH_KEY_ENCRYPTED)
                prefs.remove(P_WEB_SEARCH_KEY)
            } else {
                val encryptedSearchKey = SecureStore.encrypt(settings.webSearchApiKey)
                if (encryptedSearchKey != null) {
                    prefs[P_WEB_SEARCH_KEY_ENCRYPTED] = encryptedSearchKey
                    prefs.remove(P_WEB_SEARCH_KEY)
                } else {
                    prefs[P_WEB_SEARCH_KEY] = settings.webSearchApiKey
                    prefs.remove(P_WEB_SEARCH_KEY_ENCRYPTED)
                }
            }
        }
    }

    // --- Унифицированные UI-флаги (ранее хранились в разрозненных SharedPreferences) ---

    fun isInitialPermissionsRequested(): Boolean = runBlocking(Dispatchers.IO) {
        readPreferencesSnapshot()[P_INITIAL_PERMISSIONS_REQUESTED] ?: false
    }

    fun markInitialPermissionsRequested() = runBlocking(Dispatchers.IO) {
        safeEdit { it[P_INITIAL_PERMISSIONS_REQUESTED] = true }
    }

    fun isStoragePromptShown(): Boolean = runBlocking(Dispatchers.IO) {
        readPreferencesSnapshot()[P_STORAGE_PROMPT_SHOWN] ?: false
    }

    fun markStoragePromptShown() = runBlocking(Dispatchers.IO) {
        safeEdit { it[P_STORAGE_PROMPT_SHOWN] = true }
    }

    fun getDisabledSkillIds(): Set<String> = runBlocking(Dispatchers.IO) {
        readPreferencesSnapshot()[P_DISABLED_SKILL_IDS].orEmpty()
    }

    fun setSkillEnabled(skillId: String, enabled: Boolean) = runBlocking(Dispatchers.IO) {
        safeEdit { prefs ->
            val updated = HashSet(prefs[P_DISABLED_SKILL_IDS].orEmpty())
            if (enabled) updated.remove(skillId) else updated.add(skillId)
            prefs[P_DISABLED_SKILL_IDS] = updated
        }
    }

    private suspend fun readPreferencesSnapshot(): Preferences =
        dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    Log.w(TAG, "Ошибка чтения DataStore, возвращаем пустые настройки", exception)
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .first()

    private suspend fun safeEdit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        try {
            dataStore.edit { block(it) }
        } catch (e: IOException) {
            Log.e(TAG, "Не удалось записать настройки в DataStore", e)
        }
    }

    private fun decodeSettings(prefs: Preferences): AppSettings {
        val effectiveProxy = prefs[P_PROXY] ?: prefs[P_LEGACY_PROXY].orEmpty()

        val legacyTimeout = prefs[P_TIMEOUT] ?: -1
        val responseTimeout = prefs[P_RESPONSE_TIMEOUT]
            ?: if (legacyTimeout > 0) legacyTimeout else AppSettings.DEFAULT_RESPONSE_TIMEOUT
        val connectTimeout = prefs[P_CONNECT_TIMEOUT] ?: AppSettings.DEFAULT_CONNECT_TIMEOUT

        val rawSteps = prefs[P_MAX_STEPS] ?: AppSettings.DEFAULT_MAX_STEPS
        val maxStepsMigrated = prefs[P_MIGRATED_MAX_STEPS_V2] ?: false
        val effectiveSteps = resolveMaxStepsMigration(rawSteps, maxStepsMigrated)

        val encryptedHeaders = prefs[P_CUSTOM_HEADERS_ENCRYPTED]
        val customHeaders = if (!encryptedHeaders.isNullOrBlank()) {
            SecureStore.decrypt(encryptedHeaders) ?: prefs[P_CUSTOM_HEADERS].orEmpty()
        } else {
            prefs[P_CUSTOM_HEADERS].orEmpty()
        }

        val encryptedSearchKey = prefs[P_WEB_SEARCH_KEY_ENCRYPTED]
        val webSearchApiKey = if (!encryptedSearchKey.isNullOrBlank()) {
            SecureStore.decrypt(encryptedSearchKey) ?: prefs[P_WEB_SEARCH_KEY].orEmpty()
        } else {
            prefs[P_WEB_SEARCH_KEY].orEmpty()
        }

        val activeProfileId = prefs[P_ACTIVE_PROFILE_ID].orEmpty()
            .ifBlank { AppSettings.DEFAULT_PROFILE_ID }

        val profilesJson = prefs[P_INSTRUCTION_PROFILES]
        val loadedProfiles = if (!profilesJson.isNullOrBlank()) {
            try {
                val array = JSONArray(profilesJson)
                val list = ArrayList<InstructionProfile>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    list.add(
                        InstructionProfile(
                            id = obj.getString("id"),
                            title = obj.getString("title"),
                            instructions = (obj.opt("instructions") as? String).orEmpty(),
                            isBuiltIn = obj.optBoolean("isBuiltIn", false)
                        )
                    )
                }
                if (list.isEmpty()) AppSettings.DEFAULT_PROFILES else list
            } catch (e: Exception) {
                Log.w(TAG, "Повреждённый JSON профилей инструкций, сброс на дефолтные", e)
                AppSettings.DEFAULT_PROFILES
            }
        } else {
            val legacyPrompt = prefs[P_PROMPT].let { stored ->
                when {
                    stored == null -> ""
                    stored == AppSettings.CORE_SYSTEM_PROMPT -> ""
                    else -> stored
                }
            }
            if (legacyPrompt.isNotBlank()) {
                AppSettings.DEFAULT_PROFILES.map {
                    if (it.id == AppSettings.DEFAULT_PROFILE_ID) it.copy(instructions = legacyPrompt) else it
                }
            } else {
                AppSettings.DEFAULT_PROFILES
            }
        }

        val effectiveUserInstructions = loadedProfiles.firstOrNull { it.id == activeProfileId }?.instructions
            ?: prefs[P_PROMPT].let { stored ->
                when {
                    stored == null -> ""
                    stored == AppSettings.CORE_SYSTEM_PROMPT -> ""
                    else -> stored
                }
            }

        return AppSettings(
            userInstructions = effectiveUserInstructions,
            temperature = prefs[P_TEMPERATURE] ?: 0.2f,
            maxSteps = effectiveSteps,
            reverseProxyUrl = effectiveProxy,
            connectTimeoutSeconds = connectTimeout,
            responseTimeoutSeconds = responseTimeout,
            customHeaders = customHeaders,
            webSearchApiKey = webSearchApiKey,
            textScale = prefs[P_TEXT_SCALE] ?: 1f,
            showToolDetails = prefs[P_SHOW_TOOL_DETAILS] ?: true,
            showStats = prefs[P_SHOW_STATS] ?: false,
            motionEnabled = prefs[P_MOTION_ENABLED] ?: true,
            accessibilityEnhanced = prefs[P_ACCESSIBILITY_ENHANCED] ?: false,
            chatClassicLook = prefs[P_CHAT_CLASSIC_LOOK] ?: false,
            disclaimerAccepted = prefs[P_DISCLAIMER_ACCEPTED] ?: false,
            onboardingCompleted = prefs[P_ONBOARDING_COMPLETED] ?: false,
            planningEnabled = prefs[P_PLANNING_ENABLED] ?: true,
            confirmEveryStep = prefs[P_CONFIRM_EVERY_STEP] ?: false,
            confirmDangerous = prefs[P_CONFIRM_DANGEROUS] ?: true,
            readOnlyMode = prefs[P_READ_ONLY_MODE] ?: false,
            dryRunFirst = prefs[P_DRY_RUN_FIRST] ?: false,
            pruneTools = prefs[P_PRUNE_TOOLS] ?: false,
            approvedOperationSignatures = prefs[P_APPROVED_SIGNATURES]
                ?.filterNot { it.substringAfter("|", "").isEmpty() }
                ?.toSet()
                .orEmpty(),
            shellOutsideStorage = prefs[P_SHELL_OUTSIDE_STORAGE] ?: false,
            shellNoConfirm = prefs[P_SHELL_NO_CONFIRM] ?: false,
            termuxEnabled = prefs[P_TERMUX_ENABLED] ?: false,
            shizukuEnabled = prefs[P_SHIZUKU_ENABLED] ?: false,
            allowRootShell = prefs[P_ALLOW_ROOT_SHELL] ?: false,
            contextBudgetChars = prefs[P_CONTEXT_BUDGET] ?: AppSettings.DEFAULT_CONTEXT_BUDGET,
            contextCompressionThresholdPercent = (prefs[P_CONTEXT_COMPRESSION_THRESHOLD] ?: AppSettings.DEFAULT_CONTEXT_COMPRESSION_THRESHOLD).coerceIn(50, 95),
            trashRetentionDays = prefs[P_TRASH_RETENTION_DAYS] ?: AppSettings.DEFAULT_TRASH_RETENTION_DAYS,
            autoSpeakResponses = prefs[P_AUTO_SPEAK] ?: false,
            keepScreenOnWhileRunning = prefs[P_KEEP_SCREEN_ON] ?: true,
            defaultWorkingDir = prefs[P_DEFAULT_WORKING_DIR].orEmpty(),
            autoApproveInWorkingDir = prefs[P_AUTO_APPROVE_IN_WORKING_DIR] ?: false,
            strictTaskScope = prefs[P_STRICT_TASK_SCOPE] ?: false,
            sendOnEnter = prefs[P_SEND_ON_ENTER] ?: false,
            notifyOnCompletion = prefs[P_NOTIFY_ON_COMPLETION] ?: true,
            secureScreenMode = prefs[P_SECURE_SCREEN_MODE] ?: false,
            hideNotificationPreviews = prefs[P_HIDE_NOTIFICATION_PREVIEWS] ?: false,
            favoriteModels = prefs[P_FAVORITE_MODELS]?.toSet() ?: emptySet(),
            maxOutputTokens = prefs[P_MAX_OUTPUT_TOKENS] ?: 0,
            maxTaskTokens = prefs[P_MAX_TASK_TOKENS] ?: 0,
            activeInstructionProfileId = activeProfileId,
            instructionProfiles = loadedProfiles,
            ttsSpeed = prefs[P_TTS_SPEED] ?: 1.0f,
            ttsPitch = prefs[P_TTS_PITCH] ?: 1.0f,
            ttsVoiceName = prefs[P_TTS_VOICE_NAME].orEmpty(),
            hapticEnabled = prefs[P_HAPTIC_ENABLED] ?: true,
            hapticIntensity = prefs[P_HAPTIC_INTENSITY] ?: 2,
            hapticOnSend = prefs[P_HAPTIC_ON_SEND] ?: true,
            hapticOnComplete = prefs[P_HAPTIC_ON_COMPLETE] ?: true,
            hapticOnConfirm = prefs[P_HAPTIC_ON_CONFIRM] ?: true,
            hapticOnError = prefs[P_HAPTIC_ON_ERROR] ?: true,
            terminalAmbientEnabled = resolveTerminalAmbientMigration(
                rawEnabled = prefs[P_TERMINAL_AMBIENT] ?: false,
                alreadyMigrated = prefs[P_MIGRATED_TERMINAL_AMBIENT_V1] ?: false
            ),
            showPromptSuggestions = prefs[P_SHOW_PROMPT_SUGGESTIONS] ?: true,
            showFollowUpSuggestions = prefs[P_SHOW_FOLLOW_UP_SUGGESTIONS] ?: true,
            completionSoundEnabled = prefs[P_COMPLETION_SOUND_ENABLED] ?: false,
            customPromptSuggestions = parseCustomSuggestions(prefs[P_CUSTOM_SUGGESTIONS]),
            reasoningEffort = prefs[P_REASONING_EFFORT].orEmpty()
        )
    }

    internal companion object {
        private const val TAG = "SettingsStore"

        /**
         * Одноразовая миграция старого дефолта maxSteps (5 -> 10).
         * После выставления флага миграции выбор 5 шагов пользователем сохраняется.
         */
        fun resolveMaxStepsMigration(rawSteps: Int, alreadyMigrated: Boolean): Int =
            if (!alreadyMigrated && rawSteps == 5) AppSettings.DEFAULT_MAX_STEPS else rawSteps

        const val PREFS_NAME = "runner_settings"
        const val KEY_LEGACY_PROXY = "api_reverse_proxy_url"
        const val KEY_INITIAL_PERMISSIONS_REQUESTED = "initial_permissions_requested"
        const val KEY_STORAGE_PROMPT_SHOWN = "storage_prompt_shown"
        const val KEY_DISABLED_SKILL_IDS = "disabled_skill_ids"

        const val KEY_PROMPT = "system_prompt"
        const val KEY_ACTIVE_PROFILE_ID = "active_instruction_profile_id"
        const val KEY_INSTRUCTION_PROFILES = "instruction_profiles_json"
        const val KEY_TEMPERATURE = "temperature"
        const val KEY_MAX_STEPS = "max_steps"
        const val KEY_MIGRATED_MAX_STEPS_V2 = "migrated_max_steps_v2"
        const val KEY_MIGRATED_TERMINAL_AMBIENT_V1 = "migrated_terminal_ambient_v1"
        const val KEY_PROXY = "reverse_proxy_url"
        const val KEY_TIMEOUT = "timeout_seconds"
        const val KEY_CONNECT_TIMEOUT = "connect_timeout_seconds"
        const val KEY_RESPONSE_TIMEOUT = "response_timeout_seconds"
        const val KEY_CUSTOM_HEADERS = "custom_headers"
        const val KEY_CUSTOM_HEADERS_ENCRYPTED = "custom_headers_encrypted"
        const val KEY_WEB_SEARCH_KEY = "web_search_api_key"
        const val KEY_WEB_SEARCH_KEY_ENCRYPTED = "web_search_api_key_encrypted"
        const val KEY_TEXT_SCALE = "text_scale"
        const val KEY_SHOW_TOOL_DETAILS = "show_tool_details"
        const val KEY_SHOW_STATS = "show_stats"
        const val KEY_MOTION_ENABLED = "motion_enabled"
        const val KEY_ACCESSIBILITY_ENHANCED = "accessibility_enhanced"
        const val KEY_CHAT_CLASSIC_LOOK = "chat_classic_look"
        const val KEY_DISCLAIMER_ACCEPTED = "disclaimer_accepted"
        const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        const val KEY_PLANNING_ENABLED = "planning_enabled"
        const val KEY_CONFIRM_EVERY_STEP = "confirm_every_step"
        const val KEY_CONFIRM_DANGEROUS = "confirm_dangerous"
        const val KEY_READ_ONLY_MODE = "read_only_mode"
        const val KEY_DRY_RUN_FIRST = "dry_run_first"
        const val KEY_PRUNE_TOOLS = "prune_tools"
        const val KEY_APPROVED_SIGNATURES = "approved_operation_signatures"
        const val KEY_SHELL_OUTSIDE_STORAGE = "shell_outside_storage"
        const val KEY_SHELL_NO_CONFIRM = "shell_no_confirm"
        const val KEY_TERMUX_ENABLED = "termux_enabled"
        const val KEY_SHIZUKU_ENABLED = "shizuku_enabled"
        const val KEY_ALLOW_ROOT_SHELL = "allow_root_shell"
        const val KEY_CONTEXT_BUDGET = "context_budget_chars"
        const val KEY_TRASH_RETENTION_DAYS = "trash_retention_days"
        const val KEY_AUTO_SPEAK = "auto_speak_responses"
        const val KEY_KEEP_SCREEN_ON = "keep_screen_on_while_running"
        const val KEY_DEFAULT_WORKING_DIR = "default_working_dir"
        const val KEY_AUTO_APPROVE_IN_WORKING_DIR = "auto_approve_in_working_dir"
        const val KEY_STRICT_TASK_SCOPE = "strict_task_scope"
        const val KEY_SEND_ON_ENTER = "send_on_enter"
        const val KEY_NOTIFY_ON_COMPLETION = "notify_on_completion"
        const val KEY_SECURE_SCREEN_MODE = "secure_screen_mode"
        const val KEY_HIDE_NOTIFICATION_PREVIEWS = "hide_notification_previews"
        const val KEY_FAVORITE_MODELS = "favorite_models"
        const val KEY_MAX_OUTPUT_TOKENS = "max_output_tokens"
        const val KEY_MAX_TASK_TOKENS = "max_task_tokens"
        const val KEY_TTS_SPEED = "tts_speed"
        const val KEY_TTS_PITCH = "tts_pitch"
        const val KEY_TTS_VOICE_NAME = "tts_voice_name"
        const val KEY_HAPTIC_ENABLED = "haptic_enabled"
        const val KEY_HAPTIC_INTENSITY = "haptic_intensity"
        const val KEY_HAPTIC_ON_SEND = "haptic_on_send"
        const val KEY_HAPTIC_ON_COMPLETE = "haptic_on_complete"
        const val KEY_HAPTIC_ON_CONFIRM = "haptic_on_confirm"
        const val KEY_HAPTIC_ON_ERROR = "haptic_on_error"
        const val KEY_TERMINAL_AMBIENT = "terminal_ambient_enabled"
        const val KEY_SHOW_PROMPT_SUGGESTIONS = "show_prompt_suggestions"
        const val KEY_SHOW_FOLLOW_UP_SUGGESTIONS = "show_follow_up_suggestions"
        const val KEY_CUSTOM_SUGGESTIONS = "custom_prompt_suggestions_json"
        const val KEY_REASONING_EFFORT = "reasoning_effort"

        private val P_LEGACY_PROXY = stringPreferencesKey(KEY_LEGACY_PROXY)
        private val P_INITIAL_PERMISSIONS_REQUESTED = booleanPreferencesKey(KEY_INITIAL_PERMISSIONS_REQUESTED)
        private val P_STORAGE_PROMPT_SHOWN = booleanPreferencesKey(KEY_STORAGE_PROMPT_SHOWN)
        private val P_DISABLED_SKILL_IDS = stringSetPreferencesKey(KEY_DISABLED_SKILL_IDS)

        private val P_PROMPT = stringPreferencesKey(KEY_PROMPT)
        private val P_ACTIVE_PROFILE_ID = stringPreferencesKey(KEY_ACTIVE_PROFILE_ID)
        private val P_INSTRUCTION_PROFILES = stringPreferencesKey(KEY_INSTRUCTION_PROFILES)
        private val P_TEMPERATURE = floatPreferencesKey(KEY_TEMPERATURE)
        private val P_MAX_STEPS = intPreferencesKey(KEY_MAX_STEPS)
        private val P_MIGRATED_MAX_STEPS_V2 = booleanPreferencesKey(KEY_MIGRATED_MAX_STEPS_V2)
        private val P_MIGRATED_TERMINAL_AMBIENT_V1 = booleanPreferencesKey(KEY_MIGRATED_TERMINAL_AMBIENT_V1)

        /** Одноразовая миграция старого дефолта terminalAmbientEnabled (true -> false). */
        fun resolveTerminalAmbientMigration(rawEnabled: Boolean, alreadyMigrated: Boolean): Boolean =
            if (!alreadyMigrated) false else rawEnabled
        private val P_PROXY = stringPreferencesKey(KEY_PROXY)
        private val P_TIMEOUT = intPreferencesKey(KEY_TIMEOUT)
        private val P_CONNECT_TIMEOUT = intPreferencesKey(KEY_CONNECT_TIMEOUT)
        private val P_RESPONSE_TIMEOUT = intPreferencesKey(KEY_RESPONSE_TIMEOUT)
        private val P_CUSTOM_HEADERS = stringPreferencesKey(KEY_CUSTOM_HEADERS)
        private val P_CUSTOM_HEADERS_ENCRYPTED = stringPreferencesKey(KEY_CUSTOM_HEADERS_ENCRYPTED)
        private val P_WEB_SEARCH_KEY = stringPreferencesKey(KEY_WEB_SEARCH_KEY)
        private val P_WEB_SEARCH_KEY_ENCRYPTED = stringPreferencesKey(KEY_WEB_SEARCH_KEY_ENCRYPTED)
        private val P_TEXT_SCALE = floatPreferencesKey(KEY_TEXT_SCALE)
        private val P_SHOW_TOOL_DETAILS = booleanPreferencesKey(KEY_SHOW_TOOL_DETAILS)
        private val P_SHOW_STATS = booleanPreferencesKey(KEY_SHOW_STATS)
        private val P_MOTION_ENABLED = booleanPreferencesKey(KEY_MOTION_ENABLED)
        private val P_ACCESSIBILITY_ENHANCED = booleanPreferencesKey(KEY_ACCESSIBILITY_ENHANCED)
        private val P_CHAT_CLASSIC_LOOK = booleanPreferencesKey(KEY_CHAT_CLASSIC_LOOK)
        private val P_DISCLAIMER_ACCEPTED = booleanPreferencesKey(KEY_DISCLAIMER_ACCEPTED)
        private val P_ONBOARDING_COMPLETED = booleanPreferencesKey(KEY_ONBOARDING_COMPLETED)
        private val P_PLANNING_ENABLED = booleanPreferencesKey(KEY_PLANNING_ENABLED)
        private val P_CONFIRM_EVERY_STEP = booleanPreferencesKey(KEY_CONFIRM_EVERY_STEP)
        private val P_CONFIRM_DANGEROUS = booleanPreferencesKey(KEY_CONFIRM_DANGEROUS)
        private val P_READ_ONLY_MODE = booleanPreferencesKey(KEY_READ_ONLY_MODE)
        private val P_DRY_RUN_FIRST = booleanPreferencesKey(KEY_DRY_RUN_FIRST)
        private val P_PRUNE_TOOLS = booleanPreferencesKey(KEY_PRUNE_TOOLS)
        private val P_APPROVED_SIGNATURES = stringSetPreferencesKey(KEY_APPROVED_SIGNATURES)
        private val P_SHELL_OUTSIDE_STORAGE = booleanPreferencesKey(KEY_SHELL_OUTSIDE_STORAGE)
        private val P_SHELL_NO_CONFIRM = booleanPreferencesKey(KEY_SHELL_NO_CONFIRM)
        private val P_TERMUX_ENABLED = booleanPreferencesKey(KEY_TERMUX_ENABLED)
        private val P_SHIZUKU_ENABLED = booleanPreferencesKey(KEY_SHIZUKU_ENABLED)
        private val P_ALLOW_ROOT_SHELL = booleanPreferencesKey(KEY_ALLOW_ROOT_SHELL)
        private val P_CONTEXT_BUDGET = intPreferencesKey(KEY_CONTEXT_BUDGET)
        private val P_CONTEXT_COMPRESSION_THRESHOLD = intPreferencesKey("context_compression_threshold_pct")
        private val P_TRASH_RETENTION_DAYS = intPreferencesKey(KEY_TRASH_RETENTION_DAYS)
        private val P_AUTO_SPEAK = booleanPreferencesKey(KEY_AUTO_SPEAK)
        private val P_KEEP_SCREEN_ON = booleanPreferencesKey(KEY_KEEP_SCREEN_ON)
        private val P_DEFAULT_WORKING_DIR = stringPreferencesKey(KEY_DEFAULT_WORKING_DIR)
        private val P_AUTO_APPROVE_IN_WORKING_DIR = booleanPreferencesKey(KEY_AUTO_APPROVE_IN_WORKING_DIR)
        private val P_STRICT_TASK_SCOPE = booleanPreferencesKey(KEY_STRICT_TASK_SCOPE)
        private val P_SEND_ON_ENTER = booleanPreferencesKey(KEY_SEND_ON_ENTER)
        private val P_NOTIFY_ON_COMPLETION = booleanPreferencesKey(KEY_NOTIFY_ON_COMPLETION)
        private val P_SECURE_SCREEN_MODE = booleanPreferencesKey(KEY_SECURE_SCREEN_MODE)
        private val P_HIDE_NOTIFICATION_PREVIEWS = booleanPreferencesKey(KEY_HIDE_NOTIFICATION_PREVIEWS)
        private val P_FAVORITE_MODELS = stringSetPreferencesKey(KEY_FAVORITE_MODELS)
        private val P_MAX_OUTPUT_TOKENS = intPreferencesKey(KEY_MAX_OUTPUT_TOKENS)
        private val P_MAX_TASK_TOKENS = intPreferencesKey(KEY_MAX_TASK_TOKENS)
        private val P_TTS_SPEED = floatPreferencesKey(KEY_TTS_SPEED)
        private val P_TTS_PITCH = floatPreferencesKey(KEY_TTS_PITCH)
        private val P_TTS_VOICE_NAME = stringPreferencesKey(KEY_TTS_VOICE_NAME)
        private val P_HAPTIC_ENABLED = booleanPreferencesKey(KEY_HAPTIC_ENABLED)
        private val P_HAPTIC_INTENSITY = intPreferencesKey(KEY_HAPTIC_INTENSITY)
        private val P_HAPTIC_ON_SEND = booleanPreferencesKey(KEY_HAPTIC_ON_SEND)
        private val P_HAPTIC_ON_COMPLETE = booleanPreferencesKey(KEY_HAPTIC_ON_COMPLETE)
        private val P_HAPTIC_ON_CONFIRM = booleanPreferencesKey(KEY_HAPTIC_ON_CONFIRM)
        private val P_HAPTIC_ON_ERROR = booleanPreferencesKey(KEY_HAPTIC_ON_ERROR)
        private val P_TERMINAL_AMBIENT = booleanPreferencesKey(KEY_TERMINAL_AMBIENT)
        private val P_SHOW_PROMPT_SUGGESTIONS = booleanPreferencesKey(KEY_SHOW_PROMPT_SUGGESTIONS)
        private val P_SHOW_FOLLOW_UP_SUGGESTIONS = booleanPreferencesKey(KEY_SHOW_FOLLOW_UP_SUGGESTIONS)
        private val P_COMPLETION_SOUND_ENABLED = booleanPreferencesKey("completion_sound_enabled")
        private val P_CUSTOM_SUGGESTIONS = stringPreferencesKey(KEY_CUSTOM_SUGGESTIONS)
        private val P_REASONING_EFFORT = stringPreferencesKey(KEY_REASONING_EFFORT)

        private fun parseCustomSuggestions(json: String?): List<String> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val str = (arr.opt(i) as? String).orEmpty()
                    if (str.isNotBlank()) list.add(str)
                }
                list
            }.getOrDefault(emptyList())
        }
    }
}
