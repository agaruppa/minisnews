package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.FolderEntity
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.net.FeedDiscovery
import io.github.agaruppa.minisnews.refresh.RefreshManager
import io.github.agaruppa.minisnews.refresh.RefreshScope
import io.github.agaruppa.minisnews.refresh.RefreshState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Состояние экрана «Подписки» (3.3): каналы по папкам, добавление (URL или адрес сайта
 * через FeedDiscovery), переименование, перенос в папку, удаление, папки, OPML.
 *
 * Сообщения (дубликат канала, результат OPML) идут в [message]; удаление — только после
 * подтверждения в UI (диалог), сам state ничего не удаляет без вызова [deleteFeed].
 */
class SubscriptionsState(
    private val repo: FeedRepository,
    private val discovery: FeedDiscovery,
    private val refreshManager: RefreshManager,
    private val scope: CoroutineScope,
) {

    private val _feedsLoaded = MutableStateFlow(false)

    /** Первый снимок каналов из БД получен (чтобы пустой экран не мигал при открытии). */
    val loaded: StateFlow<Boolean> = _feedsLoaded.asStateFlow()

    val feeds: StateFlow<List<FeedEntity>> = repo.feeds
        .onEach { _feedsLoaded.value = true }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<FolderEntity>> = repo.folders
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val unreadByFeed: StateFlow<Map<Long, Int>> = repo.unreadByFeed
        .map { list -> list.associate { it.feedId to it.unread } }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Сколько статей каждого канала приходится на сегодняшний день — счётчик квоты (4.2). */
    val todayCounts: StateFlow<Map<Long, Int>> = repo
        .dayCounts(FeedRepository.todayKey())
        .map { list -> list.associate { it.feedId to it.total } }
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val refresh: StateFlow<RefreshState> = refreshManager.state

    private val _adding = MutableStateFlow(false)
    val adding: StateFlow<Boolean> = _adding.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun refreshAll() {
        scope.launch { refreshManager.refreshAll() }
    }

    /** Обновить один канал (меню канала в подписках). */
    fun refreshFeed(feed: FeedEntity) {
        scope.launch { refreshManager.refresh(RefreshScope.Feed(feed.id)) }
    }

    /** Обновить все каналы папки (меню папки в подписках). */
    fun refreshFolder(folder: FolderEntity) {
        scope.launch { refreshManager.refresh(RefreshScope.Folder(folder.id)) }
    }

    /** Суточная квота канала: 0 — без ограничения. */
    fun setQuota(feed: FeedEntity, quota: Int) {
        scope.launch { repo.setDailyQuota(feed.id, quota) }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun say(text: String) {
        _message.value = text
    }

    /**
     * Добавить канал: адрес → автопоиск ленты (если это сайт) → запись в БД → первая загрузка.
     * Дубликат: сообщение «Такой канал уже есть» и переход к первой загрузке существующего.
     */
    fun addFeed(input: String) {
        if (_adding.value) return
        scope.launch {
            _adding.value = true
            try {
                val normalized = FeedDiscovery.normalize(input)
                if (normalized == null) {
                    _message.value = "Не похоже на адрес: $input"
                    return@launch
                }
                val feedUrl = withContext(Dispatchers.IO) {
                    discovery.discover(normalized) ?: normalized
                }
                val existing = repo.feedList().firstOrNull { it.url == feedUrl }
                if (existing != null) {
                    _message.value = "Такой канал уже есть: ${existing.title ?: existing.url}"
                    return@launch
                }
                val id = repo.addFeed(feedUrl)
                if (id <= 0) {
                    _message.value = "Не удалось сохранить канал"
                    return@launch
                }
                val ok = refreshManager.refreshFeed(id)
                val saved = repo.feed(id)
                _message.value = when {
                    saved?.error != null -> "Канал добавлен, но загрузка не удалась: ${saved.error}"
                    !ok -> "Канал добавлен, но загрузка не удалась"
                    else -> "Канал добавлен"
                }
            } catch (e: Exception) {
                _message.value = e.message ?: e.javaClass.simpleName
            } finally {
                _adding.value = false
            }
        }
    }

    fun deleteFeed(feed: FeedEntity) {
        scope.launch {
            repo.deleteFeed(feed.id)
            _message.value = "Канал удалён: ${feed.title ?: feed.url}"
        }
    }

    fun renameFeed(feed: FeedEntity, title: String) {
        val name = title.trim()
        if (name.isEmpty()) return
        scope.launch { repo.renameFeed(feed.id, name) }
    }

    fun moveFeed(feed: FeedEntity, folderId: Long?) {
        scope.launch { repo.moveFeed(feed.id, folderId) }
    }

    fun addFolder(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        scope.launch {
            if (repo.folderList().any { it.name.equals(n, ignoreCase = true) }) {
                _message.value = "Папка «$n» уже есть"
                return@launch
            }
            repo.addFolder(n)
        }
    }

    fun renameFolder(folder: FolderEntity, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        scope.launch { repo.renameFolder(folder, n) }
    }

    /** Удаление папки: каналы остаются, но без папки. */
    fun deleteFolder(folder: FolderEntity) {
        scope.launch {
            repo.deleteFolder(folder.id)
            _message.value = "Папка удалена: ${folder.name}"
        }
    }

    /** Переместить папку выше (-1) или ниже (+1). */
    fun moveFolder(folder: FolderEntity, delta: Int) {
        scope.launch { repo.moveFolder(folder.id, delta) }
    }

    /** Отсортировать папки по выбранному правилу. */
    fun sortFolders(mode: FeedRepository.FolderSort) {
        scope.launch {
            repo.sortFolders(mode, feeds.value, unreadByFeed.value)
            _message.value = when (mode) {
                FeedRepository.FolderSort.NAME_ASC -> "Папки отсортированы (А → Я)"
                FeedRepository.FolderSort.NAME_DESC -> "Папки отсортированы (Я → А)"
                FeedRepository.FolderSort.UNREAD_DESC -> "Папки отсортированы по непрочитанным"
                FeedRepository.FolderSort.FEEDS_DESC -> "Папки отсортированы по числу каналов"
            }
        }
    }

    /**
     * Импорт OPML (файл, буфер обмена, внешний intent): один путь для всех источников.
     * Текст не похож на OPML — сообщение до разбора; иначе «Добавлено каналов: N, пропущено: M».
     */
    fun importOpml(xml: String) {
        val problem = ImportMessages.check(xml)
        if (problem != null) {
            _message.value = problem
            return
        }
        scope.launch {
            try {
                _message.value = OpmlImport.importText(repo, refreshManager, xml, scope)
            } catch (e: Exception) {
                _message.value = "OPML не разобран: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Экспорт OPML в строку (UI сохраняет её в файл через SAF). */
    suspend fun exportOpml(): String = repo.exportOpml()
}
