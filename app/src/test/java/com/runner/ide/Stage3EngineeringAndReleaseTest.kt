package com.runner.ide

import com.runner.ide.data.AppSettings
import com.runner.ide.data.BackupCustomCommand
import com.runner.ide.data.BackupPayload
import com.runner.ide.data.ModelInfo
import com.runner.ide.data.Provider
import com.runner.ide.data.SettingsBackupManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Регрессионные проверки Этапа 3:
 * - 3.1 Расшивка монолитных файлов (<= 800 строк)
 * - 3.2 Включение R8, миграция под AGP 9 и зашифрованный экспорт/импорт настроек
 * - 3.3 Локализация (EN + RU), CI-проверка i18n и чек-лист живых устройств
 */
class Stage3EngineeringAndReleaseTest {

    private fun findRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").canonicalFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile && File(dir, "app/build.gradle.kts").isFile) {
                return dir
            }
            dir = dir.parentFile
        }
        error("Не удалось найти корень репозитория от ${System.getProperty("user.dir")}")
    }

    // ─────────────────────────── 3.1 Рефакторинг монолитов ───────────────────────────

    @Test
    fun refactoredAndNewStage3FilesStayWithin800LineLimit() {
        val repoRoot = findRepoRoot()
        val expectedFiles = listOf(
            // ToolDispatcher split
            "app/src/main/java/com/runner/ide/tools/ToolDispatcher.kt",
            "app/src/main/java/com/runner/ide/tools/ToolSchemas.kt",
            "app/src/main/java/com/runner/ide/tools/FileTools.kt",
            "app/src/main/java/com/runner/ide/tools/FileDiffAndPathTools.kt",
            "app/src/main/java/com/runner/ide/tools/SearchArchiveTools.kt",
            "app/src/main/java/com/runner/ide/tools/StorageTools.kt",
            "app/src/main/java/com/runner/ide/tools/ShellTools.kt",
            "app/src/main/java/com/runner/ide/tools/WebTools.kt",
            "app/src/main/java/com/runner/ide/tools/UrlAndClipboardTools.kt",
            "app/src/main/java/com/runner/ide/tools/IdeTools.kt",
            "app/src/main/java/com/runner/ide/tools/ToolHitlMetadata.kt",
            // SettingsScreen split
            "app/src/main/java/com/runner/ide/ui/SettingsScreen.kt",
            "app/src/main/java/com/runner/ide/ui/SettingsRootScreen.kt",
            "app/src/main/java/com/runner/ide/ui/ProvidersSettings.kt",
            "app/src/main/java/com/runner/ide/ui/ModelSettings.kt",
            "app/src/main/java/com/runner/ide/ui/SecuritySettings.kt",
            "app/src/main/java/com/runner/ide/ui/IdeSettings.kt",
            "app/src/main/java/com/runner/ide/ui/IdeBridgeSettings.kt",
            "app/src/main/java/com/runner/ide/ui/AppearanceSettings.kt",
            "app/src/main/java/com/runner/ide/ui/AppearanceThemeSettings.kt",
            "app/src/main/java/com/runner/ide/ui/AppearanceColorPicker.kt",
            "app/src/main/java/com/runner/ide/ui/AppearanceAudioHaptic.kt",
            "app/src/main/java/com/runner/ide/ui/BackupSettings.kt",
            "app/src/main/java/com/runner/ide/ui/TrashAndLogsSettings.kt",
            "app/src/main/java/com/runner/ide/ui/SettingsComponents.kt",
            // MainViewModel split
            "app/src/main/java/com/runner/ide/ui/MainViewModel.kt",
            "app/src/main/java/com/runner/ide/ui/MainUiState.kt",
            "app/src/main/java/com/runner/ide/ui/AgentPlanHelpers.kt",
            "app/src/main/java/com/runner/ide/ui/AgentLoopController.kt",
            "app/src/main/java/com/runner/ide/ui/AgentToolExecution.kt",
            "app/src/main/java/com/runner/ide/ui/ChatSessionManager.kt",
            "app/src/main/java/com/runner/ide/ui/MainViewModelTrashAndContext.kt",
            "app/src/main/java/com/runner/ide/ui/MainViewModelProviders.kt",
            "app/src/main/java/com/runner/ide/ui/MainViewModelSendFlow.kt",
            "app/src/main/java/com/runner/ide/ui/MainViewModelStreamingAndPrompt.kt",
            // ChatScreen split
            "app/src/main/java/com/runner/ide/ui/ChatScreen.kt",
            "app/src/main/java/com/runner/ide/ui/ChatTopBar.kt",
            "app/src/main/java/com/runner/ide/ui/ChatBanners.kt",
            "app/src/main/java/com/runner/ide/ui/ChatMessageList.kt",
            "app/src/main/java/com/runner/ide/ui/ChatFeedGrouping.kt",
            "app/src/main/java/com/runner/ide/ui/ChatMessageItem.kt",
            "app/src/main/java/com/runner/ide/ui/ChatMessageMediaAndReasoning.kt",
            "app/src/main/java/com/runner/ide/ui/ChatPlanCard.kt",
            "app/src/main/java/com/runner/ide/ui/ChatTimelineComponents.kt",
            "app/src/main/java/com/runner/ide/ui/ChatTimelineStepRow.kt",
            "app/src/main/java/com/runner/ide/ui/ChatToolCards.kt",
            "app/src/main/java/com/runner/ide/ui/ChatDialogs.kt",
            "app/src/main/java/com/runner/ide/ui/ChatSheetsHost.kt",
            "app/src/main/java/com/runner/ide/ui/ChatConfirmationSheet.kt",
            "app/src/main/java/com/runner/ide/ui/ChatBottomComposer.kt",
            // Stage 3.2 & 3.3 new modules
            "app/src/main/java/com/runner/ide/data/SettingsBackupManager.kt",
            "app/src/main/java/com/runner/ide/util/LocaleHelper.kt",
            // Stage 4 remaining monoliths split (<= 800 lines)
            "app/src/main/java/com/runner/ide/ui/AgentTurnTimeline.kt",
            "app/src/main/java/com/runner/ide/ui/AgentTurnTimelineFormatting.kt",
            "app/src/main/java/com/runner/ide/ui/AgentTurnActionRunBlock.kt",
            "app/src/main/java/com/runner/ide/ui/components/WebPreview.kt",
            "app/src/main/java/com/runner/ide/ui/components/WebPreviewModelsAndHelpers.kt",
            "app/src/main/java/com/runner/ide/ui/components/WebPreviewConsolePanel.kt",
            "app/src/main/java/com/runner/ide/ui/ide/IdeScreen.kt",
            "app/src/main/java/com/runner/ide/ui/ide/IdeScreenChrome.kt",
            "app/src/main/java/com/runner/ide/ui/ide/IdeScreenDialogs.kt",
            "app/src/main/java/com/runner/ide/tools/TrashStore.kt",
            "app/src/main/java/com/runner/ide/tools/TrashStoreRestore.kt",
            "app/src/main/java/com/runner/ide/tools/TrashStoreManifestAndIo.kt",
            "app/src/main/java/com/runner/ide/ui/components/ChatInputBar.kt",
            "app/src/main/java/com/runner/ide/ui/components/ChatInputBarComponents.kt",
            "app/src/main/java/com/runner/ide/ui/components/ProviderLogos.kt",
            "app/src/main/java/com/runner/ide/ui/components/ProviderLogosVectorsCore.kt",
            "app/src/main/java/com/runner/ide/ui/components/ProviderLogosVectorsExtended.kt",
            "app/src/main/java/com/runner/ide/ide/IdeWorkspaceManager.kt",
            "app/src/main/java/com/runner/ide/ide/IdeWorkspaceDiffAndTerminal.kt"
        )

        expectedFiles.forEach { rel ->
            val file = File(repoRoot, rel)
            assertTrue("Отсутствует файл $rel", file.isFile)
            val lineCount = file.readLines(Charsets.UTF_8).size
            assertTrue(
                "Файл $rel превышает лимит 800 строк ($lineCount строк)",
                lineCount <= 800
            )
        }
    }

    // ─────────────────────────── 3.2 R8, AGP 9 & Encrypted Backup ───────────────────────────

    @Test
    fun encryptedBackupRoundTripPreservesSettingsProvidersMemoryAndCommands() {
        val original = BackupPayload(
            exportedAt = 1_700_000_000_000L,
            settings = AppSettings(
                userInstructions = "Отвечай кратко и по делу.",
                temperature = 0.35f,
                maxSteps = 24,
                readOnlyMode = true,
                termuxEnabled = true,
                contextBudgetChars = 96_000,
                favoriteModels = setOf("openai:gpt-4o", "deepseek:deepseek-chat"),
                customPromptSuggestions = listOf("Проверь git diff", "Запусти тесты"),
                reasoningEffort = "medium"
            ),
            providers = listOf(
                Provider(
                    id = "openai",
                    name = "OpenAI",
                    baseUrl = "https://api.openai.com/v1",
                    apiKey = "sk-test-secret-key-123456",
                    models = listOf(ModelInfo(id = "gpt-4o", name = "GPT-4o")),
                    selectedModel = "gpt-4o"
                )
            ),
            activeProviderId = "openai",
            fallbackProviderIds = listOf("deepseek"),
            memoryTopics = mapOf(
                "preferences" to "- Kotlin + Compose\n- Min SDK 26",
                "environment" to "- Termux + GitHub CLI"
            ),
            customCommands = listOf(
                BackupCustomCommand(
                    id = "cmd-1",
                    name = "audit",
                    description = "Проверка безопасности",
                    prompt = "Проведи аудит кода в текущей папке",
                    argsHint = "[путь]",
                    createdAt = 100L,
                    updatedAt = 200L
                )
            )
        )

        val plainJson = SettingsBackupManager.serializePayload(original)
        val encrypted = SettingsBackupManager.encryptPayload(plainJson, "StrongPass#2026")

        assertFalse("Секретный ключ не должен встречаться в открытом виде", encrypted.contains("sk-test-secret-key-123456"))
        assertNotEquals(plainJson, encrypted)

        val decryptedJson = SettingsBackupManager.decryptPayload(encrypted, "StrongPass#2026")
        val restored = SettingsBackupManager.deserializePayload(decryptedJson)

        assertEquals(original.activeProviderId, restored.activeProviderId)
        assertEquals(original.fallbackProviderIds, restored.fallbackProviderIds)
        assertEquals(original.settings.userInstructions, restored.settings.userInstructions)
        assertEquals(original.settings.temperature, restored.settings.temperature, 0.001f)
        assertEquals(original.settings.maxSteps, restored.settings.maxSteps)
        assertEquals(original.settings.readOnlyMode, restored.settings.readOnlyMode)
        assertEquals(original.settings.termuxEnabled, restored.settings.termuxEnabled)
        assertEquals(original.settings.favoriteModels, restored.settings.favoriteModels)
        assertEquals(original.settings.customPromptSuggestions, restored.settings.customPromptSuggestions)
        assertEquals(original.providers.size, restored.providers.size)
        assertEquals("sk-test-secret-key-123456", restored.providers.first().apiKey)
        assertEquals(original.memoryTopics, restored.memoryTopics)
        assertEquals(1, restored.customCommands.size)
        assertEquals("audit", restored.customCommands.first().name)
    }

    @Test
    fun encryptedBackupRejectsWrongPasswordShortPasswordAndTampering() {
        val sample = SettingsBackupManager.serializePayload(BackupPayload(activeProviderId = "gemini"))

        try {
            SettingsBackupManager.encryptPayload(sample, "123")
            fail("Короткий пароль должен отклоняться")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        val encrypted = SettingsBackupManager.encryptPayload(sample, "ValidPassword99")

        try {
            SettingsBackupManager.decryptPayload(encrypted, "WrongPassword99")
            fail("Неверный пароль должен отклоняться")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        val tampered = encrypted.replace("\"RUNNER_IDE_BACKUP_V1\"", "\"RUNNER_IDE_BACKUP_V9\"")
        try {
            SettingsBackupManager.decryptPayload(tampered, "ValidPassword99")
            fail("Подменённый конверт должен отклоняться")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun gradleBuildEnablesR8AndRemovesLegacyApplicationVariantsApi() {
        val repoRoot = findRepoRoot()
        val gradle = File(repoRoot, "app/build.gradle.kts").readText(Charsets.UTF_8)

        assertTrue("R8 (isMinifyEnabled = true) должен быть включён", gradle.contains("isMinifyEnabled = true"))
        assertTrue("Сжатие ресурсов (isShrinkResources = true) должно быть включено", gradle.contains("isShrinkResources = true"))
        assertFalse("Legacy applicationVariants.all должен быть удалён для AGP 9", gradle.contains("applicationVariants.all"))
        assertFalse("Legacy BaseVariantOutputImpl должен быть удалён для AGP 9", gradle.contains("BaseVariantOutputImpl"))
        assertTrue("Должно использоваться base.archivesName с префиксом RunnerIDE-", gradle.contains("archivesName.set(\"RunnerIDE-"))

        val proguard = File(repoRoot, "app/proguard-rules.pro").readText(Charsets.UTF_8)
        assertTrue(proguard.contains("SettingsBackupManager"))
        assertTrue(proguard.contains("io.github.rosemoe.sora.**"))
        assertTrue(proguard.contains("androidx.room.Entity"))
    }

    // ─────────────────────────── 3.3 Локализация и чек-лист устройств ───────────────────────────

    @Test
    fun localizationResourcesI18nScriptAndDeviceChecklistExistAndMatch() {
        val repoRoot = findRepoRoot()
        val enFile = File(repoRoot, "app/src/main/res/values/strings.xml")
        val ruFile = File(repoRoot, "app/src/main/res/values-ru/strings.xml")
        val i18nScript = File(repoRoot, "tools/i18n_check.py")
        val checklist = File(repoRoot, "docs/DEVICE_TEST_CHECKLIST.md")
        val ci = File(repoRoot, ".github/workflows/build.yml").readText(Charsets.UTF_8)

        assertTrue("Отсутствует res/values/strings.xml", enFile.isFile)
        assertTrue("Отсутствует res/values-ru/strings.xml", ruFile.isFile)
        assertTrue("Отсутствует tools/i18n_check.py", i18nScript.isFile)
        assertTrue("Отсутствует docs/DEVICE_TEST_CHECKLIST.md", checklist.isFile)
        assertTrue("CI должен запускать tools/i18n_check.py", ci.contains("tools/i18n_check.py"))

        val keyRegex = Regex("""<string\s+name="([^"]+)">""")
        val enKeys = keyRegex.findAll(enFile.readText(Charsets.UTF_8)).map { it.groupValues[1] }.toSet()
        val ruKeys = keyRegex.findAll(ruFile.readText(Charsets.UTF_8)).map { it.groupValues[1] }.toSet()

        assertTrue("Ожидается не менее 80 локализованных строк", enKeys.size >= 80)
        assertEquals("Ключи EN и RU strings.xml должны полностью совпадать", enKeys, ruKeys)
    }
}
