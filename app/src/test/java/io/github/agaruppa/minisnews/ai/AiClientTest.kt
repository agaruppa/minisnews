package io.github.agaruppa.minisnews.ai

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Провайдеры ИИ (4.4) на локальном HTTP-сервере, без интернета: коды → статусы
 * «Проверить подключение», формы запросов OpenAI/Anthropic/Gemini, ретраи.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AiClientTest {

    private lateinit var server: HttpServer
    private val base: String get() = "http://127.0.0.1:${server.address.port}"

    private var status = 200
    private var body = "{}"
    private val hits = AtomicInteger(0)
    private val lastPath = java.util.concurrent.atomic.AtomicReference("")
    private val lastHeaders = java.util.concurrent.atomic.AtomicReference<Map<String, String>>(emptyMap())
    private val lastBody = java.util.concurrent.atomic.AtomicReference("")
    private val lastQuery = java.util.concurrent.atomic.AtomicReference("")

    private val client = AiClient(OkHttpClient(), retryPauseMs = 1L)

    @Before
    fun setUp() {
        hits.set(0)
        status = 200
        body = "{}"
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex: HttpExchange ->
            hits.incrementAndGet()
            lastPath.set(ex.requestURI.path)
            lastQuery.set(ex.requestURI.query ?: "")
            lastBody.set(ex.requestBody.readBytes().decodeToString())
            val h = HashMap<String, String>()
            ex.requestHeaders.forEach { (k, v) -> h[k.lowercase()] = v.joinToString(",") }
            lastHeaders.set(h)
            val bytes = body.toByteArray()
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun cfg(
        kind: AiApiKind = AiApiKind.OPENAI,
        baseUrl: String = base,
        model: String = "test-model",
        apiKey: String = "test-key",
    ) = AiConfig(kind, baseUrl, model, apiKey)

    private fun modelsJson(vararg ids: String) =
        """{"data":[${ids.joinToString(",") { """{"id":"$it"}""" }}]}"""

    // --- маппинг статусов ------------------------------------------------------

    @Test
    fun statusMappingCoversAllProviderAnswers() {
        assertEquals(AiStatus.OK, AiStatuses.of(200))
        assertEquals(AiStatus.BAD_KEY, AiStatuses.of(401))
        assertEquals(AiStatus.BAD_KEY, AiStatuses.of(403))
        assertEquals(AiStatus.NO_MODEL, AiStatuses.of(404))
        assertEquals(AiStatus.RATE_LIMIT, AiStatuses.of(429))
        assertEquals(AiStatus.SERVER_ERROR, AiStatuses.of(500))
        assertEquals(AiStatus.SERVER_ERROR, AiStatuses.of(503))
        assertEquals(AiStatus.BAD_REQUEST, AiStatuses.of(400))
    }

    @Test
    fun checkConnectionOkWhenModelInList() = runBlocking {
        body = modelsJson("test-model", "other-model")
        val r = client.checkConnection(cfg())
        assertTrue("ожидали Ok, получили $r", r is AiResult.Ok)
        assertEquals("/models", lastPath.get())
    }

    @Test
    fun checkConnectionBadKeyOn401() = runBlocking {
        status = 401
        body = """{"error":{"message":"Incorrect API key"}}"""
        val r = client.checkConnection(cfg())
        assertTrue(r is AiResult.Failure)
        assertEquals(AiStatus.BAD_KEY, (r as AiResult.Failure).status)
        assertTrue(r.message.contains("401"))
    }

    @Test
    fun checkConnectionBadKeyOn403() = runBlocking {
        status = 403
        val r = client.checkConnection(cfg()) as AiResult.Failure
        assertEquals(AiStatus.BAD_KEY, r.status)
    }

    @Test
    fun checkConnectionModelNotFoundOn404() = runBlocking {
        status = 404
        val r = client.checkConnection(cfg()) as AiResult.Failure
        assertEquals(AiStatus.NO_MODEL, r.status)
    }

    @Test
    fun checkConnectionRateLimitOn429() = runBlocking {
        status = 429
        val r = client.checkConnection(cfg()) as AiResult.Failure
        assertEquals(AiStatus.RATE_LIMIT, r.status)
    }

    @Test
    fun checkConnectionServerErrorOn500() = runBlocking {
        status = 500
        val r = client.checkConnection(cfg()) as AiResult.Failure
        assertEquals(AiStatus.SERVER_ERROR, r.status)
        assertEquals(500, r.code)
    }

    @Test
    fun checkConnectionModelMissingFromList() = runBlocking {
        body = modelsJson("another-model")
        val r = client.checkConnection(cfg(model = "test-model")) as AiResult.Failure
        assertEquals(AiStatus.NO_MODEL, r.status)
        assertTrue(r.message.contains("test-model"))
    }

    @Test
    fun checkConnectionUnreachableWhenServerDown() = runBlocking {
        server.stop(0)
        val r = client.checkConnection(cfg(baseUrl = "http://127.0.0.1:1")) as AiResult.Failure
        assertEquals(AiStatus.UNREACHABLE, r.status)
    }

    @Test
    fun checkConnectionNotConfiguredWithoutKey() = runBlocking {
        val r = client.checkConnection(cfg(apiKey = "")) as AiResult.Failure
        assertEquals(AiStatus.NOT_CONFIGURED, r.status)
    }

    @Test
    fun openAiRequestShapeAndAuthHeader() = runBlocking {
        body = """{"choices":[{"message":{"role":"assistant","content":"привет"}}]}"""
        val r = client.chat(cfg(), "system prompt", "user prompt")
        assertEquals("привет", (r as AiResult.Ok).value)
        assertEquals("/chat/completions", lastPath.get())
        assertEquals("Bearer test-key", lastHeaders.get()["authorization"])
        assertTrue(lastBody.get().contains("\"model\":\"test-model\""))
        assertTrue(lastBody.get().contains("\"role\":\"system\""))
        assertTrue(lastBody.get().contains("\"role\":\"user\""))
    }

    @Test
    fun anthropicRequestShapeAndHeaders() = runBlocking {
        body = """{"content":[{"type":"text","text":"перевод"}]}"""
        val r = client.chat(cfg(kind = AiApiKind.ANTHROPIC), "sys", "usr")
        assertEquals("перевод", (r as AiResult.Ok).value)
        assertEquals("/v1/messages", lastPath.get())
        assertEquals("test-key", lastHeaders.get()["x-api-key"])
        assertNotNull("anthropic-version обязателен", lastHeaders.get()["anthropic-version"])
        assertTrue(lastBody.get().contains("\"system\":\"sys\""))
    }

    @Test
    fun geminiRequestShapeAndKeyInHeader() = runBlocking {
        body = """{"candidates":[{"content":{"parts":[{"text":"перевод"}]}}]}"""
        val r = client.chat(cfg(kind = AiApiKind.GEMINI, model = "gemini-2.5-flash"), "sys", "usr")
        assertEquals("перевод", (r as AiResult.Ok).value)
        assertEquals("/v1beta/models/gemini-2.5-flash:generateContent", lastPath.get())
        assertEquals("ключ в заголовке x-goog-api-key", "test-key", lastHeaders.get()["x-goog-api-key"])
        assertTrue("ключ не утекает в query: ${lastQuery.get()}", !lastQuery.get().contains("test-key"))
    }

    @Test
    fun listModelsGeminiStripsPrefix() = runBlocking {
        body = """{"models":[{"name":"models/gemini-2.5-flash"},{"name":"models/gemini-2.5-pro"}]}"""
        val r = client.listModels(cfg(kind = AiApiKind.GEMINI)) as AiResult.Ok
        assertEquals(listOf("gemini-2.5-flash", "gemini-2.5-pro"), r.value)
    }

    @Test
    fun listModelsAnthropicUsesModelsEndpoint() = runBlocking {
        body = modelsJson("claude-sonnet-4-5")
        val r = client.listModels(cfg(kind = AiApiKind.ANTHROPIC)) as AiResult.Ok
        assertEquals(listOf("claude-sonnet-4-5"), r.value)
        assertEquals("/v1/models", lastPath.get())
    }

    @Test
    fun chatRetriesOnceOnServerErrorThenSucceeds() = runBlocking {
        val n = AtomicInteger(0)
        server.removeContext("/")
        server.createContext("/") { ex: HttpExchange ->
            hits.incrementAndGet()
            val first = n.getAndIncrement() == 0
            val code = if (first) 500 else 200
            val payload = if (first) "{}" else """{"choices":[{"message":{"content":"ок"}}]}"""
            val bytes = payload.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        val r = client.chat(cfg(), "s", "u")
        assertEquals("ок", (r as AiResult.Ok).value)
        assertEquals("ровно одна повторная попытка", 2, hits.get())
    }

    @Test
    fun chatDoesNotRetryOnBadKey() = runBlocking {
        status = 401
        val r = client.chat(cfg(), "s", "u") as AiResult.Failure
        assertEquals(AiStatus.BAD_KEY, r.status)
        assertEquals("401 не повторяем", 1, hits.get())
    }

    @Test
    fun chatEmptyModelAnswerIsFailure() = runBlocking {
        body = """{"choices":[{"message":{"content":""}}]}"""
        val r = client.chat(cfg(), "s", "u") as AiResult.Failure
        assertEquals(AiStatus.SERVER_ERROR, r.status)
    }

    @Test
    fun chatNotConfiguredWithoutBaseUrl() = runBlocking {
        val r = client.chat(cfg(baseUrl = ""), "s", "u") as AiResult.Failure
        assertEquals(AiStatus.NOT_CONFIGURED, r.status)
        assertEquals("в сеть не ходили", 0, hits.get())
    }

    @Test
    fun presetUrlsResolveCorrectly() {
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            AiProviders.chatUrl(AiApiKind.OPENAI, "https://api.openai.com/v1", "gpt-4o-mini"),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            AiProviders.chatUrl(AiApiKind.ANTHROPIC, "https://api.anthropic.com", "claude-sonnet-4-5"),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            AiProviders.chatUrl(AiApiKind.GEMINI, "https://generativelanguage.googleapis.com", "gemini-2.5-flash"),
        )
        assertEquals(
            "https://api.deepseek.com/v1/models",
            AiProviders.modelsUrl(AiApiKind.OPENAI, "https://api.deepseek.com/v1"),
        )
        assertEquals(
            "https://api.anthropic.com/v1/models",
            AiProviders.modelsUrl(AiApiKind.ANTHROPIC, "https://api.anthropic.com"),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models",
            AiProviders.modelsUrl(AiApiKind.GEMINI, "https://generativelanguage.googleapis.com"),
        )
    }

    @Test
    fun presetsListCoversRequiredProviders() {
        val ids = AiProviders.all.map { it.id }
        assertTrue(ids.containsAll(listOf("openai", "anthropic", "gemini", "deepseek", "openrouter", "groq", "mistral", "xai", "custom")))
        assertTrue("у всех пресетов есть название", AiProviders.all.all { it.title.isNotBlank() })
    }

    @Test
    fun cancellingCoroutineCancelsHttpCall() = runBlocking {
        // Отдельный сервер: обработчик «висит» пять секунд, клиент обязан отмениться сразу.
        val slowHits = AtomicInteger(0)
        val slow = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        slow.executor = Executors.newCachedThreadPool()
        slow.createContext("/") { ex: HttpExchange ->
            slowHits.incrementAndGet()
            runCatching { ex.requestBody.readBytes() }
            try {
                Thread.sleep(5_000)
                val bytes = """{"choices":[{"message":{"content":"ok"}}]}""".toByteArray()
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            } catch (e: Exception) {
                // соединение закрыто отменой — это и ожидаем
            } finally {
                runCatching { ex.close() }
            }
        }
        slow.start()
        try {
            val ok = OkHttpClient()
            val slowClient = AiClient(ok, retryPauseMs = 1L)
            val slowCfg = AiConfig(
                AiApiKind.OPENAI,
                "http://127.0.0.1:${slow.address.port}",
                "test-model",
                "test-key",
            )
            val job = launch(Dispatchers.Default) { slowClient.chat(slowCfg, "system", "user") }
            val deadline = System.currentTimeMillis() + 5_000
            while (slowHits.get() == 0 && System.currentTimeMillis() < deadline) delay(20)
            assertEquals("запрос дошёл до сервера", 1, slowHits.get())

            val started = System.currentTimeMillis()
            job.cancelAndJoin()
            val elapsed = System.currentTimeMillis() - started
            assertTrue("отмена не ждёт ответа сервера (${elapsed} мс)", elapsed < 2_000)
            assertTrue("задача отменена", job.isCancelled)
            assertEquals("повторов и второго запроса не было", 1, slowHits.get())

            // call.cancel() дошёл до OkHttp: вызов ушёл из диспетчера, а не висит до таймаута.
            val waitUntil = System.currentTimeMillis() + 3_000
            while (ok.dispatcher.runningCallsCount() > 0 && System.currentTimeMillis() < waitUntil) delay(20)
            assertEquals("активных вызовов не осталось", 0, ok.dispatcher.runningCallsCount())
        } finally {
            slow.stop(0)
        }
    }
}
