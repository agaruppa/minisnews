package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.ai.AiProviders
import io.github.agaruppa.minisnews.ai.AiResult
import io.github.agaruppa.minisnews.ai.TranslateLangs
import io.github.agaruppa.minisnews.ai.TranslateScopeKind
import io.github.agaruppa.minisnews.ai.TranslateWhen
import io.github.agaruppa.minisnews.ai.TranslationQuota
import io.github.agaruppa.minisnews.ai.TranslationSettings
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.TranslationUsage
import io.github.agaruppa.minisnews.data.toTranslationSettings
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Дневные лимиты символов, предлагаемые кнопками (5.6). */
private val LIMIT_PRESETS = listOf(0 to "Без ограничения", 20_000 to "20 000", 50_000 to "50 000", 200_000 to "200 000")

/** Ключ в UI только точками: сам ключ не показывается и не логируется. */
internal fun maskKey(key: String): String = if (key.isBlank()) "не задан" else "•".repeat(key.length.coerceIn(6, 14))

/**
 * Раздел «ИИ и перевод» (5.5, 5.6, 4.4): провайдер и ключ, проверка подключения,
 * язык перевода, дневной лимит символов, когда и какие статьи переводить,
 * очистка статей, кэш переводов и отчёт последнего прохода.
 */
@Composable
fun AiSettingsSection(
    app: App,
    settings: AppSettings,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
) {
    val preset = AiProviders.byId(settings.aiProvider)
    val baseUrl = settings.aiBaseUrl.ifBlank { preset.baseUrl }
    val model = settings.aiModel.ifBlank { preset.defaultModel }

    var providerDialog by remember { mutableStateOf(false) }
    var modelsDialog by remember { mutableStateOf(false) }
    var keyDialog by remember { mutableStateOf(false) }
    var langDialog by remember { mutableStateOf(false) }
    var limitDialog by remember { mutableStateOf(false) }

    var checking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<String?>(null) }
    var usage by remember { mutableStateOf(TranslationUsage()) }
    var cache by remember { mutableStateOf(0 to 0L) }
    var report by remember { mutableStateOf<String?>(null) }

    suspend fun refreshFacts() {
        usage = app.settings.translationUsage(FeedRepository.todayKey())
        cache = app.feedRepository.translationCacheSize()
        report = app.settings.lastTranslationReport()
    }

    LaunchedEffect(settings.aiProvider, settings.translateLimitChars, settings.aiModel) { refreshFacts() }

    Text(
        text = "Провайдер и ключ. Ключ хранится только на устройстве, в бэкап не попадает и в логи не пишется.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    )

    ValueRow("Провайдер", preset.title) { providerDialog = true }
    ValueRow("Адрес API", baseUrl.ifBlank { "не задан" }) { providerDialog = true }
    ValueRow("Модель", model.ifBlank { "не задана" }) { modelsDialog = true }
    ValueRow("Ключ", maskKey(settings.aiApiKey)) { keyDialog = true }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
        horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
    ) {
        OutlinedButton(
            enabled = !checking,
            onClick = {
                checking = true
                checkResult = null
                scope.launch {
                    val cfg = app.translationEngine.configOf(settings.toTranslationSettings())
                    checkResult = when (val r = app.aiClient.checkConnection(cfg)) {
                        is AiResult.Ok -> "Подключение работает"
                        is AiResult.Failure -> r.message
                    }
                    checking = false
                }
            },
        ) { Text(if (checking) "Проверяю…" else "Проверить подключение") }
        if (checking) CircularProgressIndicator(modifier = Modifier.height(Dimensions.IconSmall))
    }
    checkResult?.let { text ->
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
        )
    }

    Spacer(Modifier.height(Dimensions.Gap))
    AiSectionTitle("Перевод")
    ValueRow("Язык перевода", langLabel(settings.translateLang)) { langDialog = true }
    ValueRow(
        "Дневной лимит символов",
        if (settings.translateLimitChars <= 0) "Без ограничения" else "${settings.translateLimitChars} в день",
    ) { limitDialog = true }
    val remaining = TranslationQuota.remaining(usage.chars, settings.translateLimitChars)
    Text(
        text = if (remaining == null) {
            "Использовано сегодня: ${usage.chars} из без ограничения"
        } else {
            "Использовано сегодня: ${usage.chars} из ${settings.translateLimitChars}"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    )

    Text(
        text = "Когда переводить",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(start = Dimensions.Screen, top = Dimensions.Gap),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen),
        horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
    ) {
        for (mode in TranslateWhen.entries) {
            FilterChip(
                selected = settings.translateWhen == mode.id,
                onClick = { scope.launch { app.settings.setTranslateWhen(mode.id) } },
                label = { Text(mode.label) },
            )
        }
    }

    Text(
        text = "Какие статьи",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(start = Dimensions.Screen, top = Dimensions.Gap),
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen),
        horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
    ) {
        for (kind in TranslateScopeKind.entries) {
            FilterChip(
                selected = settings.translateScope == kind.id,
                onClick = { scope.launch { app.settings.setTranslateScope(kind.id) } },
                label = { Text(kind.label) },
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Переведённые заголовки в списке", modifier = Modifier.weight(1f))
        Switch(
            checked = settings.translateTitles,
            onCheckedChange = { v -> scope.launch { app.settings.setTranslateTitles(v) } },
        )
    }

    Spacer(Modifier.height(Dimensions.Gap))
    AiSectionTitle("Очистка статей")
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Очищать статьи", modifier = Modifier.weight(1f))
        Switch(
            checked = settings.cleanArticles,
            onCheckedChange = { v -> scope.launch { app.settings.setCleanArticles(v) } },
        )
    }
    Text(
        text = "Реклама, промо, навигация и «читайте также» убираются ИИ-проходом вместе с переводом.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    )

    Spacer(Modifier.height(Dimensions.Gap))
    AiSectionTitle("Кэш переводов")
    Text(
        text = "В кэше: ${cache.first} статей · ${cache.second} знаков",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = Dimensions.Screen),
    )
    OutlinedButton(
        onClick = {
            scope.launch {
                val cleared = app.feedRepository.clearTranslationCache()
                refreshFacts()
                snackbar.showSnackbar("Кэш переводов очищен: $cleared статей")
            }
        },
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
    ) { Text("Очистить кэш переводов") }

    Text(
        text = report?.let { "Последний проход: $it" } ?: "Проходов перевода ещё не было",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    )

    if (providerDialog) {
        ProviderDialog(
            settings = settings,
            onDismiss = { providerDialog = false },
            onSave = { id, url, modelValue ->
                scope.launch {
                    app.settings.setAiProvider(id)
                    app.settings.setAiBaseUrl(url)
                    app.settings.setAiModel(modelValue)
                }
                providerDialog = false
            },
        )
    }

    if (modelsDialog) {
        ModelsDialog(
            app = app,
            settings = settings,
            onDismiss = { modelsDialog = false },
            onPick = { picked ->
                scope.launch { app.settings.setAiModel(picked) }
                modelsDialog = false
            },
        )
    }

    if (keyDialog) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { keyDialog = false },
            title = { Text("Ключ API") },
            text = {
                Column {
                    Text("Ключ хранится на устройстве и не попадает в бэкап.")
                    Spacer(Modifier.height(Dimensions.Gap))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        label = { Text("Новый ключ") },
                        // Ключ не показываем на экране: только точки.
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        app.settings.setAiApiKey(text)
                        snackbar.showSnackbar(if (text.isBlank()) "Ключ не изменён" else "Ключ сохранён")
                    }
                    keyDialog = false
                }) { Text("Сохранить") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        scope.launch {
                            app.settings.setAiApiKey("")
                            snackbar.showSnackbar("Ключ удалён")
                        }
                        keyDialog = false
                    }) { Text("Удалить ключ") }
                    TextButton(onClick = { keyDialog = false }) { Text("Отмена") }
                }
            },
        )
    }

    if (langDialog) {
        AlertDialog(
            onDismissRequest = { langDialog = false },
            title = { Text("Язык перевода") },
            text = {
                Column {
                    for ((code, label) in TranslateLangs.options) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = settings.translateLang == code,
                                    role = Role.RadioButton,
                                    onClick = {
                                        scope.launch { app.settings.setTranslateLang(code) }
                                        langDialog = false
                                    },
                                )
                                .padding(vertical = Dimensions.GapHalf),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = settings.translateLang == code, onClick = null)
                            Text(label, modifier = Modifier.padding(start = Dimensions.CardPadding))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { langDialog = false }) { Text("Закрыть") } },
        )
    }

    if (limitDialog) {
        var custom by remember { mutableStateOf(settings.translateLimitChars.toString()) }
        AlertDialog(
            onDismissRequest = { limitDialog = false },
            title = { Text("Дневной лимит символов") },
            text = {
                Column {
                    for ((value, label) in LIMIT_PRESETS) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = settings.translateLimitChars == value,
                                    role = Role.RadioButton,
                                    onClick = {
                                        scope.launch { app.settings.setTranslateLimitChars(value) }
                                        limitDialog = false
                                    },
                                )
                                .padding(vertical = Dimensions.GapHalf),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = settings.translateLimitChars == value, onClick = null)
                            Text(label, modifier = Modifier.padding(start = Dimensions.CardPadding))
                        }
                    }
                    Spacer(Modifier.height(Dimensions.Gap))
                    OutlinedTextField(
                        value = custom,
                        onValueChange = { custom = it.filter { c -> c.isDigit() } },
                        singleLine = true,
                        label = { Text("Своё значение") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val value = custom.toIntOrNull() ?: 0
                    scope.launch { app.settings.setTranslateLimitChars(value) }
                    limitDialog = false
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { limitDialog = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
        Text("Изменить", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ProviderDialog(
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
) {
    val preset = AiProviders.byId(settings.aiProvider)
    var provider by remember { mutableStateOf(preset.id) }
    var url by remember { mutableStateOf(settings.aiBaseUrl.ifBlank { preset.baseUrl }) }
    var model by remember { mutableStateOf(settings.aiModel.ifBlank { preset.defaultModel }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Провайдер ИИ") },
        text = {
            Column {
                for (p in AiProviders.all) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = provider == p.id,
                                role = Role.RadioButton,
                                onClick = {
                                    provider = p.id
                                    url = p.baseUrl
                                    model = p.defaultModel
                                },
                            )
                            .padding(vertical = Dimensions.GapHalf),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = provider == p.id, onClick = null)
                        Text(p.title, modifier = Modifier.padding(start = Dimensions.CardPadding))
                    }
                }
                Spacer(Modifier.height(Dimensions.Gap))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    singleLine = true,
                    label = { Text("Адрес API") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Dimensions.Gap))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    singleLine = true,
                    label = { Text("Модель") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(provider, url, model) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun ModelsDialog(
    app: App,
    settings: AppSettings,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var custom by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val cfg = app.translationEngine.configOf(settings.toTranslationSettings())
        when (val r = app.aiClient.listModels(cfg)) {
            is AiResult.Ok -> models = r.value
            is AiResult.Failure -> error = r.message
        }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Модель") },
        text = {
            Column {
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.height(Dimensions.Screen))
                        Text("  Загружаю список моделей…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                error?.let {
                    Text("Список моделей не получен: $it", style = MaterialTheme.typography.bodySmall)
                }
                for (m in models) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = false,
                                role = Role.RadioButton,
                                onClick = { onPick(m) },
                            )
                            .padding(vertical = Dimensions.GapHalf),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = false, onClick = null)
                        Text(m, modifier = Modifier.padding(start = Dimensions.CardPadding))
                    }
                }
                Spacer(Modifier.height(Dimensions.Gap))
                OutlinedTextField(
                    value = custom,
                    onValueChange = { custom = it },
                    singleLine = true,
                    label = { Text("Другая модель…") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = custom.isNotBlank(),
                onClick = { scope.launch { onPick(custom.trim()) } },
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

private fun langLabel(code: String): String =
    TranslateLangs.options.firstOrNull { it.first == code }?.second ?: code

@Composable
private fun AiSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(start = Dimensions.Screen, top = Dimensions.CardPadding, bottom = Dimensions.GapHalf),
    )
}
