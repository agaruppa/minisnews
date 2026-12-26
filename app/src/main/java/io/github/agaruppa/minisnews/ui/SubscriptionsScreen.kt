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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
fun SubscriptionsScreen(app: App) {
    val state = remember {
        SubscriptionsState(
            repo = app.feedRepository,
            discovery = app.discovery,
            refreshManager = app.refreshManager,
            scope = app.appScope,
        )
    }
    val feeds by state.feeds.collectAsStateWithLifecycle()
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

    // Импорт OPML: файл через системный пикер или текст из буфера обмена (файл можно
    // открыть и из файлового менеджера — «Открыть с помощью» → Minis News, см. MainActivity).
    if (showImportOpml) {
        AlertDialog(
            onDismissRequest = { showImportOpml = false },
            title = { Text("Импорт подписок") },
            text = { Text("Файл .opml или .xml — или текст списка из буфера обмена.") },
            confirmButton = {
                TextButton(onClick = {
                    showImportOpml = false
                    openOpml.launch("*/*")
                }) { Text("Выбрать файл") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportOpml = false
                    val text = OpmlImport.readClipboard(context)
                    if (text.isNullOrBlank()) state.say(ImportMessages.noClipboard())
                    else state.importOpml(text)
                }) { Text("Вставить из буфера") }
            },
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
                message = "Не обновились каналы: ${refresh.failures}",
                actionLabel = "Повторить",
            )
            if (result == SnackbarResult.ActionPerformed) state.refreshAll()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MinisRootTopAppBar(
                title = "Подписки",
                actions = {
                    IconButton(onClick = { showAddFolder = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Новая папка")
                    }
                    IconButton(onClick = { state.refreshAll() }, enabled = !refresh.running) {
                        Icon(Icons.Default.Refresh, contentDescription = "Обновить все")
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Ещё")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Импорт OPML") },
                                onClick = {
                                    menu = false
                                    showImportOpml = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Экспорт OPML") },
                                enabled = feeds.isNotEmpty(),
                                onClick = {
                                    menu = false
                                    saveOpml.launch("minisnews.opml")
                                },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddFeed = true },
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Канал") },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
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
                if (feeds.isEmpty()) {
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
                                    onRename = { renameFeed = feed },
                                    onMove = { moveFeed = feed },
                                    onQuota = { quotaFeed = feed },
                                    onRefresh = { state.refreshFeed(feed) },
                                    onDelete = { deleteFeed = feed },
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
                                    var folderMenu by remember { mutableStateOf(false) }
                                    Box {
                                        IconButton(onClick = { folderMenu = true }) {
                                            Icon(Icons.Default.MoreVert, contentDescription = "Действия с папкой")
                                        }
                                        DropdownMenu(expanded = folderMenu, onDismissRequest = { folderMenu = false }) {
                                            DropdownMenuItem(
                                                text = { Text("Переименовать") },
                                                onClick = {
                                                    folderMenu = false
                                                    renameFolder = folder
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Обновить папку") },
                                                onClick = {
                                                    folderMenu = false
                                                    state.refreshFolder(folder)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Удалить") },
                                                onClick = {
                                                    folderMenu = false
                                                    deleteFolder = folder
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            items(count = inFolder.size, key = { "f-${inFolder[it].id}" }) { i ->
                                val feed = inFolder[i]
                                FeedRow(
                                    feed = feed,
                                    unread = unread[feed.id] ?: 0,
                                    today = today[feed.id] ?: 0,
                                    onRename = { renameFeed = feed },
                                    onMove = { moveFeed = feed },
                                    onQuota = { quotaFeed = feed },
                                    onRefresh = { state.refreshFeed(feed) },
                                    onDelete = { deleteFeed = feed },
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
        AlertDialog(
            onDismissRequest = { moveFeed = null },
            title = { Text("Перенести в папку") },
            text = {
                Column {
                    FolderChoice(label = "Без папки", selected = feed.folderId == null) {
                        moveFeed = null
                        state.moveFeed(feed, null)
                    }
                    for (folder in folders) {
                        FolderChoice(label = folder.name, selected = feed.folderId == folder.id) {
                            moveFeed = null
                            state.moveFeed(feed, folder.id)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveFeed = null }) { Text("Закрыть") }
            },
        )
    }
    deleteFeed?.let { feed ->
        AlertDialog(
            onDismissRequest = { deleteFeed = null },
            title = { Text("Удалить канал?") },
            text = { Text("«${feed.title ?: feed.url}» и все его статьи будут удалены.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteFeed = null
                    state.deleteFeed(feed)
                }) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { deleteFeed = null }) { Text("Отмена") }
            },
        )
    }
    deleteFolder?.let { folder ->
        AlertDialog(
            onDismissRequest = { deleteFolder = null },
            title = { Text("Удалить папку «${folder.name}»?") },
            text = { Text("Каналы останутся, но будут без папки.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteFolder = null
                    state.deleteFolder(folder)
                }) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { deleteFolder = null }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun FolderChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = if (selected) "• $label" else "   $label",
        style = MaterialTheme.typography.bodyLarge,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Dimensions.CardPadding),
    )
}

@Composable
private fun FeedRow(
    feed: FeedEntity,
    unread: Int,
    today: Int,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onQuota: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    // Карточка канала (этап 3): shapes.medium, surfaceContainerHigh для непрочитанных
    // и surfaceContainerLow для прочитанных, зазор 8 dp (по 4 dp сверху и снизу).
    // Разделителей между строками нет — границу держит цвет контейнера.
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (unread > 0) MaterialTheme.colorScheme.surfaceContainerHigh
        else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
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
                // Ошибка обновления канала: значок, текст и «Повторить» — а не строка текста.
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
            // Якорь: DropdownMenu в Row без Box встаёт не к своей кнопке (замечание приёмки).
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Действия")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Обновить канал") },
                        onClick = {
                            menu = false
                            onRefresh()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Квота в день…") },
                        onClick = {
                            menu = false
                            onQuota()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Переименовать") },
                        onClick = {
                            menu = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Перенести в папку") },
                        onClick = {
                            menu = false
                            onMove()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Удалить") },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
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
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value) }, enabled = value.isNotBlank() && enabled) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
