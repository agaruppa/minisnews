package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.TrackedTopic
import io.github.agaruppa.minisnews.data.db.ArticleCard
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.FolderEntity
import io.github.agaruppa.minisnews.refresh.RefreshScope
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ScrollFrame(
    val scopeKey: Any?,
    val rows: List<ScrollReadTracker.RowSnapshot>,
    val firstVisibleIndex: Int,
    val isScrolling: Boolean,
    val markReadOnScroll: Boolean,
)

/** Строка классического списка (раскладки «Карточки» и «Компактный»). */
private sealed interface JournalRow {
    val key: String

    data class Day(val day: Int) : JournalRow {
        override val key: String get() = "day-$day"
    }

    data class Feed(val feedId: Long, val title: String) : JournalRow {
        override val key: String get() = "feed-$feedId"
    }

    data class Card(val card: ArticleCard) : JournalRow {
        override val key: String get() = "card-${card.id}"
    }
}

/** Элемент журнальной сетки: hero-карточка, пара плиток в 2 колонки или заголовок канала. */
private sealed interface MagazineRow {
    val key: String

    data class FeedHeader(val feedId: Long, val title: String) : MagazineRow {
        override val key: String get() = "mfeed-$feedId"
    }

    data class Hero(val card: ArticleCard) : MagazineRow {
        override val key: String get() = "hero-${card.id}"
    }

    data class Pair(val left: ArticleCard, val right: ArticleCard?) : MagazineRow {
        override val key: String get() = "pair-${left.id}-${right?.id ?: 0L}"
    }
}

