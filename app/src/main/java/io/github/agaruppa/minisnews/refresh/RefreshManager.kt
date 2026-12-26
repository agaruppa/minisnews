package io.github.agaruppa.minisnews.refresh

import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.net.FeedFetcher
import io.github.agaruppa.minisnews.parse.FeedParseException
import io.github.agaruppa.minisnews.parse.FeedParser
import kotlinx.coroutines.CancellationException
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
import kotlinx.coroutines.sync.withLock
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
    /** Названия каналов, которые не удалось обновить в текущем проходе. */
    val failedFeeds: List<String> = emptyList(),
)

/** Итог обновления одного канала. */
private data class FeedOutcome(
    val added: Int = 0,
    val notModified: Boolean = false,
    val failed: Boolean = false,
    val failedLabel: String? = null,
)

/**
 * Обновление каналов (4.1, 6.3): все каналы параллельно (пул 8), разбор — Dispatchers.Default,
 * запись — одна транзакция на канал. Статьи сохраняются по мере прихода канала, поэтому UI
 * видит их через Flow сразу, не дожидаясь конца обновления.
 *
 * Обновление одного канала идёт под тем же mutex, что и общее: два обновления одного канала
 * одновременно не запускаются. У одиночного обновления своё состояние ([singleState]) —
 * общий прогресс [state] оно не перетирает.
 */
class RefreshManager(
    private val repository: FeedRepository,
    private val fetcher: FeedFetcher,
    private val parser: FeedParser,
    private val parallelism: Int = 8,
    /**
     * «Не больше статей из одного канала за обновление» (5.2): сколько записей ленты
     * брать за один проход; 0 — без ограничения. Провайдер, а не значение: настройка
     * читается на момент обновления.
     */
    private val feedLimit: suspend () -> Int = { 0 },
    /**
     * Автоудаление старых статей в конце прохода обновления (5.5, этап 6b): провайдер
     * сам читает настройки `auto_delete_*` и чистит; отдельного фонового воркера нет.
     * Вызывается после того, как все каналы обработаны (и после одиночного обновления).
     */
    private val afterRefresh: suspend () -> Unit = {},
) {
    private val _state = MutableStateFlow(RefreshState())
    val state: StateFlow<RefreshState> = _state.asStateFlow()

    private val _single = MutableStateFlow(RefreshState())
    val singleState: StateFlow<RefreshState> = _single.asStateFlow()

    private val mutex = Mutex()

    /** Обновляет все каналы; повторный вызов во время работы возвращает текущее состояние. */
    suspend fun refreshAll(): RefreshState = refresh(RefreshScope.All)

    /**
     * Обновляет выбранную область (3.5): все каналы, каналы папки или один канал.
     * Прогресс — в общий [state]; каналы вне области не запрашиваются вовсе.
     * Повторный вызов во время работы возвращает текущее состояние.
     */
    suspend fun refresh(scope: RefreshScope): RefreshState {
        if (!mutex.tryLock()) return _state.value
        try {
            val feeds = when (scope) {
                RefreshScope.All -> repository.feedList()
                is RefreshScope.Folder -> repository.feedList().filter { it.folderId == scope.folderId }
                is RefreshScope.Feed -> repository.feedList().filter { it.id == scope.feedId }
            }
            _state.value = RefreshState(running = true, total = feeds.size)
            val semaphore = Semaphore(parallelism)
            coroutineScope {
                feeds.map { feed ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            _state.update { it.copy(currentFeed = feed.title ?: feed.url) }
                            val outcome = fetchOne(feed)
                            _state.update {
                                it.copy(
                                    done = it.done + 1,
                                    newArticles = it.newArticles + outcome.added,
                                    notModified = it.notModified + if (outcome.notModified) 1 else 0,
                                    failures = it.failures + if (outcome.failed) 1 else 0,
                                    failedFeeds = if (outcome.failed && !outcome.failedLabel.isNullOrBlank()) {
                                        it.failedFeeds + outcome.failedLabel
                                    } else {
                                        it.failedFeeds
                                    },
                                )
                            }
                        }
                    }
                }.awaitAll()
            }
            runAfterRefresh()
            return _state.value
        } catch (e: CancellationException) {
            throw e
        } finally {
            _state.update { it.copy(running = false, currentFeed = null) }
            mutex.unlock()
        }
    }

    /** Чистка после прохода: ошибка чистки не должна ломать итог обновления. */
    private suspend fun runAfterRefresh() {
        try {
            afterRefresh()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Чистка — вспомогательный шаг: лента уже обновлена, ошибку глотаем.
        }
    }

    /**
     * Обновляет один канал (по id). Ждёт освобождения mutex, если в этот момент идёт общее
     * обновление. Прогресс пишется в [singleState], общий [state] не трогается.
     */
    suspend fun refreshFeed(feedId: Long): Boolean = mutex.withLock {
        val feed = repository.feed(feedId) ?: return@withLock false
        _single.value = RefreshState(running = true, total = 1, currentFeed = feed.title ?: feed.url)
        try {
            val outcome = fetchOne(feed)
            _single.update {
                it.copy(
                    running = false,
                    done = 1,
                    newArticles = outcome.added,
                    notModified = if (outcome.notModified) 1 else 0,
                    failures = if (outcome.failed) 1 else 0,
                    currentFeed = null,
                    failedFeeds = if (outcome.failed && !outcome.failedLabel.isNullOrBlank()) {
                        listOf(outcome.failedLabel)
                    } else {
                        emptyList()
                    },
                )
            }
            runAfterRefresh()
            !outcome.failed
        } finally {
            _single.update { it.copy(running = false, currentFeed = null) }
        }
    }

    /** Загрузка и разбор одного канала. Отмена корутины — не ошибка канала. */
    private suspend fun fetchOne(feed: FeedEntity): FeedOutcome {
        val label = feed.title?.takeIf { it.isNotBlank() }
            ?: runCatching { java.net.URI(feed.url).host?.removePrefix("www.") }.getOrNull()
            ?: feed.url
        val result = try {
            withContext(Dispatchers.IO) { fetcher.fetch(feed.url, feed.etag, feed.lastModified) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FeedFetcher.FetchResult.Failure(e.message ?: e.javaClass.simpleName)
        }
        return when (result) {
            is FeedFetcher.FetchResult.Failure -> {
                repository.markError(feed.id, result.message)
                FeedOutcome(failed = true, failedLabel = label)
            }

            is FeedFetcher.FetchResult.NotModified -> {
                repository.markNotModified(feed.id, result.etag, result.lastModified, System.currentTimeMillis())
                FeedOutcome(notModified = true)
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
                        maxItems = feedLimit(),
                    )
                    FeedOutcome(added = added)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: FeedParseException) {
                    repository.markError(feed.id, e.message ?: "Разбор не удался")
                    FeedOutcome(failed = true, failedLabel = label)
                } catch (e: Exception) {
                    repository.markError(feed.id, e.message ?: e.javaClass.simpleName)
                    FeedOutcome(failed = true, failedLabel = label)
                }
            }
        }
    }
}
