package com.runner.ide.data

/** ID встроенных локальных пресетов (работают без API-ключа по localhost / LAN). */
internal val LOCAL_PROVIDER_PRESET_IDS: Set<String> = setOf("ollama", "lmstudio", "vllm")

/**
 * Проверяет, указывает ли URL на локальный или внутрисетевой (LAN) инференс-сервер:
 * `localhost`, `127.x.x.x`, `[::1]`, `10.x.x.x`, `192.168.x.x`, `172.16..31.x.x`, `*.local`, `*.lan`.
 */
fun isLocalInferenceUrl(url: String): Boolean {
    val host = extractHost(url)
    if (host.isEmpty()) return false
    if (host == "localhost" || host == "[::1]" || host == "::1" || host == "10.0.2.2") return true
    if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true

    val parts = host.split('.')
    if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
        val a = parts[0].toInt()
        val b = parts[1].toInt()
        if (a == 127) return true
        if (a == 10) return true
        if (a == 192 && b == 168) return true
        if (a == 172 && b in 16..31) return true
    }
    return false
}

/** Для локальных серверов (Ollama, LM Studio, vLLM и любых LAN/loopback URL) API-ключ необязателен. */
fun isApiKeyOptional(baseUrl: String, providerId: String = ""): Boolean =
    providerId in LOCAL_PROVIDER_PRESET_IDS || isLocalInferenceUrl(baseUrl)

internal val LEGACY_SEED_MODELS_MAP: Map<String, List<Set<String>>> = mapOf(
    "tokenharbor" to listOf(
        setOf("gpt-4o", "claude-3-5-sonnet", "gemini-2.0-flash", "deepseek-chat"),
        setOf("gpt-5.4-nano", "claude-sonnet-4.5", "gemini-2.5-flash", "deepseek-v4-pro")
    ),
    "cleanapi" to listOf(
        setOf("gpt-4o", "claude-3-5-sonnet", "gemini-2.0-flash"),
        setOf("gpt-5.4-nano", "claude-sonnet-4.5", "gemini-2.5-flash")
    ),
    "abnibots" to listOf(
        setOf("gpt-4o", "gpt-4o-mini", "claude-3-5-sonnet"),
        setOf("gpt-5.4-nano", "gpt-6-luna", "claude-sonnet-4.5")
    ),
    "proxyapi" to listOf(
        setOf("gpt-4o", "gpt-4o-mini", "claude-3-5-sonnet-20241022"),
        setOf("gpt-5.4-nano", "gpt-6-luna", "claude-sonnet-4.5")
    ),
    "vsegpt" to listOf(
        setOf("openai/gpt-4o", "anthropic/claude-3-5-sonnet"),
        setOf("openai/gpt-5.4-nano", "anthropic/claude-sonnet-4.5")
    ),
    "together" to listOf(
        setOf(
            "meta-llama/Llama-3.3-70B-Instruct-Turbo",
            "Qwen/Qwen2.5-72B-Instruct-Turbo"
        ),
        setOf(
            "meta-llama/Llama-4-Maverick-17B-128E-Instruct-Turbo",
            "Qwen/Qwen3.8-72B-Instruct-Turbo"
        )
    ),
    "gemini" to listOf(
        setOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-pro")
    ),
    "openai" to listOf(
        setOf("gpt-5.4-nano", "gpt-6-luna", "gpt-6-astra")
    ),
    "openrouter" to listOf(
        setOf(
            "qwen/qwen3.8-27b:free",
            "nvidia/nemotron-3.5-lightning:free",
            "deepseek/deepseek-v4.1-flash"
        )
    )
)

