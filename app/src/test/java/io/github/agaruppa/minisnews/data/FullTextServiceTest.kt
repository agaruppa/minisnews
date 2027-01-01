package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.net.HttpClient
import io.github.agaruppa.minisnews.net.PageFetcher
import io.github.agaruppa.minisnews.parse.FeedFormat
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.nio.charset.Charset

/**
 * Загрузка полного текста статьи с сайта (4.3) end-to-end, но без интернета:
 * встроенный JDK HttpServer отдаёт реальную сохранённую страницу из
 * `app/src/test/resources/pages/`, сервис качает, чистит и пишет в БД.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FullTextServiceTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository
    private lateinit var server: HttpServer
    private lateinit var service: FullTextService

    private var articleRequests = 0
    private val page: ByteArray = javaClass.getResourceAsStream("/pages/appleinsider.html")!!
        .use { it.readBytes() }

    private val cp1251Page: ByteArray =
        ("<html><head><meta charset=\"windows-1251\"><title>Кодировка</title></head><body><article>" +
            "<h1>Проверка кодировки</h1>" +
            "<p>" + "Этот абзац набран в windows-1251 и достаточно длинный, чтобы считаться текстом статьи, с запятыми и словами. ".repeat(4) + "</p>" +
            "<p>" + "Второй абзац тоже длинный и содержательный, продолжает мысль первого абзаца. ".repeat(3) + "</p>" +
            "</article></body></html>").toByteArray(Charset.forName("windows-1251"))

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FeedRepository(db)

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/article.html") { exchange ->
            articleRequests++
            exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            exchange.sendResponseHeaders(200, page.size.toLong())
            exchange.responseBody.use { it.write(page) }
            exchange.close()
        }
        server.createContext("/cp1251.html") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/html")
            exchange.sendResponseHeaders(200, cp1251Page.size.toLong())
            exchange.responseBody.use { it.write(cp1251Page) }
            exchange.close()
        }
        server.createContext("/missing.html") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.createContext("/restricted.html") { exchange ->
            exchange.sendResponseHeaders(401, -1)
            exchange.close()
        }
        server.createContext("/cookie-gate.html") { exchange ->
            val cookie = exchange.requestHeaders.getFirst("Cookie").orEmpty()
            if (cookie.contains("session_ok=1")) {
                exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
                exchange.sendResponseHeaders(200, page.size.toLong())
                exchange.responseBody.use { it.write(page) }
            } else {
                exchange.responseHeaders.add("Set-Cookie", "session_ok=1; Path=/")
                exchange.responseHeaders.add("Location", "/cookie-gate.html")
                exchange.sendResponseHeaders(302, -1)
            }
            exchange.close()
        }
        server.createContext("/lying-utf8.html") { exchange ->
            // Сервер врёт charset=utf-8, хотя байты в windows-1251
            exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            exchange.sendResponseHeaders(200, cp1251Page.size.toLong())
            exchange.responseBody.use { it.write(cp1251Page) }
            exchange.close()
        }
        server.createContext("/spa-with-amp.html") { exchange ->
            val shell = """
                <html><head>
                  <title>SPA</title>
                  <link rel="amphtml" href="/article.html">
                </head><body><div id="app">Loading…</div></body></html>
            """.trimIndent().toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            exchange.sendResponseHeaders(200, shell.size.toLong())
            exchange.responseBody.use { it.write(shell) }
            exchange.close()
        }
        server.start()
        service = FullTextService(repo, PageFetcher(HttpClient.create()))
    }

    @After
    fun tearDown() {
        server.stop(0)
        db.close()
    }

    private fun base(): String = "http://127.0.0.1:${server.address.port}"

    private suspend fun seedFeed(articleUrl: String, html: String? = null): Long {
        val feedId = repo.addFeed("${base()}/feed.xml", "Канал")
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал",
                siteUrl = null,
                items = listOf(
                    ParsedItem(
                        guid = "g-1",
                        title = "Статья для проверки полного текста",
                        url = articleUrl,
                        author = null,
                        publishedAt = 1_700_000_000_000L,
                        summary = "Кратко из ленты",
                        contentHtml = html,
                        imageUrl = null,
                    )
                ),
            ),
            etag = null, lastModified = null, now = 1_700_000_000_000L,
        )
        return repo.journal(false, false, feedId, null, 10).first().first().id
    }

    @Test
    fun loadsPageStoresBodyAndMarksArticle() = runBlocking {
        val articleId = seedFeed("${base()}/article.html")
        val before = repo.article(articleId)!!
        assertFalse("из ленты пришла только краткая версия", before.contentLoaded)

        val outcome = service.load(articleId)
        assertTrue(outcome is FullTextService.Outcome.Ok)
        assertEquals(1, articleRequests)

        val after = repo.article(articleId)!!
        assertTrue("content_loaded выставлен", after.contentLoaded)
        assertNotNull("cleaned_at заполнен", after.cleanedAt)
        assertNotNull("content_hash заполнен", after.contentHash)

        val body = repo.body(articleId)!!
        val text = body.contentText!!
        assertTrue("тело сохранено", text.length > 500)
        assertTrue(text.contains("Apple планирует серьезно переработать систему уведомлений"))
        assertFalse("реклама вычищена", body.contentHtml.orEmpty().contains("google-preferred"))

        // FTS: полный текст ищется
        val found = repo.search("уведомлений")
        assertTrue("статья находится по тексту полной версии", found.any { it.id == articleId })

        // повторное открытие берёт из БД и в сеть не идёт
        val second = service.load(articleId)
        assertTrue(second is FullTextService.Outcome.Ok)
        assertEquals("сеть второй раз не трогаем", 1, articleRequests)
    }

    @Test
    fun windows1251PageDecoded() = runBlocking {
        val articleId = seedFeed("${base()}/cp1251.html")
        val outcome = service.load(articleId)
        assertTrue(outcome is FullTextService.Outcome.Ok)
        val text = repo.body(articleId)!!.contentText!!
                assertTrue(text.contains("Этот абзац набран в windows-1251"))
        assertTrue(repo.article(articleId)!!.title == "Статья для проверки полного текста")
        assertFalse("кракозябр нет", text.contains('\uFFFD'))
    }

    @Test
    fun httpErrorBecomesReadableFailure() = runBlocking {
        val articleId = seedFeed("${base()}/missing.html")
        val outcome = service.load(articleId)
        assertTrue(outcome is FullTextService.Outcome.Failure)
        val message = (outcome as FullTextService.Outcome.Failure).message
        assertTrue("в сообщении есть код ответа: $message", message.contains("404"))
        assertFalse("статья не помечена как загруженная", repo.article(articleId)!!.contentLoaded)
    }

    @Test
    fun articleWithoutUrlReportsNoUrl() = runBlocking {
        val articleId = seedFeed("")
        val outcome = service.load(articleId)
        assertTrue(outcome is FullTextService.Outcome.NoUrl)
    }

    @Test
    fun reopenReadsFromDbWithoutNetwork() = runBlocking {
        // Замечание приёмки этапа 3: отдельный тест на повторное открытие.
        val articleId = seedFeed("${base()}/article.html")
        assertTrue(service.load(articleId) is FullTextService.Outcome.Ok)
        assertEquals("первый вызов сходил в сеть", 1, articleRequests)
        val again = service.load(articleId)
        assertTrue(again is FullTextService.Outcome.Ok)
        assertEquals("повторное открытие берёт из БД, в сеть не ходит", 1, articleRequests)
    }

    @Test
    fun saveFullTextAndRefetchBackfillMissingImageUrl() = runBlocking {
        val feedId = repo.addFeed("${base()}/feed2.xml", "Канал 2")
        // 1. Первичная загрузка без обложки
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал 2",
                siteUrl = null,
                items = listOf(
                    ParsedItem(
                        guid = "g-img-1",
                        title = "Статья без обложки",
                        url = "${base()}/article.html",
                        author = null,
                        publishedAt = 1_700_000_000_000L,
                        summary = "Текст",
                        contentHtml = null,
                        imageUrl = null,
                    )
                ),
            ),
            etag = null, lastModified = null, now = 1_700_000_000_000L,
        )
        val id1 = repo.journal(false, false, feedId, null, 10).first().first().id
        assertNull(repo.article(id1)!!.imageUrl)

        // 2. Повторное обновление ленты с появившейся обложкой дозаполняет image_url
        val added = repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал 2",
                siteUrl = null,
                items = listOf(
                    ParsedItem(
                        guid = "g-img-1",
                        title = "Статья без обложки",
                        url = "${base()}/article.html",
                        author = null,
                        publishedAt = 1_700_000_000_000L,
                        summary = "Текст",
                        contentHtml = null,
                        imageUrl = "https://cdn.example.com/backfilled.jpg",
                    )
                ),
            ),
            etag = null, lastModified = null, now = 1_700_000_001_000L,
        )
        assertEquals(0, added)
        assertEquals("https://cdn.example.com/backfilled.jpg", repo.article(id1)!!.imageUrl)

        // 3. saveFullText дозаполняет image_url для статьи, у которой его не было
        val id2 = seedFeed("${base()}/article.html")
        assertNull(repo.article(id2)!!.imageUrl)
        val extracted = io.github.agaruppa.minisnews.parse.ExtractedArticle(
            title = "Заголовок",
            contentHtml = "<p>Текст статьи</p><img src=\"https://cdn.example.com/from-fulltext.jpg\">",
            contentText = "Текст статьи".repeat(30),
            blocks = emptyList(),
            images = listOf("https://cdn.example.com/from-fulltext.jpg"),
        )
        assertTrue(repo.saveFullText(id2, extracted))
        assertEquals("https://cdn.example.com/from-fulltext.jpg", repo.article(id2)!!.imageUrl)
    }

    @Test
    fun sessionCookieRedirectSucceeds() = runBlocking {
        val articleId = seedFeed("${base()}/cookie-gate.html")
        val outcome = service.load(articleId)
        assertTrue("ожидался Ok после редиректа с кукой, получили $outcome", outcome is FullTextService.Outcome.Ok)
        val text = repo.body(articleId)!!.contentText!!
        assertTrue(text.contains("Apple планирует серьезно переработать систему уведомлений"))
    }

    @Test
    fun lyingUtf8HeaderWithCp1251BodyIsRepaired() = runBlocking {
        val articleId = seedFeed("${base()}/lying-utf8.html")
        val outcome = service.load(articleId)
        assertTrue(outcome is FullTextService.Outcome.Ok)
        val text = repo.body(articleId)!!.contentText!!
        assertTrue(text.contains("Этот абзац набран в windows-1251"))
        assertFalse("кракозябр нет", text.contains('\uFFFD'))
    }

    @Test
    fun ampHtmlFallbackRescuesEmptySpaPage() = runBlocking {
        val articleId = seedFeed("${base()}/spa-with-amp.html")
        val outcome = service.load(articleId)
        assertTrue("AMP-резерв должен вытащить текст, получили $outcome", outcome is FullTextService.Outcome.Ok)
        val text = repo.body(articleId)!!.contentText!!
        assertTrue(text.contains("Apple планирует серьезно переработать систему уведомлений"))
    }

    @Test
    fun http401ReportsRestrictedLoading() = runBlocking {
        val articleId = seedFeed("${base()}/restricted.html")
        val outcome = service.load(articleId)
        assertTrue(outcome is FullTextService.Outcome.Failure)
        val msg = (outcome as FullTextService.Outcome.Failure).message
        assertTrue("должен быть код 401: $msg", msg.contains("401"))
    }

    @Test
    fun cachedRssTeaserWithCutLinkIsRefetchedFromSite() = runBlocking {
        val teaserHtml = "<p>${"Длинный тизер из RSS, превышающий 600 знаков, но обрезанный катом. ".repeat(12)}</p>" +
            "<a href=\"${base()}/article.html#habracut\">Читать далее</a>"
        val articleId = seedFeed("${base()}/article.html", html = teaserHtml)
        assertFalse("тизер с #habracut не должен считаться загруженным", repo.article(articleId)!!.contentLoaded)

        val outcome = service.load(articleId)
        assertTrue("сервис должен докачать полную статью с сайта, получили $outcome", outcome is FullTextService.Outcome.Ok)
        assertEquals(1, articleRequests)
        val text = repo.body(articleId)!!.contentText!!
        assertTrue(text.contains("Apple планирует серьезно переработать систему уведомлений"))
    }
}
