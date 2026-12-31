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
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.MarkdownArticle
import io.github.agaruppa.minisnews.data.MarkdownExport
import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.TextRun
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import io.github.agaruppa.minisnews.ui.theme.ReaderPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Читалка (3.2): заголовок, канал, дата, текст статьи блоками (без WebView), картинки по месту.
 * Кнопки: звезда, поделиться, открыть в браузере, прочитано/непрочитано.
 * Перевод (этап 4): кнопка «Перевести» / «Перевести и очистить», состояния
 * «перевожу / ошибка / готово», переключатель «оригинал ↔ перевод».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    app: App,
    articleId: Long,
    onBack: () -> Unit,
    /** Переход к соседней статье журнала свайпом (этап 6a); по умолчанию — никуда. */
    onOpenArticle: (Long) -> Unit = {},
    /** Ручное переключение статуса «прочитано / непрочитано» из меню читалки. */
    onReadChanged: (Long, Boolean) -> Unit = { _, _ -> },
) {
    val state = remember(articleId) {
        ReaderState(
            repo = app.feedRepository,
            settings = app.settings,
            fullTextService = app.fullTextService,
            translationEngine = app.translationEngine,
            scope = app.appScope,
            articleId = articleId,
        )
    }
    val ui by state.ui.collectAsStateWithLifecycle()
    val appSettings by app.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var showTrackSheet by remember { mutableStateOf(false) }
    var pendingSaveMarkdown by remember { mutableStateOf<String?>(null) }
    var readerChromeOpen by remember(appSettings.fullscreen) { mutableStateOf(false) }
    // Снэкбар один на приложение — состояние из AppNav (этап 3).
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val createDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri ->
        val content = pendingSaveMarkdown
        pendingSaveMarkdown = null
        if (uri == null || content == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } != null
                }.getOrDefault(false)
            }
            snackbar.showSnackbar(if (ok) "Сохранено на диск (.md)" else "Не удалось сохранить файл")
        }
    }

    // Автоскрытие всплывающей панели читалки при прокрутке вниз в полноэкранном режиме
    // (через snapshotFlow — без рекомпозиции экрана на каждый пиксель прокрутки).
    val currentReaderChromeOpen by rememberUpdatedState(readerChromeOpen)
    LaunchedEffect(listState, appSettings.fullscreen) {
        if (!appSettings.fullscreen) return@LaunchedEffect
        var prevIdx = listState.firstVisibleItemIndex
        var prevOff = listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (idx, off) ->
                val scrolledDown = idx > prevIdx || (idx == prevIdx && off > prevOff + 16)
                if (currentReaderChromeOpen && scrolledDown) {
                    readerChromeOpen = false
                }
                prevIdx = idx
                prevOff = off
            }
    }

    // Вид читалки (5.3, 5.4): размер шрифта, межстрочный интервал, поля, тема чтения,
    // начертание (системные: обычный / жирный / моно), картинки, горизонтальная прокрутка.
    val readerStyle = rememberReaderStyle(ui)

    LaunchedEffect(articleId) { state.load() }

    // Закрытие читалки (ТЗ §4.4): незавершённый перевод отменяем — запрос не висит
    // в фоне и дневной лимит символов не списывается.
    DisposableEffect(state) {
        onDispose { state.cancelTranslate() }
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /**
     * Соседняя статья журнала (этап 6a): вперёд — следующая по списку, назад — предыдущая.
     * Нет соседней — короткое уведомление и остаёмся на месте.
     */
    fun openNeighbour(previous: Boolean) {
        scope.launch {
            val neighbours = app.feedRepository.neighbourArticleIds(articleId)
            val target = if (previous) neighbours.previous else neighbours.next
            if (target == null) {
                snackbar.showSnackbar(if (previous) "Предыдущей статьи нет" else "Следующей статьи нет")
            } else {
                onOpenArticle(target)
            }
        }
    }

    /** Свайп по тексту читалки (вертикальный и горизонтальный). */
    fun onReaderSwipe(direction: SwipeDirection) {
        val value = when (direction) {
            SwipeDirection.UP -> ui.swipeUp
            SwipeDirection.DOWN -> ui.swipeDown
            SwipeDirection.LEFT -> ui.swipeLeft
            SwipeDirection.RIGHT -> ui.swipeRight
        }
        when (Gestures.readerSwipeAction(value)) {
            ReaderSwipeAction.DISABLED -> Unit
            ReaderSwipeAction.LOAD_FULL_TEXT ->
                if (ui.canLoadFullText && !ui.loadingFullText) state.loadFullText()
                else scope.launch { snackbar.showSnackbar("Полный текст уже загружен") }
            ReaderSwipeAction.OPEN_IN_BROWSER -> {
                val url = ui.url
                if (url.isNullOrBlank()) scope.launch { snackbar.showSnackbar("У статьи нет ссылки") }
                else openUrl(url)
            }
            ReaderSwipeAction.PREVIOUS_ARTICLE -> openNeighbour(previous = true)
            ReaderSwipeAction.NEXT_ARTICLE -> openNeighbour(previous = false)
            ReaderSwipeAction.GO_BACK -> onBack()
            ReaderSwipeAction.OPEN_MENU -> {
                if (appSettings.fullscreen) readerChromeOpen = !readerChromeOpen
                else menu = true
            }
        }
    }

    fun share() {
        val text = ui.url ?: ui.title ?: return
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, ui.title ?: "")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(send, "Поделиться").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun saveMarkdownToDisk() {
        scope.launch {
            val chronicle = app.topicTracker.chronicleMarkdownForArticle(articleId)
            if (chronicle != null) {
                pendingSaveMarkdown = chronicle.second
                createDocLauncher.launch(chronicle.first)
                return@launch
            }
            val article = MarkdownArticle(
                title = ui.title,
                feed = ui.feedTitle,
                author = ui.author,
                publishedAt = ui.publishedAt,
                url = ui.url,
                starred = ui.isStarred,
                blocks = if (ui.showTranslation && ui.translatedBlocks.isNotEmpty()) ui.translatedBlocks
                else ui.blocks,
                plain = ui.plainFallback,
            )
            val markdown = withContext(Dispatchers.Default) { MarkdownExport.article(article) }
            val fileName = MarkdownExport.fileName(ui.title, ui.publishedAt)
            pendingSaveMarkdown = markdown
            createDocLauncher.launch(fileName)
        }
    }

    /**
     * «Поделиться в Markdown» (3.1, этап 6c): статья с YAML-front matter уходит в
     * системное меню «Поделиться» как `text/markdown`. Так работает без правок папок SAF
     * и без разрешений: получатель — любой редактор заметок или файловый менеджер.
     */
    fun shareMarkdown() {
        val article = MarkdownArticle(
            title = ui.title,
            feed = ui.feedTitle,
            author = ui.author,
            publishedAt = ui.publishedAt,
            url = ui.url,
            starred = ui.isStarred,
            blocks = if (ui.showTranslation && ui.translatedBlocks.isNotEmpty()) ui.translatedBlocks
            else ui.blocks,
            plain = ui.plainFallback,
        )
        val subject = ui.title ?: "Статья"
        // Сборка Markdown — на Dispatchers.Default (длинная статья не должна трогать
        // главный поток), запуск меню «Поделиться» — обратно на Main.
        scope.launch {
            val markdown = withContext(Dispatchers.Default) { MarkdownExport.article(article) }
            runCatching {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/markdown"
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    putExtra(Intent.EXTRA_TITLE, subject)
                    putExtra(Intent.EXTRA_TEXT, markdown)
                }
                context.startActivity(
                    Intent.createChooser(send, "Поделиться в Markdown").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    val fullscreen = appSettings.fullscreen

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (!fullscreen) {
                MinisTopAppBar(
                    title = {
                        Text(
                            text = ui.feedTitle?.takeIf { it.isNotBlank() } ?: "Статья",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onBack = onBack,
                    actions = {
                        IconButton(onClick = { state.toggleStar() }) {
                            Icon(
                                Icons.Default.Star,
                                contentDescription = if (ui.isStarred) "Убрать из избранного"
                                else "В избранное",
                                tint = if (ui.isStarred) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outline,
                            )
                        }
                        IconButton(onClick = { share() }, enabled = !ui.url.isNullOrBlank()) {
                            Icon(Icons.Default.Share, contentDescription = "Поделиться")
                        }
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Ещё")
                        }
                    },
                )
            }
        },
    ) { padding ->
        if (menu) {
            MinisActionSheet(
                title = ui.title?.takeIf { it.isNotBlank() } ?: "Статья",
                subtitle = ui.feedTitle?.takeIf { it.isNotBlank() },
                onDismiss = { menu = false },
                actions = listOf(
                    SheetAction(
                        title = if (ui.contentLoaded) "Перезагрузить полный текст" else "Загрузить полный текст",
                        subtitle = "Скачать статью с сайта заново",
                        icon = Icons.Default.Refresh,
                        enabled = !ui.url.isNullOrBlank() && !ui.loadingFullText,
                        onClick = { state.loadFullText(force = true) },
                    ),
                    SheetAction(
                        title = "Открыть в браузере",
                        icon = Icons.AutoMirrored.Filled.ArrowForward,
                        enabled = !ui.url.isNullOrBlank(),
                        onClick = { ui.url?.let { openUrl(it) } },
                    ),
                    SheetAction(
                        title = "Отслеживать сюжет",
                        subtitle = "Искать новости по этой теме и вести хронику",
                        icon = Icons.Default.Notifications,
                        onClick = { showTrackSheet = true },
                    ),
                    SheetAction(
                        title = "Сохранить на диск (.md)",
                        subtitle = "Сохранить статью или хронику в файл Markdown",
                        icon = Icons.Default.Share,
                        onClick = { saveMarkdownToDisk() },
                    ),
                    SheetAction(
                        title = "Поделиться в Markdown",
                        icon = Icons.Default.Share,
                        onClick = { shareMarkdown() },
                    ),
                    SheetAction(
                        title = if (ui.isRead) "Отметить непрочитанной" else "Отметить прочитанной",
                        icon = Icons.Default.CheckCircle,
                        onClick = { state.toggleRead { now -> onReadChanged(articleId, now) } },
                    ),
                    SheetAction(
                        title = if (appSettings.fullscreen) "Выйти из полноэкранного режима" else "Полноэкранный режим",
                        subtitle = if (appSettings.fullscreen) "Показать системные панели" else "Скрыть верхнюю панель и системные бары",
                        icon = Icons.Default.Settings,
                        onClick = { scope.launch { app.settings.setFullscreen(!appSettings.fullscreen) } },
                    ),
                ),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .then(
                    if (fullscreen) {
                        Modifier.pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = { readerChromeOpen = !readerChromeOpen })
                        }
                    } else {
                        Modifier.navigationBarsPadding()
                    }
                ),
        ) {
            when {
                ui.loading -> LoadingState(
                    text = "Загрузка…",
                    reduceMotion = ui.reduceMotion,
                    modifier = Modifier.align(Alignment.Center),
                )

                !ui.found -> ErrorState(
                    title = "Статья не найдена",
                    message = "Возможно, она удалена или ещё не загружена.",
                    retryLabel = "Повторить",
                    onRetry = { state.load() },
                    modifier = Modifier.align(Alignment.Center),
                )

                else -> {
                    val hasReaderVertical = Gestures.readerSwipeAction(ui.swipeUp) != ReaderSwipeAction.DISABLED ||
                        Gestures.readerSwipeAction(ui.swipeDown) != ReaderSwipeAction.DISABLED
                    val hasReaderHorizontal = Gestures.readerSwipeAction(ui.swipeLeft) != ReaderSwipeAction.DISABLED ||
                        Gestures.readerSwipeAction(ui.swipeRight) != ReaderSwipeAction.DISABLED
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(readerStyle.background ?: MaterialTheme.colorScheme.background)
                            .edgeVerticalSwipe(
                                key = articleId to ui.horizontalScroll,
                                enabled = hasReaderVertical,
                                atTop = { !listState.canScrollBackward },
                                atBottom = { !listState.canScrollForward },
                                canTrigger = { !listState.isScrollInProgress },
                                scrollPosition = {
                                    packScrollPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                                },
                                onSwipe = { onReaderSwipe(it) },
                            )
                            .horizontalSwipe(
                                key = Triple(articleId, ui.swipeLeft, ui.swipeRight),
                                enabled = !ui.horizontalScroll && hasReaderHorizontal,
                                canTrigger = { !listState.isScrollInProgress },
                                scrollPosition = {
                                    packScrollPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
                                },
                                onSwipe = { onReaderSwipe(it) },
                            ),
                    ) {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    item(key = "header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = Dimensions.readerMargin(readerStyle.marginDp),
                                    end = Dimensions.readerMargin(readerStyle.marginDp),
                                    top = if (fullscreen) Dimensions.Screen else Dimensions.readerMargin(readerStyle.marginDp),
                                    bottom = Dimensions.readerMargin(readerStyle.marginDp),
                                ),
                        ) {
                            Text(
                                text = (if (ui.showTranslation || (ui.translating && !ui.translatedTitle.isNullOrBlank())) ui.translatedTitle else null)
                                    ?.takeIf { it.isNotBlank() }
                                    ?: ui.title?.takeIf { it.isNotBlank() }
                                    ?: "(без заголовка)",
                                style = readerStyle.title,
                                fontWeight = FontWeight.Bold,
                                // Доступность: TalkBack читает заголовок статьи как заголовок.
                                modifier = Modifier.semantics { heading() },
                            )
                            Spacer(Modifier.height(Dimensions.Gap))
                            Text(
                                text = buildString {
                                    ui.feedTitle?.takeIf { it.isNotBlank() }?.let { append(it).append(" · ") }
                                    if (ui.publishedAt > 0) append(fullDateLabel(ui.publishedAt))
                                    ui.author?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = readerStyle.secondary,
                            )
                            Spacer(Modifier.height(Dimensions.CardPadding))
                            HorizontalDivider()
                        }
                    }
                    item(key = "translate") {
                        ReaderPanel(marginDp = readerStyle.marginDp) {
                            when {
                                // Статус перевода — liveRegion: TalkBack сам объявляет смену.
                                ui.translating -> Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(Dimensions.IconSmall), strokeWidth = Dimensions.Stroke)
                                    Spacer(Modifier.size(Dimensions.GapHalf))
                                    Text(
                                        text = "Перевожу…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                ui.hasTranslation -> Row(verticalAlignment = Alignment.CenterVertically) {
                                    OutlinedButton(onClick = { state.toggleTranslation() }) {
                                        Text(if (ui.showTranslation) "Показать оригинал" else "Показать перевод")
                                    }
                                    Spacer(Modifier.size(Dimensions.Gap))
                                    TextButton(onClick = { state.translate(force = true) }) {
                                        Text("Перевести заново")
                                    }
                                }

                                else -> OutlinedButton(onClick = { state.translate() }) {
                                    Text(if (ui.cleanArticles) "Перевести и очистить" else "Перевести")
                                }
                            }
                            ui.translateError?.let { message ->
                                Spacer(Modifier.height(Dimensions.GapHalf))
                                Text(
                                    text = "Перевод не удался: $message",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                                )
                                if (!ui.translating) {
                                    TextButton(onClick = { state.translate() }) { Text("Повторить") }
                                }
                            }
                            if (ui.translateError == null) {
                                ui.translateNotice?.let { notice ->
                                    Spacer(Modifier.height(Dimensions.GapHalf))
                                    Text(
                                        text = notice,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    if (ui.canLoadFullText || ui.loadingFullText || ui.fullTextError != null) {
                        item(key = "fulltext") {
                            ReaderPanel(marginDp = readerStyle.marginDp) {
                                if (ui.loadingFullText) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(Dimensions.IconSmall), strokeWidth = Dimensions.Stroke)
                                        Spacer(Modifier.size(Dimensions.GapHalf))
                                        Text(
                                            text = "Загружаю полный текст…",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else if (ui.canLoadFullText) {
                                    OutlinedButton(onClick = { state.loadFullText() }) {
                                        Text("Загрузить полный текст")
                                    }
                                }
                                ui.fullTextError?.let { message ->
                                    Spacer(Modifier.height(Dimensions.GapHalf))
                                    Text(
                                        text = "Не удалось загрузить: $message",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                                    )
                                    if (ui.canLoadFullText) {
                                        TextButton(onClick = { state.loadFullText() }) {
                                            Text("Повторить")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    val blocks = if (ui.showTranslation && ui.translatedBlocks.isNotEmpty()) {
                        ui.translatedBlocks
                    } else {
                        ui.blocks
                    }
                    if (ui.horizontalScroll && blocks.isNotEmpty()) {
                        // Горизонтальная прокрутка (5.3): статья разбита на страницы,
                        // листаются влево-вправо; внутри страницы — обычная вертикальная прокрутка.
                        item(key = "pages") {
                            val pages = remember(blocks) { blocks.chunked(READER_PAGE_BLOCKS) }
                            val pagerState = rememberPagerState(pageCount = { pages.size })
                            val screenHeight = LocalConfiguration.current.screenHeightDp
                            Column(modifier = Modifier.fillMaxWidth()) {
                                HorizontalPager(
                                    state = pagerState,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(Dimensions.screenFraction(screenHeight)),
                                ) { page ->
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState()),
                                    ) {
                                        pages[page].forEach { block ->
                                            BlockView(block = block, onLink = { openUrl(it) }, style = readerStyle)
                                        }
                                    }
                                }
                                Text(
                                    text = "Страница ${pagerState.currentPage + 1} из ${pages.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = readerStyle.secondary,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Dimensions.readerMargin(readerStyle.marginDp), vertical = Dimensions.GapHalf),
                                )
                            }
                        }
                    } else {
                        items(count = blocks.size, key = { "b$it" }) { index ->
                            BlockView(block = blocks[index], onLink = { openUrl(it) }, style = readerStyle)
                        }
                    }
                    if (blocks.isEmpty()) {
                        item(key = "empty") {
                            Column(modifier = Modifier.fillMaxWidth().padding(Dimensions.readerMargin(readerStyle.marginDp))) {
                                Text(
                                    text = ui.plainFallback?.takeIf { it.isNotBlank() }
                                        ?: "В ленте нет текста этой статьи — откройте оригинал в браузере.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = readerStyle.text,
                                )
                                ui.url?.takeIf { it.isNotBlank() }?.let { url ->
                                    Spacer(Modifier.height(Dimensions.CardPadding))
                                    // TextButton, а не Text+clickable: зона касания 48 dp.
                                    TextButton(onClick = { openUrl(url) }) {
                                        Text("Открыть в браузере")
                                    }
                                }
                            }
                        }
                    }
                    item(key = "tail") { Spacer(Modifier.height(Dimensions.FloatingListBottom)) }
                    }
                    }
                }
            }

            if (fullscreen) {
                AnimatedVisibility(
                    visible = readerChromeOpen,
                    enter = slideInVertically { -it } + fadeIn(),
                    exit = slideOutVertically { -it } + fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.94f),
                        shadowElevation = Dimensions.Gap,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = Dimensions.Gap, start = Dimensions.GapHalf, end = Dimensions.GapHalf)
                                .height(Dimensions.TopBarHeight),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Назад",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Text(
                                text = ui.feedTitle?.takeIf { it.isNotBlank() } ?: "Статья",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = Dimensions.Gap),
                            )
                            IconButton(onClick = { state.toggleStar() }) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = if (ui.isStarred) "Убрать из избранного" else "В избранное",
                                    tint = if (ui.isStarred) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline,
                                )
                            }
                            IconButton(onClick = { share() }, enabled = !ui.url.isNullOrBlank()) {
                                Icon(Icons.Default.Share, contentDescription = "Поделиться")
                            }
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Ещё")
                            }
                        }
                    }
                }

                CollapsedEdgeButton(
                    contentDescription = if (readerChromeOpen) "Скрыть панель" else "Показать панель",
                    onClick = { readerChromeOpen = !readerChromeOpen },
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = Dimensions.GridEdge, bottom = Dimensions.FloatingBarBottom),
                ) {
                    Icon(
                        imageVector = if (readerChromeOpen) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.Menu,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(Dimensions.FloatingBarIcon),
                    )
                }
            }

            if (showTrackSheet) {
                TrackTopicSheet(
                    app = app,
                    sourceArticleId = articleId,
                    onDismiss = { showTrackSheet = false },
                    onSaved = { created ->
                        showTrackSheet = false
                        scope.launch {
                            snackbar.showSnackbar("Сюжет «${created.title}» добавлен в «Отслеживаемые»")
                        }
                    },
                )
            }
        }
    }
}

