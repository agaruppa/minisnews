package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.ai.TranslateLangs
import io.github.agaruppa.minisnews.data.db.ArticleCard
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.FeedUnread
import io.github.agaruppa.minisnews.data.db.FolderEntity
import io.github.agaruppa.minisnews.refresh.RefreshScope
import io.github.agaruppa.minisnews.refresh.RefreshState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Фильтр журнала (3.1). */
enum class JournalFilter(val label: String) {
    ALL("Все"),
    UNREAD("Непрочитанные"),
    STARRED("Звёзды"),
}

/** Что и в каком объёме показано в журнале. */
data class JournalQuery(
    val filter: JournalFilter = JournalFilter.ALL,
    val folderId: Long? = null,
    val feedId: Long? = null,
    val limit: Int = JournalState.PAGE,
)

/**
 * Состояние журнала: фильтр, выбранная папка/канал, страница (LIMIT растёт при прокрутке),
 * счётчики непрочитанных, прогресс обновления, действия со статьями.
 */
class JournalState(private val app: App) {

    private val _query = MutableStateFlow(JournalQuery())
    val query: StateFlow<JournalQuery> = _query.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val articles: StateFlow<List<ArticleCard>> = _query
        .flatMapLatest { q ->
            app.feedRepository.journal(
                unreadOnly = q.filter == JournalFilter.UNREAD,
                starredOnly = q.filter == JournalFilter.STARRED,
                feedId = q.feedId,
                folderId = q.folderId,
                limit = q.limit,
            )
        }
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Показывать переведённые заголовки в списке (5.6). */
    val translateTitles: StateFlow<Boolean> = app.settings.settings
        .map { it.translateTitles }
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), true)

    /** Язык перевода из настроек — по нему сверяется кэш заголовка. */
    val translateLang: StateFlow<String> = app.settings.settings
        .map { TranslateLangs.resolve(it.translateLang) }
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), "ru")

    val feeds: StateFlow<List<FeedEntity>> = app.feedRepository.feeds
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<FolderEntity>> = app.feedRepository.folders
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val unreadByFeed: StateFlow<Map<Long, Int>> = app.feedRepository.unreadByFeed
        .map { list: List<FeedUnread> -> list.associate { it.feedId to it.unread } }
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val unreadTotal: StateFlow<Int> = app.feedRepository.unreadTotal
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), 0)

    val refresh: StateFlow<RefreshState> = app.refreshManager.state

    private var lastAutoRefresh = 0L

    /**
     * Сброс выбора фильтра: удалили канал или папку, выбранные в фильтре, — возвращаем «Все каналы».
     * Живёт только пока есть подписчик (WhileSubscribed): собирается в JournalScreen через
     * collectAsStateWithLifecycle и отменяется вместе с композицией, а не висит в app.appScope.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val selectionGuard: StateFlow<Unit> = combine(
        app.feedRepository.feeds,
        app.feedRepository.folders,
    ) { list, folders -> list to folders }
        .onEach { (list, folders) ->
            val feedId = _query.value.feedId
            if (feedId != null && list.none { it.id == feedId }) {
                _query.update { it.copy(feedId = null, limit = PAGE) }
            }
            val folderId = _query.value.folderId
            if (folderId != null && folders.none { it.id == folderId }) {
                _query.update { it.copy(folderId = null, limit = PAGE) }
            }
        }
        .map { Unit }
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), Unit)

    fun setFilter(filter: JournalFilter) = _query.update {
        it.copy(filter = filter, limit = PAGE)
    }

    fun selectFeed(feedId: Long?) = _query.update {
        it.copy(feedId = feedId, folderId = null, limit = PAGE)
    }

    fun selectFolder(folderId: Long?) = _query.update {
        it.copy(folderId = folderId, feedId = null, limit = PAGE)
    }

    /** Подгрузка старых при прокрутке (без Paging): LIMIT растёт шагами до потолка. */
    fun loadMore() {
        _query.update { q ->
            if (q.limit >= MAX_LIMIT) q
            else q.copy(limit = minOf(MAX_LIMIT, q.limit + PAGE))
        }
    }

    fun refreshAll() {
        app.appScope.launch {
            app.refreshManager.refreshAll()
            // «В фоне после обновления» (5.6): перевести свежие статьи, не блокируя экран.
            app.translationEngine.afterRefresh()
        }
    }

    /** Обновление выбранной области (3.5): всё, папка или канал. */
    fun refreshScope(scope: RefreshScope) {
        app.appScope.launch {
            app.refreshManager.refresh(scope)
            app.translationEngine.afterRefresh()
        }
    }

    /** Область обновления по текущему выбору в журнале: папка/канал важнее «всего». */
    fun currentScope(): RefreshScope {
        val q = _query.value
        return when {
            q.feedId != null -> RefreshScope.Feed(q.feedId)
            q.folderId != null -> RefreshScope.Folder(q.folderId)
            else -> RefreshScope.All
        }
    }

    /** Обновление при открытии приложения (настройка «обновлять при открытии»). */
    fun refreshOnOpen() {
        val now = System.currentTimeMillis()
        if (now - lastAutoRefresh < 60_000) return
        lastAutoRefresh = now
        app.appScope.launch {
            if (app.settings.current().refreshOnOpen) {
                app.refreshManager.refreshAll()
                app.translationEngine.afterRefresh()
            }
        }
    }

    fun toggleRead(card: ArticleCard) {
        app.appScope.launch { app.feedRepository.setRead(card.id, !card.isRead) }
    }

    fun toggleStar(card: ArticleCard) {
        app.appScope.launch { app.feedRepository.setStarred(card.id, !card.isStarred) }
    }

    /** «Прочитать всё» в текущем фильтре (с учётом выбранной папки/канала). */
    fun markAllRead() {
        val q = _query.value
        app.appScope.launch {
            app.feedRepository.markAllRead(
                feedId = q.feedId,
                folderId = q.folderId,
                starredOnly = q.filter == JournalFilter.STARRED,
            )
        }
    }

    companion object {
        const val PAGE = 300
        const val MAX_LIMIT = 2100
    }
}
