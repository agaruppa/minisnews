package io.github.agaruppa.minisnews.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.FolderEntity
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Подписки (3.3), корень вкладки «Подписки»: каналы, сгруппированные по папкам; добавить
 * канал (URL или адрес сайта), переименовать, перенести в папку, удалить с подтверждением;
 * папки; импорт/экспорт OPML.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(app: App, onBack: (() -> Unit)? = null) {
    val state = remember {
        SubscriptionsState(
            repo = app.feedRepository,
            discovery = app.discovery,
            refreshManager = app.refreshManager,
            scope = app.appScope,
        )
    }
    val feeds by state.feeds.collectAsStateWithLifecycle()
    val loaded by state.loaded.collectAsStateWithLifecycle()
    val folders by state.folders.collectAsStateWithLifecycle()
    val unread by state.unreadByFeed.collectAsStateWithLifecycle()
    val today by state.todayCounts.collectAsStateWithLifecycle()
    val refresh by state.refresh.collectAsStateWithLifecycle()
    val adding by state.adding.collectAsStateWithLifecycle()
    val message by state.message.collectAsStateWithLifecycle()
    // «Уменьшить анимацию» (5.4): полоса обновления не бежит, остаётся только счётчик.
    val prefs by app.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    // Снэкбар один на приложение — состояние из AppNav (этап 3).
    val snackbar = LocalSnackbarHostState.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showAddFeed by remember { mutableStateOf(false) }
    var showAddFolder by remember { mutableStateOf(false) }
    var renameFeed by remember { mutableStateOf<FeedEntity?>(null) }
    var moveFeed by remember { mutableStateOf<FeedEntity?>(null) }
    var deleteFeed by remember { mutableStateOf<FeedEntity?>(null) }
    var renameFolder by remember { mutableStateOf<FolderEntity?>(null) }
    var deleteFolder by remember { mutableStateOf<FolderEntity?>(null) }
    var quotaFeed by remember { mutableStateOf<FeedEntity?>(null) }
    var showImportOpml by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSortFolders by remember { mutableStateOf(false) }
    var sheetFolder by remember { mutableStateOf<FolderEntity?>(null) }
    var sheetFeed by remember { mutableStateOf<FeedEntity?>(null) }

    val openOpml = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            app.appScope.launch {
                val res = withContext(Dispatchers.IO) {
                    OpmlImport.read(app, OpmlImport.Payload(uri = uri))
                }
                val xml = res.getOrNull()
                if (xml == null) {
                    state.say(ImportMessages.readFailed(res.exceptionOrNull()?.message))
                } else {
                    state.importOpml(xml)
                }
            }
        }
    }
    val saveOpml = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val xml = state.exportOpml()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(xml.toByteArray()) }
                        true
                    }.getOrDefault(false)
                }
                state.say(if (ok) "OPML сохранён" else "Не удалось сохранить файл")
            }
        }
    }

    // Импорт OPML — современная нижняя шторка: файл или буфер обмена.
    if (showImportOpml) {
        MinisActionSheet(
            title = "Импорт подписок",
            subtitle = "Файл .opml / .xml или список из буфера обмена",
            onDismiss = { showImportOpml = false },
            actions = listOf(
                SheetAction(
                    title = "Выбрать файл .opml / .xml",
                    subtitle = "Открыть из «Загрузок» или облака",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = { openOpml.launch("*/*") },
                ),
                SheetAction(
                    title = "Вставить из буфера обмена",
                    subtitle = "Скопированный XML-текст подписок",
                    icon = Icons.Default.Add,
                    onClick = {
                        val text = OpmlImport.readClipboard(context)
                        if (text.isNullOrBlank()) state.say(ImportMessages.noClipboard())
                        else state.importOpml(text)
                    },
                ),
            ),
        )
    }
    if (showMoreMenu) {
        MinisActionSheet(
            title = "Подписки",
            onDismiss = { showMoreMenu = false },
            actions = listOf(
                SheetAction(
                    title = "Новая папка",
                    subtitle = "Создать категорию для каналов",
                    icon = Icons.Default.Add,
                    onClick = { showAddFolder = true },
                ),
                SheetAction(
                    title = "Сортировка папок",
                    subtitle = "По алфавиту, непрочитанным или числу каналов",
                    icon = Icons.AutoMirrored.Filled.List,
                    enabled = folders.size > 1,
                    onClick = { showSortFolders = true },
                ),
                SheetAction(
                    title = "Импорт OPML",
                    subtitle = "Загрузить каналы из файла или буфера",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = { showImportOpml = true },
                ),
                SheetAction(
                    title = "Экспорт OPML",
                    subtitle = "Сохранить резервную копию всех подписок",
                    icon = Icons.Default.Share,
                    enabled = feeds.isNotEmpty(),
                    onClick = { saveOpml.launch("minisnews.opml") },
                ),
            ),
        )
    }
    if (showSortFolders) {
        MinisActionSheet(
            title = "Сортировка папок",
            subtitle = "Порядок сохраняется в подписках и боковой шторке",
            onDismiss = { showSortFolders = false },
            actions = listOf(
                SheetAction(
                    title = "По алфавиту (А → Я)",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = { state.sortFolders(FeedRepository.FolderSort.NAME_ASC) },
                ),
                SheetAction(
                    title = "По алфавиту (Я → А)",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = { state.sortFolders(FeedRepository.FolderSort.NAME_DESC) },
                ),
                SheetAction(
                    title = "По числу непрочитанных",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = { state.sortFolders(FeedRepository.FolderSort.UNREAD_DESC) },
                ),
                SheetAction(
                    title = "По количеству каналов",
                    icon = Icons.AutoMirrored.Filled.List,
                    onClick = { state.sortFolders(FeedRepository.FolderSort.FEEDS_DESC) },
                ),
            ),
        )
    }
    sheetFolder?.let { folder ->
        val sortedFoldersNow = folders.sortedBy { it.position }
        val idx = sortedFoldersNow.indexOfFirst { it.id == folder.id }
        val actions = buildList {
            add(
                SheetAction(
                    title = "Обновить папку",
                    icon = Icons.Default.Refresh,
                    onClick = { state.refreshFolder(folder) },
                )
            )
            if (idx > 0) {
                add(
                    SheetAction(
                        title = "Переместить выше",
                        icon = Icons.Default.KeyboardArrowUp,
                        onClick = { state.moveFolder(folder, -1) },
                    )
                )
            }
            if (idx in 0 until sortedFoldersNow.lastIndex) {
                add(
                    SheetAction(
                        title = "Переместить ниже",
                        icon = Icons.Default.KeyboardArrowDown,
                        onClick = { state.moveFolder(folder, +1) },
                    )
                )
            }
            add(
                SheetAction(
                    title = "Переименовать",
                    icon = Icons.Default.Edit,
                    onClick = { renameFolder = folder },
                )
            )
            add(
                SheetAction(
                    title = "Удалить папку",
                    icon = Icons.Default.Delete,
                    destructive = true,
                    onClick = { deleteFolder = folder },
                )
            )
        }
        MinisActionSheet(
            title = folder.name,
            subtitle = "Действия с папкой",
            onDismiss = { sheetFolder = null },
            actions = actions,
        )
    }
    sheetFeed?.let { feed ->
        val actions = buildList {
            add(
                SheetAction(
                    title = "Обновить канал",
                    icon = Icons.Default.Refresh,
                    onClick = { state.refreshFeed(feed) },
                )
            )
            if (feed.folderId != null) {
                add(
                    SheetAction(
                        title = "Убрать из категории",
                        subtitle = "Канал останется в «Без папки»",
                        icon = Icons.Default.Clear,
                        onClick = { state.moveFeed(feed, null) },
                    )
                )
            }
            add(
                SheetAction(
                    title = "Перенести в категорию",
                    icon = Icons.AutoMirrored.Filled.ArrowForward,
                    onClick = { moveFeed = feed },
                )
            )
            add(
                SheetAction(
                    title = "Квота в день…",
                    icon = Icons.Default.Settings,
                    onClick = { quotaFeed = feed },
                )
            )
            add(
                SheetAction(
                    title = "Переименовать",
                    icon = Icons.Default.Edit,
                    onClick = { renameFeed = feed },
                )
            )
            add(
                SheetAction(
                    title = "Удалить канал",
                    subtitle = "Отписаться и удалить статьи этого канала",
                    icon = Icons.Default.Delete,
                    destructive = true,
                    onClick = { deleteFeed = feed },
                )
            )
        }
        MinisActionSheet(
            title = feed.title?.takeIf { it.isNotBlank() } ?: feed.url,
            subtitle = feed.url,
            onDismiss = { sheetFeed = null },
            actions = actions,
        )
    }

    // Сообщения экрана. Ошибки обновления (и неудачное добавление канала) — снекбар
    // с кнопкой «Повторить», а не просто строка текста: тап повторяет обновление всех каналов.
    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        val retryable = m.startsWith("Канал добавлен, но загрузка не удалась") ||
            m.startsWith("Не удалось")
        val result = snackbar.showSnackbar(
            message = m,
            actionLabel = if (retryable) "Повторить" else null,
        )
        if (retryable && result == SnackbarResult.ActionPerformed) state.refreshAll()
        state.clearMessage()
    }

    // Итог обновления с ошибками: «Не обновились каналы: N» + «Повторить».
    var reportedFailures by remember { mutableStateOf(0) }
    LaunchedEffect(refresh.running, refresh.failures) {
        if (!refresh.running && refresh.failures > 0 && refresh.failures != reportedFailures) {
            reportedFailures = refresh.failures
            val result = snackbar.showSnackbar(
                message = formatRefreshFailure(refresh.failedFeeds, refresh.failures),
                actionLabel = "Повторить",
                withDismissAction = true,
            )
            if (result == SnackbarResult.ActionPerformed) state.refreshAll()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MinisTopAppBar(
                title = "Подписки",
                onBack = onBack,
                actions = {
                    IconButton(onClick = { showAddFolder = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Новая папка")
                    }
                    IconButton(onClick = { state.refreshAll() }, enabled = !refresh.running) {
                        Icon(Icons.Default.Refresh, contentDescription = "Обновить все")
                    }
                    IconButton(onClick = { showMoreMenu = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Ещё")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddFeed = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Канал") },
                modifier = Modifier.navigationBarsPadding(),
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).navigationBarsPadding()) {
            RefreshStrip(
                running = refresh.running,
                done = refresh.done,
                total = refresh.total,
                reduceMotion = prefs.reduceMotion,
            )
            // Потянуть вниз — обновить все каналы.
            PullToRefreshBox(
                isRefreshing = refresh.running,
                onRefresh = { state.refreshAll() },
                modifier = Modifier.fillMaxSize(),
            ) {
                if (feeds.isEmpty() && folders.isEmpty()) {
                    if (loaded) {
                        EmptyState(
                            icon = Icons.AutoMirrored.Filled.List,
                            title = "Каналов пока нет",
                            text = "Добавьте канал по адресу сайта или импортируйте готовый список подписок из OPML.",
                            actionLabel = "Добавить канал",
                            onAction = { showAddFeed = true },
                            secondaryLabel = "Импорт OPML",
                            onSecondary = { showImportOpml = true },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(Modifier.fillMaxSize())
                    }
                } else {
                    val sortedFolders = folders.sortedBy { it.position }
                    val noFolder = feeds.filter { it.folderId == null || sortedFolders.none { f -> f.id == it.folderId } }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = Dimensions.PageBottom),
                    ) {
                        // Импорт подписок — первой строкой списка, всегда на виду.
                        item(key = "import-opml") {
                            FilledTonalButton(
                                onClick = { showImportOpml = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf)
                                    .heightIn(min = Dimensions.Touch),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.List,
                                    contentDescription = null,
                                    modifier = Modifier.size(Dimensions.IconSmall),
                                )
                                Spacer(Modifier.width(Dimensions.Gap))
                                Text("Импорт подписок из OPML")
                            }
                        }
                        if (noFolder.isNotEmpty()) {
                            item(key = "hdr-none") {
                                Text(
                                    text = "Без папки",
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
                            }
                            items(count = noFolder.size, key = { "f-${noFolder[it].id}" }) { i ->
                                val feed = noFolder[i]
                                FeedRow(
                                    feed = feed,
                                    unread = unread[feed.id] ?: 0,
                                    today = today[feed.id] ?: 0,
                                    onRefresh = { state.refreshFeed(feed) },
                                    onMenu = { sheetFeed = feed },
                                )
                            }
                        }
                        for (folder in sortedFolders) {
                            val inFolder = feeds.filter { it.folderId == folder.id }
                            item(key = "hdr-${folder.id}") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            start = Dimensions.Screen,
                                            end = Dimensions.GapHalf,
                                            top = Dimensions.SectionTop,
                                            bottom = Dimensions.GapHalf,
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${folder.name} (${inFolder.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(onClick = { sheetFolder = folder }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "Действия с папкой")
                                    }
                                }
                            }
                            items(count = inFolder.size, key = { "f-${inFolder[it].id}" }) { i ->
                                val feed = inFolder[i]
                                FeedRow(
                                    feed = feed,
                                    unread = unread[feed.id] ?: 0,
                                    today = today[feed.id] ?: 0,
                                    onRefresh = { state.refreshFeed(feed) },
                                    onMenu = { sheetFeed = feed },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddFeed) {
        TextInputDialog(
            title = "Новый канал",
            label = "Адрес ленты или сайта",
            initial = "",
            confirm = "Добавить",
            enabled = !adding,
            onDismiss = { showAddFeed = false },
            onConfirm = { url ->
                showAddFeed = false
                state.addFeed(url)
            },
        )
    }
    if (showAddFolder) {
        TextInputDialog(
            title = "Новая папка",
            label = "Название папки",
            initial = "",
            confirm = "Создать",
            onDismiss = { showAddFolder = false },
            onConfirm = { name ->
                showAddFolder = false
                state.addFolder(name)
            },
        )
    }
    renameFeed?.let { feed ->
        TextInputDialog(
            title = "Переименовать канал",
            label = "Название",
            initial = feed.title ?: "",
            confirm = "Сохранить",
            onDismiss = { renameFeed = null },
            onConfirm = { name ->
                renameFeed = null
                state.renameFeed(feed, name)
            },
        )
    }
    quotaFeed?.let { feed ->
        TextInputDialog(
            title = "Квота канала в день",
            label = "Статей в день (0 — без ограничения)",
            initial = feed.dailyQuota.toString(),
            confirm = "Сохранить",
            onDismiss = { quotaFeed = null },
            onConfirm = { value ->
                val n = value.trim().toIntOrNull()
                if (n == null || n < 0) {
                    state.say("Нужно целое число от 0")
                } else {
                    quotaFeed = null
                    state.setQuota(feed, n)
                }
            },
        )
    }
    renameFolder?.let { folder ->
        TextInputDialog(
            title = "Переименовать папку",
            label = "Название",
            initial = folder.name,
            confirm = "Сохранить",
            onDismiss = { renameFolder = null },
            onConfirm = { name ->
                renameFolder = null
                state.renameFolder(folder, name)
            },
        )
    }
    moveFeed?.let { feed ->
        val options = listOf("Без папки" to (feed.folderId == null)) +
            folders.map { it.name to (feed.folderId == it.id) }
        MinisChoiceSheet(
            title = "Перенести в папку",
            options = options,
            onDismiss = { moveFeed = null },
            onSelect = { idx ->
                val targetId = if (idx == 0) null else folders.getOrNull(idx - 1)?.id
                state.moveFeed(feed, targetId)
            },
        )
    }
    deleteFeed?.let { feed ->
        MinisConfirmSheet(
            title = "Удалить канал?",
            message = "«${feed.title ?: feed.url}» и все его статьи будут удалены.",
            confirmLabel = "Удалить",
            destructive = true,
            onDismiss = { deleteFeed = null },
            onConfirm = { state.deleteFeed(feed) },
        )
    }
    deleteFolder?.let { folder ->
        MinisConfirmSheet(
            title = "Удалить папку «${folder.name}»?",
            message = "Каналы останутся, но будут без категории.",
            confirmLabel = "Удалить",
            destructive = true,
            onDismiss = { deleteFolder = null },
            onConfirm = { state.deleteFolder(folder) },
        )
    }
}

@Composable
private fun FeedRow(
    feed: FeedEntity,
    unread: Int,
    today: Int,
    onRefresh: () -> Unit,
    onMenu: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (unread > 0) MaterialTheme.colorScheme.surfaceContainerHigh
        else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onMenu)
                .padding(Dimensions.CardPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = (feed.title?.takeIf { it.isNotBlank() } ?: feed.url) +
                        if (unread > 0) "  ·  $unread" else "",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (unread > 0) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = feed.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (feed.dailyQuota > 0) {
                        "Квота: ${feed.dailyQuota} в день · сегодня $today"
                    } else {
                        "Квота: без ограничения · сегодня $today"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!feed.error.isNullOrBlank()) {
                    Spacer(Modifier.height(Dimensions.GapHalf))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = "Ошибка обновления",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(Dimensions.IconSmall),
                        )
                        Spacer(Modifier.width(Dimensions.GapHalf))
                        Text(
                            text = feed.error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    TextButton(onClick = onRefresh) { Text("Повторить") }
                }
            }
            IconButton(onClick = onMenu) {
                Icon(Icons.Default.MoreVert, contentDescription = "Действия")
            }
        }
    }
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    enabled: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    MinisInputSheet(
        title = title,
        label = label,
        initial = initial,
        confirmLabel = confirm,
        enabled = enabled,
        onDismiss = onDismiss,
        onConfirm = onConfirm,
    )
}