/** Сколько блоков статьи кладётся на одну страницу при горизонтальной прокрутке (5.3). */
private const val READER_PAGE_BLOCKS = 8

/** Готовые цвета и стили текста читалки — считаются из настроек 5.3 один раз на экран. */
private data class ReaderStyle(
    val background: Color?,
    val text: Color,
    val secondary: Color,
    val title: TextStyle,
    val body: TextStyle,
    val heading1: TextStyle,
    val heading2: TextStyle,
    val heading3: TextStyle,
    val quote: TextStyle,
    val marginDp: Int,
    val showImages: Boolean,
)

@Composable
private fun rememberReaderStyle(ui: ReaderUi): ReaderStyle {
    val scheme = MaterialTheme.colorScheme
    val typo = MaterialTheme.typography
    val fontScale = ui.fontSizePercent.coerceIn(70, 200) / 100f
    val lineScale = ui.lineHeightPercent.coerceIn(80, 220) / 100f
    val family = if (ui.fontMode == ReaderFont.MONO) FontFamily.Monospace else FontFamily.Default
    val weight = if (ui.fontMode == ReaderFont.BOLD) FontWeight.Bold else null

    // Подсветка (тема чтения) — из токенов ReaderPalette, а не из hex в экране.
    val background: Color? = when (ui.readerTheme) {
        ReaderTheme.LIGHT -> ReaderPalette.LightBackground
        ReaderTheme.DARK -> ReaderPalette.DarkBackground
        ReaderTheme.SEPIA -> ReaderPalette.SepiaBackground
        else -> null // как в приложении
    }
    val text = when (ui.readerTheme) {
        ReaderTheme.LIGHT -> ReaderPalette.LightText
        ReaderTheme.DARK -> ReaderPalette.DarkText
        ReaderTheme.SEPIA -> ReaderPalette.SepiaText
        else -> scheme.onSurface
    }
    val secondary = when (ui.readerTheme) {
        ReaderTheme.LIGHT -> ReaderPalette.LightSecondary
        ReaderTheme.DARK -> ReaderPalette.DarkSecondary
        ReaderTheme.SEPIA -> ReaderPalette.SepiaSecondary
        else -> scheme.onSurfaceVariant
    }
    fun TextStyle.scaled(): TextStyle = copy(
        fontSize = fontSize * fontScale,
        lineHeight = lineHeight * fontScale * lineScale,
        fontFamily = family,
        fontWeight = fontWeight ?: weight,
        color = text,
    )
    return ReaderStyle(
        background = background,
        text = text,
        secondary = secondary,
        title = typo.headlineMedium.scaled(),
        body = typo.bodyLarge.scaled(),
        heading1 = typo.headlineSmall.scaled(),
        heading2 = typo.titleLarge.scaled(),
        heading3 = typo.titleMedium.scaled(),
        quote = typo.bodyMedium.scaled(),
        marginDp = ui.marginsDp.coerceIn(0, 64),
        showImages = ui.showImages,
    )
}

