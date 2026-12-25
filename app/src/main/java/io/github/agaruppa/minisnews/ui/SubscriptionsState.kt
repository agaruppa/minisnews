package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.FolderEntity
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.net.FeedDiscovery
import io.github.agaruppa.minisnews.refresh.RefreshScope
import io.github.agaruppa.minisnews.refresh.RefreshState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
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
class SubscriptionsState(private val app: App) {

    val feeds: StateFlow<List<FeedEntity>> = app.feedRepository.feeds
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<FolderEntity>> = app.feedRepository.folders
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val unreadByFeed: StateFlow<Map<Long, Int>> = app.feedRepository.unreadByFeed
        .map { list -> list.associate { it.feedId to it.unread } }
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Сколько статей каждого канала приходится на сегодняшний день — счётчик квоты (4.2). */
    val todayCounts: StateFlow<Map<Long, Int>> = app.feedRepository
        .dayCounts(FeedRepository.todayKey())
        .map { list -> list.associate { it.feedId to it.total } }
        .stateIn(app.appScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val refresh: StateFlow<RefreshState> = app.refreshManager.state

    private val _adding = MutableStateFlow(false)
    val adding: StateFlow<Boolean> = _adding.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    fun refreshAll() {
        app.appScope.launch { app.refreshManager.refreshAll() }
    }

    /** Обновить один канал (меню канала в подписках). */
    fun refreshFeed(feed: FeedEntity) {
        app.appScope.launch { app.refreshManager.refresh(RefreshScope.Feed(feed.id)) }
    }

    /** Обновить все каналы папки (меню папки в подписках). */
    fun refreshFolder(folder: FolderEntity) {
        app.appScope.launch { app.refreshManager.refresh(RefreshScope.Folder(folder.id)) }
    }

    /** Суточная квота канала: 0 — без ограничения. */
    fun setQuota(feed: FeedEntity, quota: Int) {
        app.appScope.launch { app.feedRepository.setDailyQuota(feed.id, quota) }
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
                val existing = app.feedRepository.feedList().firstOrNull { it.url == feedUrl }
                if (existing != null) {
                    _message.value = "Такой канал уже есть: ${existing.title ?: existing.url}"
                    return@launch
                }
                val id = app.feedRepository.addFeed(feedUrl)
                if (id <= 0) {
                    _message.value = "Не удалось сохранить канал"
                    return@launch
                }
                val ok = app.refreshManager.refreshFeed(id)
                val saved = app.feedRepository.feed(id)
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
        app.appScope.launch {
            app.feedRepository.deleteFeed(feed.id)
            _message.value = "Канал удалён: ${feed.title ?: feed.url}"
        }
    }

    fun renameFeed(feed: FeedEntity, title: String) {
        val name = title.trim()
        if (name.isEmpty()) return
        app.appScope.launch { app.feedRepository.renameFeed(feed.id, name) }
    }

    fun moveFeed(feed: FeedEntity, folderId: Long?) {
        app.appScope.launch { app.feedRepository.moveFeed(feed.id, folderId) }
    }

    fun addFolder(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        app.appScope.launch {
            if (app.feedRepository.folderList().any { it.name.equals(n, ignoreCase = true) }) {
                _message.value = "Папка «$n» уже есть"
                return@launch
            }
            app.feedRepository.addFolder(n)
        }
    }

    fun renameFolder(folder: FolderEntity, name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        app.appScope.launch { app.feedRepository.renameFolder(folder, n) }
    }

    /** Удаление папки: каналы остаются, но без папки. */
    fun deleteFolder(folder: FolderEntity) {
        app.appScope.launch {
            app.feedRepository.deleteFolder(folder.id)
            _message.value = "Папка удалена: ${folder.name}"
        }
    }

    fun importOpml(xml: String) {
        app.appScope.launch {
            try {
                val added = app.feedRepository.importOpml(xml)
                _message.value = if (added > 0) "Импортировано каналов: $added" else "Новых каналов в файле нет"
                if (added > 0) app.refreshManager.refreshAll()
            } catch (e: Exception) {
                _message.value = "OPML не разобран: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Экспорт OPML в строку (UI сохраняет её в файл через SAF). */
    suspend fun exportOpml(): String = app.feedRepository.exportOpml()
}
