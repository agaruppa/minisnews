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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Обслуживание (5.5, этап 6b): автоудаление старых статей через
 * [MaintenanceRepository.deleteOldArticles], размер хранилища и строка «Размер хранилища».
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MaintenanceTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository
    private lateinit var maintenance: MaintenanceRepository

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FeedRepository(db)
        maintenance = MaintenanceRepository(context, db, repo)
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

    /** Три старых статьи (30/20/25 дней) и одна свежая, у всех есть тело и FTS. */
    private suspend fun seed(): Long {
        val feedId = repo.addFeed("https://example.org/rss", "Канал")
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал",
                siteUrl = null,
                items = listOf(
                    item("old-1", "Старая статья про луноход", now - 30 * day),
                    item("old-2", "Вторая старая статья про луноход", now - 20 * day),
                    item("old-3", "Третья старая статья про луноход", now - 25 * day),
                    item("fresh-1", "Свежая статья про луноход", now - day),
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
                    contentHtml = "<p>Полный текст «${card.title}» про луноход.</p>",
                    contentText = "Полный текст «${card.title}» про луноход.",
                    blocks = emptyList(),
                    images = emptyList(),
                ),
                now = now,
            )
        }
        return feedId
    }

    private suspend fun ids(feedId: Long) =
        repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first().map { it.id to it.title }

    @Test
    fun deleteOldRemovesReadOldAndKeepsFreshAndUnread() = runBlocking {
        val feedId = seed()
        val cards = repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first()
        val old1 = cards.first { it.title == "Старая статья про луноход" }
        val old2 = cards.first { it.title == "Вторая старая статья про луноход" }
        val old3 = cards.first { it.title == "Третья старая статья про луноход" }
        val fresh = cards.first { it.title == "Свежая статья про луноход" }
        repo.setRead(old1.id, true)
        repo.setRead(old2.id, true)
        // old3 — старая непрочитанная

        val deleted = maintenance.deleteOldArticles(now = now, days = 10, includeUnread = false)
        assertEquals("удалены только две прочитанные старые", 2, deleted)

        val left = ids(feedId).map { it.second }
        assertEquals(2, left.size)
        assertTrue("свежая осталась", left.contains(fresh.title))
        assertTrue("старая непрочитанная осталась", left.contains(old3.title))

        // тела и FTS удалённых вычищены, у выживших на месте
        assertNull(repo.body(old1.id))
        assertNull(repo.body(old2.id))
        assertNotNull(repo.body(old3.id))
        assertNotNull(repo.body(fresh.id))
        assertEquals(2, repo.search("луноход").size)
        assertEquals(0, db.articleDao().orphanBodyIds().size)
        assertEquals(0, db.articleDao().orphanFtsIds().size)
    }

    @Test
    fun deleteOldWithIncludeUnreadRemovesUnreadToo() = runBlocking {
        val feedId = seed()
        val cards = repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first()
        val old1 = cards.first { it.title == "Старая статья про луноход" }
        repo.setRead(old1.id, true)

        val deleted = maintenance.deleteOldArticles(now = now, days = 10, includeUnread = true)
        assertEquals("все три старые, включая непрочитанные", 3, deleted)

        val left = ids(feedId).map { it.second }
        assertEquals(listOf("Свежая статья про луноход"), left)
        assertNull(repo.body(old1.id))
        assertEquals(1, repo.search("луноход").size)
        assertEquals(0, db.articleDao().orphanBodyIds().size)
        assertEquals(0, db.articleDao().orphanFtsIds().size)
    }

    @Test
    fun deleteOldKeepsStarred() = runBlocking {
        val feedId = seed()
        val cards = repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first()
        val starred = cards.first { it.title == "Третья старая статья про луноход" }
        repo.setStarred(starred.id, true)

        val deleted = maintenance.deleteOldArticles(now = now, days = 10, includeUnread = true)
        assertEquals(2, deleted)
        assertNotNull("звезда не удаляется", repo.body(starred.id))
    }

    @Test
    fun deleteOldRemovesBodiesAndFtsBeforeArticles() = runBlocking {
        val feedId = seed()
        val cards = repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first()
        repo.setRead(cards.first { it.title == "Старая статья про луноход" }.id, true)

        // Приёмка 6b: раньше мутация «убрать явные deleteBodies/deleteFts» проходила —
        // хвосты подчищал orphan-sweep в конце. Триггер запрещает удалять статью, пока
        // у неё есть тело или запись FTS: явное удаление обязано идти ДО статьи.
        val raw = db.openHelper.writableDatabase
        raw.execSQL(
            "CREATE TRIGGER trg_no_orphans_before_article_delete BEFORE DELETE ON articles " +
                "WHEN EXISTS (SELECT 1 FROM article_bodies WHERE article_id = OLD.id) " +
                "OR EXISTS (SELECT 1 FROM articles_fts WHERE rowid = OLD.id) " +
                "BEGIN SELECT RAISE(ABORT, 'body or fts not deleted before article'); END"
        )
        val deleted = try {
            maintenance.deleteOldArticles(now = now, days = 10, includeUnread = false)
        } finally {
            raw.execSQL("DROP TRIGGER IF EXISTS trg_no_orphans_before_article_delete")
        }
        assertEquals("удалена одна прочитанная старая статья", 1, deleted)
        assertEquals("тела и FTS вычищены явно, хвостов нет", 0, db.articleDao().orphanBodyIds().size)
        assertEquals(0, db.articleDao().orphanFtsIds().size)
        assertEquals(3, repo.search("луноход").size)
    }

    @Test
    fun deleteOldOnEmptyDatabaseIsZero() = runBlocking {
        assertEquals(0, maintenance.deleteOldArticles(now = now, days = 10, includeUnread = true))
        assertEquals(0, maintenance.deleteOldArticles(now = now, days = 0, includeUnread = true))
    }

    @Test
    fun storageStatsCountsArticlesAndFeeds() = runBlocking {
        val feedId = seed()
        val stats = maintenance.storageStats()
        assertEquals(4, stats.articleCount)
        assertEquals(1, stats.feedCount)
        assertTrue("размер кэша картинок не отрицательный", stats.imageCacheBytes >= 0)
        assertTrue("размер БД не отрицательный", stats.dbBytes >= 0)
        assertEquals(4, ids(feedId).size)
    }

    @Test
    fun clearImageCacheFreesCoilDiskCache() = runBlocking {
        val dir = java.io.File(context.cacheDir, MaintenanceRepository.COIL_DISK_CACHE)
        dir.mkdirs()
        val file = java.io.File(dir, "картинка.jpg")
        file.writeBytes(ByteArray(2048))
        assertTrue(maintenance.storageStats().imageCacheBytes >= 2048)

        val freed = maintenance.clearImageCache()
        assertTrue("освобождено не меньше 2 КБ", freed >= 2048)
        assertTrue("файл кэша удалён", !file.exists())
        assertEquals(0L, maintenance.storageStats().imageCacheBytes)
    }

    @Test
    fun storageSummaryFormat() {
        val stats = StorageStats(
            dbBytes = 12_897_484, // ~12,3 МБ
            imageCacheBytes = 4_299_161, // ~4,1 МБ
            articleCount = 1234,
            feedCount = 7,
        )
        assertEquals(
            "БД 12,3 МБ · Картинки 4,1 МБ · Статей 1234 · Каналов 7",
            StorageFormat.summary(stats),
        )
        assertEquals("0 Б", StorageFormat.bytes(0))
        assertEquals("512 КБ", StorageFormat.bytes(512 * 1024))
        assertEquals("1,5 ГБ", StorageFormat.bytes(1536L * 1024 * 1024))
    }
}
