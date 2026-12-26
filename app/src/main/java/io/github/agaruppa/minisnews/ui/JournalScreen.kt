package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.db.ArticleCard
import io.github.agaruppa.minisnews.refresh.RefreshScope
import io.github.agaruppa.minisnews.ui.theme.Dimensions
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
 *
 * Корень вкладки «Журнал»: крупная шапка с «Прочитать всё» и «Обновить», поиск и подписки
 * ушли в нижнюю навигацию ([MinisTab]). [listState] поднят в [AppNav] — позиция списка
 * переживает переходы на другие вкладки и в статью.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JournalScreen(
    app: App,
    state: JournalState,
    onOpenArticle: (Long) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    /** Переход в «Подписки» из пустого журнала (кнопка «Добавить канал»). */
    onOpenSubscriptions: () -> Unit = {},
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

    // Ошибка обновления: прогон закончился с отказами (RefreshState.failures) — снекбар
    // с «Повторить», повтор обновляет всю ленту. Молча ошибку не теряем.
    var wasRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refresh.running, refresh.failures) {
        if (wasRefreshing && !refresh.running && refresh.failures > 0) {
            val result = snackbar.showSnackbar(
                message = if (refresh.failures == 1) "Канал не обновился"
                else "Не обновились каналы: ${refresh.failures}",
                actionLabel = "Повторить",
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) state.refreshScope(RefreshScope.All)
        }
        wasRefreshing = refresh.running
    }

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

    val scrollBehavior = rememberMinisTopBarScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MinisMediumTopAppBar(
                title = "Лента",
                badgeCount = if (ui.unreadBadgePanel) unreadTotal else 0,
                scrollBehavior = scrollBehavior,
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
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Полоса обновления: тонкий индикатор + счётчик «N из M» (при «Уменьшить
            // анимацию» — только счётчик).
            RefreshStrip(
                running = refresh.running,
                done = refresh.done,
                total = refresh.total,
                newArticles = refresh.newArticles,
                reduceMotion = ui.reduceMotion,
            )
            // фильтр «Все / Непрочитанные / Звёзды»
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
                horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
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

            // Потянуть вниз — обновить текущую область (всю ленту, папку или канал).
            PullToRefreshBox(
                isRefreshing = refresh.running,
                onRefresh = { state.refreshScope(state.currentScope()) },
                modifier = Modifier.fillMaxSize(),
            ) {
                if (articles.isEmpty()) {
                    JournalEmptyState(
                        noFeeds = feeds.isEmpty(),
                        filter = query.filter,
                        onAddFeed = onOpenSubscriptions,
                        onRefresh = { state.refreshScope(RefreshScope.All) },
                    )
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
                        contentPadding = PaddingValues(bottom = Dimensions.PageBottom),
                    ) {
                        items(count = rows.size, key = { rows[it].key }) { index ->
                            when (val row = rows[index]) {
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

                                // Карточка сама отделена от соседей зазором 8 dp — разделителя нет.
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
    }
}

/**
 * Пустой журнал: причина и что с этим делать. Без каналов — «Добавить канал» ведёт
 * в «Подписки», в остальных случаях предлагаем обновить ленту.
 */
@Composable
private fun JournalEmptyState(
    noFeeds: Boolean,
    filter: JournalFilter,
    onAddFeed: () -> Unit,
    onRefresh: () -> Unit,
) {
    val modifier = Modifier.fillMaxSize()
    when {
        noFeeds -> EmptyState(
            icon = Icons.Default.AddCircle,
            title = "Каналов пока нет",
            text = "Добавьте канал в «Подписках» — лента наполнится статьями.",
            actionLabel = "Добавить канал",
            onAction = onAddFeed,
            secondaryLabel = "Обновить",
            onSecondary = onRefresh,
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
