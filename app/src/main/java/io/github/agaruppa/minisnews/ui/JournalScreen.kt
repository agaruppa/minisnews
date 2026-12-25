package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.db.ArticleCard
import io.github.agaruppa.minisnews.refresh.RefreshScope
import kotlinx.coroutines.launch

/** Строка списка журнала: заголовок дня или карточка статьи. */
private sealed interface JournalRow {
    val key: String

    data class Day(val day: Int) : JournalRow {
        override val key: String get() = "day-$day"
    }

    /** Заголовок канала при сортировке «по каналу» (5.2). */
    data class Feed(val feedId: Long, val title: String) : JournalRow {
        override val key: String get() = "feed-$feedId"
    }

    data class Card(val card: ArticleCard) : JournalRow {
        override val key: String get() = "card-${card.id}"
    }
}

/**
 * Лента-журнал (3.1): группировка по дням, карточки статей, фильтр «Все / Непрочитанные /
 * Звёзды», выбор папки/канала, LIMIT + подгрузка старых при прокрутке, полоса обновления.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JournalScreen(
    app: App,
    state: JournalState,
    onOpenArticle: (Long) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val articles by state.articles.collectAsStateWithLifecycle()
    val query by state.query.collectAsStateWithLifecycle()
    val feeds by state.feeds.collectAsStateWithLifecycle()
    val folders by state.folders.collectAsStateWithLifecycle()
    val unreadByFeed by state.unreadByFeed.collectAsStateWithLifecycle()
    val unreadTotal by state.unreadTotal.collectAsStateWithLifecycle()
    val refresh by state.refresh.collectAsStateWithLifecycle()
    val titlesOn by state.translateTitles.collectAsStateWithLifecycle()
    val targetLang by state.translateLang.collectAsStateWithLifecycle()
    // Настройки списка статей (5.2).
    val ui by state.uiSettings.collectAsStateWithLifecycle()
    // Сброс фильтра при удалении выбранного канала/папки: собирается, пока экран в композиции.
    state.selectionGuard.collectAsStateWithLifecycle()
    var scopeMenu by remember { mutableStateOf(false) }
    var refreshMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val coroutines = rememberCoroutineScope()

    /** «Открыть в браузере» свайпом строки (этап 6a). */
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

    /** «Поделиться» свайпом строки: стандартный ACTION_SEND с заголовком и ссылкой. */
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

    /** Действие свайпа по строке (настройки `list_swipe_start` / `list_swipe_end`). */
    fun onRowSwipe(card: ArticleCard, action: RowSwipeAction) {
        when (action) {
            RowSwipeAction.DISABLED -> Unit
            RowSwipeAction.TOGGLE_READ -> state.toggleRead(card)
            RowSwipeAction.TOGGLE_STAR -> state.toggleStar(card)
            RowSwipeAction.OPEN_IN_BROWSER -> openInBrowser(card)
            RowSwipeAction.SHARE -> shareCard(card)
        }
    }

    /** Свайп вверх у конца списка (настройка `list_swipe_bottom`). */
    fun onListBottomSwipe() {
        when (Gestures.listBottomAction(ui.listSwipeBottom)) {
            ListBottomAction.DISABLED -> Unit
            ListBottomAction.NEXT_FEED ->
                if (!state.selectNextFeed()) {
                    coroutines.launch { snackbar.showSnackbar("Каналов нет") }
                }
            ListBottomAction.MARK_ALL_READ -> {
                state.markAllRead()
                coroutines.launch { snackbar.showSnackbar("Отмечено прочитанным") }
            }
        }
    }

    LaunchedEffect(Unit) { state.refreshOnOpen() }

    val byFeed = ui.listSort == FeedRepository.SORT_FEED
    val rows: List<JournalRow> = remember(articles, byFeed) {
        val out = ArrayList<JournalRow>(articles.size + 8)
        var lastDay = Int.MIN_VALUE
        var lastFeed = Long.MIN_VALUE
        for (card in articles) {
            if (byFeed) {
                // «По каналу»: вместо дней — заголовки каналов.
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

    val listState = rememberLazyListState()
    // Догрузка старых только когда список реально длиннее экрана и прокручен к концу:
    // короткий список (всё влезло на экран) limit не растит.
    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            val visible = info.visibleItemsInfo
            val last = visible.lastOrNull()?.index ?: return@derivedStateOf false
            total > 0 && visible.size < total && last >= total - 4
        }
    }
    LaunchedEffect(nearEnd, rows.size) {
        // Догружать есть смысл, только если предыдущая страница пришла целиком.
        if (nearEnd && rows.isNotEmpty() && articles.size >= query.limit) state.loadMore()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (ui.unreadBadgePanel && unreadTotal > 0) "Лента · $unreadTotal" else "Лента",
                        fontWeight = FontWeight.Medium,
                    )
                },
                actions = {
                    IconButton(onClick = { state.markAllRead() }) {
                        Icon(Icons.Default.Done, contentDescription = "Прочитать всё")
                    }
                    Box {
                        IconButton(onClick = { refreshMenu = true }, enabled = !refresh.running) {
                            Icon(Icons.Default.Refresh, contentDescription = "Обновить")
                        }
                        DropdownMenu(expanded = refreshMenu, onDismissRequest = { refreshMenu = false }) {
                            val folderName = query.folderId?.let { id -> folders.firstOrNull { it.id == id }?.name }
                            val feedName = query.feedId?.let { id ->
                                feeds.firstOrNull { it.id == id }
                                    ?.let { it.title?.takeIf { t -> t.isNotBlank() } ?: it.url }
                            }
                            DropdownMenuItem(
                                text = { Text("Обновить всё") },
                                onClick = {
                                    refreshMenu = false
                                    state.refreshScope(RefreshScope.All)
                                },
                            )
                            if (folderName != null) {
                                DropdownMenuItem(
                                    text = { Text("Обновить папку «$folderName»") },
                                    onClick = {
                                        refreshMenu = false
                                        state.refreshScope(state.currentScope())
                                    },
                                )
                            }
                            if (feedName != null) {
                                DropdownMenuItem(
                                    text = { Text("Обновить канал «$feedName»") },
                                    onClick = {
                                        refreshMenu = false
                                        state.refreshScope(state.currentScope())
                                    },
                                )
                            }
                        }
                    }
                    IconButton(onClick = onOpenSearch) {
                        Icon(Icons.Default.Search, contentDescription = "Поиск")
                    }
                    IconButton(onClick = onOpenSubscriptions) {
                        Icon(Icons.Default.Menu, contentDescription = "Подписки")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Настройки")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (refresh.running) {
                // «Уменьшить анимацию» (5.4): без бегущей полосы, только текст.
                if (!ui.reduceMotion) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = "Обновление: ${refresh.done} из ${refresh.total}" +
                        if (refresh.newArticles > 0) ", новых ${refresh.newArticles}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            // фильтр «Все / Непрочитанные / Звёзды»
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (f in JournalFilter.entries) {
                    FilterChip(
                        selected = query.filter == f,
                        onClick = { state.setFilter(f) },
                        label = { Text(f.label) },
                    )
                }
                Box {
                    TextButton(onClick = { scopeMenu = true }) {
                        val scope = when {
                            query.feedId != null -> feeds.firstOrNull { it.id == query.feedId }
                                ?.let { it.title?.takeIf { t -> t.isNotBlank() } ?: it.url } ?: "Канал"

                            query.folderId != null -> folders.firstOrNull { it.id == query.folderId }?.name ?: "Папка"
                            else -> "Все каналы"
                        }
                        Text(scope)
                    }
                    DropdownMenu(expanded = scopeMenu, onDismissRequest = { scopeMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Все каналы") },
                            onClick = {
                                state.selectFeed(null)
                                scopeMenu = false
                            },
                        )
                        for (folder in folders) {
                            // Счётчик непрочитанных у папки (5.2): сумма по её каналам.
                            val folderUnread = if (ui.unreadBadgeFolders) {
                                feeds.filter { it.folderId == folder.id }.sumOf { unreadByFeed[it.id] ?: 0 }
                            } else 0
                            DropdownMenuItem(
                                text = {
                                    Text(if (folderUnread > 0) "Папка: ${folder.name} ($folderUnread)" else "Папка: ${folder.name}")
                                },
                                onClick = {
                                    state.selectFolder(folder.id)
                                    scopeMenu = false
                                },
                            )
                        }
                        for (feed in feeds) {
                            val title = feed.title?.takeIf { it.isNotBlank() } ?: feed.url
                            val unread = if (ui.unreadBadgeFeeds) unreadByFeed[feed.id] ?: 0 else 0
                            DropdownMenuItem(
                                text = { Text(if (unread > 0) "$title ($unread)" else title) },
                                onClick = {
                                    state.selectFeed(feed.id)
                                    scopeMenu = false
                                },
                            )
                        }
                    }
                }
            }
            HorizontalDivider()

            if (articles.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = when {
                            feeds.isEmpty() -> "Каналов пока нет. Откройте «Подписки» и добавьте канал."
                            query.filter == JournalFilter.UNREAD -> "Непрочитанных нет."
                            query.filter == JournalFilter.STARRED -> "Звёзд пока нет."
                            else -> "Статей нет. Обновите ленту кнопкой «Обновить»."
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        // Свайп вверх у конца списка (этап 6a): пока список можно прокрутить,
                        // жест забирает прокрутка, и действие не срабатывает.
                        .edgeVerticalSwipe(
                            key = "journal-list",
                            atTop = { false },
                            atBottom = { !listState.canScrollForward },
                            onSwipe = { if (it == SwipeDirection.UP) onListBottomSwipe() },
                        ),
                ) {
                    items(count = rows.size, key = { rows[it].key }) { index ->
                        when (val row = rows[index]) {
                            is JournalRow.Feed -> Text(
                                text = row.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, top = 14.dp, bottom = 6.dp),
                            )

                            is JournalRow.Day -> Text(
                                text = dayLabel(row.day),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, top = 14.dp, bottom = 6.dp),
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
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
