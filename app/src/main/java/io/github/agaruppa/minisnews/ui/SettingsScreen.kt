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
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Варианты темы: лончер / система / светлая / тёмная (5). */
private val THEME_MODES = listOf(
    "launcher" to "Как в лончере",
    "system" to "По системе",
    "light" to "Светлая",
    "dark" to "Тёмная",
)

/** Интервалы автообновления, минут: -1 — выключено. */
private val INTERVALS = listOf(
    -1 to "Выкл",
    15 to "15 минут",
    60 to "1 час",
    360 to "6 часов",
)

/**
 * Настройки (3.3, 7): тема, автообновление, обновление при открытии, читалка,
 * ИИ и перевод (5.5, 5.6), очистка кэша. Бэкапа в этом этапе нет.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: App, onBack: () -> Unit) {
    var settings by remember { mutableStateOf(AppSettings()) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showCleanup by remember { mutableStateOf(false) }
    var cleanupDays by remember { mutableStateOf("30") }

    LaunchedEffect(Unit) {
        app.settings.settings.collectLatest { settings = it }
    }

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
            SectionTitle("Тема")
            for ((mode, label) in THEME_MODES) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = settings.themeMode == mode,
                            role = Role.RadioButton,
                            onClick = { scope.launch { app.settings.setThemeMode(mode) } },
                        )
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = settings.themeMode == mode, onClick = null)
                    Text(label, modifier = Modifier.padding(start = 12.dp))
                }
            }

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
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Обновлять при открытии", modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.refreshOnOpen,
                    onCheckedChange = { v -> scope.launch { app.settings.setRefreshOnOpen(v) } },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Только по Wi-Fi", modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.wifiOnly,
                    onCheckedChange = { v -> scope.launch { app.settings.setWifiOnly(v) } },
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("Читалка")
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Автозагрузка полного текста", modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.autoloadFullText,
                    onCheckedChange = { v -> scope.launch { app.settings.setAutoloadFullText(v) } },
                )
            }
            Text(
                text = "Полный текст статьи скачивается с сайта при открытии. Выключено — только по кнопке.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("ИИ и перевод")
            AiSettingsSection(app = app, settings = settings, snackbar = snackbar, scope = scope)

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            SectionTitle("Кэш статей")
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
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}
