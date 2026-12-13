package com.runner.ide.ui.components

import androidx.compose.ui.graphics.vector.ImageVector
import com.runner.ide.data.extractHost

/**
 * Фирменные векторные логотипы AI-провайдеров и семейств моделей.
 *
 * Монохромные (заливка белая), цвет задаётся через tint у Icon (например, LocalContentColor
 * или приглушённый акцент), поэтому логотипы выглядят нативно и строго в тёмной теме,
 * не превращая интерфейс в новогоднюю ёлку.
 */
object ProviderLogos {
    val OpenAI: ImageVector get() = ProviderLogosVectorsCore.OpenAI
    val Gemini: ImageVector get() = ProviderLogosVectorsCore.Gemini
    val Claude: ImageVector get() = ProviderLogosVectorsCore.Claude
    val DeepSeek: ImageVector get() = ProviderLogosVectorsCore.DeepSeek
    val Groq: ImageVector get() = ProviderLogosVectorsCore.Groq
    val Meta: ImageVector get() = ProviderLogosVectorsCore.Meta
    val Mistral: ImageVector get() = ProviderLogosVectorsCore.Mistral
    val OpenRouter: ImageVector get() = ProviderLogosVectorsExtended.OpenRouter
    val Qwen: ImageVector get() = ProviderLogosVectorsExtended.Qwen
    val Perplexity: ImageVector get() = ProviderLogosVectorsExtended.Perplexity
    val TokenHarbor: ImageVector get() = ProviderLogosVectorsExtended.TokenHarbor
    val CleanApi: ImageVector get() = ProviderLogosVectorsExtended.CleanApi
    val AbniBots: ImageVector get() = ProviderLogosVectorsExtended.AbniBots
    val ProxyApi: ImageVector get() = ProviderLogosVectorsExtended.ProxyApi
    val VseGpt: ImageVector get() = ProviderLogosVectorsExtended.VseGpt
    val Together: ImageVector get() = ProviderLogosVectorsExtended.Together
    val Grok: ImageVector get() = ProviderLogosVectorsExtended.Grok
    val Nvidia: ImageVector get() = ProviderLogosVectorsExtended.Nvidia
    val Zai: ImageVector get() = ProviderLogosVectorsExtended.Zai
    val Kimi: ImageVector get() = ProviderLogosVectorsExtended.Kimi
    val MiniMax: ImageVector get() = ProviderLogosVectorsExtended.MiniMax
    val Cohere: ImageVector get() = ProviderLogosVectorsExtended.Cohere
    val Microsoft: ImageVector get() = ProviderLogosVectorsExtended.Microsoft
    val Amazon: ImageVector get() = ProviderLogosVectorsExtended.Amazon
    val ByteDance: ImageVector get() = ProviderLogosVectorsExtended.ByteDance
    val Xiaomi: ImageVector get() = ProviderLogosVectorsExtended.Xiaomi
    val StepFun: ImageVector get() = ProviderLogosVectorsExtended.StepFun
    val IBM: ImageVector get() = ProviderLogosVectorsExtended.IBM
    val Ollama: ImageVector get() = ProviderLogosVectorsExtended.Ollama
    val Fireworks: ImageVector get() = ProviderLogosVectorsExtended.Fireworks
    val Cerebras: ImageVector get() = ProviderLogosVectorsExtended.Cerebras
    val DeepInfra: ImageVector get() = ProviderLogosVectorsExtended.DeepInfra
    val HuggingFace: ImageVector get() = ProviderLogosVectorsExtended.HuggingFace

    private val OPENAI_O_SERIES_REGEX = Regex("""(?:^|[/._-])o[134](?:$|[-._/])""")
    private val GLM_MODEL_REGEX = Regex("""(?:^|[\s/._-])glm(?:$|[\s\-._/\d])""")
    private val PHI_MODEL_REGEX = Regex("""(?:^|[/._-])phi(?:$|[-._/\d])""")
    private val NOVA_MODEL_REGEX = Regex("""(?:^|[/._-])nova(?:[-._](?:micro|lite|pro|premier|sonic|canvas|reel|\d))""")
    private val MIMO_MODEL_REGEX = Regex("""(?:^|[\s/._-])mimo(?:$|[\s\-._/\d])""")
    private val STEP_MODEL_REGEX = Regex("""(?:^|[/._-])step(?:-[1234]|[\d])""")
    private val IBM_KEY_REGEX = Regex("""(?:^|[\s/._-])ibm(?:$|[\s/._-])""")
    private val ZAI_KEY_REGEX = Regex("""(?:^|[\s/._-])z[.-]?ai(?:$|[\s/._-])""")
    private val AWS_KEY_REGEX = Regex("""(?:^|[\s/._-])aws(?:$|[\s/._-])""")
    private val MONOGRAM_SPLIT_REGEX = Regex("""[^A-Za-zА-Яа-яЁё0-9]+""")
    private val MONOGRAM_STOP_TOKENS = setOf(
        "ai", "api", "org", "io", "com", "net", "dev", "v1", "v2", "v3",
        "models", "model", "labs", "lab", "www", "router", "inference", "cloud"
    )

