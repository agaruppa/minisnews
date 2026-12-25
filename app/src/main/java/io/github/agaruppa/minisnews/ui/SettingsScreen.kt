package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Интервалы автообновления, минут: -1 — выключено. */
private val INTERVALS = listOf(
    -1 to "Выкл",
    15 to "15 минут",
    60 to "1 час",
    360 to "6 часов",
)

/**
 * Настройки: последнее обновление и подписки (5.1), список статей (5.2), читалка (5.3),
 * отображение и облик (5.4), ИИ и перевод (5.5, 5.6), очистка статей.
 * Названия разделов — как в MyNews. Бэкапа в этом этапе нет.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: App, onBack: () -> Unit) {
    var settings by remember { mutableStateOf(AppSettings()) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showCleanup by remember { mutableStateOf(false) }
    var cleanupDays by remember { mutableStateOf("30") }
    var showRemoveAll by remember { mutableStateOf(false) }
    val feeds by app.feedRepository.feeds.collectAsStateWithLifecycle(initialValue = emptyList())

    LaunchedEffect(Unit) {
        app.settings.settings.collectLatest { settings = it }
    }

    // «Последнее обновление» (5.1): самая свежая метка успешной загрузки среди каналов.
    val lastRefreshedAt = feeds.mapNotNull { it.lastFetchedAt }.maxOrNull()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Настройки") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 32.dp),
        ) {
            SectionTitle("Последнее обновление")
            Text(
                text = if (lastRefreshedAt == null) "Ещё не обновлялось"
                else "Обновлено: ${fullDateLabel(lastRefreshedAt)}",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("Автообновление")
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((minutes, label) in INTERVALS) {
                    FilterChip(
                        selected = settings.refreshIntervalMinutes == minutes,
                        onClick = { scope.launch { app.settings.setRefreshInterval(minutes) } },
                        label = { Text(label) },
                    )
                }
            }
            Text(
                text = "Фоновое обновление идёт через WorkManager, минимальный шаг — 15 минут.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            SwitchRow(
                title = "Обновлять при открытии",
                checked = settings.refreshOnOpen,
                onChange = { v -> scope.launch { app.settings.setRefreshOnOpen(v) } },
            )
            SwitchRow(
                title = "Только по Wi-Fi",
                checked = settings.wifiOnly,
                onChange = { v -> scope.launch { app.settings.setWifiOnly(v) } },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("Список статей")
            ListSettingsSection(app = app, settings = settings, scope = scope)
            SectionTitle("Счётчики непрочитанных")
            UnreadCountsSection(app = app, settings = settings, scope = scope)

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("Читалка")
            ReaderSettingsSection(app = app, settings = settings, scope = scope)

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("Отображение и Облик")
            DisplaySettingsSection(app = app, settings = settings, scope = scope)

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("Жесты")
            GesturesSettingsSection(app = app, settings = settings, scope = scope)

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("ИИ и перевод")
            AiSettingsSection(app = app, settings = settings, snackbar = snackbar, scope = scope)

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("Очистка статей")
            Text(
                text = "Статьи старше ${settings.cleanupDays} дн. удаляются, звёзды остаются.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            OutlinedButton(
                onClick = {
                    cleanupDays = settings.cleanupDays.toString()
                    showCleanup = true
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text("Очистить старые статьи…")
            }

            SectionTitle("Подписки")
            OutlinedButton(
                onClick = { showRemoveAll = true },
                enabled = feeds.isNotEmpty(),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text("Удалить все подписки")
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showCleanup) {
        AlertDialog(
            onDismissRequest = { showCleanup = false },
            title = { Text("Очистка кэша") },
            text = {
                Column {
                    Text("Удалить статьи старше, дней:")
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (d in listOf(7, 30, 90)) {
                            FilterChip(
                                selected = cleanupDays == d.toString(),
                                onClick = { cleanupDays = d.toString() },
                                label = { Text("$d") },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showCleanup = false
                    val days = cleanupDays.toIntOrNull() ?: 30
                    scope.launch {
                        app.settings.setCleanupDays(days)
                        val deleted = app.feedRepository.pruneOlderThan(days)
                        snackbar.showSnackbar("Удалено статей: $deleted")
                    }
                }) { Text("Очистить") }
            },
            dismissButton = {
                TextButton(onClick = { showCleanup = false }) { Text("Отмена") }
            },
        )
    }

    if (showRemoveAll) {
        AlertDialog(
            onDismissRequest = { showRemoveAll = false },
            title = { Text("Удалить все подписки?") },
            text = {
                Text(
                    "Будут удалены все каналы, папки и скачанные статьи " +
                        "(включая звёзды). Отменить это действие нельзя."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showRemoveAll = false
                    scope.launch {
                        val removed = app.feedRepository.deleteAllFeeds()
                        snackbar.showSnackbar("Удалено каналов: $removed")
                    }
                }) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveAll = false }) { Text("Отмена") }
            },
        )
    }
}
