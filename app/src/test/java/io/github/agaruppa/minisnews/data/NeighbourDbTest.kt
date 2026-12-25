package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.parse.FeedFormat
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Соседи статьи для свайпа «предыдущая / следующая» (этап 6a) на настоящей Room-базе:
 * `idsByDateDesc` отдаёт порядок журнала (новые сверху), `neighbourArticleIds` — соседей
 * для середины списка, первой и последней статьи.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NeighbourDbTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository

    private val now = 1_800_000_000_000L
    private val hour = 60L * 60 * 1000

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

    private fun item(guid: String, at: Long) = ParsedItem(
        guid = guid,
        title = "Статья $guid",
        url = "https://example.org/$guid",
        author = null,
        publishedAt = at,
        summary = "Кратко $guid",
        contentHtml = null,
        imageUrl = null,
    )

    /** Три статьи: a — самая свежая, c — самая старая. Возвращает id по порядку журнала. */
    private suspend fun seed(): List<Long> {
        val feedId = repo.addFeed("https://example.org/rss", "Канал")
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал",
                siteUrl = null,
                items = listOf(
                    item("c", now - 3 * hour),
                    item("a", now - hour),
                    item("b", now - 2 * hour),
                ),
            ),
            etag = null,
            lastModified = null,
            now = now,
        )
        return db.articleDao().idsByDateDesc(10)
    }

    @Test
    fun idsByDateDescIsNewestFirst() = runBlocking {
        val ids = seed()
        assertEquals("три статьи", 3, ids.size)
        val titles = ids.map { db.articleDao().getById(it)!!.guid }
        assertEquals(listOf("a", "b", "c"), titles)
        // limit ограничивает выборку свежими
        assertEquals(listOf(ids[0], ids[1]), db.articleDao().idsByDateDesc(2))
    }

    @Test
    fun neighbourOfMiddleArticleIsBothSides() = runBlocking {
        val ids = seed()
        val middle = repo.neighbourArticleIds(ids[1])
        assertEquals(Neighbours(previous = ids[0], next = ids[2]), middle)
    }

    @Test
    fun firstAndLastHaveOnlyOneNeighbour() = runBlocking {
        val ids = seed()
        val first = repo.neighbourArticleIds(ids.first())
        assertEquals(Neighbours(previous = null, next = ids[1]), first)

        val last = repo.neighbourArticleIds(ids.last())
        assertEquals(Neighbours(previous = ids[1], next = null), last)
    }

    @Test
    fun singleArticleHasNoNeighboursAndUnknownIdToo() = runBlocking {
        val feedId = repo.addFeed("https://example.org/one", "Один")
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Один",
                siteUrl = null,
                items = listOf(item("only", now)),
            ),
            etag = null,
            lastModified = null,
            now = now,
        )
        val only = db.articleDao().idsByDateDesc(10).single()
        assertEquals(Neighbours(previous = null, next = null), repo.neighbourArticleIds(only))
        assertEquals(Neighbours(previous = null, next = null), repo.neighbourArticleIds(999_999L))
        assertNull(repo.article(999_999L))
    }
}
