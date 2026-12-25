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
 * Сохранённые поиски (3.1, этап 6c): CRUD, порядок, применение запроса с фильтрами,
 * подсказки имени. Таблица `saved_searches` — версия схемы 2.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SavedSearchTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository
    private lateinit var saved: SavedSearchRepository

    private val now = 1_800_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FeedRepository(db)
        saved = SavedSearchRepository(db)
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
                    item("s-1", "Луноход вчера", now - 2 * day),
                    item("s-2", "Луноход давно", now - 60 * day),
                ),
            ),
            etag = null, lastModified = null, now = now,
        )
        val cards = repo.journal(false, false, feedId, null, 50, ignoreQuota = true).first()
        repo.setStarred(cards.first { it.title == "Луноход вчера" }.id, true)
        return feedId
    }

    @Test
    fun saveListRenameDelete() = runBlocking {
        val first = saved.save("Луноход", SearchQuery("луноход"))
        val second = saved.save(
            "Звёзды за неделю",
            SearchQuery(text = "", feedId = null, folderId = null, starredOnly = true, periodDays = 7),
        )
        assertTrue(first > 0)
        assertTrue(second > first)
        assertEquals(2, saved.count())

        val list = saved.list()
        assertEquals("порядок — как сохраняли", listOf("Луноход", "Звёзды за неделю"), list.map { it.name })
        assertEquals(listOf(0, 1), list.map { it.position })
        assertEquals(
            "фильтры сохраняются все",
            SearchQuery(starredOnly = true, periodDays = 7),
            list[1].query,
        )
        assertEquals("текст запроса сохраняется", "луноход", list[0].query.text)

        assertTrue(saved.rename(second, "  Звёзды 7 дней  "))
        val renamed = saved.byId(second)
        assertNotNull(renamed)
        assertEquals("Звёзды 7 дней", renamed!!.name)
        assertEquals("переименование не сбрасывает фильтры", 7, renamed.query.periodDays)
        assertEquals("позиция сохраняется", 1, renamed.position)

        assertFalse("пустое имя не принимается", saved.rename(second, "   "))
        assertFalse("неизвестный id", saved.rename(9999, "Что-то"))
        assertNull(saved.byId(9999))

        assertTrue(saved.delete(first))
        assertFalse("второй раз удалить нечего", saved.delete(first))
        assertEquals(listOf("Звёзды 7 дней"), saved.list().map { it.name })
        assertEquals(1, saved.count())
    }

    @Test
    fun nameIsSuggestedFromQueryOrFilters() = runBlocking {
        assertEquals("луноход", SavedSearchNaming.suggest(SearchQuery("  луноход  ")))
        assertEquals("Звёзды · 7 дней", SavedSearchNaming.suggest(SearchQuery(starredOnly = true, periodDays = 7)))
        assertEquals("канал · папка", SavedSearchNaming.suggest(SearchQuery(feedId = 1, folderId = 2)))
        assertEquals("Поиск", SavedSearchNaming.suggest(SearchQuery()))
        assertEquals("имя обрезается", SavedSearchNaming.MAX_NAME, SavedSearchNaming.suggest(SearchQuery("я".repeat(200))).length)
        assertEquals("подсказка, если имя пустое", "луноход", SavedSearchNaming.clean("  ", SearchQuery("луноход")))
    }

    @Test
    fun applyingSavedSearchReturnsSameResultsAsLiveSearch() = runBlocking {
        val feedId = seed()
        val query = SearchQuery(text = "луноход", feedId = feedId, starredOnly = true, periodDays = 7)
        val id = saved.save("Звёздный луноход", query)

        val stored = saved.list().first { it.id == id }
        val applied = saved.apply(stored)
        assertEquals(query, applied)

        val expected = repo.search(query, 100, now).map { it.title }
        val actual = repo.search(applied, 100, now).map { it.title }
        assertEquals("применённый поиск даёт ту же выдачу", expected, actual)
        assertEquals(listOf("Луноход вчера"), actual)

        val flow = saved.saved.first()
        assertEquals("поток отдаёт сохранённые поиски", listOf("Звёздный луноход"), flow.map { it.name })
    }

    @Test
    fun filtersSurviveRoundTripThroughDatabase() = runBlocking {
        val id = saved.save(
            "Всё сразу",
            SearchQuery(text = "марс", feedId = 3, folderId = 4, starredOnly = true, periodDays = 365),
        )
        val row = saved.byId(id)!!
        assertEquals(SearchQuery("марс", 3, 4, starredOnly = true, periodDays = 365), row.query)
    }
}