internal val BUILTIN_PROVIDER_PRESETS: List<Provider> = listOf(
    Provider(
        id = "anthropic",
        name = "Anthropic (Claude)",
        baseUrl = "https://api.anthropic.com/v1",
        models = listOf(
            ModelInfo("claude-sonnet-4-5", contextLength = 200_000),
            ModelInfo("claude-opus-4-1", contextLength = 200_000),
            ModelInfo("claude-3-7-sonnet-latest", contextLength = 200_000),
            ModelInfo("claude-3-5-haiku-latest", contextLength = 200_000)
        ),
        selectedModel = "claude-sonnet-4-5"
    ),
    Provider(
        id = "ollama",
        name = "Ollama (Локально / LAN)",
        baseUrl = "http://127.0.0.1:11434/v1",
        models = listOf(
            ModelInfo("qwen2.5-coder:7b"),
            ModelInfo("llama3.2:latest"),
            ModelInfo("deepseek-r1:8b")
        ),
        selectedModel = "qwen2.5-coder:7b"
    ),
    Provider(
        id = "lmstudio",
        name = "LM Studio (Локально / LAN)",
        baseUrl = "http://127.0.0.1:1234/v1",
        models = listOf(
            ModelInfo("qwen2.5-coder-7b-instruct"),
            ModelInfo("local-model")
        ),
        selectedModel = "qwen2.5-coder-7b-instruct"
    ),
    Provider(
        id = "vllm",
        name = "vLLM (Локально / LAN)",
        baseUrl = "http://127.0.0.1:8000/v1",
        models = listOf(
            ModelInfo("Qwen/Qwen2.5-Coder-7B-Instruct")
        ),
        selectedModel = "Qwen/Qwen2.5-Coder-7B-Instruct"
    ),
    Provider(
        id = "tokenharbor",
        name = "Token Harbor",
        baseUrl = "https://tokenharbor.ai/v1",
        models = listOf(
            ModelInfo("deepseek-v4.1-flash"),
            ModelInfo("claude-sonnet-5.5"),
            ModelInfo("gemini-4-hydrogen"),
            ModelInfo("gpt-5.6-luna"),
            ModelInfo("deepseek-v4-pro")
        ),
        selectedModel = "deepseek-v4.1-flash"
    ),
    Provider(
        id = "cleanapi",
        name = "Clean API",
        baseUrl = "https://cleanapis.com/v1",
        models = listOf(
            ModelInfo("gpt-5.6-luna"),
            ModelInfo("claude-sonnet-5"),
            ModelInfo("gemini-3.6-flash"),
            ModelInfo("deepseek-v4-flash-0731")
        ),
        selectedModel = "gpt-5.6-luna"
    ),
    Provider(
        id = "abnibots",
        name = "AbniBots",
        baseUrl = "https://api.abnibots.ru/v1",
        models = listOf(
            ModelInfo("gpt-6-luna"),
            ModelInfo("gpt-5.6-luna"),
            ModelInfo("claude-sonnet-5-5")
        ),
        selectedModel = "gpt-6-luna"
    ),
    Provider(
        id = "proxyapi",
        name = "ProxyAPI",
        baseUrl = "https://api.proxyapi.ru/openai/v1",
        models = listOf(
            ModelInfo("gpt-6-luna"),
            ModelInfo("gpt-5.6-luna"),
            ModelInfo("claude-sonnet-5-5")
        ),
        selectedModel = "gpt-6-luna"
    ),
    Provider(
        id = "vsegpt",
        name = "VseGPT",
        baseUrl = "https://api.vsegpt.ru/v1",
        models = listOf(
            ModelInfo("openai/gpt-6-luna"),
            ModelInfo("anthropic/claude-sonnet-5.5-medium"),
            ModelInfo("deepseek/deepseek-v4.1-flash-1017-alt-lowcost")
        ),
        selectedModel = "openai/gpt-6-luna"
    ),
    Provider(
        id = "together",
        name = "Together AI",
        baseUrl = "https://api.together.xyz/v1",
        models = listOf(
            ModelInfo("zai-org/GLM-5.3-Flash"),
            ModelInfo("deepseek-ai/DeepSeek-V4.1-Flash-1017"),
            ModelInfo("Qwen/Qwen3.8-Flash")
        ),
        selectedModel = "zai-org/GLM-5.3-Flash"
    ),
    Provider(
        id = "groq",
        name = "Groq",
        baseUrl = "https://api.groq.com/openai/v1",
        models = listOf(
            ModelInfo("openai/gpt-oss-120b"),
            ModelInfo("openai/gpt-oss-20b"),
            ModelInfo("qwen/qwen3.8-27b")
        ),
        selectedModel = "openai/gpt-oss-120b"
    ),
    Provider(
        id = "gemini",
        name = "Gemini",
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        models = listOf(
            ModelInfo("gemini-4-hydrogen"),
            ModelInfo("gemini-3.5-flash-lite"),
            ModelInfo("gemini-3.8-flash")
        ),
        selectedModel = "gemini-4-hydrogen"
    ),
    Provider(
        id = "github_models",
        name = "GitHub Models",
        baseUrl = "https://models.github.ai/inference",
        models = listOf(
            ModelInfo("openai/gpt-4.1-mini"),
            ModelInfo("openai/gpt-4.1"),
            ModelInfo("deepseek/DeepSeek-R1"),
            ModelInfo("meta/Llama-4-Scout-17B-16E-Instruct")
        ),
        selectedModel = "openai/gpt-4.1-mini"
    ),
    Provider(
        id = "openrouter",
        name = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1",
        models = listOf(
            ModelInfo("nvidia/nemotron-3-ultra-550b-a55b:free"),
            ModelInfo("nvidia/nemotron-3.5-super-vl:free"),
            ModelInfo("nvidia/nemotron-3.5-lightning:free"),
            ModelInfo("deepseek/deepseek-v4.1-flash-1017")
        ),
        selectedModel = "nvidia/nemotron-3-ultra-550b-a55b:free"
    ),
    Provider(
        id = "deepseek",
        name = "DeepSeek",
        baseUrl = "https://api.deepseek.com",
        models = listOf(ModelInfo("deepseek-flash"), ModelInfo("deepseek-v4-pro")),
        selectedModel = "deepseek-flash"
    ),
    Provider(
        id = "openai",
        name = "OpenAI",
        baseUrl = "https://api.openai.com/v1",
        models = listOf(
            ModelInfo("gpt-5.6-luna"),
            ModelInfo("gpt-6-luna"),
            ModelInfo("gpt-5.6-terra"),
            ModelInfo("gpt-6.1-sol")
        ),
        selectedModel = "gpt-5.6-luna"
    )
)

internal fun buildDefaultSeedProviders(): List<Provider> {
    val defaultIds = listOf(
        "groq", "gemini", "openrouter", "github_models", "anthropic", "deepseek", "openai",
        "ollama", "tokenharbor", "cleanapi", "abnibots"
    )
    val byId = BUILTIN_PROVIDER_PRESETS.associateBy { it.id }
    return defaultIds.mapNotNull { byId[it] }
}
