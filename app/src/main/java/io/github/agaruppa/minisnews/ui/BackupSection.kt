package io.github.agaruppa.minisnews.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.BackupCodec
import io.github.agaruppa.minisnews.data.BackupResult
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Раздел «Бэкап» (5.8, этап 6b): экспорт настроек в JSON через SAF и импорт с
 * подтверждением. Секреты (ключ ИИ) и служебные ключи в файл не пишутся и при импорте
 * игнорируются — это гарантирует [BackupCodec] по реестру настроек.
 */
@Composable
internal fun BackupSection(app: App, snackbar: SnackbarHostState, scope: CoroutineScope) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<BackupResult?>(null) }

    // Экспорт: системный диалог «Сохранить как» с готовым именем файла.
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val at = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS)
                val values = app.settings.backupValues()
                val json = BackupCodec.encode(values, at.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                val written = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: error("нет доступа к файлу")
                    }.isSuccess
                }
                snackbar.showSnackbar(
                    if (written) "Бэкап сохранён: настроек ${values.size}"
                    else "Не удалось записать файл"
                )
            }
        }
    }

    // Импорт: выбор файла, разбор, затем подтверждение с итогом.
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            input.readBytes().toString(Charsets.UTF_8)
                        }
                    }.getOrNull()
                }
                if (text == null) {
                    snackbar.showSnackbar("Не удалось прочитать файл")
                    return@launch
                }
                val result = withContext(Dispatchers.Default) { BackupCodec.decode(text) }
                if (!result.ok) {
                    snackbar.showSnackbar(result.error ?: "Файл не подошёл")
                } else {
                    pending = result
                }
            }
        }
    }

    Text(
        text = "В файл попадают только обычные настройки. Ключ ИИ и служебные данные " +
            "(тема лончера, счётчики перевода) не сохраняются и при импорте игнорируются.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
        horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
    ) {
        OutlinedButton(onClick = {
            val at = OffsetDateTime.now().truncatedTo(ChronoUnit.MINUTES)
            exportLauncher.launch(BackupCodec.fileName(at))
        }) { Text("Экспортировать настройки…") }
        OutlinedButton(onClick = {
            importLauncher.launch(
                arrayOf("application/json", "text/plain", "application/octet-stream")
            )
        }) { Text("Импортировать…") }
    }

    val result = pending
    if (result != null) {
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Импортировать настройки?") },
            text = {
                Text(
                    buildString {
                        append("Файл: ${result.exportedAt ?: "без даты"}.\n")
                        append("Будет применено настроек: ${result.applied.size}, ")
                        append("пропущено: ${result.skipped.size}.\n")
                        append("Текущие значения этих настроек будут заменены.")
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        val applied = app.settings.applyBackup(result)
                        snackbar.showSnackbar(
                            "Импортировано настроек: $applied, пропущено: ${result.skipped.size}"
                        )
                    }
                }) { Text("Импортировать") }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text("Отмена") }
            },
        )
    }
}
