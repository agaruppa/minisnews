package io.github.agaruppa.minisnews.ai

/** Протокол общения с провайдером ИИ (4.4). */
enum class AiApiKind {
    /** OpenAI-совместимый: POST {base}/chat/completions, GET {base}/models. */
    OPENAI,

    /** Anthropic: POST {base}/v1/messages, GET {base}/v1/models. */
    ANTHROPIC,

    /** Google Gemini: POST {base}/v1beta/models/{model}:generateContent?key=… */
    GEMINI,
}

/** Пресет провайдера: адрес и модель по умолчанию. */
data class AiProvider(
    val id: String,
    val title: String,
    val kind: AiApiKind,
    val baseUrl: String,
    val defaultModel: String,
)

/** Пресеты провайдеров (4.4) + «Другой» (любой OpenAI-совместимый адрес). */
object AiProviders {

    const val CUSTOM = "custom"

    val all: List<AiProvider> = listOf(
        AiProvider("openai", "OpenAI", AiApiKind.OPENAI, "https://api.openai.com/v1", "gpt-4o-mini"),
        AiProvider("anthropic", "Anthropic", AiApiKind.ANTHROPIC, "https://api.anthropic.com", "claude-sonnet-4-5"),
        AiProvider("gemini", "Google Gemini", AiApiKind.GEMINI, "https://generativelanguage.googleapis.com", "gemini-2.5-flash"),
        AiProvider("deepseek", "DeepSeek", AiApiKind.OPENAI, "https://api.deepseek.com/v1", "deepseek-chat"),
        AiProvider("openrouter", "OpenRouter", AiApiKind.OPENAI, "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"),
        AiProvider("groq", "Groq", AiApiKind.OPENAI, "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        AiProvider("mistral", "Mistral", AiApiKind.OPENAI, "https://api.mistral.ai/v1", "mistral-small-latest"),
        AiProvider("xai", "xAI", AiApiKind.OPENAI, "https://api.x.ai/v1", "grok-4"),
        AiProvider(CUSTOM, "Другой (OpenAI-совместимый)", AiApiKind.OPENAI, "", ""),
    )

    fun byId(id: String): AiProvider = all.firstOrNull { it.id == id } ?: all.first()

    /**
     * Склеивает базовый адрес и путь, не дублируя сегмент версии:
     * `https://api.openai.com/v1` + `/chat/completions` → `…/v1/chat/completions`;
     * `https://api.anthropic.com` + `/v1/messages` → `…/v1/messages`.
     */
    fun resolve(base: String, path: String): String {
        val b = base.trim().trimEnd('/')
        val p = path.trim()
        if (b.isEmpty()) return ""
        val versions = listOf("/v1beta", "/v1")
        for (v in versions) {
            if (b.endsWith(v) && (p == v || p.startsWith("$v/"))) return b + p.removePrefix(v)
        }
        return b + (if (p.startsWith("/")) p else "/$p")
    }

    /** Адрес чата (генерации) для провайдера и модели. */
    fun chatUrl(kind: AiApiKind, base: String, model: String): String = when (kind) {
        AiApiKind.OPENAI -> resolve(base, "/chat/completions")
        AiApiKind.ANTHROPIC -> resolve(base, "/v1/messages")
        AiApiKind.GEMINI -> resolve(base, "/v1beta/models/${model.trim()}:generateContent")
    }

    /** Адрес списка моделей; null — у провайдера списка нет. */
    fun modelsUrl(kind: AiApiKind, base: String): String? = when (kind) {
        AiApiKind.OPENAI -> resolve(base, "/models")
        AiApiKind.ANTHROPIC -> resolve(base, "/v1/models")
        AiApiKind.GEMINI -> resolve(base, "/v1beta/models")
    }
}

/** Итог проверки подключения и любой другой ошибки обращения к провайдеру (4.4). */
enum class AiStatus {
    OK,
    /** 401/403 — ключ не принят. */
    BAD_KEY,
    /** 404 — модель не найдена (или адрес модели неверен). */
    NO_MODEL,
    /** 429 — лимит провайдера. */
    RATE_LIMIT,
    /** Прочие 4xx — запрос отклонён. */
    BAD_REQUEST,
    /** 5xx — ошибка сервера. */
    SERVER_ERROR,
    /** Сеть недоступна / адрес не отвечает. */
    UNREACHABLE,
    /** Не заполнены адрес, модель или ключ. */
    NOT_CONFIGURED,
}

object AiStatuses {

    /** Код HTTP → статус для UI. */
    fun of(httpCode: Int): AiStatus = when (httpCode) {
        in 200..299 -> AiStatus.OK
        401, 403 -> AiStatus.BAD_KEY
        404 -> AiStatus.NO_MODEL
        429 -> AiStatus.RATE_LIMIT
        in 400..499 -> AiStatus.BAD_REQUEST
        in 500..599 -> AiStatus.SERVER_ERROR
        else -> AiStatus.SERVER_ERROR
    }

    /** Короткая русская строка для экрана настроек. */
    fun message(status: AiStatus, httpCode: Int? = null): String = when (status) {
        AiStatus.OK -> "Работает"
        AiStatus.BAD_KEY -> "Ключ не принят (${httpCode ?: 401})"
        AiStatus.NO_MODEL -> "Модель не найдена (${httpCode ?: 404})"
        AiStatus.RATE_LIMIT -> "Лимит провайдера (${httpCode ?: 429})"
        AiStatus.BAD_REQUEST -> "Запрос отклонён (${httpCode ?: 400})"
        AiStatus.SERVER_ERROR -> "Ошибка сервера (${httpCode ?: 500})"
        AiStatus.UNREACHABLE -> "Адрес недоступен: сеть"
        AiStatus.NOT_CONFIGURED -> "Не заполнены адрес, модель или ключ"
    }
}
