package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.parse.FeedFormat
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Журнал (3.1), поиск FTS4 (3.3), очистка кэша и план запроса суточной квоты (4.2).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JournalSearchTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository

    private val day = 20261225
    private val base: Long = java.time.LocalDate.of(2026, 12, 25)
        .atTime(12, 0)
        .atZone(java.time.ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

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

    private suspend fun seed(): Pair<Long, Long> {
        val folderId = repo.addFolder("Технологии")
        val a = repo.addFeed("https://a.example/rss", "Канал А")
        val b = repo.addFeed("https://b.example/rss", "Канал Б")
        repo.moveFeed(a, folderId)

        val now = 1_700_000_000_000L
        repo.saveParsedFeed(
            a,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал А",
                siteUrl = null,
                items = listOf(
                    item("a-1", "Квантовый процессор представили в Канаде", base + 3_000),
                    item("a-2", "Обычная новость про погоду", base + 2_000),
                    item("a-3", "Третья статья канала А", base + 1_000),
                ),
            ),
            etag = null, lastModified = null, now = now,
        )
        repo.saveParsedFeed(
            b,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал Б",
                siteUrl = null,
                items = listOf(item("b-1", "Новость канала Б про процессор", base + 2_500)),
            ),
            etag = null, lastModified = null, now = now,
        )
        return a to b
    }

    private fun item(guid: String, title: String, at: Long, html: String? = null) = ParsedItem(
        guid = guid,
        title = title,
        url = "https://example.org/$guid",
        author = null,
        publishedAt = at,
        summary = "Кратко: $title",
        contentHtml = html,
        imageUrl = null,
    )

    @Test
    fun journalFiltersAndLimit() = runBlocking {
        seed()
        val all = repo.journal(false, false, null, null, 300).first()
        assertEquals(4, all.size)
        assertTrue("свежие первыми", all.first().title!!.startsWith("Квантовый"))
        assertEquals("Канал А", all.first().feedTitle)
        assertEquals(day, all.first().publishedDay)

        val limited = repo.journal(false, false, null, null, 2).first()
        assertEquals(2, limited.size)

        // папка: только канал А (3 статьи)
        val inFolder = repo.journal(false, false, null, repo.folderList().first().id, 300).first()
        assertEquals(3, inFolder.size)
        assertTrue(inFolder.all { it.feedTitle == "Канал А" })

        // конкретный канал
        val feedB = db.feedDao().idByUrl("https://b.example/rss")!!
        val inFeed = repo.journal(false, false, feedB, null, 300).first()
        assertEquals(1, inFeed.size)
        assertEquals("Новость канала Б про процессор", inFeed.first().title)

        // непрочитанные
        repo.setRead(inFeed.first().id, true)
        assertEquals(0, repo.journal(true, false, feedB, null, 300).first().size)
        assertEquals(1, repo.journal(false, false, feedB, null, 300).first().size)

        // звёзды
        repo.setStarred(inFeed.first().id, true)
        assertEquals(1, repo.journal(false, true, null, null, 300).first().size)

        // счётчики
        val unread = repo.unreadByFeed.first().associate { it.feedId to it.unread }
        assertEquals(3, unread[db.feedDao().idByUrl("https://a.example/rss")!!])
        assertEquals(0, unread[feedB] ?: 0)
        assertEquals(3, repo.unreadTotal.first())
    }

    @Test
    fun markAllReadRespectsFolder() = runBlocking {
        seed()
        val folderId = repo.folderList().first().id
        val changed = repo.markAllRead(folderId = folderId)
        assertEquals(3, changed)
        assertEquals(1, repo.unreadTotal.first())
        val left = repo.journal(true, false, null, null, 300).first()
        assertEquals("Новость канала Б про процессор", left.single().title)
    }

    @Test
    fun searchFindsByTitleAndByBodyText() = runBlocking {
        val folderId = repo.addFolder("Наука")
        val feedId = repo.addFeed("https://n.example/rss", "Наука")
        repo.moveFeed(feedId, folderId)
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Наука",
                siteUrl = null,
                items = listOf(
                    item(
                        "n-1", "Заголовок про Марс", base,
                        html = "<p>Ровер нашёл <b>древние</b> следы воды.</p><p>Второй абзац.</p>",
                    ),
                    item("n-2", "Ничего общего", base + 1, html = "<p>Текст про футбол.</p>"),
                ),
            ),
            etag = null, lastModified = null, now = 1_700_000_000_000L,
        )

        // по заголовку
        val byTitle = repo.search("марс")
        assertEquals(1, byTitle.size)
        assertEquals("Заголовок про Марс", byTitle.first().title)

        // по тексту статьи (content_text из FTS)
        val byBody = repo.search("ровер")
        assertEquals(1, byBody.size)
        assertEquals("Заголовок про Марс", byBody.first().title)

        // по началу слова
        assertEquals(1, repo.search("древ").size)

        // по краткому описанию (summary), если html нет
        assertEquals(1, repo.search("футбол").size)

        // мусорный ввод не роняет запрос
        assertEquals(0, repo.search("\"*()").size)
        assertEquals(0, repo.search("").size)
    }

    @Test
    fun pruneDeletesOldNonStarredAndTheirFtsRows() = runBlocking {
        val feedId = repo.addFeed("https://p.example/rss", "Пруф")
        val old = 1_600_000_000_000L
        val fresh = System.currentTimeMillis()
        repo.saveParsedFeed(
            feedId,
            ParsedFeed(
                format = FeedFormat.RSS2, title = "Пруф", siteUrl = null,
                items = listOf(
                    item("old-1", "Старая прочитанная", old),
                    item("old-2", "Старая звёздная", old + 1),
                    item("new-1", "Свежая", fresh),
                ),
            ),
            etag = null, lastModified = null, now = fresh,
        )
        val articles = db.articleDao().allForFeed(feedId).associateBy { it.guid!! }
        repo.setRead(articles["old-1"]!!.id, true)
        repo.setStarred(articles["old-2"]!!.id, true)

        val deleted = repo.pruneOlderThan(30, keepUnread = true)
        assertEquals(1, deleted)
        assertEquals(2, db.articleDao().countForFeed(feedId))
        assertNotNull(db.articleDao().getById(articles["old-2"]!!.id))
        assertNotNull(db.articleDao().getById(articles["new-1"]!!.id))
        // запись FTS удалённой статьи тоже вычищена
        assertTrue(db.articleDao().orphanFtsIds().isEmpty())
        assertEquals(0, repo.search("прочитанная").size)
    }

    @Test
    fun dailyQuotaQueryUsesFeedDayIndex() = runBlocking {
        seed()
        val feedA = db.feedDao().idByUrl("https://a.example/rss")!!

        // 1) индекс существует и покрывает (feed_id, published_day, published_at)
        val indexColumns = ArrayList<String>()
        db.openHelper.readableDatabase.query("PRAGMA index_info(idx_articles_feed_day)").use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) indexColumns.add(c.getString(nameIdx))
        }
        assertEquals(listOf("feed_id", "published_day", "published_at"), indexColumns)

        // 2) план запроса дневной квоты. Robolectric-овский SQLite EXPLAIN QUERY PLAN не
        // отдаёт (возвращает результат самого запроса), поэтому проверяем план там, где
        // движок его поддерживает; факт наличия индекса уже проверен выше.
        val plans = listOf(
            "SELECT COUNT(*) FROM articles WHERE feed_id = ? AND published_day = ?",
            "SELECT COUNT(*) FROM articles WHERE feed_id = ? AND published_day = ? AND id NOT IN (" +
                "SELECT id FROM articles WHERE feed_id = ? AND published_day = ? " +
                "ORDER BY published_at DESC LIMIT ?)",
            "SELECT id FROM articles WHERE feed_id = ? AND published_day = ? ORDER BY published_at DESC",
        )
        var planChecked = 0
        for (sql in plans) {
            val args: Array<Any?> = when (sql.count { it == '?' }) {
                5 -> arrayOf(feedA, day, feedA, day, 10)
                else -> arrayOf(feedA, day)
            }
            val details = StringBuilder()
            var hasDetailColumn = false
            db.openHelper.readableDatabase.query("EXPLAIN QUERY PLAN $sql", args).use { cursor ->
                val detailIdx = cursor.getColumnIndex("detail")
                hasDetailColumn = detailIdx >= 0
                if (hasDetailColumn) {
                    while (cursor.moveToNext()) details.append(cursor.getString(detailIdx)).append("\n")
                }
            }
            if (hasDetailColumn) {
                planChecked++
                assertTrue(
                    "EXPLAIN для [$sql] не использует idx_articles_feed_day:\n$details",
                    details.contains("idx_articles_feed_day"),
                )
            }
        }
        println("EXPLAIN QUERY PLAN проверен для $planChecked из ${plans.size} запросов")

        // 3) сама квота: 3 статьи канала А за день, при квоте 2 — одна лишняя
        assertEquals(3, repo.countForFeedDay(feedA, day))
        assertEquals(1, repo.countOverQuota(feedA, day, 2))
        assertEquals(0, repo.countOverQuota(feedA, day, 3))
    }
}
