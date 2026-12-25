package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.StorageFormat
import io.github.agaruppa.minisnews.data.StorageStats
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Раздел «Очистка статей» / обслуживание (5.5, этап 6b): автоудаление старых статей,
 * ручная очистка, размер хранилища, очистка кэшей переводов и картинок.
 */
@Composable
internal fun MaintenanceSection(
    app: App,
    settings: AppSettings,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
) {
    var stats by remember { mutableStateOf(StorageStats()) }
    var showCleanup by remember { mutableStateOf(false) }
    var cleanupDays by remember { mutableStateOf(settings.autoDeleteDays.toString()) }
    var reload by remember { mutableStateOf(0) }

    // Размер хранилища пересчитывается при входе в раздел и после каждой операции.
    LaunchedEffect(reload) {
        stats = runCatching { app.maintenance.storageStats() }.getOrDefault(StorageStats())
    }

    SwitchRow(
        title = "Автоудалять старые статьи",
        subtitle = "Чистка в конце обновления лент, без фонового воркера",
        checked = settings.autoDeleteEnabled,
        onChange = { v -> scope.launch { app.settings.setAutoDeleteEnabled(v) } },
    )
    SwitchRow(
        title = "Выполнять при обновлении лент",
        checked = settings.autoDeleteOnRefresh,
        onChange = { v -> scope.launch { app.settings.setAutoDeleteOnRefresh(v) } },
    )
    SwitchRow(
        title = "Удалять и непрочитанные",
        subtitle = "Иначе удаляются только прочитанные; звёзды остаются всегда",
        checked = settings.autoDeleteUnread,
        onChange = { v -> scope.launch { app.settings.setAutoDeleteUnread(v) } },
    )
    ChoiceRow(
        title = "Хранить статьи, дней",
        subtitle = "Статьи старше этого срока удаляются вместе с текстом и кэшем перевода",
        options = listOf("7" to "7", "30" to "30", "90" to "90", "180" to "180"),
        selected = settings.autoDeleteDays.toString(),
        onSelect = { v -> scope.launch { app.settings.setAutoDeleteDays(v.toIntOrNull() ?: 30) } },
    )

    OutlinedButton(
        onClick = { showCleanup = true },
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text("Удалить старые статьи сейчас…")
    }

    Text(
        text = "Размер хранилища",
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 2.dp),
    )
    Text(
        text = StorageFormat.summary(stats),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
    )

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(onClick = {
            scope.launch {
                val cleared = app.maintenance.clearTranslationCache()
                snackbar.showSnackbar("Кэш переводов очищен: статей $cleared")
                reload++
            }
        }) { Text("Очистить кэш переводов") }
        OutlinedButton(onClick = {
            scope.launch {
                val freed = app.maintenance.clearImageCache()
                snackbar.showSnackbar("Кэш картинок очищен: ${StorageFormat.bytes(freed)}")
                reload++
            }
        }) { Text("Очистить кэш картинок") }
    }

    if (showCleanup) {
        AlertDialog(
            onDismissRequest = { showCleanup = false },
            title = { Text("Удалить старые статьи?") },
            text = {
                Column {
                    Text("Удалить статьи старше, дней:")
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (d in listOf(7, 30, 90, 180)) {
                            FilterChip(
                                selected = cleanupDays == d.toString(),
                                onClick = { cleanupDays = d.toString() },
                                label = { Text("$d") },
                            )
                        }
                    }
                    Text(
                        text = if (settings.autoDeleteUnread) {
                            "Непрочитанные тоже удаляются (настройка «Удалять и непрочитанные»). " +
                                "Звёзды остаются."
                        } else {
                            "Непрочитанные не трогаются, звёзды остаются."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showCleanup = false
                    val days = cleanupDays.toIntOrNull() ?: 30
                    scope.launch {
                        app.settings.setCleanupDays(days)
                        val deleted = app.maintenance.deleteOldArticles(
                            now = System.currentTimeMillis(),
                            days = days,
                            includeUnread = settings.autoDeleteUnread,
                        )
                        snackbar.showSnackbar("Удалено статей: $deleted")
                        reload++
                    }
                }) { Text("Очистить") }
            },
            dismissButton = {
                TextButton(onClick = { showCleanup = false }) { Text("Отмена") }
            },
        )
    }
}
