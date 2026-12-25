package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.net.FeedDiscovery
import io.github.agaruppa.minisnews.refresh.RefreshState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Состояние экрана «Подписки» (этап 1: без ViewModel и навигации). */
class SubscriptionsState(private val app: App) {

    val feeds: StateFlow<List<FeedEntity>> = app.feedRepository.feeds
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val refresh: StateFlow<RefreshState> = app.refreshManager.state

    private val _adding = MutableStateFlow(false)
    val adding: StateFlow<Boolean> = _adding.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun refreshAll() {
        app.appScope.launch { app.refreshManager.refreshAll() }
    }

    fun clearMessage() {
        _message.value = null
    }

    /**
     * Добавить канал: адрес → автопоиск ленты (если это сайт) → запись в БД → первая загрузка.
     */
    fun addFeed(input: String) {
        if (_adding.value) return
        app.appScope.launch {
            _adding.value = true
            try {
                val normalized = FeedDiscovery.normalize(input)
                if (normalized == null) {
                    _message.value = "Не похоже на адрес: $input"
                    return@launch
                }
                val feedUrl = withContext(Dispatchers.IO) {
                    app.discovery.discover(normalized) ?: normalized
                }
                val id = app.feedRepository.addFeed(feedUrl)
                if (id <= 0) {
                    _message.value = "Такой канал уже есть"
                    return@launch
                }
                app.refreshManager.refreshFeed(id)
                val saved = app.feedRepository.feed(id)
                if (saved?.error != null) _message.value = saved.error
            } catch (e: Exception) {
                _message.value = e.message ?: e.javaClass.simpleName
            } finally {
                _adding.value = false
            }
        }
    }

    fun deleteFeed(feed: FeedEntity) {
        app.appScope.launch { app.feedRepository.deleteFeed(feed.id) }
    }
}
