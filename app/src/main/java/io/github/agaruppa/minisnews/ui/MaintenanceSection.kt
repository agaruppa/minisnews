package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.MarkdownExport
import io.github.agaruppa.minisnews.data.StorageFormat
import io.github.agaruppa.minisnews.data.StorageStats
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    // Папка SAF для экспорта в Markdown (3.1, этап 6c): служебный ключ устройства.
    var mdFolder by remember { mutableStateOf("") }
    val context = LocalContext.current
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
                // Доступ к папке сохраняем на будущее: экспорт пойдёт и после перезапуска.
                // Вызов системы — на IO, не на главном потоке.
                withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                    }
                }
                app.settings.setMarkdownExportFolder(uri.toString())
                mdFolder = uri.toString()
                snackbar.showSnackbar("Папка для Markdown выбрана")
            }
        }
    }

    // Размер хранилища пересчитывается при входе в раздел и после каждой операции.
    LaunchedEffect(reload) {
        stats = runCatching { app.maintenance.storageStats() }.getOrDefault(StorageStats())
        mdFolder = runCatching { app.settings.markdownExportFolder() }.getOrDefault("")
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
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
    ) {
        Text("Удалить старые статьи сейчас…")
    }

    Text(
        text = "Размер хранилища",
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(start = Dimensions.Screen, top = Dimensions.CardPadding, bottom = Dimensions.GapHalf),
    )
    Text(
        text = StorageFormat.summary(stats),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    )

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
        horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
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

    // --- экспорт статей в Markdown (3.1, этап 6c) ---
    Text(
        text = "Экспорт в Markdown",
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(start = Dimensions.Screen, top = Dimensions.CardPadding, bottom = Dimensions.GapHalf),
    )
    Text(
        text = if (mdFolder.isBlank()) "Папка не выбрана"
        else "Папка: " + MarkdownExport.folderLabel(mdFolder),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
        horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
    ) {
        OutlinedButton(onClick = { pickFolder.launch(null) }) { Text("Выбрать папку…") }
        if (mdFolder.isNotBlank()) {
            OutlinedButton(onClick = {
                scope.launch {
                    app.settings.setMarkdownExportFolder(null)
                    mdFolder = ""
                    snackbar.showSnackbar("Папка для Markdown сброшена")
                }
            }) { Text("Сбросить") }
        }
    }
    OutlinedButton(
        onClick = {
            val tree = mdFolder
            if (tree.isBlank()) {
                scope.launch { snackbar.showSnackbar("Сначала выберите папку для Markdown") }
            } else {
                scope.launch {
                    val report = runCatching {
                        app.markdownExporter.exportStarred(Uri.parse(tree))
                    }.getOrNull()
                    snackbar.showSnackbar(
                        if (report == null) "Экспорт не удался: папка недоступна"
                        else "Сохранено ${report.saved}, пропущено ${report.skipped}"
                    )
                    reload++
                }
            }
        },
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    ) {
        Text("Экспортировать звёздные статьи")
    }

    if (showCleanup) {
        AlertDialog(
            onDismissRequest = { showCleanup = false },
            title = { Text("Удалить старые статьи?") },
            text = {
                Column {
                    Text("Удалить статьи старше, дней:")
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = Dimensions.Gap),
                        horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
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
                        modifier = Modifier.padding(top = Dimensions.Gap),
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