/**
 * Панель служебных блоков читалки (перевод, ИИ-очистка, полный текст): карточка
 * `surfaceContainerLow` со скруглением `shapes.medium`, поля — [Dimensions.CardPadding].
 * Один вид на все блоки, чтобы кнопки и сообщения не «плавали» по экрану.
 */
@Composable
private fun ReaderPanel(marginDp: Int, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimensions.readerMargin(marginDp), vertical = Dimensions.GapHalf),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Dimensions.CardPadding),
            content = content,
        )
    }
}

@Composable
private fun BlockView(block: ArticleBlock, onLink: (String) -> Unit, style: ReaderStyle) {
    val pad = Dimensions.readerMargin(style.marginDp)
    when (block) {
        is ArticleBlock.Heading -> RunsText(
            runs = block.runs,
            style = when (block.level) {
                1 -> style.heading1
                2 -> style.heading2
                else -> style.heading3
            }.copy(fontWeight = FontWeight.Bold),
            onLink = onLink,
            modifier = Modifier.fillMaxWidth().padding(start = pad, end = pad, top = Dimensions.Screen, bottom = Dimensions.GapHalf),
        )

        is ArticleBlock.Paragraph -> RunsText(
            runs = block.runs,
            style = style.body,
            onLink = onLink,
            modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = Dimensions.GapHalf),
        )

        is ArticleBlock.Quote -> RunsText(
            runs = block.runs,
            style = style.quote.copy(fontStyle = FontStyle.Italic),
            onLink = onLink,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = pad + Dimensions.CardPadding, end = pad, top = Dimensions.GapHalf, bottom = Dimensions.GapHalf),
        )

        is ArticleBlock.ListItem -> Row(
            modifier = Modifier.fillMaxWidth().padding(start = pad, end = pad, top = Dimensions.GapHalf, bottom = Dimensions.GapHalf),
        ) {
            Text(
                text = if (block.ordered) "${block.number ?: 1}." else "•",
                style = style.body,
                color = style.text,
                modifier = Modifier.padding(end = Dimensions.Gap),
            )
            RunsText(
                runs = block.runs,
                style = style.body,
                onLink = onLink,
                modifier = Modifier.weight(1f),
            )
        }

        // «Показывать картинки» (5.3): выключено — блоки с изображениями пропускаются.
        is ArticleBlock.Image -> if (style.showImages) {
            AsyncImage(
                model = block.url,
                contentDescription = block.alt,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = pad, vertical = Dimensions.Gap),
            )
        }
    }
}

