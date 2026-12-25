package io.github.agaruppa.minisnews.refresh

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.net.FeedFetcher
import io.github.agaruppa.minisnews.net.HttpClient
import io.github.agaruppa.minisnews.parse.FeedParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap

/**
 * Область обновления (3.5): «всё / папка / канал». Считаем фактические HTTP-запросы к
 * локальному серверу — каналы вне выбранной области не должны запрашиваться вовсе.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RefreshScopeTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository
    private lateinit var server: HttpServer
    private lateinit var manager: RefreshManager

    private val hits = ConcurrentHashMap<String, Int>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FeedRepository(db)

        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        for (name in listOf("a", "b", "c")) {
            server.createContext("/$name.xml") { exchange ->
                hits.merge(name, 1, Int::plus)
                val body = rss(name).toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/rss+xml; charset=utf-8")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
                exchange.close()
            }
        }
        server.start()
        manager = RefreshManager(repo, FeedFetcher(HttpClient.create()), FeedParser())
    }

    @After
    fun tearDown() {
        server.stop(0)
        db.close()
    }

    private fun rss(name: String) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"><channel>
          <title>Канал $name</title>
          <link>https://example.org/$name</link>
          <item>
            <title>Новость канала $name</title>
            <link>https://example.org/$name/1</link>
            <guid>$name-1</guid>
            <pubDate>Wed, 24 Dec 2026 10:00:00 GMT</pubDate>
            <description>Кратко $name</description>
          </item>
        </channel></rss>
    """.trimIndent()

    private fun feedUrl(name: String) = "http://127.0.0.1:${server.address.port}/$name.xml"

    /** Папка «Технологии»: каналы a и b. Канал c — вне папок. */
    private suspend fun seed(): Triple<Long, Long, Long> {
        val folder = repo.addFolder("Технологии")
        val a = repo.addFeed(feedUrl("a"), "Канал a")
        val b = repo.addFeed(feedUrl("b"), "Канал b")
        val c = repo.addFeed(feedUrl("c"), "Канал c")
        repo.moveFeed(a, folder)
        repo.moveFeed(b, folder)
        return Triple(folder, a, c)
    }

    @Test
    fun feedScopeFetchesOnlyThatFeed() = runBlocking {
        val (_, _, c) = seed()
        val state = manager.refresh(RefreshScope.Feed(c))

        assertEquals(1, state.total)
        assertEquals(1, state.done)
        assertEquals(mapOf("c" to 1), hits.toMap())
        val titles = repo.journal(false, false, null, null, 50).first().map { it.title }
        assertEquals(listOf("Новость канала c"), titles)
    }

    @Test
    fun folderScopeFetchesOnlyFeedsOfThatFolder() = runBlocking {
        val (folder, _, _) = seed()
        val state = manager.refresh(RefreshScope.Folder(folder))

        assertEquals(2, state.total)
        assertEquals(2, state.done)
        assertEquals(mapOf("a" to 1, "b" to 1), hits.toMap())
        assertTrue("канал вне папки не обновлялся", !hits.containsKey("c"))
        val titles = repo.journal(false, false, null, null, 50).first().map { it.title }.toSet()
        assertEquals(setOf("Новость канала a", "Новость канала b"), titles)
    }

    @Test
    fun allScopeFetchesEveryFeed() = runBlocking {
        seed()
        val state = manager.refresh(RefreshScope.All)
        assertEquals(3, state.total)
        assertEquals(3, state.done)
        assertEquals(mapOf("a" to 1, "b" to 1, "c" to 1), hits.toMap())
    }

    @Test
    fun emptyScopeDoesNothing() = runBlocking {
        seed()
        val state = manager.refresh(RefreshScope.Folder(9999))
        assertEquals(0, state.total)
        assertTrue(hits.isEmpty())
    }
}
