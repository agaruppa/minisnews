package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.ai.TranslateLangs
import io.github.agaruppa.minisnews.ai.TranslationEngine
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.SettingsRepository
import io.github.agaruppa.minisnews.data.db.ArticleCard
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.FeedUnread
import io.github.agaruppa.minisnews.data.db.FolderEntity
import io.github.agaruppa.minisnews.refresh.RefreshManager
import io.github.agaruppa.minisnews.refresh.RefreshScope
import io.github.agaruppa.minisnews.refresh.RefreshState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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

/** Запрос на возврат позиции списка после сброса отложенных отметок «прочитано» в фильтре «Непрочитанные». */
data class ScrollReanchorRequest(
    val flushedIds: Set<Long>,
    val candidates: List<Long>,
)

/**
 * Состояние журнала: фильтр, выбранная папка/канал, страница (LIMIT растёт при прокрутке),
 * счётчики непрочитанных, прогресс обновления, действия со статьями.
 *
 * Зависимости — явными параметрами (composition root `App` собирает их в `AppNav`):
 * состояние не тянет сервисы из `App` по месту и проверяется без Android-Application.
 */
class JournalState(
    private val repo: FeedRepository,
    private val settings: SettingsRepository,
    private val refreshManager: RefreshManager,
    private val translationEngine: TranslationEngine,
    private val scope: CoroutineScope,
) {

    private val _query = MutableStateFlow(JournalQuery())
    val query: StateFlow<JournalQuery> = _query.asStateFlow()

    /** Настройки для экрана списка (5.2): макет, сортировка, счётчики, размер карточек. */
    val uiSettings: StateFlow<AppSettings> = settings.settings
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private val _articlesLoaded = MutableStateFlow(false)
    private val _feedsLoaded = MutableStateFlow(false)

    /**
     * Первый снимок статей и каналов из БД получен.
     * Пока false — пустой экран «Каналов пока нет» не показываем, чтобы не мигал при старте.
     */
    val loaded: StateFlow<Boolean> = combine(_articlesLoaded, _feedsLoaded) { a, f -> a && f }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), false)

    /** Сортировка берётся из настроек и перезапрашивает журнал при смене. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val articles: StateFlow<List<ArticleCard>> = combine(
        _query,
        settings.settings.map { it.listSort }.distinctUntilChanged(),
    ) { q, sort -> q to sort }
        .flatMapLatest { (q, sort) ->
            repo.journal(
                unreadOnly = q.filter == JournalFilter.UNREAD,
                starredOnly = q.filter == JournalFilter.STARRED,
                feedId = q.feedId,
                folderId = q.folderId,
                limit = q.limit,
                sort = sort,
            )
        }
        .onEach { _articlesLoaded.value = true }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Показывать переведённые заголовки в списке (5.6). */
    val translateTitles: StateFlow<Boolean> = settings.settings
        .map { it.translateTitles }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), true)

    /** Язык перевода из настроек — по нему сверяется кэш заголовка. */
    val translateLang: StateFlow<String> = settings.settings
        .map { TranslateLangs.resolve(it.translateLang) }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), "ru")

    val feeds: StateFlow<List<FeedEntity>> = repo.feeds
        .onEach { _feedsLoaded.value = true }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<FolderEntity>> = repo.folders
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val unreadByFeed: StateFlow<Map<Long, Int>> = repo.unreadByFeed
        .map { list: List<FeedUnread> -> list.associate { it.feedId to it.unread } }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val unreadTotal: StateFlow<Int> = repo.unreadTotal
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), 0)

    val refresh: StateFlow<RefreshState> = refreshManager.state

    private var lastAutoRefresh = 0L

    private val _pendingScrollRead = MutableStateFlow<Set<Long>>(emptySet())
    /** Статьи, прокрученные за верхний край и ожидающие записи в БД (чтобы список не прыгал при прокрутке). */
    val pendingScrollRead: StateFlow<Set<Long>> = _pendingScrollRead.asStateFlow()

    private val _reanchorRequest = MutableStateFlow<ScrollReanchorRequest?>(null)
    val reanchorRequest: StateFlow<ScrollReanchorRequest?> = _reanchorRequest.asStateFlow()

    @Volatile
    private var visibleUnreadIds: List<Long> = emptyList()
    private val flushLock = Any()
    private val inFlightFlush = HashSet<Long>()

    /**
     * «Показывать непрочитанные / все» (5.2): настройка задаёт фильтр по умолчанию и
     * переключает его при смене; ручной выбор «Звёзды» она не трогает.
     */
    init {
        scope.launch {
            settings.settings.map { it.showUnreadOnly }.distinctUntilChanged().collect { unreadOnly ->
                val cur = _query.value
                val nextFilter = when {
                    cur.filter == JournalFilter.STARRED -> cur.filter
                    unreadOnly && cur.filter != JournalFilter.UNREAD -> JournalFilter.UNREAD
                    !unreadOnly && cur.filter == JournalFilter.UNREAD -> JournalFilter.ALL
                    else -> cur.filter
                }
                if (nextFilter != cur.filter) {
                    flushPendingScrollRead(preservePosition = false)
                    _reanchorRequest.value = null
                    _query.update { q -> q.copy(filter = nextFilter, limit = PAGE) }
                }
            }
        }
    }

    /**
     * Сброс выбора фильтра: удалили канал или папку, выбранные в фильтре, — возвращаем «Все каналы».
     * Живёт только пока есть подписчик (WhileSubscribed): собирается в JournalScreen через
     * collectAsStateWithLifecycle и отменяется вместе с композицией, а не висит в scope.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val selectionGuard: StateFlow<Unit> = combine(
        repo.feeds,
        repo.folders,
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
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), Unit)

    fun setFilter(filter: JournalFilter) {
        flushPendingScrollRead(preservePosition = false)
        _reanchorRequest.value = null
        _query.update { it.copy(filter = filter, limit = PAGE) }
    }

    fun selectFeed(feedId: Long?) {
        flushPendingScrollRead(preservePosition = false)
        _reanchorRequest.value = null
        _query.update { it.copy(feedId = feedId, folderId = null, limit = PAGE) }
    }

    fun selectFolder(folderId: Long?) {
        flushPendingScrollRead(preservePosition = false)
        _reanchorRequest.value = null
        _query.update { it.copy(folderId = folderId, feedId = null, limit = PAGE) }
    }

    /**
     * «Следующий канал» свайпом по списку (этап 6a): следующий канал в порядке подписок,
     * после последнего — снова первый. Нет ни одного канала — false (жест ничего не делает).
     */
    fun selectNextFeed(): Boolean {
        val list = feeds.value
        if (list.isEmpty()) return false
        val current = _query.value.feedId
        val index = list.indexOfFirst { it.id == current }
        val next = list.getOrNull(index + 1) ?: list.first()
        selectFeed(next.id)
        return true
    }

    /** «Предыдущий канал» свайпом назад по ленте. */
    fun selectPreviousFeed(): Boolean {
        val list = feeds.value
        if (list.isEmpty()) return false
        val current = _query.value.feedId
        val index = list.indexOfFirst { it.id == current }
        val prev = if (index <= 0) list.last() else list[index - 1]
        selectFeed(prev.id)
        return true
    }

    /** Смена фильтра вперёд/назад в порядке плавающей капсулы (Звёзды ↔ Непрочитанные ↔ Все). */
    fun cycleFilter(forward: Boolean) {
        val order = listOf(JournalFilter.STARRED, JournalFilter.UNREAD, JournalFilter.ALL)
        val idx = order.indexOf(_query.value.filter).coerceAtLeast(0)
        val next = if (forward) order[(idx + 1) % order.size] else order[(idx - 1 + order.size) % order.size]
        setFilter(next)
    }

    /** Подгрузка старых при прокрутке (без Paging): LIMIT растёт шагами до потолка. */
    fun loadMore() {
        _query.update { q ->
            if (q.limit >= MAX_LIMIT) q
            else q.copy(limit = minOf(MAX_LIMIT, q.limit + PAGE))
        }
    }

    fun refreshAll() {
        scope.launch {
            refreshManager.refreshAll()
            // «В фоне после обновления» (5.6): перевести свежие статьи, не блокируя экран.
            translationEngine.afterRefresh()
        }
    }

    /** Обновление выбранной области (3.5): всё, папка или канал. */
    fun refreshScope(target: RefreshScope) {
        scope.launch {
            refreshManager.refresh(target)
            translationEngine.afterRefresh()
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
        scope.launch {
            if (settings.current().refreshOnOpen) {
                refreshManager.refreshAll()
                translationEngine.afterRefresh()
            }
        }
    }

    fun toggleRead(card: ArticleCard) {
        val effectivelyRead = card.isRead || card.id in _pendingScrollRead.value
        val targetRead = !effectivelyRead
        if (!targetRead) {
            _pendingScrollRead.update { it - card.id }
        }
        scope.launch { repo.setRead(card.id, targetRead) }
    }

    /** Запомнить видимые на экране непрочитанные ID (для сохранения позиции после сброса на ON_STOP). */
    fun updateVisibleUnreadIds(ids: List<Long>) {
        visibleUnreadIds = ids
    }

    /** Добавить прокрученные статьи в очередь отметки «прочитано» без скачков списка. */
    fun markScrolledRead(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        _pendingScrollRead.update { it + ids }
    }

    /**
     * Записать все накопленные при прокрутке отметки «прочитано» в БД одной пачкой.
     * Вызывается при сворачивании приложения (ON_STOP), смене фильтра/канала, pull-to-refresh
     * и по окончании прокрутки в режимах «Все» / «Звёзды».
     */
    fun flushPendingScrollRead(preservePosition: Boolean = false): Set<Long> {
        val toFlush = synchronized(flushLock) {
            val pending = _pendingScrollRead.value - inFlightFlush
            if (pending.isEmpty()) return emptySet()
            inFlightFlush.addAll(pending)
            pending
        }
        val shouldReanchor = preservePosition && _query.value.filter == JournalFilter.UNREAD
        val candidates = if (shouldReanchor) visibleUnreadIds.filter { it !in toFlush } else emptyList()
        scope.launch {
            try {
                repo.markReadBatch(toFlush)
            } finally {
                synchronized(flushLock) {
                    inFlightFlush.removeAll(toFlush)
                }
                _pendingScrollRead.update { it - toFlush }
                if (shouldReanchor) {
                    _reanchorRequest.value = ScrollReanchorRequest(
                        flushedIds = toFlush,
                        candidates = candidates,
                    )
                }
            }
        }
        return toFlush
    }

    fun consumeReanchor(request: ScrollReanchorRequest) {
        _reanchorRequest.update { if (it == request) null else it }
    }

    /** Пакетная отметка «прочитано» (для отметки при прокрутке). */
    fun markReadBatch(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val copy = ids.toList()
        scope.launch { repo.markReadBatch(copy) }
    }

    fun toggleStar(card: ArticleCard) {
        scope.launch { repo.setStarred(card.id, !card.isStarred) }
    }

    /** Пакетный перевод заголовков видимых в ленте статей (если включено в настройках). */
    fun translateVisibleTitles(cards: List<ArticleCard>, targetLang: String) {
        val missing = cards.asSequence()
            .filter { !it.title.isNullOrBlank() && (it.translatedTitle.isNullOrBlank() || it.translatedLang != targetLang) }
            .take(TranslationEngine.TITLE_BATCH_SIZE)
            .map { it.id to it.title!! }
            .toList()
        if (missing.isNotEmpty()) {
            translationEngine.translateTitles(missing)
        }
    }

    /** «Прочитать всё» в текущем фильтре (с учётом выбранной папки/канала). */
    fun markAllRead() {
        val q = _query.value
        _pendingScrollRead.value = emptySet()
        _reanchorRequest.value = null
        scope.launch {
            repo.markAllRead(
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