/**
 * Главный экран журнала: тёмная журнальная сетка в духе Flipboard (hero-обложка + 2 колонки),
 * минимальная шапка без разделителей, боковая шторка с раскрываемыми категориями и
 * управлением каналами по долгому тапу, а также парящая нижняя капсула фильтров.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun JournalScreen(
    app: App,
    state: JournalState,
    onOpenArticle: (Long) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    onOpenSearch: () -> Unit = {},
    onOpenSubscriptions: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val articles by state.articles.collectAsStateWithLifecycle()
    val loaded by state.loaded.collectAsStateWithLifecycle()
    val query by state.query.collectAsStateWithLifecycle()
    val feeds by state.feeds.collectAsStateWithLifecycle()
    val folders by state.folders.collectAsStateWithLifecycle()
    val unreadByFeed by state.unreadByFeed.collectAsStateWithLifecycle()
    val unreadTotal by state.unreadTotal.collectAsStateWithLifecycle()
    val refresh by state.refresh.collectAsStateWithLifecycle()
    val titlesOn by state.translateTitles.collectAsStateWithLifecycle()
    val targetLang by state.translateLang.collectAsStateWithLifecycle()
    val ui by state.uiSettings.collectAsStateWithLifecycle()
    val manuallyUnreadIds by state.manuallyUnreadIds.collectAsStateWithLifecycle()
    val retainedReadIds by state.retainedReadIds.collectAsStateWithLifecycle()
    val trackedTopics by state.trackedTopics.collectAsStateWithLifecycle()
    val trackedUnreadTotal by state.trackedUnreadTotal.collectAsStateWithLifecycle()
    val trackingChecking by app.topicTracker.checking.collectAsStateWithLifecycle()
    state.selectionGuard.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbar = LocalSnackbarHostState.current
    val coroutines = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    // Раскрытые категории в боковой шторке и быстрые действия над каналом, папкой и отслеживаемыми сюжетами.
    var expandedFolders by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var trackedFolderExpanded by remember { mutableStateOf(true) }
    var drawerFeedSheet by remember { mutableStateOf<FeedEntity?>(null) }
    var drawerMoveFeed by remember { mutableStateOf<FeedEntity?>(null) }
    var drawerDeleteFeed by remember { mutableStateOf<FeedEntity?>(null) }
    var drawerShowAddFolder by remember { mutableStateOf(false) }
    var drawerShowSortFolders by remember { mutableStateOf(false) }
    var drawerFolderSheet by remember { mutableStateOf<FolderEntity?>(null) }
    var drawerRenameFolder by remember { mutableStateOf<FolderEntity?>(null) }
    var drawerDeleteFolder by remember { mutableStateOf<FolderEntity?>(null) }

    var trackSheetArticleId by remember { mutableStateOf<Long?>(null) }
    var showNewTrackedTopicSheet by remember { mutableStateOf(false) }
    var editingTrackedTopic by remember { mutableStateOf<TrackedTopic?>(null) }
    var drawerTopicSheet by remember { mutableStateOf<TrackedTopic?>(null) }
    var finishTopicSheet by remember { mutableStateOf<TrackedTopic?>(null) }
    // Пара (markdown, topicIdToDeleteAfterSave?) для сохранения хроники на диск через SAF.
    var pendingChronicleExport by remember { mutableStateOf<Pair<String, Long?>?>(null) }

    val chronicleSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val pending = pendingChronicleExport
        pendingChronicleExport = null
        if (uri == null || pending == null) return@rememberLauncherForActivityResult
        val (markdown, deleteTopicId) = pending
        coroutines.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(markdown.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } != null
                }.getOrDefault(false)
            }
            if (ok && deleteTopicId != null) {
                app.trackedTopics.deleteTopic(deleteTopicId)
                snackbar.showSnackbar("Хроника сохранена на диск, сюжет завершён")
            } else if (ok) {
                snackbar.showSnackbar("Хроника сохранена на диск (.md)")
            } else {
                snackbar.showSnackbar("Не удалось сохранить файл")
            }
        }
    }

    fun exportChronicle(topic: TrackedTopic, deleteAfterSave: Boolean = false) {
        coroutines.launch {
            val pair = app.topicTracker.chronicleMarkdown(topic.id)
            if (pair == null) {
                snackbar.showSnackbar("Хроника не найдена")
                return@launch
            }
            pendingChronicleExport = pair.second to (if (deleteAfterSave) topic.id else null)
            chronicleSaveLauncher.launch(pair.first)
        }
    }

    // Полноэкранный режим: меню скрыты, нижняя капсула свёрнута в кнопку у левого края;
    // прокрутка вниз автоматически сворачивает открытые меню обратно (через snapshotFlow —
    // без рекомпозиции всего экрана на каждый пиксель прокрутки).
    var fullscreenMenuOpen by remember(ui.fullscreen) { mutableStateOf(false) }
    val currentFullscreenMenuOpen by rememberUpdatedState(fullscreenMenuOpen)
    LaunchedEffect(listState, ui.fullscreen) {
        if (!ui.fullscreen) return@LaunchedEffect
        var prevIdx = listState.firstVisibleItemIndex
        var prevOff = listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (idx, off) ->
                val scrolledDown = idx > prevIdx || (idx == prevIdx && off > prevOff + 16)
                if (currentFullscreenMenuOpen && scrolledDown) {
                    fullscreenMenuOpen = false
                }
                prevIdx = idx
                prevOff = off
            }
    }

    // Автоперевод заголовков видимых статей пакетно (если включён в настройках).
    val currentArticles by rememberUpdatedState(articles)
    LaunchedEffect(listState, titlesOn, targetLang, ui.listLayout) {
        if (!titlesOn) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex to currentArticles }
            .collect { (firstIdx, list) ->
                if (list.isEmpty()) return@collect
                val approxStart = if (ui.listLayout == ListLayouts.JOURNAL) {
                    (firstIdx * 2 - 2).coerceAtLeast(0)
                } else {
                    firstIdx.coerceAtLeast(0)
                }
                val slice = list.drop(approxStart).take(48)
                state.translateVisibleTitles(slice, targetLang)
            }
    }

    fun openInBrowser(card: ArticleCard) {
        val url = card.url
        if (url.isNullOrBlank()) {
            coroutines.launch { snackbar.showSnackbar("У статьи нет ссылки") }
            return
        }
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun shareCard(card: ArticleCard) {
        val title = card.title.orEmpty()
        val text = listOf(title, card.url.orEmpty()).filter { it.isNotBlank() }.joinToString("\n")
        if (text.isBlank()) return
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, title)
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(
                Intent.createChooser(send, "Поделиться").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun onRowSwipe(card: ArticleCard, action: RowSwipeAction) {
        when (action) {
            RowSwipeAction.DISABLED -> Unit
            RowSwipeAction.TOGGLE_READ -> state.toggleRead(card)
            RowSwipeAction.TOGGLE_STAR -> state.toggleStar(card)
            RowSwipeAction.OPEN_IN_BROWSER -> openInBrowser(card)
            RowSwipeAction.SHARE -> shareCard(card)
        }
    }

    fun triggerMarkAllRead() {
        val hadRetained = retainedReadIds.isNotEmpty()
        state.markAllRead { markedIds ->
            coroutines.launch {
                if (markedIds.isEmpty()) {
                    snackbar.showSnackbar(if (hadRetained) "Прочитанные скрыты" else "Нет непрочитанных статей")
                } else {
                    val res = snackbar.showSnackbar(
                        message = "Отмечено прочитанным: ${markedIds.size}",
                        actionLabel = "Отменить",
                        duration = SnackbarDuration.Long,
                    )
                    if (res == SnackbarResult.ActionPerformed) {
                        state.undoMarkAllRead(markedIds)
                    }
                }
            }
        }
    }

    fun onListBottomSwipe() {
        when (Gestures.listBottomAction(ui.listSwipeBottom)) {
            ListBottomAction.DISABLED -> Unit
            ListBottomAction.NEXT_FEED ->
                if (!state.selectNextFeed()) {
                    coroutines.launch { snackbar.showSnackbar("Каналов нет") }
                }
            ListBottomAction.MARK_ALL_READ -> triggerMarkAllRead()
        }
    }

    fun onJournalHorizontalSwipe(direction: SwipeDirection) {
        val value = if (direction == SwipeDirection.LEFT) ui.journalSwipeLeft else ui.journalSwipeRight
        when (Gestures.journalHorizontalAction(value)) {
            JournalHorizontalAction.DISABLED -> Unit
            JournalHorizontalAction.OPEN_DRAWER -> coroutines.launch { drawerState.open() }
            JournalHorizontalAction.TOGGLE_MENU -> {
                if (ui.fullscreen) fullscreenMenuOpen = !fullscreenMenuOpen
                else coroutines.launch { drawerState.open() }
            }
            JournalHorizontalAction.NEXT_FEED -> {
                if (!state.selectNextFeed()) coroutines.launch { snackbar.showSnackbar("Каналов нет") }
                else coroutines.launch { listState.scrollToItem(0) }
            }
            JournalHorizontalAction.PREV_FEED -> {
                if (!state.selectPreviousFeed()) coroutines.launch { snackbar.showSnackbar("Каналов нет") }
                else coroutines.launch { listState.scrollToItem(0) }
            }
            JournalHorizontalAction.NEXT_FILTER -> {
                state.cycleFilter(forward = true)
                coroutines.launch { listState.scrollToItem(0) }
            }
            JournalHorizontalAction.PREV_FILTER -> {
                state.cycleFilter(forward = false)
                coroutines.launch { listState.scrollToItem(0) }
            }
            JournalHorizontalAction.MARK_ALL_READ -> triggerMarkAllRead()
            JournalHorizontalAction.OPEN_SEARCH -> onOpenSearch()
            JournalHorizontalAction.OPEN_SUBSCRIPTIONS -> onOpenSubscriptions()
        }
    }

    LaunchedEffect(Unit) { state.refreshOnOpen() }

    var wasRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refresh.running, refresh.failures) {
        if (wasRefreshing && !refresh.running && refresh.failures > 0) {
            val result = snackbar.showSnackbar(
                message = formatRefreshFailure(refresh.failedFeeds, refresh.failures),
                actionLabel = "Повторить",
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) state.refreshScope(RefreshScope.All)
        }
        wasRefreshing = refresh.running
    }

    val byFeed = ui.listSort == FeedRepository.SORT_FEED
    val isMagazine = ui.listLayout == ListLayouts.JOURNAL

    val magazineRows: List<MagazineRow> = remember(articles, byFeed, isMagazine) {
        if (!isMagazine || articles.isEmpty()) return@remember emptyList()
        val out = ArrayList<MagazineRow>(articles.size / 2 + 4)
        if (byFeed) {
            var idx = 0
            while (idx < articles.size) {
                val feedId = articles[idx].feedId
                val title = articles[idx].feedTitle?.takeIf { it.isNotBlank() } ?: articles[idx].feedUrl
                out.add(MagazineRow.FeedHeader(feedId, title))
                val group = ArrayList<ArticleCard>()
                while (idx < articles.size && articles[idx].feedId == feedId) {
                    group.add(articles[idx])
                    idx++
                }
                for (i in group.indices step 2) {
                    out.add(MagazineRow.Pair(group[i], group.getOrNull(i + 1)))
                }
            }
        } else {
            // Ритм Flipboard: первая статья — крупная hero-обложка, дальше 3 пары по 2 колонки,
            // затем очередная статья с обложкой снова становится полноширинной hero-карточкой.
            var i = 0
            var pairsSinceHero = 0
            while (i < articles.size) {
                val card = articles[i]
                val makeHero = i == 0 || (pairsSinceHero >= 3 && !card.imageUrl.isNullOrBlank())
                if (makeHero) {
                    out.add(MagazineRow.Hero(card))
                    pairsSinceHero = 0
                    i++
                } else {
                    out.add(MagazineRow.Pair(card, articles.getOrNull(i + 1)))
                    pairsSinceHero++
                    i += 2
                }
            }
        }
        out
    }

    val classicRows: List<JournalRow> = remember(articles, byFeed, isMagazine) {
        if (isMagazine || articles.isEmpty()) return@remember emptyList()
        val out = ArrayList<JournalRow>(articles.size + 8)
        var lastDay = Int.MIN_VALUE
        var lastFeed = Long.MIN_VALUE
        for (card in articles) {
            if (byFeed) {
                if (card.feedId != lastFeed) {
                    out.add(JournalRow.Feed(card.feedId, card.feedTitle?.takeIf { it.isNotBlank() } ?: card.feedUrl))
                    lastFeed = card.feedId
                }
            } else if (card.publishedDay != lastDay) {
                out.add(JournalRow.Day(card.publishedDay))
                lastDay = card.publishedDay
            }
            out.add(JournalRow.Card(card))
        }
        out
    }

    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val visible = info.visibleItemsInfo
            val last = visible.lastOrNull()?.index ?: return@derivedStateOf false
            total > 0 && visible.size < total && last >= total - 4
        }
    }
    LaunchedEffect(nearEnd, articles.size) {
        if (nearEnd && articles.isNotEmpty() && articles.size >= query.limit) state.loadMore()
    }

    // Отмечать прочитанным при прокрутке:
    // статьи, вручную возвращённые пользователем в «непрочитанные», трекер не трогает.
    val rowSnapshots: List<ScrollReadTracker.RowSnapshot> = remember(
        magazineRows,
        classicRows,
        isMagazine,
        manuallyUnreadIds,
    ) {
        if (isMagazine) {
            magazineRows.map { r ->
                val unread = when (r) {
                    is MagazineRow.Hero -> if (!r.card.isRead && r.card.id !in manuallyUnreadIds) listOf(r.card.id) else emptyList()
                    is MagazineRow.Pair -> buildList(2) {
                        if (!r.left.isRead && r.left.id !in manuallyUnreadIds) add(r.left.id)
                        r.right?.let { if (!it.isRead && it.id !in manuallyUnreadIds) add(it.id) }
                    }
                    is MagazineRow.FeedHeader -> emptyList()
                }
                ScrollReadTracker.RowSnapshot(key = r.key, unreadArticleIds = unread)
            }
        } else {
            classicRows.map { r ->
                val unread = if (r is JournalRow.Card && !r.card.isRead && r.card.id !in manuallyUnreadIds) {
                    listOf(r.card.id)
                } else {
                    emptyList()
                }
                ScrollReadTracker.RowSnapshot(key = r.key, unreadArticleIds = unread)
            }
        }
    }

    val currentRowSnapshots by rememberUpdatedState(rowSnapshots)
    val currentMarkReadOnScroll by rememberUpdatedState(ui.markReadOnScroll)
    val scrollScopeKey = remember(query.filter, query.feedId, query.folderId, isMagazine) {
        listOf(query.filter, query.feedId, query.folderId, isMagazine)
    }
    val currentScrollScopeKey by rememberUpdatedState(scrollScopeKey)

    LaunchedEffect(listState) {
        val tracker = ScrollReadTracker()
        snapshotFlow {
            ScrollFrame(
                scopeKey = currentScrollScopeKey,
                rows = currentRowSnapshots,
                firstVisibleIndex = listState.firstVisibleItemIndex,
                isScrolling = listState.isScrollInProgress,
                markReadOnScroll = currentMarkReadOnScroll,
            )
        }.collect { frame ->
            if (!frame.markReadOnScroll) {
                tracker.reset()
                return@collect
            }
            val passed = tracker.onFrame(
                scopeKey = frame.scopeKey,
                rows = frame.rows,
                firstVisibleIndex = frame.firstVisibleIndex,
                isScrolling = frame.isScrolling,
            )
            if (passed.isNotEmpty()) {
                state.markScrolledRead(passed)
            }
        }
    }

    val activeTrackedTopic = remember(query.feedId, trackedTopics) {
        query.feedId?.let { id -> trackedTopics.firstOrNull { it.feedId == id } }
    }

    val screenTitle = when {
        query.trackedOnly -> "Отслеживаемые"
        activeTrackedTopic != null -> activeTrackedTopic.title
        query.feedId != null -> feeds.firstOrNull { it.id == query.feedId }
            ?.let { it.title?.takeIf { t -> t.isNotBlank() } ?: it.url } ?: query.filter.label
        query.folderId != null -> folders.firstOrNull { it.id == query.folderId }?.name ?: query.filter.label
        else -> query.filter.label
    }

    val sortedFolders = remember(folders) { folders.sortedBy { it.position } }
    val uncategorizedFeeds = remember(feeds, sortedFolders) {
        feeds.filter { it.folderId == null || sortedFolders.none { f -> f.id == it.folderId } }
    }

    val leftAction = Gestures.journalHorizontalAction(ui.journalSwipeLeft)
    val rightAction = Gestures.journalHorizontalAction(ui.journalSwipeRight)
    val hasJournalHorizontal = leftAction != JournalHorizontalAction.DISABLED ||
        rightAction != JournalHorizontalAction.DISABLED
    val hasBottomSwipe = Gestures.listBottomAction(ui.listSwipeBottom) != ListBottomAction.DISABLED
    // В закрытом состоянии встроенный перехват ModalNavigationDrawer отключён: он ловил
    // любые мелкие горизонтальные сдвиги по всему экрану и мешал вертикальной прокрутке.
    // Открытие шторки свайпом вправо обрабатывает строгий horizontalSwipe ниже.
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.widthIn(max = Dimensions.DrawerWidth),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(vertical = Dimensions.Gap),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Dimensions.Screen, end = Dimensions.Gap, bottom = Dimensions.Gap),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Minis News",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                state.refreshScope(RefreshScope.All)
                                coroutines.launch { drawerState.close() }
                            },
                            enabled = !refresh.running,
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Обновить всё")
                        }
                    }

                    val itemPad = NavigationDrawerItemDefaults.ItemPadding
                    NavigationDrawerItem(
                        label = { Text("Непрочитанные") },
                        icon = {
                            Box(
                                modifier = Modifier.size(Dimensions.FloatingBarIcon),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(Dimensions.UnreadDotPill)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurface),
                                )
                            }
                        },
                        badge = if (unreadTotal > 0) {
                            { Text(if (unreadTotal > 999) "999+" else unreadTotal.toString()) }
                        } else null,
                        selected = query.filter == JournalFilter.UNREAD && query.feedId == null && query.folderId == null,
                        onClick = {
                            state.selectFeed(null)
                            state.setFilter(JournalFilter.UNREAD)
                            coroutines.launch { listState.scrollToItem(0) }
                            coroutines.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(itemPad),
                    )
                    NavigationDrawerItem(
                        label = { Text("Все статьи") },
                        icon = {
                            Icon(
                                imageVector = AllArticlesIconVector,
                                contentDescription = null,
                                modifier = Modifier.size(Dimensions.FloatingBarIcon),
                            )
                        },
                        selected = query.filter == JournalFilter.ALL && query.feedId == null && query.folderId == null,
                        onClick = {
                            state.selectFeed(null)
                            state.setFilter(JournalFilter.ALL)
                            coroutines.launch { listState.scrollToItem(0) }
                            coroutines.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(itemPad),
                    )
                    NavigationDrawerItem(
                        label = { Text("Звёзды") },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Star,
                                contentDescription = null,
                                modifier = Modifier.size(Dimensions.FloatingBarIcon),
                            )
                        },
                        selected = query.filter == JournalFilter.STARRED && query.feedId == null && query.folderId == null,
                        onClick = {
                            state.selectFeed(null)
                            state.setFilter(JournalFilter.STARRED)
                            coroutines.launch { listState.scrollToItem(0) }
                            coroutines.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(itemPad),
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = Dimensions.Gap))

                    NavigationDrawerItem(
                        label = { Text("Подписки и OPML") },
                        icon = {
                            Icon(
                                imageVector = BookmarkIconVector,
                                contentDescription = null,
                                modifier = Modifier.size(Dimensions.FloatingBarIcon),
                            )
                        },
                        selected = false,
                        onClick = {
                            coroutines.launch { drawerState.close() }
                            onOpenSubscriptions()
                        },
                        modifier = Modifier.padding(itemPad),
                    )
                    NavigationDrawerItem(
                        label = { Text("Настройки") },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(Dimensions.FloatingBarIcon),
                            )
                        },
                        selected = false,
                        onClick = {
                            coroutines.launch { drawerState.close() }
                            onOpenSettings()
                        },
                        modifier = Modifier.padding(itemPad),
                    )

                    // Быстрый тумблер полноэкранного режима прямо в шторке.
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                coroutines.launch { app.settings.setFullscreen(!ui.fullscreen) }
                            }
                            .padding(horizontal = Dimensions.ScreenWide, vertical = Dimensions.Gap),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Полный экран",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Switch(
                            checked = ui.fullscreen,
                            onCheckedChange = { enabled ->
                                coroutines.launch { app.settings.setFullscreen(enabled) }
                            },
                        )
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = Dimensions.Gap))
                    if (trackedTopics.isNotEmpty()) {
                        val trackedScheme = MaterialTheme.colorScheme
                        val isTrackedFolderSelected = query.trackedOnly
                        Surface(
                            shape = CircleShape,
                            color = if (isTrackedFolderSelected) trackedScheme.secondaryContainer else Color.Transparent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Dimensions.CardPadding, vertical = Dimensions.GapTiny),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = Dimensions.Touch)
                                    .combinedClickable(
                                        onClick = {
                                            state.selectTrackedFolder()
                                            coroutines.launch { listState.scrollToItem(0) }
                                            coroutines.launch { drawerState.close() }
                                        },
                                        onLongClick = { trackedFolderExpanded = !trackedFolderExpanded },
                                    )
                                    .padding(start = Dimensions.GapHalf, end = Dimensions.GapHalf),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = { trackedFolderExpanded = !trackedFolderExpanded },
                                    modifier = Modifier.size(Dimensions.IconBadge),
                                ) {
                                    Icon(
                                        imageVector = if (trackedFolderExpanded) Icons.Default.KeyboardArrowDown
                                        else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = if (trackedFolderExpanded) "Свернуть" else "Раскрыть",
                                        tint = if (isTrackedFolderSelected) trackedScheme.onSecondaryContainer else trackedScheme.onSurfaceVariant,
                                        modifier = Modifier.size(Dimensions.FloatingBarIcon),
                                    )
                                }
                                Text(
                                    text = "Отслеживаемые",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isTrackedFolderSelected) trackedScheme.onSecondaryContainer else trackedScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (trackedUnreadTotal > 0) {
                                    Spacer(Modifier.width(Dimensions.GapHalf))
                                    Text(
                                        text = if (trackedUnreadTotal > 99) "99+" else trackedUnreadTotal.toString(),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isTrackedFolderSelected) trackedScheme.onSecondaryContainer else trackedScheme.primary,
                                    )
                                }
                                IconButton(
                                    onClick = { showNewTrackedTopicSheet = true },
                                    modifier = Modifier.size(Dimensions.IconBadge),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Новый сюжет",
                                        tint = if (isTrackedFolderSelected) trackedScheme.onSecondaryContainer else trackedScheme.onSurfaceVariant,
                                        modifier = Modifier.size(Dimensions.FloatingBarIcon),
                                    )
                                }
                            }
                        }
                        if (trackedFolderExpanded) {
                            for (topic in trackedTopics) {
                                val topicUnread = unreadByFeed[topic.feedId] ?: 0
                                val isTopicSelected = query.feedId == topic.feedId
                                Surface(
                                    shape = CircleShape,
                                    color = if (isTopicSelected) trackedScheme.secondaryContainer else Color.Transparent,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = Dimensions.ScreenWide,
                                            end = Dimensions.CardPadding,
                                            top = Dimensions.GapTiny,
                                            bottom = Dimensions.GapTiny,
                                        ),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = Dimensions.Touch)
                                            .clip(CircleShape)
                                            .combinedClickable(
                                                onClick = {
                                                    state.selectTrackedTopic(topic.feedId)
                                                    coroutines.launch { listState.scrollToItem(0) }
                                                    coroutines.launch { drawerState.close() }
                                                },
                                                onLongClick = { drawerTopicSheet = topic },
                                            )
                                            .padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = topic.title,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (isTopicSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = if (isTopicSelected) trackedScheme.onSecondaryContainer
                                            else if (topic.isActive) trackedScheme.onSurfaceVariant
                                            else trackedScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (!topic.isActive) {
                                            Spacer(Modifier.width(Dimensions.GapHalf))
                                            Text(
                                                text = "пауза",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = trackedScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                            )
                                        }
                                        if (topicUnread > 0) {
                                            Spacer(Modifier.width(Dimensions.Gap))
                                            Text(
                                                text = topicUnread.toString(),
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = if (isTopicSelected) trackedScheme.onSecondaryContainer else trackedScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = Dimensions.Gap))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = Dimensions.Screen, end = Dimensions.GapHalf, top = Dimensions.GapTiny, bottom = Dimensions.GapTiny),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Категории и каналы",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { drawerShowAddFolder = true },
                            modifier = Modifier.size(Dimensions.IconBadge),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Новая папка",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(Dimensions.FloatingBarIcon),
                            )
                        }
                        if (sortedFolders.size > 1) {
                            IconButton(
                                onClick = { drawerShowSortFolders = true },
                                modifier = Modifier.size(Dimensions.IconBadge),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "Сортировка папок",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(Dimensions.FloatingBarIcon),
                                )
                            }
                        }
                    }
                    if (sortedFolders.isNotEmpty() || feeds.isNotEmpty()) {
                        for (folder in sortedFolders) {
                            val inFolder = feeds.filter { it.folderId == folder.id }
                            val folderUnread = if (ui.unreadBadgeFolders) {
                                inFolder.sumOf { unreadByFeed[it.id] ?: 0 }
                            } else 0
                            val isExpanded = folder.id in expandedFolders
                            val isSelected = query.folderId == folder.id
                            val scheme = MaterialTheme.colorScheme

                            Surface(
                                shape = CircleShape,
                                color = if (isSelected) scheme.secondaryContainer else Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Dimensions.CardPadding, vertical = Dimensions.GapTiny),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = Dimensions.Touch)
                                        .combinedClickable(
                                            onClick = {
                                                state.selectFolder(folder.id)
                                                coroutines.launch { listState.scrollToItem(0) }
                                                coroutines.launch { drawerState.close() }
                                            },
                                            onLongClick = { drawerFolderSheet = folder },
                                        )
                                        .padding(start = Dimensions.GapHalf, end = Dimensions.CardPadding),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    IconButton(
                                        onClick = {
                                            expandedFolders = if (isExpanded) {
                                                expandedFolders - folder.id
                                            } else {
                                                expandedFolders + folder.id
                                            }
                                        },
                                        modifier = Modifier.size(Dimensions.IconBadge),
                                    ) {
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Default.KeyboardArrowDown
                                            else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = if (isExpanded) "Свернуть" else "Раскрыть",
                                            tint = if (isSelected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                            modifier = Modifier.size(Dimensions.FloatingBarIcon),
                                        )
                                    }
                                    Text(
                                        text = folder.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                        color = if (isSelected) scheme.onSecondaryContainer else scheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (folderUnread > 0) {
                                        Spacer(Modifier.width(Dimensions.Gap))
                                        Text(
                                            text = folderUnread.toString(),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (isSelected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }

                            if (isExpanded) {
                                for (feed in inFolder) {
                                    DrawerFeedRow(
                                        feed = feed,
                                        unread = if (ui.unreadBadgeFeeds) unreadByFeed[feed.id] ?: 0 else 0,
                                        selected = query.feedId == feed.id,
                                        indented = true,
                                        onClick = {
                                            state.selectFeed(feed.id)
                                            coroutines.launch { listState.scrollToItem(0) }
                                            coroutines.launch { drawerState.close() }
                                        },
                                        onLongClick = { drawerFeedSheet = feed },
                                    )
                                }
                            }
                        }

                        if (uncategorizedFeeds.isNotEmpty()) {
                            if (sortedFolders.isNotEmpty()) {
                                Text(
                                    text = "Без категории",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(
                                        start = Dimensions.Screen,
                                        top = Dimensions.CardPadding,
                                        bottom = Dimensions.GapHalf,
                                    ),
                                )
                            }
                            for (feed in uncategorizedFeeds) {
                                DrawerFeedRow(
                                    feed = feed,
                                    unread = if (ui.unreadBadgeFeeds) unreadByFeed[feed.id] ?: 0 else 0,
                                    selected = query.feedId == feed.id,
                                    indented = false,
                                    onClick = {
                                        state.selectFeed(feed.id)
                                        coroutines.launch { listState.scrollToItem(0) }
                                        coroutines.launch { drawerState.close() }
                                    },
                                    onLongClick = { drawerFeedSheet = feed },
                                )
                            }
                        }
                    }
                }
            }
        },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            val topBarContent: @Composable (Modifier) -> Unit = { barMod ->
                Row(
                    modifier = barMod
                        .fillMaxWidth()
                        .height(Dimensions.TopBarHeight)
                        .padding(horizontal = Dimensions.GapHalf),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { coroutines.launch { drawerState.open() } }) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = "Меню",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                            if (trackedUnreadTotal > 0 && ui.unreadBadgeFolders) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                        }
                    }
                    Text(
                        text = screenTitle,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = Dimensions.Gap),
                    )
                    IconButton(onClick = onOpenSearch) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Поиск",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    IconButton(onClick = { triggerMarkAllRead() }) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Прочитать всё",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            Column(modifier = Modifier.fillMaxSize()) {
                // В обычном режиме шапка стоит над лентой; в полноэкранном — исчезает полностью,
                // контент занимает 100 % экрана от самого верхнего края.
                if (!ui.fullscreen) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding(),
                    ) {
                        topBarContent(Modifier)
                    }
                }

                RefreshStrip(
                    running = refresh.running,
                    done = refresh.done,
                    total = refresh.total,
                    newArticles = refresh.newArticles,
                    reduceMotion = ui.reduceMotion,
                )

                PullToRefreshBox(
                    isRefreshing = refresh.running || trackingChecking,
                    onRefresh = {
                        if (query.trackedOnly || activeTrackedTopic != null) {
                            coroutines.launch {
                                val res = app.runTrackedTopicsCheck(
                                    force = true,
                                    onlyTopicId = activeTrackedTopic?.id,
                                )
                                val msg = if (res.totalNewArticles > 0) {
                                    "Найдено новых статей: ${res.totalNewArticles}"
                                } else {
                                    "Новых событий по сюжету нет"
                                }
                                snackbar.showSnackbar(msg)
                            }
                        } else {
                            state.refreshScope(state.currentScope())
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .horizontalSwipe(
                            key = "journal-horiz-${ui.journalSwipeLeft}-${ui.journalSwipeRight}",
                            enabled = hasJournalHorizontal && (isMagazine || (Gestures.rowSwipeAction(ui.listSwipeStart) == RowSwipeAction.DISABLED &&
                                Gestures.rowSwipeAction(ui.listSwipeEnd) == RowSwipeAction.DISABLED)),
                            canTrigger = { !drawerState.isOpen && !listState.isScrollInProgress },
                            scrollPosition = {
                                packScrollPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                            },
                            onSwipe = { onJournalHorizontalSwipe(it) },
                        ),
                ) {
                    if (articles.isEmpty()) {
                        if (loaded) {
                            JournalEmptyState(
                                noFeeds = feeds.isEmpty(),
                                filter = query.filter,
                                onAddFeed = onOpenSubscriptions,
                                onRefresh = { state.refreshScope(RefreshScope.All) },
                            )
                        } else {
                            Box(Modifier.fillMaxSize())
                        }
                    } else if (isMagazine) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .edgeVerticalSwipe(
                                    key = "journal-magazine",
                                    enabled = hasBottomSwipe,
                                    atTop = { false },
                                    atBottom = { !listState.canScrollForward },
                                    canTrigger = { !drawerState.isOpen && !listState.isScrollInProgress },
                                    scrollPosition = {
                                        packScrollPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                                    },
                                    onSwipe = { if (it == SwipeDirection.UP) onListBottomSwipe() },
                                ),
                            contentPadding = PaddingValues(
                                top = if (ui.fullscreen) Dimensions.Gap else Dimensions.GapHalf,
                                bottom = if (ui.fullscreen && !fullscreenMenuOpen) Dimensions.PageBottom
                                else Dimensions.FloatingListBottom,
                            ),
                        ) {
                            items(count = magazineRows.size, key = { magazineRows[it].key }) { index ->
                                when (val row = magazineRows[index]) {
                                    is MagazineRow.FeedHeader -> Text(
                                        text = row.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = Dimensions.GridEdge,
                                                end = Dimensions.GridEdge,
                                                top = Dimensions.SectionTop,
                                                bottom = Dimensions.Gap,
                                            ),
                                    )

                                    is MagazineRow.Hero -> Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = Dimensions.GridEdge,
                                                end = Dimensions.GridEdge,
                                                bottom = Dimensions.GridRowGap,
                                            ),
                                    ) {
                                        ArticleHero(
                                            card = row.card,
                                            showTranslated = titlesOn && row.card.translatedLang == targetLang,
                                            onClick = { onOpenArticle(row.card.id) },
                                            onToggleRead = { state.toggleRead(row.card) },
                                            onToggleStar = { state.toggleStar(row.card) },
                                            onOpenInBrowser = { openInBrowser(row.card) },
                                            onShare = { shareCard(row.card) },
                                            onTrackTopic = { trackSheetArticleId = row.card.id },
                                            cardSize = ui.cardSize,
                                            cornerRadiusDp = ui.cardCornerRadius,
                                            shortenTitles = ui.shortenTitles,
                                            showImage = ui.listImages,
                                        )
                                    }

                                    is MagazineRow.Pair -> Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = Dimensions.GridEdge,
                                                end = Dimensions.GridEdge,
                                                bottom = Dimensions.GridRowGap,
                                            ),
                                        horizontalArrangement = Arrangement.spacedBy(Dimensions.GridGap),
                                    ) {
                                        ArticleGridTile(
                                            card = row.left,
                                            showTranslated = titlesOn && row.left.translatedLang == targetLang,
                                            onClick = { onOpenArticle(row.left.id) },
                                            onToggleRead = { state.toggleRead(row.left) },
                                            onToggleStar = { state.toggleStar(row.left) },
                                            onOpenInBrowser = { openInBrowser(row.left) },
                                            onShare = { shareCard(row.left) },
                                            onTrackTopic = { trackSheetArticleId = row.left.id },
                                            cornerRadiusDp = ui.cardCornerRadius,
                                            shortenTitles = ui.shortenTitles,
                                            showImage = ui.listImages,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (row.right != null) {
                                            ArticleGridTile(
                                                card = row.right,
                                                showTranslated = titlesOn && row.right.translatedLang == targetLang,
                                                onClick = { onOpenArticle(row.right.id) },
                                                onToggleRead = { state.toggleRead(row.right) },
                                                onToggleStar = { state.toggleStar(row.right) },
                                                onOpenInBrowser = { openInBrowser(row.right) },
                                                onShare = { shareCard(row.right) },
                                                onTrackTopic = { trackSheetArticleId = row.right.id },
                                                cornerRadiusDp = ui.cardCornerRadius,
                                                shortenTitles = ui.shortenTitles,
                                                showImage = ui.listImages,
                                                modifier = Modifier.weight(1f),
                                            )
                                        } else {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .edgeVerticalSwipe(
                                    key = "journal-list",
                                    enabled = hasBottomSwipe,
                                    atTop = { false },
                                    atBottom = { !listState.canScrollForward },
                                    canTrigger = { !drawerState.isOpen && !listState.isScrollInProgress },
                                    scrollPosition = {
                                        packScrollPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                                    },
                                    onSwipe = { if (it == SwipeDirection.UP) onListBottomSwipe() },
                                ),
                            contentPadding = PaddingValues(bottom = Dimensions.FloatingListBottom),
                        ) {
                            items(count = classicRows.size, key = { classicRows[it].key }) { index ->
                                when (val row = classicRows[index]) {
                                    is JournalRow.Feed -> Text(
                                        text = row.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = Dimensions.Screen,
                                                top = Dimensions.SectionTop,
                                                bottom = Dimensions.GapHalf,
                                            ),
                                    )

                                    is JournalRow.Day -> Text(
                                        text = dayLabel(row.day),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                start = Dimensions.Screen,
                                                top = Dimensions.SectionTop,
                                                bottom = Dimensions.GapHalf,
                                            ),
                                    )

                                    is JournalRow.Card -> {
                                        val startAction = Gestures.rowSwipeAction(ui.listSwipeStart)
                                        val endAction = Gestures.rowSwipeAction(ui.listSwipeEnd)
                                        SwipeableRow(
                                            startAction = startAction,
                                            endAction = endAction,
                                            onAction = { onRowSwipe(row.card, it) },
                                        ) {
                                            ArticleRow(
                                                card = row.card,
                                                showTranslated = titlesOn && row.card.translatedLang == targetLang,
                                                onClick = { onOpenArticle(row.card.id) },
                                                onToggleRead = { state.toggleRead(row.card) },
                                                onToggleStar = { state.toggleStar(row.card) },
                                                layout = ui.listLayout,
                                                cardSize = ui.cardSize,
                                                shortenTitles = ui.shortenTitles,
                                                showImage = ui.listImages,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // В полноэкранном режиме верхняя панель всплывает поверх контента при раскрытии.
            AnimatedVisibility(
                visible = ui.fullscreen && fullscreenMenuOpen,
                enter = slideInVertically { -it } + fadeIn(),
                exit = slideOutVertically { -it } + fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
                    shadowElevation = Dimensions.Gap,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(modifier = Modifier.padding(top = Dimensions.Gap)) {
                        topBarContent(Modifier)
                    }
                }
            }

            // Нижнее меню: в полноэкранном режиме свёрнуто в компактную кнопку у левого края;
            // по нажатию разворачиваются и нижняя капсула, и верхняя панель.
            if (ui.fullscreen && !fullscreenMenuOpen) {
                CollapsedEdgeButton(
                    contentDescription = "Показать меню",
                    onClick = { fullscreenMenuOpen = true },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = Dimensions.GridEdge, bottom = Dimensions.FloatingBarBottom),
                ) {
                    when (query.filter) {
                        JournalFilter.STARRED -> Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(Dimensions.FloatingBarIcon),
                        )
                        JournalFilter.UNREAD -> Box(
                            modifier = Modifier
                                .size(Dimensions.UnreadDotPill)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.onSurface),
                        )
                        JournalFilter.ALL -> Icon(
                            imageVector = AllArticlesIconVector,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(Dimensions.FloatingBarIcon),
                        )
                    }
                }
            } else {
                FloatingJournalPill(
                    activeFilter = query.filter,
                    onSelectFilter = { filter ->
                        state.setFilter(filter)
                        coroutines.launch { listState.scrollToItem(0) }
                    },
                    onOpenSubscriptions = onOpenSubscriptions,
                    onCollapse = if (ui.fullscreen) ({ fullscreenMenuOpen = false }) else null,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .then(if (ui.fullscreen) Modifier else Modifier.navigationBarsPadding())
                        .padding(bottom = Dimensions.FloatingBarBottom),
                )
            }
        }
    }

    // Быстрое управление папками прямо из боковой шторки (создание, сортировка, долгий тап).
    if (drawerShowAddFolder) {
        MinisInputSheet(
            title = "Новая папка",
            label = "Название папки",
            initial = "",
            confirmLabel = "Создать",
            onDismiss = { drawerShowAddFolder = false },
            onConfirm = { name ->
                val clean = name.trim()
                drawerShowAddFolder = false
                if (clean.isNotEmpty()) {
                    app.appScope.launch {
                        if (app.feedRepository.folderList().any { it.name.equals(clean, ignoreCase = true) }) {
                            snackbar.showSnackbar("Папка «$clean» уже есть")
                        } else {
                            app.feedRepository.addFolder(clean)
                            snackbar.showSnackbar("Папка создана: $clean")
                        }
                    }
                }
            },
        )
    }

    if (drawerShowSortFolders) {
        MinisActionSheet(
            title = "Сортировка папок",
            subtitle = "Порядок сохраняется в шторке и в подписках",
            onDismiss = { drawerShowSortFolders = false },
            actions = listOf(
                SheetAction(
                    title = "По алфавиту (А → Я)",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = {
                        app.appScope.launch {
                            app.feedRepository.sortFolders(FeedRepository.FolderSort.NAME_ASC, feeds, unreadByFeed)
                            snackbar.showSnackbar("Папки отсортированы (А → Я)")
                        }
                    },
                ),
                SheetAction(
                    title = "По алфавиту (Я → А)",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = {
                        app.appScope.launch {
                            app.feedRepository.sortFolders(FeedRepository.FolderSort.NAME_DESC, feeds, unreadByFeed)
                            snackbar.showSnackbar("Папки отсортированы (Я → А)")
                        }
                    },
                ),
                SheetAction(
                    title = "По числу непрочитанных",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = {
                        app.appScope.launch {
                            app.feedRepository.sortFolders(FeedRepository.FolderSort.UNREAD_DESC, feeds, unreadByFeed)
                            snackbar.showSnackbar("Папки отсортированы по непрочитанным")
                        }
                    },
                ),
                SheetAction(
                    title = "По количеству каналов",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = {
                        app.appScope.launch {
                            app.feedRepository.sortFolders(FeedRepository.FolderSort.FEEDS_DESC, feeds, unreadByFeed)
                            snackbar.showSnackbar("Папки отсортированы по числу каналов")
                        }
                    },
                ),
            ),
        )
    }

    drawerFolderSheet?.let { folder ->
        val idx = sortedFolders.indexOfFirst { it.id == folder.id }
        val actions = buildList {
            if (idx > 0) {
                add(
                    SheetAction(
                        title = "Переместить выше",
                        icon = Icons.Default.KeyboardArrowUp,
                        onClick = {
                            app.appScope.launch { app.feedRepository.moveFolder(folder.id, -1) }
                        },
                    )
                )
            }
            if (idx in 0 until sortedFolders.lastIndex) {
                add(
                    SheetAction(
                        title = "Переместить ниже",
                        icon = Icons.Default.KeyboardArrowDown,
                        onClick = {
                            app.appScope.launch { app.feedRepository.moveFolder(folder.id, +1) }
                        },
                    )
                )
            }
            add(
                SheetAction(
                    title = "Переименовать папку",
                    icon = Icons.Default.Edit,
                    onClick = { drawerRenameFolder = folder },
                )
            )
            add(
                SheetAction(
                    title = "Удалить папку",
                    subtitle = "Каналы останутся в «Без категории»",
                    icon = Icons.Default.Delete,
                    destructive = true,
                    onClick = { drawerDeleteFolder = folder },
                )
            )
        }
        MinisActionSheet(
            title = folder.name,
            subtitle = "Действия с папкой",
            onDismiss = { drawerFolderSheet = null },
            actions = actions,
        )
    }

    drawerRenameFolder?.let { folder ->
        MinisInputSheet(
            title = "Переименовать папку",
            label = "Название",
            initial = folder.name,
            confirmLabel = "Сохранить",
            onDismiss = { drawerRenameFolder = null },
            onConfirm = { name ->
                val clean = name.trim()
                drawerRenameFolder = null
                if (clean.isNotEmpty()) {
                    app.appScope.launch { app.feedRepository.renameFolder(folder, clean) }
                }
            },
        )
    }

    drawerDeleteFolder?.let { folder ->
        MinisConfirmSheet(
            title = "Удалить папку «${folder.name}»?",
            message = "Каналы останутся, но будут в списке «Без категории».",
            confirmLabel = "Удалить",
            destructive = true,
            onDismiss = { drawerDeleteFolder = null },
            onConfirm = {
                app.appScope.launch {
                    if (query.folderId == folder.id) state.selectFolder(null)
                    app.feedRepository.deleteFolder(folder.id)
                    snackbar.showSnackbar("Папка удалена: ${folder.name}")
                }
            },
        )
    }

    // Быстрое управление каналом прямо из боковой шторки (долгий тап по каналу).
    drawerFeedSheet?.let { feed ->
        val actions = buildList {
            if (feed.folderId != null) {
                add(
                    SheetAction(
                        title = "Убрать из категории",
                        subtitle = "Канал останется в списке «Без категории»",
                        icon = Icons.Default.Clear,
                        onClick = {
                            app.appScope.launch {
                                app.feedRepository.moveFeed(feed.id, null)
                                snackbar.showSnackbar("Канал убран из категории")
                            }
                        },
                    )
                )
            }
            add(
                SheetAction(
                    title = "Перенести в категорию",
                    icon = Icons.AutoMirrored.Filled.ArrowForward,
                    onClick = { drawerMoveFeed = feed },
                )
            )
            add(
                SheetAction(
                    title = "Удалить канал",
                    subtitle = "Отписаться и удалить все статьи этого канала",
                    icon = Icons.Default.Delete,
                    destructive = true,
                    onClick = { drawerDeleteFeed = feed },
                )
            )
        }
        MinisActionSheet(
            title = feed.title?.takeIf { it.isNotBlank() } ?: feed.url,
            subtitle = feed.url,
            onDismiss = { drawerFeedSheet = null },
            actions = actions,
        )
    }

    drawerMoveFeed?.let { feed ->
        val options = listOf("Без категории" to (feed.folderId == null)) +
            sortedFolders.map { it.name to (feed.folderId == it.id) }
        MinisChoiceSheet(
            title = "Перенести в категорию",
            options = options,
            onDismiss = { drawerMoveFeed = null },
            onSelect = { idx ->
                val targetId = if (idx == 0) null else sortedFolders.getOrNull(idx - 1)?.id
                app.appScope.launch {
                    app.feedRepository.moveFeed(feed.id, targetId)
                    snackbar.showSnackbar("Категория обновлена")
                }
            },
        )
    }

    drawerDeleteFeed?.let { feed ->
        MinisConfirmSheet(
            title = "Удалить канал?",
            message = "«${feed.title ?: feed.url}» и все его статьи будут удалены.",
            confirmLabel = "Удалить",
            destructive = true,
            onDismiss = { drawerDeleteFeed = null },
            onConfirm = {
                app.appScope.launch {
                    app.feedRepository.deleteFeed(feed.id)
                    snackbar.showSnackbar("Канал удалён")
                }
            },
        )
    }

    // Шторки управления отслеживаемыми новостными сюжетами.
    if (trackSheetArticleId != null || showNewTrackedTopicSheet || editingTrackedTopic != null) {
        TrackTopicSheet(
            app = app,
            sourceArticleId = trackSheetArticleId,
            editing = editingTrackedTopic,
            onDismiss = {
                trackSheetArticleId = null
                showNewTrackedTopicSheet = false
                editingTrackedTopic = null
            },
            onSaved = { saved ->
                val wasEdit = editingTrackedTopic != null
                trackSheetArticleId = null
                showNewTrackedTopicSheet = false
                editingTrackedTopic = null
                coroutines.launch {
                    snackbar.showSnackbar(
                        if (wasEdit) "Настройки сюжета «${saved.title}» сохранены"
                        else "Сюжет «${saved.title}» добавлен в «Отслеживаемые»"
                    )
                }
            },
        )
    }

    drawerTopicSheet?.let { topic ->
        val subtitle = buildString {
            append("Запрос: ").append(topic.query)
            if (!topic.queryEn.isNullOrBlank()) append(" / ").append(topic.queryEn)
            if (!topic.lastNote.isNullOrBlank()) append(" · ").append(topic.lastNote)
        }
        MinisActionSheet(
            title = topic.title,
            subtitle = subtitle,
            onDismiss = { drawerTopicSheet = null },
            actions = listOf(
                SheetAction(
                    title = "Проверить сейчас",
                    subtitle = "Найти свежие новости и обновить хронику",
                    icon = Icons.Default.Refresh,
                    enabled = !trackingChecking,
                    onClick = {
                        coroutines.launch {
                            val res = app.runTrackedTopicsCheck(force = true, onlyTopicId = topic.id)
                            val msg = if (res.totalNewArticles > 0) {
                                "Добавлено статей: ${res.totalNewArticles}"
                            } else {
                                "Новых событий по «${topic.title}» нет"
                            }
                            snackbar.showSnackbar(msg)
                        }
                    },
                ),
                SheetAction(
                    title = if (topic.isActive) "Приостановить" else "Возобновить",
                    subtitle = if (topic.isActive) "Хроника сохранится, поиск будет на паузе" else "Продолжить ежедневную проверку",
                    icon = Icons.Default.Notifications,
                    onClick = {
                        app.appScope.launch {
                            app.trackedTopics.setActive(topic.id, !topic.isActive)
                            snackbar.showSnackbar(
                                if (topic.isActive) "Сюжет на паузе" else "Отслеживание возобновлено"
                            )
                        }
                    },
                ),
                SheetAction(
                    title = "Настроить запрос и срок",
                    icon = Icons.Default.Edit,
                    onClick = { editingTrackedTopic = topic },
                ),
                SheetAction(
                    title = "Сохранить хронику на диск (.md)",
                    subtitle = "Выбрать папку и сохранить всю историю фактов",
                    icon = Icons.Default.Share,
                    onClick = { exportChronicle(topic, deleteAfterSave = false) },
                ),
                SheetAction(
                    title = "Завершить отслеживание",
                    subtitle = "Удалить сюжет (с возможностью сохранить хронику)",
                    icon = Icons.Default.Delete,
                    destructive = true,
                    onClick = { finishTopicSheet = topic },
                ),
            ),
        )
    }

    finishTopicSheet?.let { topic ->
        FinishTopicSheet(
            topic = topic,
            onDismiss = { finishTopicSheet = null },
            onSaveAndDelete = { exportChronicle(topic, deleteAfterSave = true) },
            onDeleteOnly = {
                app.appScope.launch {
                    app.trackedTopics.deleteTopic(topic.id)
                    snackbar.showSnackbar("Сюжет «${topic.title}» завершён")
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerFeedRow(
    feed: FeedEntity,
    unread: Int,
    selected: Boolean,
    indented: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val title = feed.title?.takeIf { it.isNotBlank() } ?: feed.url
    Surface(
        shape = CircleShape,
        color = if (selected) scheme.secondaryContainer else Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (indented) Dimensions.ScreenWide else Dimensions.CardPadding,
                end = Dimensions.CardPadding,
                top = Dimensions.GapTiny,
                bottom = Dimensions.GapTiny,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Dimensions.Touch)
                .clip(CircleShape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (unread > 0) {
                Spacer(Modifier.width(Dimensions.Gap))
                Text(
                    text = unread.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun JournalEmptyState(
    noFeeds: Boolean,
    filter: JournalFilter,
    onAddFeed: () -> Unit,
    onRefresh: () -> Unit,
) {
    val modifier = Modifier
        .fillMaxSize()
        .padding(bottom = Dimensions.FloatingListBottom)
    when {
        noFeeds -> EmptyState(
            icon = Icons.Default.AddCircle,
            title = "Каналов пока нет",
            text = "Добавьте канал или импортируйте готовый список подписок из OPML.",
            actionLabel = "Добавить канал или OPML",
            onAction = onAddFeed,
            modifier = modifier,
        )

        filter == JournalFilter.UNREAD -> EmptyState(
            icon = Icons.Default.CheckCircle,
            title = "Непрочитанных нет",
            text = "Все статьи прочитаны. Новые появятся после обновления.",
            actionLabel = "Обновить",
            onAction = onRefresh,
            modifier = modifier,
        )

        filter == JournalFilter.STARRED -> EmptyState(
            icon = Icons.Default.Star,
            title = "Звёзд пока нет",
            text = "Отметьте звездой статьи, к которым хотите вернуться.",
            actionLabel = "Обновить",
            onAction = onRefresh,
            modifier = modifier,
        )

        else -> EmptyState(
            icon = Icons.AutoMirrored.Filled.List,
            title = "Статей нет",
            text = "В ленте пока пусто. Обновите её — новые статьи появятся здесь.",
            actionLabel = "Обновить",
            onAction = onRefresh,
            modifier = modifier,
        )
    }
}

/** Текст ошибки обновления с точными названиями не обновившихся каналов. */
internal fun formatRefreshFailure(failedFeeds: List<String>, failures: Int): String {
    val names = failedFeeds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    return when {
        names.size == 1 -> "Не обновился: ${names.first()}"
        names.size in 2..3 -> "Не обновились: ${names.joinToString(", ")}"
        names.size > 3 -> "Не обновились: ${names.take(2).joinToString(", ")} и ещё ${names.size - 2}"
        failures == 1 -> "Канал не обновился"
        else -> "Не обновились каналы: $failures"
    }
}
