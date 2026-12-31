package io.github.agaruppa.minisnews.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.agaruppa.minisnews.data.DataTranslationTarget
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.SettingsRepository
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.parse.FeedFormat
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * Движок перевода и очистки (5.5, 5.6, 6.4) целиком, но на локальном HTTP-сервере:
 * кэш (второй вызов не ходит в сеть), битый JSON → один повтор → отказ, дневной лимит
 * символов, пропуск статьи на том же языке.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslationEngineTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository
    private lateinit var settings: SettingsRepository
    private lateinit var engine: TranslationEngine
    private lateinit var server: HttpServer

    private val hits = AtomicInteger(0)
    private val answers = ArrayDeque<String>()
    private var dynamicAnswer: ((String) -> String?)? = null
    private var httpStatus = 200

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val client = AiClient(OkHttpClient(), retryPauseMs = 1L)

    private var articleId = 0L
    private var plainArticleId = 0L
    private var emptyArticleId = 0L
    private val base: String get() = "http://127.0.0.1:${server.address.port}"

    private val sourceHtml = "<p>Apple rewrote notifications in iOS and explained why users need this change.</p>" +
        "<p>The company says the update will roll out to all users by the end of the month.</p>"

    private val goodAnswer = """
        {"title":"Apple переписала уведомления","blocks":[
          {"type":"text","text":"Apple переписала уведомления в iOS и объяснила, зачем это нужно."},
          {"type":"text","text":"Компания говорит, что обновление выйдет для всех до конца месяца."}],
         "keep_images":[]}
    """.trimIndent()

    @Before
    fun setUp() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = FeedRepository(db)
        settings = SettingsRepository(context)

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex: HttpExchange ->
            val requestBody = ex.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
            hits.incrementAndGet()
            val answer = dynamicAnswer?.invoke(requestBody)
                ?: if (answers.isEmpty()) goodAnswer else answers.removeFirst()
            val payload = if (httpStatus == 200) {
                JSONObject().put(
                    "choices",
                    JSONArray().put(JSONObject().put("message", JSONObject().put("role", "assistant").put("content", answer))),
                ).toString()
            } else {
                """{"error":{"message":"nope"}}"""
            }
            val bytes = payload.toByteArray()
            ex.sendResponseHeaders(httpStatus, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()

        engine = TranslationEngine(DataTranslationTarget(repo, settings), client, scope)

        val feedId = repo.addFeed("https://example.org/rss", "Канал")
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал",
                siteUrl = null,
                items = listOf(
                    ParsedItem(
                        guid = "g-1",
                        title = "Apple rewrote notifications in iOS",
                        url = "https://example.org/a-1",
                        author = null,
                        publishedAt = 1_700_000_000_000L,
                        summary = "Apple rewrote notifications in iOS and explained why.",
                        contentHtml = sourceHtml,
                        imageUrl = null,
                    ),
                ),
            ),
            etag = null, lastModified = null, now = 1_700_000_000_000L,
        )
        articleId = repo.journal(false, false, feedId, null, 10).first().first().id

        // Статья без article_bodies: в ленте пришёл только текст (plain-text summary).
        val plainFeedId = repo.addFeed("https://example.org/plain", "Канал без тела")
        repo.saveParsedFeed(
            plainFeedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал без тела",
                siteUrl = null,
                items = listOf(
                    ParsedItem(
                        guid = "g-plain",
                        title = "Apple rewrote notifications in iOS",
                        url = "https://example.org/plain-1",
                        author = null,
                        publishedAt = 1_600_000_000_000L,
                        summary = "Apple rewrote notifications in iOS and explained why users need this change.\n" +
                            "The company says the update will roll out to all users by the end of the month.",
                        contentHtml = null,
                        imageUrl = null,
                    ),
                ),
            ),
            etag = null, lastModified = null, now = 1_600_000_000_000L,
        )
        plainArticleId = repo.journal(false, false, plainFeedId, null, 10).first().first().id

        // Статья вообще без текста: ни тела, ни summary — переводить нечего.
        val emptyFeedId = repo.addFeed("https://example.org/empty", "Пустой канал")
        repo.saveParsedFeed(
            emptyFeedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Пустой канал",
                siteUrl = null,
                items = listOf(
                    ParsedItem(
                        guid = "g-empty",
                        title = "Apple rewrote notifications in iOS",
                        url = "https://example.org/empty-1",
                        author = null,
                        publishedAt = 1_500_000_000_000L,
                        summary = null,
                        contentHtml = null,
                        imageUrl = null,
                    ),
                ),
            ),
            etag = null, lastModified = null, now = 1_500_000_000_000L,
        )
        emptyArticleId = repo.journal(false, false, emptyFeedId, null, 10).first().first().id

        settings.setAiProvider("custom")
        settings.setAiBaseUrl(base)
        settings.setAiModel("test-model")
        settings.setAiApiKey("test-key")
        settings.setTranslateLang("ru")
        settings.setTranslateScope(TranslateScopeKind.FOREIGN.id)
        settings.setTranslateLimitChars(0)
        settings.setCleanArticles(true)
    }

    @After
    fun tearDown() {
        server.stop(0)
        db.close()
    }

    @Test
    fun translatesSavesToCacheAndSecondCallDoesNotHitNetwork() = runBlocking {
        val first = engine.translate(articleId)
        assertTrue("ожидали Done, получили $first", first is TranslateOutcome.Done)
        first as TranslateOutcome.Done
        assertFalse("первый раз — не из кэша", first.cached)
        assertEquals("Apple переписала уведомления", first.title)
        assertEquals(2, first.blocks.size)
        assertEquals("один запрос к провайдеру", 1, hits.get())

        val article = repo.article(articleId)!!
        assertEquals("Apple переписала уведомления", article.translatedTitle)
        assertEquals("ru", article.translatedLang)
        val html = repo.body(articleId)!!.translatedHtml
        assertTrue("перевод лежит в article_bodies: $html", html!!.contains("<p>"))

        val second = engine.translate(articleId) as TranslateOutcome.Done
        assertTrue("второй вызов из кэша", second.cached)
        assertEquals("повторно токены не тратятся", 0, second.chars)
        assertEquals("в сеть не ходили", 1, hits.get())
    }

    @Test
    fun forceRetranslatesIgnoringCache() = runBlocking {
        engine.translate(articleId)
        val again = engine.translate(articleId, force = true) as TranslateOutcome.Done
        assertFalse(again.cached)
        assertEquals(2, hits.get())
    }

    @Test
    fun brokenJsonRetriedOnceThenFails() = runBlocking {
        answers.addAll(listOf("Извините, не могу помочь.", "И снова не JSON"))
        val r = engine.translate(articleId)
        assertTrue("ожидали отказ, получили $r", r is TranslateOutcome.Failed)
        assertEquals("ровно один повтор", 2, hits.get())
        assertTrue((r as TranslateOutcome.Failed).message.contains("не JSON"))
        assertTrue("кэш не заполнен", repo.translationCacheSize().first == 0)
    }

    @Test
    fun brokenJsonRetriedOnceThenSucceeds() = runBlocking {
        answers.add("не JSON")
        answers.add(goodAnswer)
        val r = engine.translate(articleId)
        assertTrue("ожидали Done, получили $r", r is TranslateOutcome.Done)
        assertEquals(2, hits.get())
    }

    @Test
    fun dailyLimitSkipsTranslationWithoutNetwork() = runBlocking {
        settings.setTranslateLimitChars(10)
        val r = engine.translate(articleId)
        assertTrue("ожидали пропуск, получили $r", r is TranslateOutcome.Skipped)
        assertTrue((r as TranslateOutcome.Skipped).reason.contains("лимит"))
        assertEquals("в сеть не ходили", 0, hits.get())
    }

    @Test
    fun successfulTranslationChargesDailyUsage() = runBlocking {
        val before = settings.translationUsage(todayKey())
        val done = engine.translate(articleId) as TranslateOutcome.Done
        assertTrue("списаны знаки", done.chars > 50)
        val after = settings.translationUsage(todayKey())
        assertEquals("списано ровно столько, сколько отправлено", done.chars, after.chars - before.chars)
        assertEquals("один запрос к модели", 1, after.requests - before.requests)
    }

    @Test
    fun articleAlreadyInTargetLanguageIsSkipped() = runBlocking {
        settings.setTranslateLang("en")
        val r = engine.translate(articleId)
        assertTrue("ожидали пропуск, получили $r", r is TranslateOutcome.Skipped)
        assertEquals(0, hits.get())
    }

    @Test
    fun notConfiguredGivesFailureWithoutNetwork() = runBlocking {
        settings.setAiApiKey("")
        val r = engine.translate(articleId) as TranslateOutcome.Failed
        assertTrue(r.message.contains("не настроен"))
        assertEquals(0, hits.get())
    }

    @Test
    fun badKeyFromProviderSurfacesAsFailure() = runBlocking {
        val before = settings.translationUsage(todayKey())
        httpStatus = 401
        val r = engine.translate(articleId) as TranslateOutcome.Failed
        assertTrue("сообщение про ключ: ${r.message}", r.message.contains("401"))
        val after = settings.translationUsage(todayKey())
        assertEquals("ошибка HTTP не списывает дневной лимит символов", before.chars, after.chars)
        assertEquals("счётчик активных вернулся в 0", 0, engine.active.value)
    }

    @Test
    fun clearCacheRemovesTranslations() = runBlocking {
        engine.translate(articleId)
        assertEquals(1, repo.translationCacheSize().first)
        assertEquals(1, repo.clearTranslationCache())
        assertEquals(0, repo.translationCacheSize().first)
        assertTrue(repo.translationCacheSize().second == 0L)
        val article = repo.article(articleId)!!
        assertTrue(article.translatedTitle == null && article.translatedLang == null)
    }

    @Test
    fun translatesPlainTextFromFeedWhenNoBody() = runBlocking {
        // Тела в article_bodies нет — берём текстовый контент из ленты (plain-text summary).
        assertTrue("тела нет", repo.body(plainArticleId) == null)
        val r = engine.translate(plainArticleId)
        assertTrue("ожидали Done, получили $r", r is TranslateOutcome.Done)
        r as TranslateOutcome.Done
        assertFalse(r.cached)
        assertEquals(2, r.blocks.size)
        assertEquals("один запрос к провайдеру", 1, hits.get())

        // Кэш перевода лёг в БД даже без строки article_bodies: повторно токены не тратятся.
        val html = repo.body(plainArticleId)!!.translatedHtml
        assertTrue("перевод в кэше: $html", html!!.contains("<p>"))
        val second = engine.translate(plainArticleId) as TranslateOutcome.Done
        assertTrue("второй вызов из кэша", second.cached)
        assertEquals("в сеть не ходили", 1, hits.get())
    }

    @Test
    fun articleWithoutAnyTextStillFails() = runBlocking {
        val r = engine.translate(emptyArticleId) as TranslateOutcome.Failed
        assertTrue("сообщение про отсутствие текста: ${r.message}", r.message.contains("нет текста"))
        assertEquals("в сеть не ходили", 0, hits.get())
    }

    @Test
    fun afterRefreshSuspendTranslatesForeignTitlesPastNativeLanguageArticles() = runBlocking {
        // Имитируем реальную ленту: сверху 20 свежих статей на русском, под ними 20 статей на английском.
        // Старый баг: русские статьи занимали все 15 слотов untranslatedTitles и иностранные не переводились.
        val ruFeed = repo.addFeed("https://example.org/ru-rss", "Русский канал")
        val enFeed = repo.addFeed("https://example.org/en-rss", "English feed")
        val ruItems = (1..20).map { i ->
            ParsedItem(
                guid = "ru-$i",
                title = "Новость номер $i на русском языке про технологии",
                url = "https://example.org/ru/$i",
                author = null,
                publishedAt = 1_900_000_000_000L + i * 1000L,
                summary = null,
                contentHtml = null,
                imageUrl = null,
            )
        }
        val enItems = (1..20).map { i ->
            ParsedItem(
                guid = "en-$i",
                title = "Breaking technology announcement number $i in English",
                url = "https://example.org/en/$i",
                author = null,
                publishedAt = 1_800_000_000_000L + i * 1000L,
                summary = null,
                contentHtml = null,
                imageUrl = null,
            )
        }
        repo.saveParsedFeed(ruFeed, ParsedFeed(FeedFormat.RSS2, "Русский канал", null, ruItems), null, null, 1_900_000_050_000L)
        repo.saveParsedFeed(enFeed, ParsedFeed(FeedFormat.RSS2, "English feed", null, enItems), null, null, 1_800_000_050_000L)

        settings.setTranslateTitles(true)
        settings.setTranslateWhen(TranslateWhen.ON_OPEN.id)
        settings.setTranslateScope(TranslateScopeKind.FOREIGN.id)
        settings.setTranslateLang("ru")

        // Сервер отвечает переводом для всех id из user-сообщения пакетного перевода заголовков.
        dynamicAnswer = { reqBody ->
            val root = JSONObject(reqBody)
            val messages = root.getJSONArray("messages")
            val userContent = messages.getJSONObject(messages.length() - 1).getString("content")
            val inputMap = JSONObject(userContent)
            val out = JSONObject()
            val keys = inputMap.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out.put(k, "Перевод: ${inputMap.getString(k)}")
            }
            out.toString()
        }

        // Вызов suspend-метода (как в RefreshWorker.doWork) должен дождаться перевода всех пачек.
        engine.afterRefreshSuspend()

        val ruCards = repo.journal(false, false, ruFeed, null, 50).first()
        val enCards = repo.journal(false, false, enFeed, null, 50).first()
        assertEquals(20, ruCards.size)
        assertEquals(20, enCards.size)

        // Русские заголовки зафиксированы в БД на целевом языке без перевода моделью.
        for (card in ruCards) {
            assertEquals("ru", card.translatedLang)
            assertEquals(card.title, card.translatedTitle)
        }
        // Все 20 английских заголовков переведены в фоне за один проход (2 пачки + 3 фикстуры = 2 пачки).
        for (card in enCards) {
            assertEquals("ru", card.translatedLang)
            assertTrue("заголовок должен быть переведён: ${card.translatedTitle}", card.translatedTitle?.startsWith("Перевод: ") == true)
        }
        val hitsAfterFirst = hits.get()
        assertEquals("20 английских + 3 фикстуры = ровно 2 пакетных запроса (русские не ходили в сеть)", 2, hitsAfterFirst)

        // Повторный запуск новым экземпляром движка (как при следующем запуске WorkManager) не тратит сеть.
        val freshEngine = TranslationEngine(DataTranslationTarget(repo, settings), client, scope)
        freshEngine.afterRefreshSuspend()
        assertEquals("повторный проход не ходит в сеть", hitsAfterFirst, hits.get())
    }

    private fun todayKey(): Int {
        val d = java.time.LocalDate.now()
        return d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
    }
}