/**
 * Текст с оформлением: жирный, курсив, ссылки (тап открывает ссылку в браузере).
 * ClickableText устарел в пользу LinkAnnotation, но работает и не требует
 * экспериментальных API — читалке этого достаточно.
 */
@Suppress("DEPRECATION")
@Composable
private fun RunsText(
    runs: List<TextRun>,
    style: TextStyle,
    onLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val text: AnnotatedString = remember(runs, linkColor) {
        buildAnnotatedString {
            for (run in runs) {
                // Без `!!`: адрес ссылки берём один раз и в не-null виде (этап 3).
                val linkUrl = run.linkUrl
                val isLink = linkUrl != null
                if (linkUrl != null) pushStringAnnotation(tag = "URL", annotation = linkUrl)
                pushStyle(
                    SpanStyle(
                        fontWeight = if (run.bold) FontWeight.Bold else null,
                        fontStyle = if (run.italic) FontStyle.Italic else null,
                        color = if (isLink) linkColor else Color.Unspecified,
                        textDecoration = if (isLink) TextDecoration.Underline else null,
                    )
                )
                append(run.text)
                pop()
                if (isLink) pop()
            }
        }
    }
    ClickableText(
        text = text,
        style = style,
        modifier = modifier,
        onClick = { offset ->
            text.getStringAnnotations(tag = "URL", start = offset, end = offset)
                .firstOrNull()
                ?.let { onLink(it.item) }
        },
    )
}
