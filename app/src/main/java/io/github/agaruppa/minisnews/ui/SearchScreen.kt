package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.SavedSearch
import io.github.agaruppa.minisnews.data.SavedSearchNaming
import io.github.agaruppa.minisnews.data.SearchFilterSummary
import io.github.agaruppa.minisnews.data.SearchPeriod
import io.github.agaruppa.minisnews.data.SearchQuery
import io.github.agaruppa.minisnews.data.db.ArticleCard
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Поиск по заголовкам и тексту статей (3.3), корень вкладки «Поиск», с фильтрами и
 * сохранёнными поисками (3.1, этап 6c): FTS4 `unicode61` + канал / папка / звёзды / период.
 * Запрос уходит с задержкой 250 мс после последнего изменения запроса или фильтров.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(app: App, onOpenArticle: (Long) -> Unit, onBack: (() -> Unit)? = null) {
    var text by remember { mutableStateOf("") }
    // Фильтры без текста: текст живёт в поле ввода и подмешивается в active.
    var filters by remember { mutableStateOf(SearchQuery()) }
    var results by remember { mutableStateOf<List<ArticleCard>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Перезапрос после переключения «прочитано/звезда»: счётчик входит в ключ LaunchedEffect.
    var reload by remember { mutableStateOf(0) }

    var showFilters by remember { mutableStateOf(false) }
    var saveDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SavedSearch?>(null) }
    var menuFor by remember { mutableStateOf<SavedSearch?>(null) }

    val scope = rememberCoroutineScope()
    val feeds by app.feedRepository.feeds.collectAsStateWithLifecycle(initialValue = emptyList())
    val folders by app.feedRepository.folders.collectAsStateWithLifecycle(initialValue = emptyList())
    val saved by app.savedSearches.saved.collectAsStateWithLifecycle(initialValue = emptyList())

    val active = filters.copy(text = text.trim())
    // Слова — от двух букв (как в 6.2); фильтр без слов тоже ищет.
    val canSearch = active.text.length >= 2 || active.hasFilters

    LaunchedEffect(active, reload) {
        error = null
        if (!canSearch) {
            results = emptyList()
            searched = false
            busy = false
            return@LaunchedEffect
        }
        delay(250)
        busy = true
        runCatching { app.feedRepository.search(active, 200) }
            .onSuccess { results = it }
            .onFailure { e ->
                // Отмена корутины (быстрый набор, уход с экрана) — не ошибка поиска:
                // пробрасываем дальше и не трогаем ни results, ни error.
                if (e is CancellationException) throw e
                // Ошибку поиска не глотаем: показываем текст пользователю.
                results = emptyList()
                error = e.message?.takeIf { m -> m.isNotBlank() }
                    ?: e::class.simpleName
                    ?: "неизвестная ошибка"
            }
        searched = true
        busy = false
    }

    Scaffold(
        // Корень вкладки «Поиск»: стрелки «Назад» нет, поле ввода — заголовок шапки.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MinisTopAppBar(
                onBack = onBack,
                title = {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = Dimensions.Screen),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = Dimensions.Touch)
                                .padding(horizontal = Dimensions.Screen),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicTextField(
                                value = text,
                                onValueChange = { text = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                decorationBox = { inner ->
                                    Box(contentAlignment = Alignment.CenterStart) {
                                        if (text.isEmpty()) {
                                            Text(
                                                text = "Поиск по статьям",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        inner()
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            if (text.isNotEmpty()) {
                                IconButton(onClick = { text = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Очистить")
                                }
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).navigationBarsPadding()) {
            // --- фильтры и сохранённые поиски (6c) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
                horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = active.hasFilters,
                    onClick = { showFilters = true },
                    label = {
                        Text(
                            if (active.hasFilters) "Фильтр · ${active.filterCount}"
                            else "Фильтр"
                        )
                    },
                )
                if (active.hasFilters) {
                    TextButton(onClick = { filters = SearchQuery() }) { Text("Сбросить") }
                }
                if (canSearch) {
                    TextButton(onClick = { saveDialog = true }) { Text("Сохранить поиск") }
                }
            }
            if (active.hasFilters) {
                Text(
                    text = SearchFilterSummary.describe(
                        query = active,
                        feedName = feeds.firstOrNull { it.id == active.feedId }?.let { it.title ?: it.url },
                        folderName = folders.firstOrNull { it.id == active.folderId }?.name,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
                )
            }
            if (saved.isNotEmpty()) {
                SavedSearchRow(
                    saved = saved,
                    onMenu = { menuFor = it },
                    onApply = { s ->
                        filters = s.query.copy(text = "")
                        text = s.query.text
                    },
                )
            }

            if (busy) {
                // Статус поиска — liveRegion: TalkBack объявляет «Ищу…» сам.
                Text(
                    text = "Ищу…",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            when {
                error != null -> ErrorState(
                    title = "Поиск не выполнен",
                    message = error ?: "",
                    onRetry = { reload++ },
                    modifier = Modifier.fillMaxSize(),
                )

                results.isNotEmpty() -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = Dimensions.PageBottom),
                ) {
                    items(count = results.size, key = { results[it].id }) { index ->
                        val card = results[index]
                        // Те же карточки, что и в журнале: три раскладки и три размера.
                        ArticleRow(
                            card = card,
                            onClick = { onOpenArticle(card.id) },
                            onToggleRead = {
                                scope.launch {
                                    app.feedRepository.setRead(card.id, !card.isRead)
                                    reload++
                                }
                            },
                            onToggleStar = {
                                scope.launch {
                                    app.feedRepository.setStarred(card.id, !card.isStarred)
                                    reload++
                                }
                            },
                        )
                    }
                }

                searched && canSearch -> EmptyState(
                    icon = Icons.Default.Search,
                    title = "Ничего не найдено",
                    text = if (active.hasFilters) "Попробуйте другое слово или снимите фильтры."
                    else "Попробуйте другое слово или проверьте раскладку клавиатуры.",
                    secondaryLabel = if (active.hasFilters) "Сбросить фильтры" else null,
                    onSecondary = if (active.hasFilters) ({ filters = SearchQuery() }) else null,
                    modifier = Modifier.fillMaxSize(),
                )

                else -> EmptyState(
                    icon = Icons.Default.Search,
                    title = "Поиск по статьям",
                    text = "Введите слово или начало слова (минимум 2 буквы) или выберите фильтр.",
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }

    // --- панель фильтров ---
    if (showFilters) {
        val scheme = MaterialTheme.colorScheme
        ModalBottomSheet(
            onDismissRequest = { showFilters = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = RoundedCornerShape(
                topStart = Dimensions.CornerExtraLarge,
                topEnd = Dimensions.CornerExtraLarge,
            ),
            containerColor = scheme.surfaceContainerLow,
            dragHandle = { BottomSheetDefaults.DragHandle() },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = Dimensions.ScreenWide),
            ) {
                Text(
                    text = "Фильтры поиска",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = scheme.onSurface,
                    modifier = Modifier.padding(horizontal = Dimensions.SheetPad, vertical = Dimensions.Gap),
                )
                ChoiceRow(
                    title = "Канал",
                    options = listOf("" to "Все") + feeds.map { it.id.toString() to (it.title ?: it.url) },
                    selected = filters.feedId?.toString() ?: "",
                    onSelect = { v -> filters = filters.copy(feedId = v.toLongOrNull()) },
                )
                ChoiceRow(
                    title = "Папка",
                    options = listOf("" to "Все") + folders.map { it.id.toString() to it.name },
                    selected = filters.folderId?.toString() ?: "",
                    onSelect = { v -> filters = filters.copy(folderId = v.toLongOrNull()) },
                )
                ChoiceRow(
                    title = "Период",
                    options = SearchPeriod.options.map { it.first.toString() to it.second },
                    selected = filters.periodDays.toString(),
                    onSelect = { v ->
                        filters = filters.copy(periodDays = v.toIntOrNull() ?: SearchPeriod.ANY)
                    },
                )
                SwitchRow(
                    title = "Только звёзды",
                    checked = filters.starredOnly,
                    onChange = { filters = filters.copy(starredOnly = it) },
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Dimensions.SheetPad, vertical = Dimensions.CardPadding),
                    horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
                ) {
                    FilledTonalButton(
                        onClick = { filters = SearchQuery() },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = Dimensions.Touch),
                    ) { Text("Сбросить") }
                    Button(
                        onClick = { showFilters = false },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = Dimensions.Touch),
                    ) { Text("Готово") }
                }
            }
        }
    }

    // --- шторка «Сохранить поиск» ---
    if (saveDialog) {
        MinisInputSheet(
            title = "Сохранить поиск",
            label = "Название",
            initial = SavedSearchNaming.suggest(active),
            confirmLabel = "Сохранить",
            onDismiss = { saveDialog = false },
            onConfirm = { name ->
                saveDialog = false
                scope.launch { app.savedSearches.save(name, active) }
            },
        )
    }

    // --- шторка действий для сохранённого поиска ---
    menuFor?.let { target ->
        MinisActionSheet(
            title = target.name,
            subtitle = "Сохранённый поиск",
            onDismiss = { menuFor = null },
            actions = listOf(
                SheetAction(
                    title = "Переименовать",
                    icon = Icons.Default.Edit,
                    onClick = { renameTarget = target },
                ),
                SheetAction(
                    title = "Удалить",
                    icon = Icons.Default.Delete,
                    destructive = true,
                    onClick = { scope.launch { app.savedSearches.delete(target.id) } },
                ),
            ),
        )
    }

    // --- шторка «Переименовать» ---
    renameTarget?.let { target ->
        MinisInputSheet(
            title = "Переименовать поиск",
            label = "Название",
            initial = target.name,
            confirmLabel = "Сохранить",
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                val t = target
                renameTarget = null
                scope.launch { app.savedSearches.rename(t.id, name) }
            },
        )
    }
}

/** Ряд сохранённых поисков: тап — применить, долгий тап — меню (переименовать / удалить). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedSearchRow(
    saved: List<SavedSearch>,
    onMenu: (SavedSearch) -> Unit,
    onApply: (SavedSearch) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
        horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (s in saved) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .heightIn(min = Dimensions.Touch)
                    .combinedClickable(
                        onClick = { onApply(s) },
                        onLongClick = { onMenu(s) },
                    ),
            ) {
                Box(contentAlignment = Alignment.CenterStart) {
                    Text(
                        text = s.name,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(
                            horizontal = Dimensions.Screen,
                            vertical = Dimensions.Gap,
                        ),
                    )
                }
            }
        }
    }
}
