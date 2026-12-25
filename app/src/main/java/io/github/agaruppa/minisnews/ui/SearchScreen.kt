package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.SavedSearch
import io.github.agaruppa.minisnews.data.SavedSearchNaming
import io.github.agaruppa.minisnews.data.SearchFilterSummary
import io.github.agaruppa.minisnews.data.SearchPeriod
import io.github.agaruppa.minisnews.data.SearchQuery
import io.github.agaruppa.minisnews.data.db.ArticleCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Поиск по заголовкам и тексту статей (3.3) с фильтрами и сохранёнными поисками
 * (3.1, этап 6c): FTS4 `unicode61` + канал / папка / звёзды / период.
 * Запрос уходит с задержкой 250 мс после последнего изменения запроса или фильтров.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(app: App, onOpenArticle: (Long) -> Unit, onBack: () -> Unit) {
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
    var menuFor by remember { mutableStateOf<Long?>(null) }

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
        topBar = {
            TopAppBar(
                title = {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = { Text("Поиск по статьям") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        trailingIcon = {
                            if (text.isNotEmpty()) {
                                IconButton(onClick = { text = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Очистить")
                                }
                            }
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // --- фильтры и сохранённые поиски (6c) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            if (saved.isNotEmpty()) {
                SavedSearchRow(
                    saved = saved,
                    menuFor = menuFor,
                    onMenu = { menuFor = it },
                    onApply = { s ->
                        filters = s.query.copy(text = "")
                        text = s.query.text
                    },
                    onRename = { renameTarget = it },
                    onDelete = { s -> scope.launch { app.savedSearches.delete(s.id) } },
                )
            }
            HorizontalDivider()

            if (busy) {
                Text(
                    text = "Ищу…",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            when {
                error != null -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Поиск не выполнен: $error",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                results.isNotEmpty() -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(count = results.size, key = { results[it].id }) { index ->
                        val card = results[index]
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
                        HorizontalDivider()
                    }
                }

                searched && canSearch -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("Ничего не найдено", style = MaterialTheme.typography.bodyLarge)
                }

                else -> Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Введите слово или начало слова (минимум 2 буквы) " +
                            "или выберите фильтр.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // --- панель фильтров ---
    if (showFilters) {
        ModalBottomSheet(
            onDismissRequest = { showFilters = false },
            sheetState = rememberModalBottomSheetState(),
        ) {
            // Лист прокручивается: каналов и папок может быть много.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
            ) {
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
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Только звёзды", modifier = Modifier.weight(1f))
                    FilterChip(
                        selected = filters.starredOnly,
                        onClick = { filters = filters.copy(starredOnly = !filters.starredOnly) },
                        label = { Text(if (filters.starredOnly) "Да" else "Нет") },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = { filters = SearchQuery() }) { Text("Сбросить фильтры") }
                    TextButton(onClick = { showFilters = false }) { Text("Готово") }
                }
            }
        }
    }

    // --- диалог «Сохранить поиск» ---
    if (saveDialog) {
        var name by remember { mutableStateOf(SavedSearchNaming.suggest(active)) }
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("Сохранить поиск") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    saveDialog = false
                    scope.launch { app.savedSearches.save(name, active) }
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { saveDialog = false }) { Text("Отмена") }
            },
        )
    }

    // --- диалог «Переименовать» ---
    renameTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Переименовать поиск") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val t = target
                    renameTarget = null
                    scope.launch { app.savedSearches.rename(t.id, name) }
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Отмена") }
            },
        )
    }
}

/** Ряд сохранённых поисков: тап — применить, долгий тап — меню (переименовать / удалить). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SavedSearchRow(
    saved: List<SavedSearch>,
    menuFor: Long?,
    onMenu: (Long?) -> Unit,
    onApply: (SavedSearch) -> Unit,
    onRename: (SavedSearch) -> Unit,
    onDelete: (SavedSearch) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (s in saved) {
            Box {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    // Свой чипс: M3 не добавляет ему минимальную область нажатия,
                    // поэтому 48 dp задаём сами (гайдлайн: цель нажатия >= 48 dp).
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .combinedClickable(
                            onClick = { onApply(s) },
                            onLongClick = { onMenu(s.id) },
                        ),
                ) {
                    Box(contentAlignment = Alignment.CenterStart) {
                        Text(
                            text = s.name,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                DropdownMenu(expanded = menuFor == s.id, onDismissRequest = { onMenu(null) }) {
                    DropdownMenuItem(
                        text = { Text("Переименовать") },
                        onClick = {
                            onMenu(null)
                            onRename(s)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Удалить") },
                        onClick = {
                            onMenu(null)
                            onDelete(s)
                        },
                    )
                }
            }
        }
    }
}
