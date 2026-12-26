package io.github.agaruppa.minisnews.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.BackupCodec
import io.github.agaruppa.minisnews.data.BackupResult
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Раздел «Бэкап» в стиле Minis Launcher: действия-строки и шторка подтверждения. */
@Composable
internal fun BackupSection(app: App, snackbar: SnackbarHostState, scope: CoroutineScope) {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<BackupResult?>(null) }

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

    SectionTitle("Резервная копия настроек")
    SettingsHintText(
        "В файл попадают только пользовательские настройки. Ключ ИИ и служебные данные устройства не сохраняются и при импорте игнорируются."
    )
    SettingsActionRow(
        title = "Экспортировать настройки",
        subtitle = "Сохранить JSON-файл со всеми параметрами",
        onClick = {
            val at = OffsetDateTime.now().truncatedTo(ChronoUnit.MINUTES)
            exportLauncher.launch(BackupCodec.fileName(at))
        },
    )
    SettingsActionRow(
        title = "Импортировать настройки",
        subtitle = "Восстановить параметры из ранее сохранённого JSON",
        onClick = {
            importLauncher.launch(
                arrayOf("application/json", "text/plain", "application/octet-stream")
            )
        },
    )

    val result = pending
    if (result != null) {
        MinisConfirmSheet(
            title = "Импортировать настройки?",
            message = buildString {
                append("Файл: ${result.exportedAt ?: "без даты"}.\n")
                append("Будет применено настроек: ${result.applied.size}, пропущено: ${result.skipped.size}.\n")
                append("Текущие значения этих настроек будут заменены.")
            },
            confirmLabel = "Импортировать",
            onDismiss = { pending = null },
            onConfirm = {
                scope.launch {
                    val applied = app.settings.applyBackup(result)
                    snackbar.showSnackbar(
                        "Импортировано настроек: $applied, пропущено: ${result.skipped.size}"
                    )
                }
            },
        )
    }
}
