package io.github.agaruppa.minisnews.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Что нужно знать клиенту для запроса (4.4). */
data class AiConfig(
    val kind: AiApiKind,
    val baseUrl: String,
    val model: String,
    val apiKey: String,
) {
    val configured: Boolean
        get() = baseUrl.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank()
}

/** Итог обращения к провайдеру: значение или разобранная причина отказа. */
sealed interface AiResult<out T> {
    data class Ok<T>(val value: T) : AiResult<T>
    data class Failure(val status: AiStatus, val message: String, val code: Int? = null) : AiResult<Nothing>
}

/**
 * HTTP-клиент провайдеров ИИ (4.4): OpenAI-совместимые, Anthropic, Google Gemini.
 *
 * Таймауты увеличены относительно загрузки лент (перевод длинной статьи идёт долго),
 * ретраи — один повтор с паузой на сетевых ошибках, 429 и 5xx. Отмена корутины
 * отменяет сам HTTP-вызов и пробрасывается наверх. Ключ никогда не пишется в лог.
 */
class AiClient(
    base: OkHttpClient,
    private val retryPauseMs: Long = 1200L,
    private val maxAttempts: Int = 2,
) {
    private val http: OkHttpClient = base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()

    private sealed interface Http {
        data class Response(val code: Int, val body: String) : Http
        data class Network(val message: String) : Http
    }

    /** Список моделей провайдера (4.4). */
    suspend fun listModels(cfg: AiConfig): AiResult<List<String>> {
        if (cfg.baseUrl.isBlank() || cfg.apiKey.isBlank()) {
            return AiResult.Failure(AiStatus.NOT_CONFIGURED, AiStatuses.message(AiStatus.NOT_CONFIGURED))
        }
        val url = buildString {
            append(AiProviders.modelsUrl(cfg.kind, cfg.baseUrl) ?: return AiResult.Ok(emptyList()))
            if (cfg.kind == AiApiKind.GEMINI) append("?key=").append(cfg.apiKey)
        }
        val builder = Request.Builder().url(url).get().header("Accept", "application/json")
        when (cfg.kind) {
            AiApiKind.OPENAI -> builder.header("Authorization", "Bearer ${cfg.apiKey}")
            AiApiKind.ANTHROPIC -> {
                builder.header("x-api-key", cfg.apiKey)
                builder.header("anthropic-version", ANTHROPIC_VERSION)
            }
            AiApiKind.GEMINI -> Unit
        }
        val request = runCatching { builder.build() }.getOrNull()
            ?: return AiResult.Failure(AiStatus.UNREACHABLE, "Плохой адрес API")
        return when (val out = exec(request)) {
            is Http.Network -> AiResult.Failure(AiStatus.UNREACHABLE, AiStatuses.message(AiStatus.UNREACHABLE))
            is Http.Response -> {
                val status = AiStatuses.of(out.code)
                if (status != AiStatus.OK) {
                    AiResult.Failure(status, AiStatuses.message(status, out.code), out.code)
                } else {
                    AiResult.Ok(parseModels(cfg.kind, out.body))
                }
            }
        }
    }

    /**
     * «Проверить подключение» (4.4): запрос списка моделей и проверка, что выбранная модель
     * в списке есть. Токены на проверку не тратятся.
     */
    suspend fun checkConnection(cfg: AiConfig): AiResult<Unit> {
        if (!cfg.configured) {
            return AiResult.Failure(AiStatus.NOT_CONFIGURED, AiStatuses.message(AiStatus.NOT_CONFIGURED))
        }
        return when (val models = listModels(cfg)) {
            is AiResult.Failure -> models
            is AiResult.Ok -> {
                val list = models.value
                if (list.isEmpty() || list.any { it.equals(cfg.model, ignoreCase = true) }) {
                    AiResult.Ok(Unit)
                } else {
                    AiResult.Failure(AiStatus.NO_MODEL, "Модель не найдена: ${cfg.model}")
                }
            }
        }
    }

    /** Один запрос к модели: system + user → текст ответа. */
    suspend fun chat(cfg: AiConfig, system: String, user: String): AiResult<String> {
        if (!cfg.configured) {
            return AiResult.Failure(AiStatus.NOT_CONFIGURED, AiStatuses.message(AiStatus.NOT_CONFIGURED))
        }
        val request = runCatching { chatRequest(cfg, system, user) }.getOrNull()
            ?: return AiResult.Failure(AiStatus.UNREACHABLE, "Плохой адрес API")
        return when (val out = exec(request)) {
            is Http.Network -> AiResult.Failure(AiStatus.UNREACHABLE, AiStatuses.message(AiStatus.UNREACHABLE))
            is Http.Response -> {
                val status = AiStatuses.of(out.code)
                if (status != AiStatus.OK) {
                    AiResult.Failure(status, AiStatuses.message(status, out.code), out.code)
                } else {
                    val text = parseChatText(cfg.kind, out.body)
                    if (text.isNullOrBlank()) {
                        AiResult.Failure(AiStatus.SERVER_ERROR, "Пустой ответ модели", out.code)
                    } else {
                        AiResult.Ok(text)
                    }
                }
            }
        }
    }

    // --- запросы ---------------------------------------------------------------

    private fun chatRequest(cfg: AiConfig, system: String, user: String): Request {
        val url = buildString {
            append(AiProviders.chatUrl(cfg.kind, cfg.baseUrl, cfg.model))
            if (cfg.kind == AiApiKind.GEMINI) append("?key=").append(cfg.apiKey)
        }
        val body = when (cfg.kind) {
            AiApiKind.OPENAI -> JSONObject()
                .put("model", cfg.model)
                .put("temperature", 0.2)
                .put("max_tokens", MAX_TOKENS)
                .put(
                    "messages",
                    JSONArray()
                        .put(JSONObject().put("role", "system").put("content", system))
                        .put(JSONObject().put("role", "user").put("content", user)),
                ).toString()

            AiApiKind.ANTHROPIC -> JSONObject()
                .put("model", cfg.model)
                .put("max_tokens", MAX_TOKENS)
                .put("temperature", 0.2)
                .put("system", system)
                .put(
                    "messages",
                    JSONArray().put(JSONObject().put("role", "user").put("content", user)),
                ).toString()

            AiApiKind.GEMINI -> JSONObject()
                .put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))),
                )
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", user)))
                    ),
                )
                .put(
                    "generationConfig",
                    JSONObject().put("temperature", 0.2).put("maxOutputTokens", MAX_TOKENS),
                ).toString()
        }
        val builder = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON_MEDIA))
            .header("Accept", "application/json")
        when (cfg.kind) {
            AiApiKind.OPENAI -> builder.header("Authorization", "Bearer ${cfg.apiKey}")
            AiApiKind.ANTHROPIC -> {
                builder.header("x-api-key", cfg.apiKey)
                builder.header("anthropic-version", ANTHROPIC_VERSION)
            }
            AiApiKind.GEMINI -> Unit
        }
        return builder.build()
    }

    // --- выполнение с ретраями -------------------------------------------------

    private suspend fun exec(request: Request): Http {
        var attempt = 0
        var lastCode = 0
        var lastBody = ""
        var lastError: String? = null
        while (attempt < maxAttempts) {
            attempt++
            val call = http.newCall(request)
            try {
                val response = await(call)
                val code = response.code
                val body = withContext(Dispatchers.IO) {
                    runCatching { response.body.string() }.getOrDefault("")
                }
                runCatching { response.close() }
                if (AiStatuses.of(code) == AiStatus.OK) return Http.Response(code, body)
                lastCode = code
                lastBody = body
                lastError = null
                // повторяем только лимит провайдера и ошибки сервера
                val retriable = code == 429 || code in 500..599
                if (!retriable) return Http.Response(code, body)
            } catch (e: IOException) {
                lastError = e.message ?: e.javaClass.simpleName
            }
            if (attempt < maxAttempts) delay(retryPauseMs)
        }
        if (lastCode != 0) return Http.Response(lastCode, lastBody)
        return Http.Network(lastError ?: "нет связи")
    }

    /** Вызов OkHttp с поддержкой отмены корутины: отмена отменяет и сам запрос. */
    private suspend fun await(call: Call): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else runCatching { response.close() }
            }
        })
    }

    // --- разбор ответов --------------------------------------------------------

    private fun parseModels(kind: AiApiKind, body: String): List<String> {
        val out = ArrayList<String>()
        val root = runCatching { JSONObject(body) }.getOrNull()
        if (root != null) {
            val arr = root.optJSONArray("data") ?: root.optJSONArray("models")
            if (arr != null) collectModelIds(kind, arr, out)
        } else {
            val arr = runCatching { JSONArray(body) }.getOrNull()
            if (arr != null) collectModelIds(kind, arr, out)
        }
        return out.distinct()
    }

    private fun collectModelIds(kind: AiApiKind, arr: JSONArray, out: MutableList<String>) {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val raw = when (kind) {
                AiApiKind.GEMINI -> o.optString("name")
                else -> o.optString("id")
            }
            val id = raw.trim().removePrefix("models/")
            if (id.isNotEmpty()) out.add(id)
        }
    }

    private fun parseChatText(kind: AiApiKind, body: String): String? {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        return when (kind) {
            AiApiKind.OPENAI -> root.optJSONArray("choices")
                ?.optJSONObject(0)?.optJSONObject("message")?.optString("content")

            AiApiKind.ANTHROPIC -> joinParts(root.optJSONArray("content"), "text")
            AiApiKind.GEMINI -> {
                val candidates = root.optJSONArray("candidates") ?: return null
                val parts = candidates.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                joinParts(parts, "text")
            }
        }
    }

    private fun joinParts(arr: JSONArray?, field: String): String? {
        if (arr == null) return null
        val sb = StringBuilder()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val t = o.optString(field)
            if (t.isNotEmpty()) sb.append(t)
        }
        return sb.toString().takeIf { it.isNotBlank() }
    }

    companion object {
        private const val ANTHROPIC_VERSION = "2023-06-01"
        private const val MAX_TOKENS = 4096
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
