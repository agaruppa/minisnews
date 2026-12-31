package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.ai.TranslateLangs
import io.github.agaruppa.minisnews.ai.TranslationEngine
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.SettingsRepository
import io.github.agaruppa.minisnews.data.TrackedTopic
import io.github.agaruppa.minisnews.data.TrackedTopicRepository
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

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
    val trackedOnly: Boolean = false,
    val limit: Int = JournalState.PAGE,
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
    private val trackedTopicsRepo: TrackedTopicRepository? = null,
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

    /**
     * Статьи, отмеченные прочитанными в текущей сессии фильтра «Непрочитанные»:
     * остаются на своих местах в списке (визуально приглушёнными), чтобы случайное нажатие,
     * возврат по «Назад» или прокрутка никогда не удаляли статьи и не сдвигали сетку.
     * Очищается при обновлении, смене фильтра/канала, повторном тапе на «Непрочитанные»
     * и при холодном перезапуске.
     */
    private val _retainedReadIds = MutableStateFlow<Set<Long>>(emptySet())
    val retainedReadIds: StateFlow<Set<Long>> = _retainedReadIds.asStateFlow()

    /**
     * Статьи, которые пользователь вручную вернул в «непрочитанные» в этой сессии:
     * трекер прокрутки не будет автоматически отмечать их прочитанными снова.
     */
    private val _manuallyUnreadIds = MutableStateFlow<Set<Long>>(emptySet())
    val manuallyUnreadIds: StateFlow<Set<Long>> = _manuallyUnreadIds.asStateFlow()

    private val activeRetainedIds = combine(_query, _retainedReadIds) { q, ids ->
        if (q.filter == JournalFilter.UNREAD) ids else emptySet()
    }.distinctUntilChanged()

    /** Сортировка и удержанные прочитанные статьи перестраивают поток журнала без скачков. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val articles: StateFlow<List<ArticleCard>> = combine(
        _query,
        settings.settings.map { it.listSort }.distinctUntilChanged(),
        activeRetainedIds,
    ) { q, sort, retained -> Triple(q, sort, retained) }
        .flatMapLatest { (q, sort, retained) ->
            repo.journal(
                unreadOnly = q.filter == JournalFilter.UNREAD,
                starredOnly = q.filter == JournalFilter.STARRED,
                feedId = q.feedId,
                folderId = q.folderId,
                limit = q.limit,
                sort = sort,
                retainedIds = retained,
                trackedOnly = q.trackedOnly,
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

    val trackedTopics: StateFlow<List<TrackedTopic>> = (trackedTopicsRepo?.topics ?: flowOf(emptyList()))
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val trackedUnreadTotal: StateFlow<Int> = (trackedTopicsRepo?.trackedUnreadTotal ?: repo.trackedUnreadTotal)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), 0)

    val refresh: StateFlow<RefreshState> = refreshManager.state

    private var lastAutoRefresh = 0L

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
                    clearSessionRead()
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
        trackedTopics,
    ) { list, folders, topics -> Triple(list, folders, topics) }
        .onEach { (list, folders, topics) ->
            val feedId = _query.value.feedId
            if (feedId != null && list.none { it.id == feedId } && topics.none { it.feedId == feedId }) {
                _query.update { it.copy(feedId = null, limit = PAGE) }
            }
            val folderId = _query.value.folderId
            if (folderId != null && folders.none { it.id == folderId }) {
                _query.update { it.copy(folderId = null, limit = PAGE) }
            }
            if (_query.value.trackedOnly && topics.isEmpty()) {
                _query.update { it.copy(trackedOnly = false, limit = PAGE) }
            }
        }
        .map { Unit }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), Unit)

    fun setFilter(filter: JournalFilter) {
        clearSessionRead()
        _query.update { it.copy(filter = filter, limit = PAGE) }
    }

    fun selectFeed(feedId: Long?) {
        clearSessionRead()
        _query.update { it.copy(feedId = feedId, folderId = null, trackedOnly = false, limit = PAGE) }
    }

    fun selectFolder(folderId: Long?) {
        clearSessionRead()
        _query.update { it.copy(folderId = folderId, feedId = null, trackedOnly = false, limit = PAGE) }
    }

    /** Открыть временную папку «Отслеживаемые» (все отслеживаемые сюжеты). */
    fun selectTrackedFolder() {
        clearSessionRead()
        _query.update { it.copy(filter = JournalFilter.ALL, feedId = null, folderId = null, trackedOnly = true, limit = PAGE) }
    }

    /** Открыть конкретный отслеживаемый сюжет по его виртуальному `feedId`. */
    fun selectTrackedTopic(feedId: Long) {
        clearSessionRead()
        _query.update { it.copy(filter = JournalFilter.ALL, feedId = feedId, folderId = null, trackedOnly = false, limit = PAGE) }
    }

    /** Скрыть прочитанные статьи текущей сессии в фильтре «Непрочитанные». */
    fun clearSessionRead() {
        _retainedReadIds.value = emptySet()
        _manuallyUnreadIds.value = emptySet()
    }

    /**
     * Вызывается при открытии статьи (из ленты или свайпом к соседу в читалке):
     * удерживаем статью в текущем списке «Непрочитанные» до явного сброса,
     * чтобы при возврате она оставалась на месте отмеченной прочитанной.
     */
    fun onArticleOpened(articleId: Long) {
        _manuallyUnreadIds.update { it - articleId }
        if (_query.value.filter == JournalFilter.UNREAD) {
            retainReadIds(listOf(articleId))
        }
    }

    /** Вызывается, когда пользователь вручную отметил статью непрочитанной в читалке. */
    fun onMarkedUnread(articleId: Long) {
        _retainedReadIds.update { it - articleId }
        _manuallyUnreadIds.update { it + articleId }
    }

    private fun retainReadIds(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        _retainedReadIds.update { current ->
            val next = LinkedHashSet<Long>(current.size + ids.size)
            next.addAll(current)
            next.addAll(ids)
            if (next.size <= MAX_RETAINED_IDS) {
                next
            } else {
                val trim = next.size - MAX_RETAINED_IDS
                next.drop(trim).toCollection(LinkedHashSet(MAX_RETAINED_IDS))
            }
        }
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
        clearSessionRead()
        scope.launch {
            refreshManager.refreshAll()
            // «В фоне после обновления» (5.6): перевести свежие заголовки и статьи, не блокируя экран.
            translationEngine.afterRefresh()
        }
    }

    /** Обновление выбранной области (3.5): всё, папка или канал. */
    fun refreshScope(target: RefreshScope) {
        clearSessionRead()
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
        val targetRead = !card.isRead
        val addedRetained = targetRead && _query.value.filter == JournalFilter.UNREAD
        if (targetRead) {
            _manuallyUnreadIds.update { it - card.id }
            if (addedRetained) retainReadIds(listOf(card.id))
        } else {
            _retainedReadIds.update { it - card.id }
            _manuallyUnreadIds.update { it + card.id }
        }
        scope.launch {
            if (addedRetained) yield()
            repo.setRead(card.id, targetRead)
        }
    }

    /**
     * Отметить прокрученные статьи прочитанными сразу в SQLite:
     * счётчики обновляются мгновенно и прогресс не теряется при закрытии приложения,
     * а в фильтре «Непрочитанные» статьи остаются на местах (визуально приглушёнными)
     * без скачков списка. Вручную возвращённые в непрочитанные статьи пропускаются.
     */
    fun markScrolledRead(ids: Collection<Long>) {
        val blocked = _manuallyUnreadIds.value
        val filtered = ids.filter { it !in blocked }.distinct()
        if (filtered.isEmpty()) return
        val addedRetained = _query.value.filter == JournalFilter.UNREAD
        if (addedRetained) {
            retainReadIds(filtered)
        }
        scope.launch {
            if (addedRetained) yield()
            repo.markReadBatch(filtered)
        }
    }

    /** Пакетная отметка «прочитано». */
    fun markReadBatch(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val copy = ids.toList()
        scope.launch { repo.markReadBatch(copy) }
    }

    fun toggleStar(card: ArticleCard) {
        scope.launch { repo.setStarred(card.id, !card.isStarred) }
    }

    /** Пакетный перевод заголовков видимых и ближайших статей в ленте (если включено в настройках). */
    fun translateVisibleTitles(cards: List<ArticleCard>, targetLang: String) {
        val missing = cards.asSequence()
            .filter { !it.title.isNullOrBlank() && (it.translatedTitle.isNullOrBlank() || it.translatedLang != targetLang) }
            .take(TranslationEngine.TITLE_BATCH_SIZE * TranslationEngine.UI_TITLE_BATCHES)
            .map { it.id to it.title!! }
            .toList()
        if (missing.isNotEmpty()) {
            translationEngine.translateTitles(missing)
        }
    }

    /** «Прочитать всё» в текущем фильтре с возвратом отмеченных ID для снэкбара «Отменить». */
    fun markAllRead(onDone: (List<Long>) -> Unit = {}) {
        val q = _query.value
        clearSessionRead()
        scope.launch {
            val marked = repo.markAllReadReturningIds(
                feedId = q.feedId,
                folderId = q.folderId,
                starredOnly = q.filter == JournalFilter.STARRED,
                trackedOnly = q.trackedOnly,
            )
            onDone(marked)
        }
    }

    /** Отмена «Прочитать всё» — возвращает точно те статьи, которые были отмечены этим действием. */
    fun undoMarkAllRead(ids: List<Long>) {
        if (ids.isEmpty()) return
        val copy = ids.toList()
        scope.launch { repo.markUnreadBatch(copy) }
    }

    companion object {
        const val PAGE = 300
        const val MAX_LIMIT = 2100
        const val MAX_RETAINED_IDS = FeedRepository.MAX_RETAINED_BIND
    }
}