    /**
     * Подбор логотипа по названию модели и провайдера.
     *
     * Сначала проверяется ID модели (актуально для хабов вроде OpenRouter или Groq,
     * где через один эндпоинт запускаются модели Anthropic, Meta, DeepSeek, Google и т.д.).
     * Если по модели семейство не определено — берётся логотип провайдера (в том числе по host baseUrl).
     */
    fun forModelOrProvider(
        modelId: String,
        providerId: String = "",
        providerName: String = "",
        baseUrl: String = ""
    ): ImageVector? {
        val modelKey = modelId.trim().removePrefix("models/").lowercase()
        return when {
            // Хаб-алиасы OpenRouter (openrouter/auto, openrouter/free и т.д.)
            modelKey.startsWith("openrouter/") -> OpenRouter
            // Модели семейств (порядок важен для составных ID вроде nvidia/llama-3.1-nemotron или deepseek-r1-distill-qwen)
            modelKey.contains("gemini") || modelKey.contains("gemma") || modelKey.startsWith("google/") -> Gemini
            modelKey.contains("gpt") || modelKey.contains("chatgpt") || modelKey.contains("openai") ||
                OPENAI_O_SERIES_REGEX.containsMatchIn(modelKey) -> OpenAI
            modelKey.contains("claude") || modelKey.contains("anthropic") -> Claude
            modelKey.contains("deepseek") -> DeepSeek
            modelKey.contains("grok") || modelKey.startsWith("x-ai/") || modelKey.startsWith("xai/") -> Grok
            modelKey.contains("nvidia") || modelKey.contains("nemotron") -> Nvidia
            modelKey.contains("zai-org") || modelKey.startsWith("z-ai/") || modelKey.contains("zhipu") ||
                modelKey.contains("thudm") || modelKey.contains("chatglm") ||
                GLM_MODEL_REGEX.containsMatchIn(modelKey) -> Zai
            modelKey.contains("kimi") || modelKey.contains("moonshot") -> Kimi
            modelKey.contains("minimax") || modelKey.contains("abab") -> MiniMax
            modelKey.contains("cohere") || modelKey.contains("command-r") ||
                modelKey.contains("command-a") || modelKey.contains("c4ai-command") -> Cohere
            modelKey.contains("microsoft") || PHI_MODEL_REGEX.containsMatchIn(modelKey) -> Microsoft
            modelKey.contains("amazon") || NOVA_MODEL_REGEX.containsMatchIn(modelKey) -> Amazon
            modelKey.contains("bytedance") || modelKey.contains("doubao") ||
                modelKey.startsWith("seed-") -> ByteDance
            modelKey.contains("xiaomi") || MIMO_MODEL_REGEX.containsMatchIn(modelKey) -> Xiaomi
            modelKey.contains("stepfun") || STEP_MODEL_REGEX.containsMatchIn(modelKey) -> StepFun
            modelKey.contains("granite") || modelKey.startsWith("ibm/") || modelKey.startsWith("ibm-") -> IBM
            modelKey.contains("qwen") || modelKey.contains("qwq") || modelKey.contains("qvq") -> Qwen
            modelKey.contains("mistral") || modelKey.contains("mixtral") ||
                modelKey.contains("codestral") || modelKey.contains("pixtral") ||
                modelKey.contains("ministral") || modelKey.contains("devstral") ||
                modelKey.contains("magistral") -> Mistral
            modelKey.contains("sonar") || modelKey.contains("perplexity") -> Perplexity
            modelKey.contains("llama") || modelKey.startsWith("meta/") || modelKey.startsWith("meta-") -> Meta
            modelKey.contains("groq") -> Groq
            // Если по модели не определено — смотрим провайдера (включая домен из baseUrl)
            else -> forProvider(providerId, providerName, baseUrl)
        }
    }

