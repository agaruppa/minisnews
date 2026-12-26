package io.github.agaruppa.minisnews.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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
 * Раздел «Очистка статей» / обслуживание в стиле Minis Launcher:
 * автоудаление, ручная очистка через шторку, размер хранилища, кэш и экспорт в Markdown.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    var mdFolder by remember { mutableStateOf("") }
    val context = LocalContext.current
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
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

    LaunchedEffect(reload) {
        stats = runCatching { app.maintenance.storageStats() }.getOrDefault(StorageStats())
        mdFolder = runCatching { app.settings.markdownExportFolder() }.getOrDefault("")
    }

    SectionTitle("Автоудаление")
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
        subtitle = "Старше срока удаляются вместе с текстом и переводами",
        options = listOf("7" to "7 дней", "30" to "30 дней", "90" to "90 дней", "180" to "180 дней"),
        selected = settings.autoDeleteDays.toString(),
        onSelect = { v -> scope.launch { app.settings.setAutoDeleteDays(v.toIntOrNull() ?: 30) } },
    )
    SettingsActionRow(
        title = "Удалить старые статьи сейчас",
        subtitle = "Выбрать порог в днях и очистить базу вручную",
        destructive = true,
        onClick = { showCleanup = true },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Хранилище и кэш")
    SettingsHintText(StorageFormat.summary(stats))
    SettingsActionRow(
        title = "Очистить кэш переводов",
        subtitle = "Удалить сохранённые ИИ-переводы статей",
        onClick = {
            scope.launch {
                val cleared = app.maintenance.clearTranslationCache()
                snackbar.showSnackbar("Кэш переводов очищен: статей $cleared")
                reload++
            }
        },
    )
    SettingsActionRow(
        title = "Очистить кэш картинок",
        subtitle = "Освободить место, занятое превью и обложками",
        onClick = {
            scope.launch {
                val freed = app.maintenance.clearImageCache()
                snackbar.showSnackbar("Кэш картинок очищен: ${StorageFormat.bytes(freed)}")
                reload++
            }
        },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Экспорт в Markdown")
    SettingsActionRow(
        title = "Папка для Markdown",
        subtitle = if (mdFolder.isBlank()) "Не выбрана — нажмите, чтобы указать папку"
        else MarkdownExport.folderLabel(mdFolder),
        onClick = { pickFolder.launch(null) },
    )
    if (mdFolder.isNotBlank()) {
        SettingsActionRow(
            title = "Сбросить папку Markdown",
            subtitle = "Отвязать выбранную папку экспорта",
            destructive = true,
            onClick = {
                scope.launch {
                    app.settings.setMarkdownExportFolder(null)
                    mdFolder = ""
                    snackbar.showSnackbar("Папка для Markdown сброшена")
                }
            },
        )
    }
    SettingsActionRow(
        title = "Экспортировать звёздные статьи",
        subtitle = if (mdFolder.isBlank()) "Сначала выберите папку выше" else "Сохранить отмеченные звёздами статьи в .md",
        enabled = mdFolder.isNotBlank(),
        onClick = {
            val tree = mdFolder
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
        },
    )

    if (showCleanup) {
        val scheme = MaterialTheme.colorScheme
        ModalBottomSheet(
            onDismissRequest = { showCleanup = false },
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
                    .navigationBarsPadding()
                    .padding(
                        start = Dimensions.SheetPad,
                        end = Dimensions.SheetPad,
                        bottom = Dimensions.ScreenWide,
                    ),
            ) {
                Text(
                    text = "Удалить старые статьи?",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = scheme.onSurface,
                )
                Spacer(Modifier.height(Dimensions.Gap))
                Text(
                    text = "Удалить статьи старше, дней:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Dimensions.Gap),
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
                Spacer(Modifier.height(Dimensions.Gap))
                Text(
                    text = if (settings.autoDeleteUnread) {
                        "Непрочитанные тоже удаляются (включена настройка «Удалять и непрочитанные»). Звёзды остаются."
                    } else {
                        "Непрочитанные не трогаются, звёзды остаются."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Dimensions.ScreenWide))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
                ) {
                    FilledTonalButton(
                        onClick = { showCleanup = false },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = Dimensions.Touch),
                    ) {
                        Text("Отмена")
                    }
                    Button(
                        onClick = {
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
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.error,
                            contentColor = scheme.onError,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = Dimensions.Touch),
                    ) {
                        Text("Очистить")
                    }
                }
            }
        }
    }
}
