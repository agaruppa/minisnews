package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.ExtractedArticle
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

/**
 * Автоудаление статей старше N дней (3.6) вместе с FTS и `article_bodies`:
 * после очистки не остаётся ни тел, ни записей полнотекстового поиска, а звёзды целы.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PruneWithBodiesTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000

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

    private fun item(guid: String, title: String, at: Long) = ParsedItem(
        guid = guid,
        title = title,
        url = "https://example.org/$guid",
        author = null,
        publishedAt = at,
        summary = "Кратко: $title",
        contentHtml = null,
        imageUrl = null,
    )

    private suspend fun seed(): Long {
        val feedId = repo.addFeed("https://example.org/rss", "Канал")
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал",
                siteUrl = null,
                items = listOf(
                    item("old-1", "Старая статья про марсоход", now - 30 * day),
                    item("old-2", "Ещё одна старая статья про марсоход", now - 20 * day),
                    item("old-3", "Старая звёздная статья про марсоход", now - 25 * day),
                    item("fresh-1", "Свежая статья про марсоход", now - day),
                ),
            ),
            etag = null,
            lastModified = null,
            now = now,
        )
        val cards = repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first()
        for (card in cards) {
            repo.saveFullText(
                card.id,
                ExtractedArticle(
                    title = card.title,
                    contentHtml = "<p>Полный текст статьи «${card.title}» про марсоход и ровер.</p>",
                    contentText = "Полный текст статьи «${card.title}» про марсоход и ровер.",
                    blocks = emptyList(),
                    images = emptyList(),
                ),
                now = now,
            )
        }
        return feedId
    }

    @Test
    fun pruneRemovesArticlesWithFtsAndBodies() = runBlocking {
        val feedId = seed()
        val before = repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first()
        assertEquals(4, before.size)
        assertEquals("полнотекстовый поиск находит все четыре статьи", 4, repo.search("марсоход").size)

        // звезда на старую статью — она должна выжить
        val star = before.first { it.title == "Старая звёздная статья про марсоход" }
        repo.setStarred(star.id, true)

        val deleted = repo.pruneOlderThan(days = 10, keepUnread = false, now = now)
        assertEquals(2, deleted)

        val after = repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first()
        assertEquals(2, after.size)
        assertTrue(after.any { it.title == "Свежая статья про марсоход" })
        assertTrue(after.any { it.title == "Старая звёздная статья про марсоход" })

        // FTS: удалённых статей нет, оставшиеся ищутся
        val found = repo.search("марсоход")
        assertEquals(2, found.size)
        assertFalse(found.any { it.title == "Старая статья про марсоход" })

        // тела: удалённых нет, у выживших на месте
        for (card in before.filter { c -> after.none { it.id == c.id } }) {
            assertNull("тело удалённой статьи вычищено", repo.body(card.id))
        }
        assertNotNull(repo.body(star.id))
        assertEquals(0, db.articleDao().orphanBodyIds().size)
        assertEquals(0, db.articleDao().orphanFtsIds().size)
    }

    @Test
    fun keepUnreadKeepsOldUnreadButDropsBodiesOfDeleted() = runBlocking {
        val feedId = seed()
        val cards = repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first()
        // прочитанной считаем только одну старую
        val read = cards.first { it.title == "Старая статья про марсоход" }
        repo.setRead(read.id, true)

        val deleted = repo.pruneOlderThan(days = 10, keepUnread = true, now = now)
        assertEquals(1, deleted)
        assertNull(repo.body(read.id))
        assertNotNull(repo.body(cards.first { it.title == "Ещё одна старая статья про марсоход" }.id))
        assertEquals(3, repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first().size)
    }

    @Test
    fun pruneWithZeroDaysIsNoOp() = runBlocking {
        val feedId = seed()
        assertEquals(0, repo.pruneOlderThan(days = 0, keepUnread = false, now = now))
        assertEquals(4, repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first().size)
    }
}