    /**
     * Логотип по провайдеру (по ID, имени или домену из baseUrl).
     */
    fun forProvider(
        providerId: String,
        providerName: String = "",
        baseUrl: String = ""
    ): ImageVector? {
        val host = extractHost(baseUrl)
        val key = "$providerId $providerName $host".lowercase()
        return when {
            key.contains("ollama") || baseUrl.contains(":11434") -> Ollama
            key.contains("openai") || key.contains("chatgpt") -> OpenAI
            key.contains("anthropic") || key.contains("claude") -> Claude
            key.contains("gemini") || key.contains("google") -> Gemini
            key.contains("deepseek") -> DeepSeek
            key.contains("grok") || key.contains("x-ai") || key.contains("xai") ||
                host == "x.ai" || host.endsWith(".x.ai") -> Grok
            key.contains("groq") -> Groq
            key.contains("openrouter") -> OpenRouter
            key.contains("mistral") -> Mistral
            key.contains("nvidia") || key.contains("nemotron") -> Nvidia
            key.contains("zhipu") || key.contains("bigmodel") || key.contains("chatglm") ||
                host == "z.ai" || host.endsWith(".z.ai") ||
                ZAI_KEY_REGEX.containsMatchIn(key) || GLM_MODEL_REGEX.containsMatchIn(key) -> Zai
            key.contains("kimi") || key.contains("moonshot") -> Kimi
            key.contains("minimax") || key.contains("minimaxi") -> MiniMax
            key.contains("cohere") -> Cohere
            key.contains("microsoft") || key.contains("azure") -> Microsoft
            key.contains("amazon") || key.contains("bedrock") ||
                host.endsWith(".amazonaws.com") || AWS_KEY_REGEX.containsMatchIn(key) -> Amazon
            key.contains("bytedance") || key.contains("doubao") || key.contains("volces") -> ByteDance
            key.contains("xiaomi") || MIMO_MODEL_REGEX.containsMatchIn(key) -> Xiaomi
            key.contains("stepfun") -> StepFun
            key.contains("granite") || key.contains("watsonx") || IBM_KEY_REGEX.containsMatchIn(key) -> IBM
            key.contains("fireworks") -> Fireworks
            key.contains("cerebras") -> Cerebras
            key.contains("deepinfra") -> DeepInfra
            key.contains("huggingface") || key.contains("hugging face") ||
                host == "hf.co" || host.endsWith(".hf.co") -> HuggingFace
            key.contains("meta") || key.contains("llama") -> Meta
            key.contains("perplexity") -> Perplexity
            key.contains("qwen") || key.contains("alibaba") || key.contains("dashscope") -> Qwen
            key.contains("token harbor") || key.contains("tokenharbor") -> TokenHarbor
            key.contains("clean api") || key.contains("cleanapi") -> CleanApi
            key.contains("abnibots") -> AbniBots
            key.contains("proxyapi") || key.contains("proxy api") -> ProxyApi
            key.contains("vsegpt") || key.contains("vse gpt") -> VseGpt
            key.contains("together") -> Together
            else -> null
        }
    }

    /**
     * Аккуратная 1–2 символьная монограмма для редких вендоров и кастомных провайдеров,
     * у которых нет отдельного векторного логотипа (вместо одинакового робота).
     */
    fun monogramFor(
        modelId: String = "",
        providerName: String = "",
        baseUrl: String = ""
    ): String {
        val cleanModel = modelId.trim().removePrefix("models/")
        val candidate = when {
            cleanModel.contains('/') -> {
                val segments = cleanModel.split('/').filter { it.isNotBlank() }
                if (segments.size >= 2 && segments[0].equals("accounts", ignoreCase = true)) {
                    segments[1]
                } else {
                    segments.firstOrNull().orEmpty()
                }
            }
            cleanModel.isNotBlank() && !cleanModel.equals("модель не выбрана", ignoreCase = true) -> cleanModel
            providerName.isNotBlank() && !providerName.equals("провайдер", ignoreCase = true) -> providerName
            else -> meaningfulHostLabel(extractHost(baseUrl))
        }
        return extractMonogram(candidate)
            ?: extractMonogram(providerName.takeUnless { it.equals("провайдер", ignoreCase = true) }.orEmpty())
            ?: extractMonogram(meaningfulHostLabel(extractHost(baseUrl)))
            ?: "AI"
    }

    private fun meaningfulHostLabel(host: String): String {
        if (host.isBlank()) return ""
        val labels = host.split('.').filter { it.isNotBlank() }
        if (labels.isEmpty()) return ""
        // Отбрасываем TLD и технические поддомены вроде api / www / router
        val withoutTld = if (labels.size >= 2) labels.dropLast(1) else labels
        return withoutTld.lastOrNull { it.lowercase() !in MONOGRAM_STOP_TOKENS }
            ?: withoutTld.lastOrNull()
            ?: labels.first()
    }

    private fun extractMonogram(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val allTokens = MONOGRAM_SPLIT_REGEX.split(trimmed).filter { it.isNotBlank() }
        if (allTokens.isEmpty()) return null
        val meaningful = allTokens.filter { it.lowercase() !in MONOGRAM_STOP_TOKENS }.ifEmpty { allTokens }
        return if (meaningful.size >= 2) {
            "${meaningful[0].first()}${meaningful[1].first()}".uppercase()
        } else {
            val token = meaningful[0]
            token.take(2).uppercase()
        }
    }

    /** Совместимость со старыми именами */
    val OpenAi: ImageVector get() = OpenAI
    val Anthropic: ImageVector get() = Claude
}
