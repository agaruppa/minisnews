package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.net.FeedFetcher
import io.github.agaruppa.minisnews.net.HttpClient
import io.github.agaruppa.minisnews.parse.FeedParser
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

/**
 * ETag / 304 (4.1, 6.2): при 304 прежние etag и last_modified не затираются,
 * новые заголовки (если сервер их прислал) — подхватываются.
 *
 * Сервер — встроенный JDK HttpServer на 127.0.0.1 (без внешних зависимостей).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EtagNotModifiedTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository
    private lateinit var server: HttpServer
    private var lastIfNoneMatch: String? = null

    private val rss = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"><channel>
          <title>ETag Feed</title>
          <link>https://example.org/</link>
          <item>
            <title>Первая</title>
            <link>https://example.org/1</link>
            <guid>g-1</guid>
            <pubDate>Wed, 24 Dec 2026 10:00:00 GMT</pubDate>
            <description>Кратко</description>
          </item>
        </channel></rss>
    """.trimIndent()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FeedRepository(db)

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/feed.xml") { exchange ->
            lastIfNoneMatch = exchange.requestHeaders.getFirst("If-None-Match")
            if (lastIfNoneMatch == "\"v1\"") {
                // 304 без ETag и без Last-Modified — сервер ничего нового не прислал
                exchange.sendResponseHeaders(304, -1)
            } else {
                val body = rss.toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/rss+xml; charset=utf-8")
                exchange.responseHeaders.add("ETag", "\"v1\"")
                exchange.responseHeaders.add("Last-Modified", "Wed, 24 Dec 2026 10:00:00 GMT")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            exchange.close()
        }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
        db.close()
    }

    private fun url(): String = "http://127.0.0.1:${server.address.port}/feed.xml"

    @Test
    fun notModifiedKeepsEtagAndLastModified() = runBlocking {
        val fetcher = FeedFetcher(HttpClient.create())
        val parser = FeedParser()
        val feedId = repo.addFeed(url())

        // первый заход: 200, заголовки сохранены
        val first = fetcher.fetch(url())
        assertTrue(first is FeedFetcher.FetchResult.Body)
        first as FeedFetcher.FetchResult.Body
        assertEquals("\"v1\"", first.etag)
        val parsed = parser.parse(first.bytes, first.charset, first.finalUrl)
        assertEquals(1, repo.saveParsedFeed(feedId, parsed, first.etag, first.lastModified, now = 1_700_000_000_000L))
        val saved = repo.feed(feedId)!!
        assertEquals("\"v1\"", saved.etag)
        assertEquals("Wed, 24 Dec 2026 10:00:00 GMT", saved.lastModified)

        // второй заход: условный запрос, сервер отвечает 304 без заголовков
        val second = fetcher.fetch(url(), saved.etag, saved.lastModified)
        assertEquals("\"v1\"", lastIfNoneMatch)
        assertTrue(second is FeedFetcher.FetchResult.NotModified)
        second as FeedFetcher.FetchResult.NotModified
        assertNull(second.etag)
        repo.markNotModified(feedId, second.etag, second.lastModified, now = 1_700_000_100_000L)

        val after = repo.feed(feedId)!!
        assertEquals("etag не затёрт", "\"v1\"", after.etag)
        assertEquals("last_modified не затёрт", "Wed, 24 Dec 2026 10:00:00 GMT", after.lastModified)
        assertEquals(1_700_000_100_000L, after.lastFetchedAt)
        assertNull(after.error)
        assertEquals(1, db.articleDao().countForFeed(feedId))
    }

    @Test
    fun notModifiedWithNewEtagUpdatesIt() = runBlocking {
        val feedId = repo.addFeed("https://example.org/rss")
        db.feedDao().markFetched(feedId, "Old", "https://example.org", 100L, "\"v1\"", "Wed, 01 Jan 2025 00:00:00 GMT")
        repo.markNotModified(feedId, "\"v2\"", null, 200L)
        val feed = repo.feed(feedId)!!
        assertEquals("\"v2\"", feed.etag)
        assertEquals("Wed, 01 Jan 2025 00:00:00 GMT", feed.lastModified)
        assertEquals(200L, feed.lastFetchedAt)
    }

    @Test
    fun markFetchedWithNullsKeepsHeadersAndDoesNotWipeTitle() = runBlocking {
        val feedId = repo.addFeed("https://example.org/rss", "Имя")
        db.feedDao().markFetched(feedId, null, null, 300L, "\"v1\"", "Mon, 02 Feb 2026 00:00:00 GMT")
        val feed = repo.feed(feedId)!!
        assertEquals("Имя", feed.title)
        assertEquals("\"v1\"", feed.etag)
        assertEquals("Mon, 02 Feb 2026 00:00:00 GMT", feed.lastModified)
    }
}
