package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.data.db.ArticleBodyEntity
import io.github.agaruppa.minisnews.data.db.ArticleEntity
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.FolderEntity
import io.github.agaruppa.minisnews.parse.FeedFormat
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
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
import java.time.ZoneId

/** БД Minis News: схема, дедупликация, транзакция на канал, каскад. Robolectric, in-memory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppDatabaseTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FeedRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun addFeedIsIdempotentByUrl() = runBlocking {
        val a = repo.addFeed("https://lenta.ru/rss/news", "Lenta")
        val b = repo.addFeed("https://lenta.ru/rss/news", "Lenta again")
        assertTrue(a > 0)
        assertEquals(a, b)
        assertEquals(1, repo.feedList().size)
    }

    @Test
    fun saveParsedFeedWritesArticlesAndBodyInOneGo() = runBlocking {
        val feedId = repo.addFeed("https://example.org/rss")
        val fullHtml = "<p>" + "Подробный текст статьи из полной RSS-ленты. ".repeat(16) + "</p>"
        val parsed = ParsedFeed(
            format = FeedFormat.RSS2,
            title = "Example",
            siteUrl = "https://example.org",
            items = listOf(
                item("guid-1", "https://example.org/1", "Первая", 1_700_000_000_000L, fullHtml),
                item("guid-2", "https://example.org/2", "Вторая", 1_700_000_100_000L, "<p>Короткий тизер из одного абзаца.</p>"),
                item("guid-3", "https://example.org/3", "Третья", 1_700_000_150_000L, null),
            ),
        )
        val added = repo.saveParsedFeed(feedId, parsed, etag = "\"abc\"", lastModified = "Wed, 01 Jan 2025 00:00:00 GMT", now = 1_700_000_200_000L)
        assertEquals(3, added)
        assertEquals(3, db.articleDao().countForFeed(feedId))

        val feed = repo.feed(feedId)
        assertNotNull(feed)
        assertEquals("Example", feed!!.title)
        assertEquals("https://example.org", feed.siteUrl)
        assertEquals("\"abc\"", feed.etag)
        assertEquals("Wed, 01 Jan 2025 00:00:00 GMT", feed.lastModified)
        assertEquals(1_700_000_200_000L, feed.lastFetchedAt)
        assertNull(feed.error)

        val articles = db.articleDao().allForFeed(feedId)
        assertEquals(listOf("guid-3", "guid-2", "guid-1"), articles.map { it.guid }) // свежие первыми
        assertEquals("Первая", articles.last().title)
        assertEquals("Автор", articles.last().author)
        assertTrue("полный текст из RSS помечен загруженным", articles.last().contentLoaded)
        assertFalse("короткий тизер в content:encoded не считается полным текстом", articles[1].contentLoaded)
        assertFalse("статья без contentHtml не помечена загруженной", articles.first().contentLoaded)

        val body = db.articleDao().body(articles.last().id)
        assertNotNull(body)
        assertEquals(fullHtml, body!!.contentHtml)
        assertNull(db.articleDao().body(articles.first().id))
    }

    @Test
    fun repeatedFetchDoesNotDuplicateArticles() = runBlocking {
        val feedId = repo.addFeed("https://example.org/rss")
        val parsed = ParsedFeed(
            FeedFormat.RSS2, "Example", "https://example.org",
            listOf(
                item("guid-1", "https://example.org/1", "Первая", 1_700_000_000_000L, "<p>1</p>"),
                item("guid-2", "https://example.org/2", "Вторая", 1_700_000_100_000L, null),
            ),
        )
        assertEquals(2, repo.saveParsedFeed(feedId, parsed, null, null, now = 1L))
        assertEquals(0, repo.saveParsedFeed(feedId, parsed, null, null, now = 2L))
        assertEquals(2, db.articleDao().countForFeed(feedId))
    }

    @Test
    fun publishedDayUsesLocalTimeZone() = runBlocking {
        val epoch = 1_700_000_000_000L // 2023-11-14T22:13:20Z
        assertEquals(20231114, FeedRepository.localDay(epoch, ZoneId.of("UTC")))
        assertEquals(20231115, FeedRepository.localDay(epoch, ZoneId.of("Europe/Moscow"))) // +03:00 → 01:13
        assertEquals(20231114, FeedRepository.localDay(epoch, ZoneId.of("America/Toronto"))) // -05:00 → 17:13
    }

    @Test
    fun deletingFeedRemovesArticlesAndBodies() = runBlocking {
        val feedId = repo.addFeed("https://example.org/rss")
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                FeedFormat.RSS2, "Example", null,
                listOf(item("g", "https://example.org/1", "T", 1_700_000_000_000L, "<p>x</p>")),
            ),
            null, null, now = 5L,
        )
        val articleId = db.articleDao().allForFeed(feedId).single().id
        repo.deleteFeed(feedId)
        assertEquals(0, db.feedDao().count())
        assertEquals(0, db.articleDao().countAll())
        assertNull(db.articleDao().body(articleId))
    }

    @Test
    fun folderForeignKeySetsNullOnDelete() = runBlocking {
        val folderId = db.folderDao().insert(FolderEntity(name = "Новости"))
        val feedId = db.feedDao().insert(FeedEntity(url = "https://example.org/rss", folderId = folderId))
        assertEquals(folderId, repo.feed(feedId)!!.folderId)
        db.folderDao().deleteById(folderId)
        assertNull(repo.feed(feedId)!!.folderId)
    }

    @Test
    fun errorIsStoredAndClearedOnSuccess() = runBlocking {
        val feedId = repo.addFeed("https://example.org/rss")
        repo.markError(feedId, "HTTP 500", at = 100L)
        assertEquals("HTTP 500", repo.feed(feedId)!!.error)
        repo.saveParsedFeed(feedId, ParsedFeed(FeedFormat.RSS2, "T", null, emptyList()), null, null, now = 200L)
        val feed = repo.feed(feedId)!!
        assertNull(feed.error)
        assertEquals(200L, feed.lastFetchedAt)
    }

    @Test
    fun bodyEntityRoundTrip() = runBlocking {
        val feedId = repo.addFeed("https://example.org/rss")
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                FeedFormat.RSS2, "T", null,
                listOf(item("g", "https://example.org/1", "T", 1_700_000_000_000L, "<p>оригинал</p>")),
            ),
            null, null, now = 1L,
        )
        val articleId = db.articleDao().allForFeed(feedId).single().id
        db.articleDao().upsertBody(ArticleBodyEntity(articleId = articleId, contentHtml = "<p>оригинал</p>", translatedHtml = "<p>перевод</p>"))
        val body = db.articleDao().body(articleId)!!
        assertEquals("<p>перевод</p>", body.translatedHtml)
    }

    private fun item(guid: String, url: String, title: String, publishedAt: Long, html: String?) = ParsedItem(
        guid = guid,
        url = url,
        title = title,
        author = "Автор",
        publishedAt = publishedAt,
        summary = "Кратко: $title",
        contentHtml = html,
        imageUrl = null,
    )
}
