package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.db.ArticleCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Поиск по заголовкам и тексту статей (3.3): FTS4 `unicode61`.
 * Запрос уходит с задержкой 250 мс после последнего нажатия клавиши.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(app: App, onOpenArticle: (Long) -> Unit, onBack: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ArticleCard>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(text) {
        val q = text.trim()
        if (q.length < 2) {
            results = emptyList()
            searched = false
            return@LaunchedEffect
        }
        delay(250)
        busy = true
        results = runCatching { app.feedRepository.search(q, 200) }.getOrDefault(emptyList())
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
            if (busy) {
                Text(
                    text = "Ищу…",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            when {
                results.isNotEmpty() -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(count = results.size, key = { results[it].id }) { index ->
                        val card = results[index]
                        ArticleRow(
                            card = card,
                            onClick = { onOpenArticle(card.id) },
                            onToggleRead = {
                                app.appScope.launch {
                                    app.feedRepository.setRead(card.id, !card.isRead)
                                }
                            },
                            onToggleStar = {
                                app.appScope.launch {
                                    app.feedRepository.setStarred(card.id, !card.isStarred)
                                }
                            },
                        )
                        HorizontalDivider()
                    }
                }

                searched && text.trim().length >= 2 -> Column(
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
                        text = "Введите слово или начало слова (минимум 2 буквы).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
