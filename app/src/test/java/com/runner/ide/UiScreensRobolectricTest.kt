package com.runner.ide

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.runner.ide.data.AppSettings
import com.runner.ide.data.SettingsBackupManager
import com.runner.ide.data.SettingsStore
import com.runner.ide.util.LocaleHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Robolectric-тесты критических ресурсов экранов (Чат, IDE, Настройки, Split-view),
 * переключения локали EN/RU и зашифрованного переноса конфигурации на Android runtime.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UiScreensRobolectricTest {

    @Test
    @Config(qualifiers = "en")
    fun defaultEnglishResourcesCoverChatIdeSettingsAndSplitView() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("Runner IDE", app.getString(R.string.app_name))
        assertEquals("Chat", app.getString(R.string.nav_chat))
        assertEquals("IDE", app.getString(R.string.nav_ide))
        assertEquals("Split View", app.getString(R.string.nav_split))
        assertEquals("Settings", app.getString(R.string.nav_settings))
        assertEquals("Export encrypted backup", app.getString(R.string.backup_export_button))
        assertEquals("Git", app.getString(R.string.ide_git_tab))
        assertTrue(app.getString(R.string.chat_context_usage_cd, 75).contains("75%"))
    }

    @Test
    @Config(qualifiers = "ru")
    fun russianResourcesCoverChatIdeSettingsAndSplitView() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("Runner IDE", app.getString(R.string.app_name))
        assertEquals("Чат", app.getString(R.string.nav_chat))
        assertEquals("IDE", app.getString(R.string.nav_ide))
        assertEquals("Раздельный экран", app.getString(R.string.nav_split))
        assertEquals("Настройки", app.getString(R.string.nav_settings))
        assertEquals("Экспортировать бэкап", app.getString(R.string.backup_export_button))
        assertEquals("Терминал", app.getString(R.string.ide_terminal_tab))
        assertTrue(app.getString(R.string.chat_context_usage_cd, 82).contains("82%"))
    }

    @Test
    fun localeHelperPersistsAndWrapsContextForEnRuAndSystem() {
        val app = ApplicationProvider.getApplicationContext<Application>()

        LocaleHelper.saveLanguage(app, LocaleHelper.LANG_RU)
        assertEquals("ru", LocaleHelper.getSavedLanguage(app))
        val ruCtx = LocaleHelper.wrapContext(app)
        assertEquals("ru", ruCtx.resources.configuration.locales[0].language)

        LocaleHelper.saveLanguage(app, LocaleHelper.LANG_EN)
        assertEquals("en", LocaleHelper.getSavedLanguage(app))
        val enCtx = LocaleHelper.wrapContext(app)
        assertEquals("en", enCtx.resources.configuration.locales[0].language)

        LocaleHelper.saveLanguage(app, LocaleHelper.LANG_SYSTEM)
        assertEquals("", LocaleHelper.getSavedLanguage(app))
    }

    @Test
    fun manifestRegistersMainActivityLauncherAndShareSheetIntent() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pm = app.packageManager

        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(app.packageName)
        }
        val mainResolved = pm.resolveActivity(launchIntent, 0)
        assertNotNull("MainActivity должна быть зарегистрирована как LAUNCHER", mainResolved)
        assertEquals(MainActivity::class.java.name, mainResolved!!.activityInfo.name)

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            setPackage(app.packageName)
        }
        val shareResolved = pm.resolveActivity(shareIntent, 0)
        assertNotNull("MainActivity должна поддерживать Share-sheet ACTION_SEND", shareResolved)
    }

    @Test
    fun encryptedBackupEndToEndExportAndRestoreOnAndroidContext() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val store = SettingsStore(app)
        store.save(
            AppSettings(
                userInstructions = "Robolectric E2E instruction", instructionProfiles = AppSettings.DEFAULT_PROFILES.map { if (it.id == AppSettings.DEFAULT_PROFILE_ID) it.copy(instructions = "Robolectric E2E instruction") else it },
                maxSteps = 19,
                readOnlyMode = true
            )
        )

        val encrypted = SettingsBackupManager.createEncryptedBackup(app, "DeviceMigration#2026")
        assertFalse(encrypted.contains("Robolectric E2E instruction"))

        // Сбрасываем настройки перед восстановлением
        store.save(AppSettings(userInstructions = "", maxSteps = 10, readOnlyMode = false))
        assertEquals("", store.load().userInstructions)

        val summary = SettingsBackupManager.restoreEncryptedBackup(app, encrypted, "DeviceMigration#2026")
        assertTrue(summary.settingsRestored)
        val restored = store.load()
        assertEquals("Robolectric E2E instruction", restored.userInstructions)
        assertEquals(19, restored.maxSteps)
        assertTrue(restored.readOnlyMode)
    }
}
