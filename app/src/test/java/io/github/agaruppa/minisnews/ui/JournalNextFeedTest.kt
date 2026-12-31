package io.github.agaruppa.minisnews.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.ai.AiClient
import io.github.agaruppa.minisnews.data.DataTranslationTarget
import io.github.agaruppa.minisnews.ai.TranslationEngine
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.SettingsRepository
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.net.FeedFetcher
import io.github.agaruppa.minisnews.parse.FeedFormat
import io.github.agaruppa.minisnews.parse.FeedParser
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
import io.github.agaruppa.minisnews.refresh.RefreshManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * «Следующий канал» свайпом по списку (этап 6a): пустой список — false,
 * иначе переход по кругу в порядке подписок.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JournalNextFeedTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository
    private lateinit var settings: SettingsRepository
    private lateinit var scope: CoroutineScope
    private lateinit var state: JournalState

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FeedRepository(db)
        settings = SettingsRepository(context)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val http = OkHttpClient()
        val refreshManager = RefreshManager(repo, FeedFetcher(http), FeedParser())
        val engine = TranslationEngine(DataTranslationTarget(repo, settings), AiClient(http), scope)
        state = JournalState(repo, settings, refreshManager, engine, scope)
    }

    @After
    fun tearDown() {
        scope.cancel()
        db.close()
    }

    /** Дождаться, пока список каналов доедет до UI-состояния (WhileSubscribed стартует при подписке). */
    private suspend fun awaitFeeds(expected: Int) {
        val collector = scope.launch { state.feeds.collect { } }
        try {
            withTimeout(10_000) {
                while (state.feeds.value.size != expected) delay(20)
            }
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun emptyFeedListReturnsFalse() = runBlocking {
        assertFalse("каналов нет — жест ничего не делает", state.selectNextFeed())
    }

    @Test
    fun selectNextFeedCyclesThroughFeeds() = runBlocking {
        val first = repo.addFeed("https://example.org/a", "A")
        val second = repo.addFeed("https://example.org/b", "B")
        val third = repo.addFeed("https://example.org/c", "C")
        awaitFeeds(3)

        // ни один канал не выбран — берётся первый в списке
        assertTrue(state.selectNextFeed())
        assertEquals(first, state.query.value.feedId)

        assertTrue(state.selectNextFeed())
        assertEquals(second, state.query.value.feedId)

        assertTrue(state.selectNextFeed())
        assertEquals(third, state.query.value.feedId)

        // после последнего — снова первый (по кругу)
        assertTrue(state.selectNextFeed())
        assertEquals(first, state.query.value.feedId)
    }

    @Test
    fun selectNextFeedFromUnknownSelectionGoesToFirst() = runBlocking {
        val first = repo.addFeed("https://example.org/a", "A")
        repo.addFeed("https://example.org/b", "B")
        awaitFeeds(2)

        state.selectFeed(424_242L)
        assertTrue(state.selectNextFeed())
        assertEquals(first, state.query.value.feedId)
    }

    @Test
    fun loadedIsFalseBeforeFirstDbSnapshotAndTrueAfter() = runBlocking {
        assertFalse("до подписки на БД loaded должен быть false", state.loaded.value)
        val c1 = scope.launch { state.articles.collect { } }
        val c2 = scope.launch { state.feeds.collect { } }
        val c3 = scope.launch { state.loaded.collect { } }
        try {
            withTimeout(10_000) {
                while (!state.loaded.value) delay(20)
            }
            assertTrue(state.loaded.value)
        } finally {
            c1.cancel()
            c2.cancel()
            c3.cancel()
        }
    }

    @Test
    fun openedArticleStaysInUnreadListUntilSessionCleared() = runBlocking {
        val feedId = repo.addFeed("https://example.org/news", "News")
        repo.saveParsedFeed(
            feedId = feedId,
            parsed = ParsedFeed(
                format = FeedFormat.RSS2,
                title = "News",
                siteUrl = "https://example.org",
                items = listOf(
                    ParsedItem(guid = "g1", url = "https://example.org/1", title = "One", author = null, publishedAt = 3_000L, summary = null, contentHtml = null, imageUrl = null),
                    ParsedItem(guid = "g2", url = "https://example.org/2", title = "Two", author = null, publishedAt = 2_000L, summary = null, contentHtml = null, imageUrl = null),
                    ParsedItem(guid = "g3", url = "https://example.org/3", title = "Three", author = null, publishedAt = 1_000L, summary = null, contentHtml = null, imageUrl = null),
                ),
            ),
            etag = null,
            lastModified = null,
        )
        val c1 = scope.launch { state.articles.collect { } }
        val c2 = scope.launch { state.unreadTotal.collect { } }
        try {
            state.setFilter(JournalFilter.UNREAD)
            withTimeout(10_000) {
                while (state.articles.value.size != 3 || state.unreadTotal.value != 3) delay(20)
            }
            val cards = state.articles.value
            val first = cards[0]
            val second = cards[1]
            val third = cards[2]

            // Открываем статью (как при тапе в ленте + ReaderState.load -> repo.setRead):
            // статья отмечается прочитанной в БД, счётчик падает до 2, но статья НЕ исчезает из списка.
            state.onArticleOpened(first.id)
            repo.setRead(first.id, true)
            withTimeout(10_000) {
                while (state.unreadTotal.value != 2 || !state.articles.value.first { it.id == first.id }.isRead) {
                    delay(20)
                }
            }
            assertEquals(listOf(first.id, second.id, third.id), state.articles.value.map { it.id })
            assertTrue("первая статья отмечена прочитанной на месте", state.articles.value[0].isRead)
            assertFalse(state.articles.value[1].isRead)

            // Явная очистка сессии (повторный тап «Непрочитанные» / обновление) скрывает прочитанные.
            state.clearSessionRead()
            withTimeout(10_000) {
                while (state.articles.value.size != 2) delay(20)
            }
            assertEquals(listOf(second.id, third.id), state.articles.value.map { it.id })
        } finally {
            c1.cancel()
            c2.cancel()
        }
    }

    @Test
    fun scrolledReadWritesImmediatelyRetainsInPlaceAndRespectsManualUnread() = runBlocking {
        val feedId = repo.addFeed("https://example.org/news2", "News2")
        repo.saveParsedFeed(
            feedId = feedId,
            parsed = ParsedFeed(
                format = FeedFormat.RSS2,
                title = "News2",
                siteUrl = "https://example.org",
                items = listOf(
                    ParsedItem(guid = "g1", url = "https://example.org/1", title = "One", author = null, publishedAt = 3_000L, summary = null, contentHtml = null, imageUrl = null),
                    ParsedItem(guid = "g2", url = "https://example.org/2", title = "Two", author = null, publishedAt = 2_000L, summary = null, contentHtml = null, imageUrl = null),
                    ParsedItem(guid = "g3", url = "https://example.org/3", title = "Three", author = null, publishedAt = 1_000L, summary = null, contentHtml = null, imageUrl = null),
                ),
            ),
            etag = null,
            lastModified = null,
        )
        val c1 = scope.launch { state.articles.collect { } }
        val c2 = scope.launch { state.unreadTotal.collect { } }
        try {
            state.setFilter(JournalFilter.UNREAD)
            withTimeout(10_000) {
                while (state.articles.value.size != 3 || state.unreadTotal.value != 3) delay(20)
            }
            val cards = state.articles.value
            val first = cards[0]
            val second = cards[1]
            val third = cards[2]

            // Прокрутили первые две статьи: запись в SQLite идёт сразу, счётчик падает до 1,
            // но список не прыгает и сохраняет все 3 элемента на местах.
            state.markScrolledRead(listOf(first.id, second.id))
            withTimeout(10_000) {
                while (state.unreadTotal.value != 1 || !state.articles.value[1].isRead) delay(20)
            }
            assertTrue("первая сразу в БД прочитана", repo.article(first.id)!!.isRead)
            assertTrue("вторая сразу в БД прочитана", repo.article(second.id)!!.isRead)
            assertEquals(listOf(first.id, second.id, third.id), state.articles.value.map { it.id })

            // Вручную возвращаем вторую статью в непрочитанные (долгий тап / свайп).
            state.toggleRead(state.articles.value[1])
            withTimeout(10_000) {
                while (state.unreadTotal.value != 2 || state.articles.value[1].isRead) delay(20)
            }
            assertFalse("вторая снова непрочитана в БД", repo.article(second.id)!!.isRead)
            assertTrue("вторая защищена от повторного скролла", second.id in state.manuallyUnreadIds.value)

            // Повторный проход трекера прокрутки по second + third не трогает вручную непрочитанную second.
            state.markScrolledRead(listOf(second.id, third.id))
            withTimeout(10_000) {
                while (state.unreadTotal.value != 1 || !state.articles.value[2].isRead) delay(20)
            }
            assertFalse("ручной статус непрочитанной не перезаписан скроллом", repo.article(second.id)!!.isRead)
            assertTrue("третья отмечена прочитанной", repo.article(third.id)!!.isRead)
        } finally {
            c1.cancel()
            c2.cancel()
        }
    }

    @Test
    fun markAllReadWithUndoRestoresExactUnreadSet() = runBlocking {
        val feedId = repo.addFeed("https://example.org/news3", "News3")
        repo.saveParsedFeed(
            feedId = feedId,
            parsed = ParsedFeed(
                format = FeedFormat.RSS2,
                title = "News3",
                siteUrl = "https://example.org",
                items = listOf(
                    ParsedItem(guid = "g1", url = "https://example.org/1", title = "One", author = null, publishedAt = 3_000L, summary = null, contentHtml = null, imageUrl = null),
                    ParsedItem(guid = "g2", url = "https://example.org/2", title = "Two", author = null, publishedAt = 2_000L, summary = null, contentHtml = null, imageUrl = null),
                    ParsedItem(guid = "g3", url = "https://example.org/3", title = "Three", author = null, publishedAt = 1_000L, summary = null, contentHtml = null, imageUrl = null),
                ),
            ),
            etag = null,
            lastModified = null,
        )
        val c1 = scope.launch { state.articles.collect { } }
        val c2 = scope.launch { state.unreadTotal.collect { } }
        try {
            state.setFilter(JournalFilter.ALL)
            withTimeout(10_000) {
                while (state.articles.value.size != 3) delay(20)
            }
            val first = state.articles.value[0]
            val second = state.articles.value[1]
            val third = state.articles.value[2]

            // Первую пометили прочитанной заранее — Undo не должен её трогать.
            repo.setRead(first.id, true)
            withTimeout(10_000) {
                while (state.unreadTotal.value != 2) delay(20)
            }

            var markedIds: List<Long>? = null
            state.markAllRead { markedIds = it }
            withTimeout(10_000) {
                while (markedIds == null || state.unreadTotal.value != 0) delay(20)
            }
            val marked = markedIds!!
            assertEquals(setOf(second.id, third.id), marked.toSet())

            state.undoMarkAllRead(marked)
            withTimeout(10_000) {
                while (state.unreadTotal.value != 2) delay(20)
            }
            assertTrue("ранее прочитанная осталась прочитанной", repo.article(first.id)!!.isRead)
            assertFalse("вторая восстановлена", repo.article(second.id)!!.isRead)
            assertFalse("третья восстановлена", repo.article(third.id)!!.isRead)
        } finally {
            c1.cancel()
            c2.cancel()
        }
    }
}
