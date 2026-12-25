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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Поиск с фильтрами (3.1, этап 6c): канал, папка, звёзды, период и их комбинации.
 * Часть проверок — чистая (SQL/подписи), часть — на настоящей базе Room в Robolectric.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SearchFilterTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000
    private val hour = 60L * 60 * 1000

    private var techFolder = 0L
    private var newsFolder = 0L
    private var feedA = 0L
    private var feedB = 0L
    private var feedC = 0L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FeedRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun item(guid: String, title: String, at: Long, author: String? = null) = ParsedItem(
        guid = guid,
        title = title,
        url = "https://example.org/$guid",
        author = author,
        publishedAt = at,
        summary = "Кратко: $title",
        contentHtml = null,
        imageUrl = null,
    )

    /**
     * Две папки, три канала, пять статей:
     * - feedA (папка «Технологии»): «Луноход вчера» (2 дня), «Луноход и Марс» (40 дней);
     * - feedB (папка «Технологии»): «Луноход сегодня» (1 час, звезда);
     * - feedC (папка «Новости»): «Новости про луноход» (10 дней, звезда).
     */
    private suspend fun seed() {
        techFolder = repo.addFolder("Технологии")
        newsFolder = repo.addFolder("Новости")
        feedA = repo.addFeed("https://a.example/rss", "Канал А")
        feedB = repo.addFeed("https://b.example/rss", "Канал Б")
        feedC = repo.addFeed("https://c.example/rss", "Канал В")
        repo.moveFeed(feedA, techFolder)
        repo.moveFeed(feedB, techFolder)
        repo.moveFeed(feedC, newsFolder)

        repo.saveParsedFeed(
            feedA,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал А",
                siteUrl = null,
                items = listOf(
                    item("a-1", "Луноход вчера", now - 2 * day, "Иван"),
                    item("a-2", "Луноход и Марс", now - 40 * day),
                ),
            ),
            etag = null, lastModified = null, now = now,
        )
        repo.saveParsedFeed(
            feedB,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал Б",
                siteUrl = null,
                items = listOf(item("b-1", "Луноход сегодня", now - hour)),
            ),
            etag = null, lastModified = null, now = now,
        )
        repo.saveParsedFeed(
            feedC,
            ParsedFeed(
                format = FeedFormat.RSS2,
                title = "Канал В",
                siteUrl = null,
                items = listOf(item("c-1", "Новости про луноход", now - 10 * day)),
            ),
            etag = null, lastModified = null, now = now,
        )

        val cards = repo.journal(false, false, null, null, 50, ignoreQuota = true).first()
        repo.setStarred(cards.first { it.title == "Луноход сегодня" }.id, true)
        repo.setStarred(cards.first { it.title == "Новости про луноход" }.id, true)
    }

    private suspend fun titles(q: SearchQuery): List<String> =
        repo.search(q, 100, now).map { it.title ?: "" }

    // --- чистая часть: SQL и подписи ---

    @Test
    fun sqlKeepsFtsMatchAndAddsFilters() {
        val q = SearchQuery("луноход", feedId = 7, folderId = 3, starredOnly = true, periodDays = 7)
        val st = SearchSql.build(q, now, 50)!!
        assertTrue("FTS-запрос сохраняется", st.sql.contains("articles_fts MATCH ?"))
        assertTrue(st.sql.contains("a.feed_id = ?"))
        assertTrue(st.sql.contains("f.folder_id = ?"))
        assertTrue(st.sql.contains("a.is_starred = 1"))
        assertTrue(st.sql.contains("a.published_at >= ?"))
        assertTrue("свежие сверху", st.sql.contains("ORDER BY a.published_at DESC"))
        assertTrue(st.sql.contains("LIMIT ?"))
        assertEquals("match, feedId, folderId, since, limit", 5, st.args.size)
        assertEquals("луноход*", st.args[0])
        assertEquals(7L, st.args[1])
        assertEquals(3L, st.args[2])
        assertEquals(now - 7 * day, st.args[3])
        assertEquals(50, st.args[4])
    }

    @Test
    fun sqlWithoutFiltersHasOnlyMatchAndLimit() {
        val st = SearchSql.build(SearchQuery("марс"), now, 20)!!
        assertFalse(st.sql.contains("a.feed_id = ?"))
        assertFalse(st.sql.contains("a.is_starred = 1"))
        assertEquals(listOf<Any>("марс*", 20), st.args)
    }

    @Test
    fun emptyQueryWithoutFiltersGivesNoSql() {
        assertNull(SearchSql.build(SearchQuery(), now, 50))
        assertNull(SearchSql.build(SearchQuery(text = "   "), now, 50))
        assertNotNull("фильтры без слов — это тоже поиск", SearchSql.build(SearchQuery(starredOnly = true), now, 50))
    }

    @Test
    fun periodSinceIsComputedFromDays() {
        assertEquals(0L, SearchSql.sinceMillis(SearchPeriod.ANY, now))
        assertEquals(now - 7 * day, SearchSql.sinceMillis(7, now))
        assertEquals(now - 365 * day, SearchSql.sinceMillis(365, now))
        val today = SearchSql.sinceMillis(SearchPeriod.TODAY, now)
        assertTrue("сегодня — это начало суток, а не «сутки назад»", today > now - day)
        assertTrue(today <= now)
    }

    @Test
    fun filterLabelsAreHumanReadable() {
        assertEquals("", SearchFilterSummary.describe(SearchQuery()))
        assertEquals(
            "Канал: Канал А · Только звёзды · Период: 7 дней",
            SearchFilterSummary.describe(
                SearchQuery(feedId = 1, starredOnly = true, periodDays = 7),
                feedName = "Канал А",
            ),
        )
        assertEquals("Папка: выбранная", SearchFilterSummary.describe(SearchQuery(folderId = 2)))
        assertEquals(3, SearchQuery(feedId = 1, folderId = 2, starredOnly = true).filterCount)
        assertEquals(0, SearchQuery(text = "слова").filterCount)
    }

    @Test
    fun periodOptionsCoverTheSpec() {
        assertEquals(
            listOf(0, 1, 7, 30, 365),
            SearchPeriod.options.map { it.first },
        )
        assertEquals("Год", SearchPeriod.label(365))
        assertEquals("Любой", SearchPeriod.label(0))
        assertEquals("незнакомый период → любой", SearchPeriod.ANY, SearchPeriod.normalize(42))
    }

    // --- поведение на базе ---

    @Test
    fun filterByFeed() = runBlocking {
        seed()
        assertEquals(listOf("Луноход вчера", "Луноход и Марс"), titles(SearchQuery("луноход", feedId = feedA)))
        assertEquals(listOf("Луноход сегодня"), titles(SearchQuery("луноход", feedId = feedB)))
    }

    @Test
    fun filterByFolder() = runBlocking {
        seed()
        assertEquals(
            listOf("Луноход сегодня", "Луноход вчера", "Луноход и Марс"),
            titles(SearchQuery("луноход", folderId = techFolder)),
        )
        assertEquals(listOf("Новости про луноход"), titles(SearchQuery("луноход", folderId = newsFolder)))
    }

    @Test
    fun filterByStarred() = runBlocking {
        seed()
        assertEquals(listOf("Луноход сегодня", "Новости про луноход"), titles(SearchQuery("луноход", starredOnly = true)))
    }

    @Test
    fun filterByPeriod() = runBlocking {
        seed()
        assertEquals(
            "за 7 дней — вчерашняя и сегодняшняя",
            listOf("Луноход сегодня", "Луноход вчера"),
            titles(SearchQuery("луноход", periodDays = 7)),
        )
        assertEquals(3, titles(SearchQuery("луноход", periodDays = 30)).size)
        assertEquals(listOf("Луноход сегодня"), titles(SearchQuery("луноход", periodDays = SearchPeriod.TODAY)))
        assertEquals(4, titles(SearchQuery("луноход", periodDays = 365)).size)
        assertEquals(4, titles(SearchQuery("луноход")).size)
    }

    @Test
    fun combinedFilters() = runBlocking {
        seed()
        assertEquals(
            "папка + звёзды + 7 дней",
            listOf("Луноход сегодня"),
            titles(SearchQuery("луноход", folderId = techFolder, starredOnly = true, periodDays = 7)),
        )
        assertEquals(
            "канал + звёзды: в канале А звёзд нет",
            emptyList<String>(),
            titles(SearchQuery("луноход", feedId = feedA, starredOnly = true)),
        )
        assertEquals(
            "канал + папка не из него — пусто",
            emptyList<String>(),
            titles(SearchQuery("луноход", feedId = feedA, folderId = newsFolder)),
        )
    }

    @Test
    fun emptyResult() = runBlocking {
        seed()
        assertEquals(emptyList<String>(), titles(SearchQuery("луноход", feedId = feedC, periodDays = 7)))
        assertEquals(emptyList<String>(), titles(SearchQuery("зыбучий песец")))
        assertEquals(emptyList<String>(), titles(SearchQuery()))
    }

    @Test
    fun filtersWorkWithoutWords() = runBlocking {
        seed()
        assertEquals(
            "только звёзды, без слов",
            listOf("Луноход сегодня", "Новости про луноход"),
            titles(SearchQuery(starredOnly = true)),
        )
        assertEquals(
            "звёзды за 7 дней",
            listOf("Луноход сегодня"),
            titles(SearchQuery(starredOnly = true, periodDays = 7)),
        )
        assertEquals(
            "вся папка «Новости» без слов",
            listOf("Новости про луноход"),
            titles(SearchQuery(folderId = newsFolder)),
        )
    }

    @Test
    fun ftsQueryStillApplies() = runBlocking {
        seed()
        assertEquals(listOf("Луноход и Марс"), titles(SearchQuery("марс")))
        assertEquals(emptyList<String>(), titles(SearchQuery("марс", feedId = feedB)))
    }
}
