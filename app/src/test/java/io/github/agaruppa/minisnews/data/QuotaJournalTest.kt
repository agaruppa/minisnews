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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Суточная квота канала (4.2): не больше N статей в день на канал по рангу (свежие первыми),
 * звёзды не считаются и не скрываются, `daily_quota = 0` — без ограничения.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuotaJournalTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository

    private val day = 20261225
    private val base: Long = LocalDate.of(2026, 12, 25)
        .atTime(12, 0)
        .atZone(ZoneId.systemDefault())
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

    /** Канал А — 5 статей за один день, канал Б — 2 статьи (квота не задана). */
    private suspend fun seed(): Pair<Long, Long> {
        val a = repo.addFeed("https://a.example/rss", "Канал А")
        val b = repo.addFeed("https://b.example/rss", "Канал Б")
        repo.saveParsedFeed(
            a,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал А",
                siteUrl = null,
                items = listOf(
                    item("a-1", "А первая", base + 5_000),
                    item("a-2", "А вторая", base + 4_000),
                    item("a-3", "А третья", base + 3_000),
                    item("a-4", "А четвёртая", base + 2_000),
                    item("a-5", "А пятая", base + 1_000),
                ),
            ),
            etag = null, lastModified = null, now = 1_700_000_000_000L,
        )
        repo.saveParsedFeed(
            b,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал Б",
                siteUrl = null,
                items = listOf(
                    item("b-1", "Б первая", base + 2_500),
                    item("b-2", "Б вторая", base + 1_500),
                ),
            ),
            etag = null, lastModified = null, now = 1_700_000_000_000L,
        )
        return a to b
    }

    @Test
    fun withoutQuotaEverythingIsVisible() = runBlocking {
        seed()
        val all = repo.journal(false, false, null, null, 300).first()
        assertEquals(7, all.size)
    }

    @Test
    fun quotaHidesOlderArticlesOfTheDayByRank() = runBlocking {
        val (a, _) = seed()
        repo.setDailyQuota(a, 2)

        val visible = repo.journal(false, false, null, null, 300).first()
        val titles = visible.map { it.title }
        assertEquals(4, visible.size) // 2 из А + 2 из Б
        assertTrue(titles.contains("А первая"))
        assertTrue(titles.contains("А вторая"))
        assertFalse("третья статья канала А скрыта квотой", titles.contains("А третья"))
        assertFalse(titles.contains("А четвёртая"))
        assertFalse(titles.contains("А пятая"))
        assertTrue("канал без квоты не тронут", titles.contains("Б первая"))

        // счётчики квоты для UI подписок
        assertEquals(5, repo.countForFeedDay(a, day))
        assertEquals(3, repo.countOverQuota(a, day, 2))

        // обход квоты
        val ignored = repo.journal(false, false, null, null, 300, ignoreQuota = true).first()
        assertEquals(7, ignored.size)
    }

    @Test
    fun starredArticleNeverHiddenAndDoesNotEatQuota() = runBlocking {
        val (a, _) = seed()
        repo.setDailyQuota(a, 2)
        val oldest = repo.journal(false, false, a, null, 300, ignoreQuota = true).first()
            .first { it.title == "А пятая" }
        repo.setStarred(oldest.id, true)

        val titles = repo.journal(false, false, null, null, 300).first().map { it.title }
        // 2 свежие + звезда, и звезда не заняла место в квоте
        assertTrue(titles.contains("А первая"))
        assertTrue(titles.contains("А вторая"))
        assertTrue("звезда не скрывается", titles.contains("А пятая"))
        assertFalse(titles.contains("А третья"))
        assertEquals(3, titles.count { it!!.startsWith("А ") })

        // в «звёздах» квота тоже не мешает
        val starred = repo.journal(false, true, null, null, 300).first()
        assertEquals(1, starred.size)
        assertEquals("А пятая", starred.first().title)
    }

    @Test
    fun quotaZeroMeansUnlimited() = runBlocking {
        val (a, _) = seed()
        repo.setDailyQuota(a, 3)
        assertEquals(3, repo.journal(false, false, a, null, 300).first().size)
        repo.setDailyQuota(a, 0)
        assertEquals(5, repo.journal(false, false, a, null, 300).first().size)
    }

    @Test
    fun quotaDoesNotAffectOtherDays() = runBlocking {
        val (a, _) = seed()
        repo.setDailyQuota(a, 2)
        // добавляем статьи прошлого дня — квота вчерашнего дня своя
        repo.saveParsedFeed(
            a,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал А",
                siteUrl = null,
                items = listOf(
                    item("a-old-1", "А вчерашняя первая", base - 24 * 3600_000 + 5_000),
                    item("a-old-2", "А вчерашняя вторая", base - 24 * 3600_000 + 4_000),
                    item("a-old-3", "А вчерашняя третья", base - 24 * 3600_000 + 3_000),
                ),
            ),
            etag = null, lastModified = null, now = 1_700_000_000_000L,
        )
        val titles = repo.journal(false, false, a, null, 300).first().map { it.title }
        assertEquals(2, titles.count { it!!.startsWith("А вчерашняя") })
        assertEquals(2, titles.count { it!!.startsWith("А ") && !it.startsWith("А вчерашняя") })
    }

    @Test
    fun countOverQuotaRanksLikeJournalAndZeroQuotaGivesZero() = runBlocking {
        // Замечание приёмки этапа 3: ранжирование как в журнале (звёзды вне квоты),
        // при quota=0 — 0, а не число всех статей.
        val (a, _) = seed()
        repo.setDailyQuota(a, 2)
        val starred = repo.journal(false, false, a, null, 300, ignoreQuota = true).first()
            .first { it.title == "А пятая" }
        repo.setStarred(starred.id, true)

        assertEquals("quota=0 — без ограничения, за квотой 0", 0, repo.countOverQuota(a, day, 0))
        assertEquals("за квотой 2: две свежие заняли места, звезда не в счёт", 2, repo.countOverQuota(a, day, 2))
    }
}
