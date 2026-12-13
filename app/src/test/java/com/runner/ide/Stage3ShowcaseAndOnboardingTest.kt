package com.runner.ide

import com.runner.ide.data.AppSettings
import com.runner.ide.data.BackupCustomCommand
import com.runner.ide.data.BackupPayload
import com.runner.ide.data.ModelInfo
import com.runner.ide.data.Provider
import com.runner.ide.data.SettingsBackupManager
import com.runner.ide.ui.onboarding.OnboardingStep
import com.runner.ide.ui.onboarding.defaultOnboardingProviderOptions
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.Base64

/**
 * Тесты Этапа 3 (Продуктовая витрина, релиз-ноты, ускоренный онбординг и переносимость):
 * - 3.1 Визуальная витрина в docs/media/ и обновлённый README.md
 * - 3.2 Структурированные релиз-ноты в docs/releases/ и шаг Prepare release notes в build.yml
 * - 3.3 Декомпозиция OnboardingWizard.kt и ускорение первого запуска (3 шага, 5 пресетов + ConnectionTestResult)
 * - 3.4 Зашифрованный экспорт/импорт настроек (верный пароль, неверный пароль, повреждённый файл)
 */
class Stage3ShowcaseAndOnboardingTest {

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

    // ─────────────────────────── 3.1 Визуальная витрина и README ───────────────────────────

    @Test
    fun readmeAndVisualMediaShowcaseExistAndAreLinked() {
        val repoRoot = findRepoRoot()
        val requiredMedia = listOf(
            "docs/media/banner.webp",
            "docs/media/chat-code.webp",
            "docs/media/split-view-tablet.webp",
            "docs/media/sora-editor-diff.webp",
            "docs/media/agent-changes-rollback.webp",
            "docs/media/live-webpreview.webp",
            "docs/media/terminal-sh-termux.webp",
            "docs/media/demo.gif"
        )

        requiredMedia.forEach { rel ->
            val file = File(repoRoot, rel)
            assertTrue("Отсутствует визуальный ассет $rel", file.isFile)
            assertTrue("Файл $rel не должен быть пустым", file.length() > 1024L)
        }

        val readme = File(repoRoot, "README.md").readText(Charsets.UTF_8)
        requiredMedia.forEach { rel ->
            assertTrue("README.md должен ссылаться на $rel", readme.contains(rel))
        }
        assertTrue("README.md должен содержать бейджи shields.io", readme.contains("img.shields.io"))
        assertTrue("README.md должен содержать секцию быстрого старта", readme.contains("Быстрый старт за 3 шага"))
    }

    // ─────────────────────────── 3.2 Структурированные релиз-ноты в CI ───────────────────────────

    @Test
    fun structuredReleaseNotesTemplateAndCiWorkflowIntegrationExist() {
        val repoRoot = findRepoRoot()
        val template = File(repoRoot, "docs/releases/TEMPLATE.md")
        val guide = File(repoRoot, "docs/releases/README.md")
        assertTrue("Отсутствует docs/releases/TEMPLATE.md", template.isFile)
        assertTrue("Отсутствует docs/releases/README.md", guide.isFile)

        val templateText = template.readText(Charsets.UTF_8)
        assertTrue(templateText.contains("## Новое"))
        assertTrue(templateText.contains("## Исправления"))
        assertTrue(templateText.contains("## Безопасность / Известные ограничения"))

        val workflow = File(repoRoot, ".github/workflows/build.yml").readText(Charsets.UTF_8)
        assertTrue("CI должен проверять docs/releases/ перед созданием релиза", workflow.contains("docs/releases/"))
        assertTrue("CI должен передавать body_path в Create GitHub Release", workflow.contains("body_path:"))
        assertTrue("CI должен сохранять фолбэк на generate_release_notes", workflow.contains("generate_release_notes:"))
    }

    // ─────────────────────────── 3.3 Ускоренный онбординг и декомпозиция ───────────────────────────

