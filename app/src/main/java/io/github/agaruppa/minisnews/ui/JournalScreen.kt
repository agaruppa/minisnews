package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.db.ArticleCard
import io.github.agaruppa.minisnews.refresh.RefreshScope
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.launch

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
 * Главный экран журнала: тёмная журнальная сетка (hero-карточка + 2 колонки),
 * минимальная шапка без разделителей, боковая шторка источников и парящая нижняя капсула
 * переключения фильтров и перехода в подписки.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val query by state.query.collectAsStateWithLifecycle()
    val feeds by state.feeds.collectAsStateWithLifecycle()
    val folders by state.folders.collectAsStateWithLifecycle()
    val unreadByFeed by state.unreadByFeed.collectAsStateWithLifecycle()
    val unreadTotal by state.unreadTotal.collectAsStateWithLifecycle()
    val refresh by state.refresh.collectAsStateWithLifecycle()
    val titlesOn by state.translateTitles.collectAsStateWithLifecycle()
    val targetLang by state.translateLang.collectAsStateWithLifecycle()
    val ui by state.uiSettings.collectAsStateWithLifecycle()
    state.selectionGuard.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbar = LocalSnackbarHostState.current
    val coroutines = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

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

    val screenTitle = when {
        query.feedId != null -> feeds.firstOrNull { it.id == query.feedId }
            ?.let { it.title?.takeIf { t -> t.isNotBlank() } ?: it.url } ?: query.filter.label
        query.folderId != null -> folders.firstOrNull { it.id == query.folderId }?.name ?: query.filter.label
        else -> query.filter.label
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.widthIn(max = Dimensions.DrawerWidth),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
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
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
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
                            coroutines.launch {
                                drawerState.close()
                                listState.scrollToItem(0)
                            }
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
                            coroutines.launch {
                                drawerState.close()
                                listState.scrollToItem(0)
                            }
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
                            coroutines.launch {
                                drawerState.close()
                                listState.scrollToItem(0)
                            }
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

                    if (folders.isNotEmpty() || feeds.isNotEmpty()) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = Dimensions.Gap))
                        Text(
                            text = "Источники",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
                        )
                        if (folders.isNotEmpty()) {
                            for (folder in folders.sortedBy { it.position }) {
                                val folderUnread = if (ui.unreadBadgeFolders) {
                                    feeds.filter { it.folderId == folder.id }.sumOf { unreadByFeed[it.id] ?: 0 }
                                } else 0
                                NavigationDrawerItem(
                                    label = {
                                        Text(
                                            text = folder.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    },
                                    badge = if (folderUnread > 0) {
                                        { Text(folderUnread.toString()) }
                                    } else null,
                                    selected = query.folderId == folder.id,
                                    onClick = {
                                        state.selectFolder(folder.id)
                                        coroutines.launch {
                                            drawerState.close()
                                            listState.scrollToItem(0)
                                        }
                                    },
                                    modifier = Modifier.padding(itemPad),
                                )
                            }
                        }
                        for (feed in feeds) {
                            val title = feed.title?.takeIf { it.isNotBlank() } ?: feed.url
                            val unread = if (ui.unreadBadgeFeeds) unreadByFeed[feed.id] ?: 0 else 0
                            NavigationDrawerItem(
                                label = {
                                    Text(
                                        text = title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                badge = if (unread > 0) {
                                    { Text(unread.toString()) }
                                } else null,
                                selected = query.feedId == feed.id,
                                onClick = {
                                    state.selectFeed(feed.id)
                                    coroutines.launch {
                                        drawerState.close()
                                        listState.scrollToItem(0)
                                    }
                                },
                                modifier = Modifier.padding(itemPad),
                            )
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
            Column(modifier = Modifier.fillMaxSize()) {
                // Минимальная бесшовная шапка в цвет фона, без разделителя и чипсов.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .statusBarsPadding()
                        .height(Dimensions.TopBarHeight)
                        .padding(horizontal = Dimensions.GapHalf),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { coroutines.launch { drawerState.open() } }) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = "Меню",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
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
                    IconButton(
                        onClick = {
                            state.markAllRead()
                            coroutines.launch { snackbar.showSnackbar("Отмечено прочитанным") }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Прочитать всё",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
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
                    isRefreshing = refresh.running,
                    onRefresh = { state.refreshScope(state.currentScope()) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    if (articles.isEmpty()) {
                        JournalEmptyState(
                            noFeeds = feeds.isEmpty(),
                            filter = query.filter,
                            onAddFeed = onOpenSubscriptions,
                            onRefresh = { state.refreshScope(RefreshScope.All) },
                        )
                    } else if (isMagazine) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .edgeVerticalSwipe(
                                    key = "journal-magazine",
                                    atTop = { false },
                                    atBottom = { !listState.canScrollForward },
                                    onSwipe = { if (it == SwipeDirection.UP) onListBottomSwipe() },
                                ),
                            contentPadding = PaddingValues(
                                top = Dimensions.GapHalf,
                                bottom = Dimensions.FloatingListBottom,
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
                                            cardSize = ui.cardSize,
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
                                    atTop = { false },
                                    atBottom = { !listState.canScrollForward },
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

            // Парящая нижняя капсула переключения фильтра и перехода к подпискам.
            FloatingJournalPill(
                activeFilter = query.filter,
                onSelectFilter = { filter ->
                    state.setFilter(filter)
                    coroutines.launch { listState.scrollToItem(0) }
                },
                onOpenSubscriptions = onOpenSubscriptions,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = Dimensions.FloatingBarBottom),
            )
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
