package com.runner.ide.util

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Управление локалью приложения (System / English / Русский).
 *
 * Хранит выбранный код языка в легковесных SharedPreferences, чтобы
 * `MainActivity.attachBaseContext()` мог применить локаль до старта Compose.
 */
object LocaleHelper {

    const val LANG_SYSTEM = ""
    const val LANG_EN = "en"
    const val LANG_RU = "ru"

    private const val PREFS_NAME = "runner_locale"
    private const val KEY_LANGUAGE = "app_language"

    fun getSavedLanguage(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_LANGUAGE, LANG_SYSTEM).orEmpty()
        return if (raw == LANG_EN || raw == LANG_RU) raw else LANG_SYSTEM
    }

    fun saveLanguage(context: Context, languageCode: String) {
        val normalized = when (languageCode.lowercase(Locale.ROOT)) {
            LANG_EN -> LANG_EN
            LANG_RU -> LANG_RU
            else -> LANG_SYSTEM
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, normalized)
            .apply()
    }

    /** Возвращает [Context] с применённой пользовательской локалью (или исходный при системной). */
    fun wrapContext(base: Context): Context {
        val lang = getSavedLanguage(base)
        if (lang.isBlank()) return base
        val locale = Locale(lang)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        return base.createConfigurationContext(config)
    }
}
