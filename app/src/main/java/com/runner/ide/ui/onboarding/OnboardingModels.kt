package com.runner.ide.ui.onboarding

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.graphics.vector.ImageVector
import com.runner.ide.ui.components.ProviderLogos

/**
 * Ускоренный 3-шаговый мастер первого запуска:
 * 1. Выбор пресета провайдера (обязательный).
 * 2. Вставка ключа + мгновенная проверка [com.runner.ide.data.ConnectionTestResult] +
 *    автовыбор рекомендуемой модели (обязательный; сразу позволяет начать работу).
 * 3. Выбор другой модели и опциональная настройка Termux (по желанию).
 */
enum class OnboardingStep(val index: Int) {
    PROVIDER(0),
    KEY(1),
    MODEL(2);

    fun previous(): OnboardingStep = when (this) {
        PROVIDER -> PROVIDER
        KEY -> PROVIDER
        MODEL -> KEY
    }
}

data class OnboardingProviderOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String? = null,
    val keyUrl: String? = null,
    val icon: ImageVector? = null,
    val custom: Boolean = false,
    val isLocal: Boolean = false
)

/** Пресеты провайдеров для быстрого старта: OpenRouter, Gemini, Groq, DeepSeek, OpenAI и свой URL. */
fun defaultOnboardingProviderOptions(): List<OnboardingProviderOption> = listOf(
    OnboardingProviderOption(
        id = "github_models",
        title = "GitHub Models",
        subtitle = "Бесплатные модели через GitHub PAT или вход в GitHub",
        badge = "Бесплатно · GitHub",
        keyUrl = "https://github.com/settings/tokens",
        icon = null
    ),
    OnboardingProviderOption(
        id = "openrouter",
        title = "OpenRouter",
        subtitle = "Много моделей, есть бесплатные",
        badge = "Рекомендуем",
        keyUrl = "https://openrouter.ai/keys",
        icon = ProviderLogos.OpenRouter
    ),
    OnboardingProviderOption(
        id = "gemini",
        title = "Google AI Studio",
        subtitle = "Gemini с бесплатным лимитом",
        badge = "Бесплатно",
        keyUrl = "https://aistudio.google.com/app/apikey",
        icon = ProviderLogos.Gemini
    ),
    OnboardingProviderOption(
        id = "groq",
        title = "Groq",
        subtitle = "Быстрые модели, есть бесплатный лимит",
        badge = "Бесплатно",
        keyUrl = "https://console.groq.com/keys",
        icon = ProviderLogos.Groq
    ),
    OnboardingProviderOption(
        id = "anthropic",
        title = "Anthropic (Claude)",
        subtitle = "Нативный Messages API с Prompt Caching",
        badge = "Кэш токенов",
        keyUrl = "https://console.anthropic.com/settings/keys",
        icon = ProviderLogos.Claude
    ),
    OnboardingProviderOption(
        id = "deepseek",
        title = "DeepSeek",
        subtitle = "Сильные модели для кода по низкой цене",
        keyUrl = "https://platform.deepseek.com/api_keys",
        icon = ProviderLogos.DeepSeek
    ),
    OnboardingProviderOption(
        id = "openai",
        title = "OpenAI",
        subtitle = "Модели GPT напрямую через api.openai.com",
        keyUrl = "https://platform.openai.com/api-keys",
        icon = ProviderLogos.OpenAI
    ),
    OnboardingProviderOption(
        id = "ollama",
        title = "Ollama (Локально / LAN)",
        subtitle = "Локальные модели по Wi-Fi или Termux без API-ключа",
        badge = "Локально",
        icon = ProviderLogos.Ollama,
        isLocal = true
    ),
    OnboardingProviderOption(
        id = "lmstudio",
        title = "LM Studio (Локально / LAN)",
        subtitle = "Сервер LM Studio в локальной сети (порт 1234)",
        badge = "Локально",
        icon = null,
        isLocal = true
    ),
    OnboardingProviderOption(
        id = "vllm",
        title = "vLLM (Локально / LAN)",
        subtitle = "Высокопроизводительный vLLM сервер в LAN (порт 8000)",
        badge = "Локально",
        icon = null,
        isLocal = true
    ),
    OnboardingProviderOption(
        id = "custom",
        title = "Свой провайдер",
        subtitle = "Любой OpenAI-совместимый Base URL",
        icon = null,
        custom = true
    )
)

internal fun readClipboardText(context: Context): String? {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = manager?.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return clip.getItemAt(0)
        .coerceToText(context)
        ?.toString()
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}