    @Test
    fun onboardingWizardIsDecomposedAndSupportsAllFivePresetsInThreeSteps() {
        val repoRoot = findRepoRoot()
        val onboardingFiles = listOf(
            "app/src/main/java/com/runner/ide/ui/OnboardingWizard.kt",
            "app/src/main/java/com/runner/ide/ui/onboarding/OnboardingModels.kt",
            "app/src/main/java/com/runner/ide/ui/onboarding/OnboardingProviderStep.kt",
            "app/src/main/java/com/runner/ide/ui/onboarding/OnboardingKeyStep.kt",
            "app/src/main/java/com/runner/ide/ui/onboarding/OnboardingModelStep.kt"
        )

        onboardingFiles.forEach { rel ->
            val file = File(repoRoot, rel)
            assertTrue("Отсутствует файл онбординга $rel", file.isFile)
            val lines = file.readLines(Charsets.UTF_8).size
            assertTrue("Файл $rel превышает лимит 600 строк ($lines)", lines <= 600)
        }

        // Сокращённый путь: 3 шага вместо 5
        assertEquals(3, OnboardingStep.entries.size)
        assertEquals(OnboardingStep.PROVIDER, OnboardingStep.KEY.previous())
        assertEquals(OnboardingStep.KEY, OnboardingStep.MODEL.previous())

        // Все 5 обязательных пресетов + custom
        val optionIds = defaultOnboardingProviderOptions().map { it.id }.toSet()
        listOf("groq", "gemini", "openrouter", "deepseek", "openai", "custom").forEach { expectedId ->
            assertTrue("В онбординге отсутствует пресет $expectedId", expectedId in optionIds)
        }

        // Проверка подключения через ConnectionTestResult
        val wizardSource = File(repoRoot, "app/src/main/java/com/runner/ide/ui/OnboardingWizard.kt")
            .readText(Charsets.UTF_8)
        assertTrue(
            "OnboardingWizard должен использовать ConnectionTestResult",
            wizardSource.contains("ConnectionTestResult") && wizardSource.contains("testOnboardingConnection")
        )
    }

    // ─────────────────────────── 3.4 Зашифрованный бэкап: защита от повреждений ───────────────────────────

    @Test
    fun encryptedBackupHandlesValidPasswordWrongPasswordAndCorruptedPayloads() {
        val original = BackupPayload(
            exportedAt = 1_735_000_000_000L,
            settings = AppSettings(
                defaultWorkingDir = "/storage/emulated/0/Projects/RunnerIDE",
                termuxEnabled = true,
                autoApproveInWorkingDir = true,
                contextBudgetChars = 84_000
            ),
            providers = listOf(
                Provider(
                    id = "groq",
                    name = "Groq",
                    baseUrl = "https://api.groq.com/openai/v1",
                    apiKey = "gsk_super_secret_token_987654",
                    models = listOf(ModelInfo("openai/gpt-oss-120b")),
                    selectedModel = "openai/gpt-oss-120b"
                )
            ),
            activeProviderId = "groq",
            customCommands = listOf(
                BackupCustomCommand(
                    id = "c1",
                    name = "review",
                    description = "Код-ревью диффа",
                    prompt = "Проверь текущие изменения в git diff"
                )
            )
        )

        val plain = SettingsBackupManager.serializePayload(original)
        val encrypted = SettingsBackupManager.encryptPayload(plain, "TransferPass!2026")
        assertFalse(encrypted.contains("gsk_super_secret_token_987654"))

        // 1. Верный пароль
        val decrypted = SettingsBackupManager.decryptPayload(encrypted, "TransferPass!2026")
        val restored = SettingsBackupManager.deserializePayload(decrypted)
        assertEquals("groq", restored.activeProviderId)
        assertEquals("gsk_super_secret_token_987654", restored.providers.first().apiKey)
        assertEquals("/storage/emulated/0/Projects/RunnerIDE", restored.settings.defaultWorkingDir)
        assertEquals("review", restored.customCommands.first().name)

        // 2. Неверный пароль
        assertThrowsIllegalArgument("Неверный пароль должен отклоняться") {
            SettingsBackupManager.decryptPayload(encrypted, "WrongPass!2026")
        }

        // 3. Повреждённый ciphertext (инверсия бита)
        val json = JSONObject(encrypted)
        val cipherBytes = Base64.getDecoder().decode(json.getString("ciphertext"))
        cipherBytes[cipherBytes.size / 2] = (cipherBytes[cipherBytes.size / 2].toInt() xor 0xFF).toByte()
        json.put("ciphertext", Base64.getEncoder().encodeToString(cipherBytes))
        assertThrowsIllegalArgument("Повреждённый шифротекст должен отклоняться") {
            SettingsBackupManager.decryptPayload(json.toString(), "TransferPass!2026")
        }

        // 4. Некорректный Base64 / усечённый IV
        val badIv = JSONObject(encrypted).apply {
            put("iv", Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3)))
        }
        assertThrowsIllegalArgument("Усечённый IV должен отклоняться") {
            SettingsBackupManager.decryptPayload(badIv.toString(), "TransferPass!2026")
        }

        // 5. Мусор вместо JSON
        assertThrowsIllegalArgument("Произвольный текст вместо бэкапа должен отклоняться") {
            SettingsBackupManager.decryptPayload("not-a-json-backup", "TransferPass!2026")
        }
    }

    private fun assertThrowsIllegalArgument(message: String, block: () -> Unit) {
        try {
            block()
            fail(message)
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
