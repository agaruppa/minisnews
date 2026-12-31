package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.agaruppa.minisnews.ai.AiClient
import io.github.agaruppa.minisnews.ai.TranslateScopeKind
import io.github.agaruppa.minisnews.ai.TranslationEngine
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.data.db.TrackedTopicEntity
import io.github.agaruppa.minisnews.net.PageFetcher
import io.github.agaruppa.minisnews.net.PublicNewsSearch
import io.github.agaruppa.minisnews.parse.FeedFormat
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
import io.github.agaruppa.minisnews.refresh.TrackingNotifier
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicInteger

/**
 * Сквозная проверка отслеживаемых сюжетов:
 * - изоляция от основной ленты и общего счётчика непрочитанных;
 * - публичный поиск Bing News RSS + дедупликация + ИИ-отбор;
 * - перевод ТОЛЬКО финальной отобранной статьи (не всего пула кандидатов);
 * - инкрементальное ведение живой «Хроники сюжета» и её экспорт в Markdown;
 * - тишина при пустом ответе ИИ `[]` и ограничение пуш-уведомлений «не чаще 1 раза в сутки».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TopicTrackerTest {

    private lateinit var db: AppDatabase
    private lateinit var feedRepo: FeedRepository
    private lateinit var topicRepo: TrackedTopicRepository
    private lateinit var settings: SettingsRepository
    private lateinit var server: HttpServer
    private lateinit var tracker: TopicTrackerService

    private val aiCalls = AtomicInteger(0)
    private val translateCalls = AtomicInteger(0)
    private var selectorAnswer = """{"selected":[1],"note":"Новое заявление регулятора"}"""
    private var nowMs = 1_798_700_000_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val http = OkHttpClient()

    private val base: String get() = "http://127.0.0.1:${server.address.port}"

    @Before
    fun setUp() = runBlocking<Unit> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        feedRepo = FeedRepository(db)
        topicRepo = TrackedTopicRepository(db)
        settings = SettingsRepository(context)

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

        // Публичный Bing News RSS (4 разных кандидата: отберём только #1).
        server.createContext("/bing") { ex: HttpExchange ->
            val target1 = URLEncoder.encode("$base/article1", Charsets.UTF_8.name())
            val target2 = URLEncoder.encode("$base/article2", Charsets.UTF_8.name())
            val target3 = URLEncoder.encode("$base/article3", Charsets.UTF_8.name())
            val xml = """
                <?xml version="1.0" encoding="utf-8"?>
                <rss version="2.0"><channel><title>BingNews</title>
                  <item>
                    <title>Quantum battery reaches commercial pilot in Germany</title>
                    <link>http://www.bing.com/news/apiclick.aspx?url=$target1</link>
                    <pubDate>Thu, 31 Dec 2026 06:00:00 GMT</pubDate>
                    <description>First commercial quantum battery factory line opens in Munich.</description>
                  </item>
                  <item>
                    <title>Opinion: Why batteries matter in 2027</title>
                    <link>http://www.bing.com/news/apiclick.aspx?url=$target2</link>
                    <pubDate>Thu, 31 Dec 2026 05:00:00 GMT</pubDate>
                    <description>General commentary without new facts.</description>
                  </item>
                  <item>
                    <title>Top 10 gadgets of the year</title>
                    <link>http://www.bing.com/news/apiclick.aspx?url=$target3</link>
                    <pubDate>Thu, 31 Dec 2026 04:00:00 GMT</pubDate>
                    <description>Clickbait roundup.</description>
                  </item>
                </channel></rss>
            """.trimIndent().toByteArray()
            ex.sendResponseHeaders(200, xml.size.toLong())
            ex.responseBody.use { it.write(xml) }
        }

        // Страница полного текста финальной статьи #1.
        server.createContext("/article1") { ex: HttpExchange ->
            val html = """
                <html><head><title>Quantum battery reaches commercial pilot in Germany</title></head>
                <body><article>
                  <h1>Quantum battery reaches commercial pilot in Germany</h1>
                  <p>Engineers in Munich launched the first commercial pilot line for solid-state quantum batteries on Thursday.</p>
                  <p>Initial production targets 50 megawatt-hours per year starting next quarter.</p>
                </article></body></html>
            """.trimIndent().toByteArray()
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, html.size.toLong())
            ex.responseBody.use { it.write(html) }
        }

        // ИИ-эндпоинт: различает отбор кандидатов, перевод финальной статьи и обновление хроники.
        server.createContext("/v1/chat/completions") { ex: HttpExchange ->
            val req = ex.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
            aiCalls.incrementAndGet()
            val answer = when {
                req.contains("known_headlines") -> selectorAnswer
                req.contains("recent_entries") -> """
                    {"summary":"В Мюнхене запущена первая коммерческая пилотная линия квантовых батарей.",
                     "date":"2026-12-31",
                     "facts":["В Мюнхене открыли первую пилотную линию твердотельных квантовых батарей.","Плановая мощность — 50 МВт·ч в год со следующего квартала."]}
                """.trimIndent()
                else -> {
                    translateCalls.incrementAndGet()
                    """
                    {"title":"Квантовая батарея вышла на коммерческий пилот в Германии",
                     "blocks":[
                       {"type":"text","text":"Инженеры в Мюнхене запустили первую коммерческую пилотную линию твердотельных квантовых батарей."},
                       {"type":"text","text":"Начальный выпуск составит 50 МВт·ч в год со следующего квартала."}
                     ],
                     "keep_images":[]}
                    """.trimIndent()
                }
            }
            val payload = JSONObject().put(
                "choices",
                JSONArray().put(
                    JSONObject().put("message", JSONObject().put("role", "assistant").put("content", answer))
                ),
            ).toString().toByteArray()
            ex.sendResponseHeaders(200, payload.size.toLong())
            ex.responseBody.use { it.write(payload) }
        }
        server.start()

        settings.setAiProvider("custom")
        settings.setAiBaseUrl("$base/v1")
        settings.setAiModel("test-model")
        settings.setAiApiKey("test-key")
        settings.setTranslateLang("ru")
        settings.setTranslateScope(TranslateScopeKind.FOREIGN.id)
        settings.setTrackSourceBing(true)
        settings.setTrackSourceGoogle(false)
        settings.setTrackSourceLocalRss(false)
        settings.setTrackSearchLang("en")
        settings.setTrackMaxArticles(1)
        settings.setTrackTranslateFinal(true)
        settings.setTrackChronicleEnabled(true)

        val aiClient = AiClient(http, retryPauseMs = 1L)
        val translationEngine = TranslationEngine(DataTranslationTarget(feedRepo, settings), aiClient, scope)
        val fullText = FullTextService(feedRepo, PageFetcher(http))
        val search = PublicNewsSearch(http, bingBaseUrl = "$base/bing", googleBaseUrl = "$base/google")

        tracker = TopicTrackerService(
            topicRepo = topicRepo,
            feedRepo = feedRepo,
            settings = settings,
            fullTextService = fullText,
            search = search,
            aiClient = aiClient,
            translationEngine = translationEngine,
            clock = { nowMs },
            zone = { ZoneId.of("UTC") },
        )
    }

    @After
    fun tearDown() {
        server.stop(0)
        db.close()
    }

    @Test
    fun tracksTopicIsolatedFromMainFeedTranslatesOnlyWinnerAndUpdatesChronicle() = runBlocking {
        // Обычная подписка для проверки полной изоляции.
        val regularFeed = feedRepo.addFeed("https://regular.example/rss", "Обычный канал")
        feedRepo.saveParsedFeed(
            regularFeed,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Обычный канал",
                siteUrl = null,
                items = listOf(
                    ParsedItem(
                        guid = "reg-1",
                        title = "Обычная новость",
                        url = "https://regular.example/1",
                        author = null,
                        publishedAt = nowMs - 1000L,
                        summary = "Текст",
                        contentHtml = null,
                        imageUrl = null,
                    )
                ),
            ),
            etag = null, lastModified = null, now = nowMs,
        )

        val topic = tracker.createTopic(
            title = "Квантовые батареи",
            query = "квантовые батареи",
            queryEn = "quantum battery",
            durationDays = 14,
            checkIntervalHours = 24,
        )

        val run = tracker.checkAllDue(force = true)
        assertEquals(1, run.checkedTopics)
        assertEquals(1, run.totalNewArticles)
        assertEquals("переведена строго 1 финальная статья, а не 3 кандидата из пула", 1, translateCalls.get())

        // Основная лента и основной счётчик НЕ содержат статей отслеживаемого сюжета.
        val mainCards = feedRepo.journal(false, false, null, null, 50, trackedOnly = false).first()
        assertEquals(listOf("Обычная новость"), mainCards.map { it.title })
        assertEquals(1, feedRepo.unreadTotal.first())
        assertEquals(listOf(regularFeed), feedRepo.feedList().map { it.id })

        // Папка «Отслеживаемые» и конкретная тема содержат Хронику первой + переведённого победителя.
        val topicCards = feedRepo.journal(false, false, topic.feedId, null, 50).first()
        assertEquals(2, topicCards.size)
        assertTrue("хроника закреплена первой", topicCards[0].title!!.startsWith("Хроника:"))
        assertEquals("Квантовая батарея вышла на коммерческий пилот в Германии", topicCards[1].translatedTitle)
        assertEquals("ru", topicCards[1].translatedLang)
        assertEquals("счётчик папки «Отслеживаемые»: хроника + новая статья", 2, feedRepo.trackedUnreadTotal.first())

        // Проверяем экспорт хроники в Markdown на диск.
        val mdPair = tracker.chronicleMarkdown(topic.id)
        assertNotNull(mdPair)
        val (fileName, md) = mdPair!!
        assertTrue(fileName.endsWith(".md"))
        assertTrue(md.contains("type: chronicle"))
        assertTrue(md.contains("## Текущая картина"))
        assertTrue(md.contains("## Хронология"))
        assertTrue(md.contains("50 МВт·ч"))
        assertTrue(md.contains("$base/article1"))

        // Удаление темы полностью подчищает виртуальный канал и статьи.
        topicRepo.deleteTopic(topic.id)
        assertTrue(topicRepo.all().isEmpty())
        assertEquals(0, feedRepo.trackedUnreadTotal.first())
    }

    @Test
    fun emptyAiSelectionAddsNothingAndDoesNotTranslate() = runBlocking {
        selectorAnswer = """{"selected":[],"note":"Ничего нового"}"""
        val topic = tracker.createTopic(
            title = "Тихий сюжет",
            query = "квантовые батареи",
            queryEn = "quantum battery",
            durationDays = 14,
            checkIntervalHours = 24,
        )

        val run = tracker.checkAllDue(force = true)
        assertEquals(1, run.checkedTopics)
        assertEquals(0, run.totalNewArticles)
        assertEquals("при тишине перевод не запускается", 0, translateCalls.get())
        val updatedTopic = topicRepo.byId(topic.id)!!
        assertEquals("Ничего нового", updatedTopic.lastNote)
    }

    @Test
    fun notificationLimiterEnforcesOncePerDayAndTimeWindow() {
        val zone = ZoneId.of("UTC")
        val dayNoon = ZonedDateTime.of(2026, 12, 31, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val night3am = ZonedDateTime.of(2026, 12, 31, 3, 0, 0, 0, zone).toInstant().toEpochMilli()

        assertTrue("днём и без прошлых пушей — можно", TrackingNotifier.canNotifyNow(0L, dayNoon, TrackingNotifier.WINDOW_DAY, zone))
        assertFalse("в 3 ночи в окне 'day' — нельзя", TrackingNotifier.canNotifyNow(0L, night3am, TrackingNotifier.WINDOW_DAY, zone))
        assertTrue("в 3 ночи в окне 'any' — можно", TrackingNotifier.canNotifyNow(0L, night3am, TrackingNotifier.WINDOW_ANY, zone))

        val tenHoursAgo = dayNoon - 10L * 3_600_000L
        assertFalse("меньше 20 часов назад уже был пуш — нельзя", TrackingNotifier.canNotifyNow(tenHoursAgo, dayNoon, TrackingNotifier.WINDOW_DAY, zone))

        val twentyOneHoursAgo = dayNoon - 21L * 3_600_000L
        assertTrue("прошло >20 часов — можно снова", TrackingNotifier.canNotifyNow(twentyOneHoursAgo, dayNoon, TrackingNotifier.WINDOW_DAY, zone))
    }
}
