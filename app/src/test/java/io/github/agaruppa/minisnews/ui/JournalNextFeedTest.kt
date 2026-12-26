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
import io.github.agaruppa.minisnews.parse.FeedParser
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
}
