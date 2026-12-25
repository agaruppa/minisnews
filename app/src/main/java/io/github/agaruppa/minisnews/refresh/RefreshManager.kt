package io.github.agaruppa.minisnews.refresh

import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.net.FeedFetcher
import io.github.agaruppa.minisnews.parse.FeedParser
import io.github.agaruppa.minisnews.parse.FeedParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Прогресс обновления для UI. */
data class RefreshState(
    val running: Boolean = false,
    val total: Int = 0,
    val done: Int = 0,
    val newArticles: Int = 0,
    val notModified: Int = 0,
    val failures: Int = 0,
    val currentFeed: String? = null,
)

/**
 * Обновление каналов (4.1, 6.3): все каналы параллельно (пул 8), разбор — Dispatchers.Default,
 * запись — одна транзакция на канал. Статьи сохраняются по мере прихода канала, поэтому UI
 * видит их через Flow сразу, не дожидаясь конца обновления.
 */
class RefreshManager(
    private val repository: FeedRepository,
    private val fetcher: FeedFetcher,
    private val parser: FeedParser,
    private val parallelism: Int = 8,
) {
    private val _state = MutableStateFlow(RefreshState())
    val state: StateFlow<RefreshState> = _state.asStateFlow()

    private val mutex = Mutex()

    /** Обновляет все каналы; повторный вызов во время работы возвращает текущее состояние. */
    suspend fun refreshAll(): RefreshState {
        if (!mutex.tryLock()) return _state.value
        try {
            val feeds = repository.feedList()
            _state.value = RefreshState(running = true, total = feeds.size)
            val semaphore = Semaphore(parallelism)
            coroutineScope {
                feeds.map { feed ->
                    async(Dispatchers.IO) { semaphore.withPermit { refreshFeed(feed) } }
                }.awaitAll()
            }
            _state.update { it.copy(running = false, currentFeed = null) }
            return _state.value
        } finally {
            _state.update { it.copy(running = false, currentFeed = null) }
            mutex.unlock()
        }
    }

    /** Обновляет один канал (по id). */
    suspend fun refreshFeed(feedId: Long): Boolean {
        val feed = repository.feed(feedId) ?: return false
        _state.value = RefreshState(running = true, total = 1)
        refreshFeed(feed)
        _state.update { it.copy(running = false, currentFeed = null) }
        return _state.value.failures == 0
    }

    private suspend fun refreshFeed(feed: FeedEntity) {
        _state.update { it.copy(currentFeed = feed.title ?: feed.url) }
        val result = withContext(Dispatchers.IO) {
            fetcher.fetch(feed.url, feed.etag, feed.lastModified)
        }
        when (result) {
            is FeedFetcher.FetchResult.Failure -> {
                repository.markError(feed.id, result.message)
                _state.update { it.copy(done = it.done + 1, failures = it.failures + 1) }
            }

            is FeedFetcher.FetchResult.NotModified -> {
                repository.markNotModified(feed.id, result.etag, result.lastModified, System.currentTimeMillis())
                _state.update { it.copy(done = it.done + 1, notModified = it.notModified + 1) }
            }

            is FeedFetcher.FetchResult.Body -> {
                try {
                    val parsed = withContext(Dispatchers.Default) {
                        parser.parse(result.bytes, result.charset, result.finalUrl)
                    }
                    val added = repository.saveParsedFeed(
                        feedId = feed.id,
                        parsed = parsed,
                        etag = result.etag,
                        lastModified = result.lastModified,
                    )
                    _state.update { it.copy(done = it.done + 1, newArticles = it.newArticles + added) }
                } catch (e: FeedParseException) {
                    repository.markError(feed.id, e.message ?: "Разбор не удался")
                    _state.update { it.copy(done = it.done + 1, failures = it.failures + 1) }
                } catch (e: Exception) {
                    repository.markError(feed.id, e.message ?: e.javaClass.simpleName)
                    _state.update { it.copy(done = it.done + 1, failures = it.failures + 1) }
                }
            }
        }
    }
}
