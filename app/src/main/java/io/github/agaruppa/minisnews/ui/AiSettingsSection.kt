package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.ai.AiProviders
import io.github.agaruppa.minisnews.ai.AiResult
import io.github.agaruppa.minisnews.ai.TranslateLangs
import io.github.agaruppa.minisnews.ai.TranslateScopeKind
import io.github.agaruppa.minisnews.ai.TranslateWhen
import io.github.agaruppa.minisnews.ai.TranslationQuota
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.TranslationUsage
import io.github.agaruppa.minisnews.data.toTranslationSettings
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Дневные лимиты символов, предлагаемые быстрыми пунктами (5.6). */
private val LIMIT_PRESETS = listOf(0 to "Без ограничения", 20_000 to "20 000", 50_000 to "50 000", 200_000 to "200 000")

/** Ключ в UI только точками: сам ключ не показывается и не логируется. */
internal fun maskKey(key: String): String = if (key.isBlank()) "не задан" else "•".repeat(key.length.coerceIn(6, 14))

/**
 * Раздел «ИИ и перевод» в стиле Minis Launcher: чистые строки-действия и
 * современные нижние шторки вместо устаревших `AlertDialog` и `RadioButton`.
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

    var providerSheet by remember { mutableStateOf(false) }
    var modelsSheet by remember { mutableStateOf(false) }
    var keySheet by remember { mutableStateOf(false) }
    var langSheet by remember { mutableStateOf(false) }
    var limitSheet by remember { mutableStateOf(false) }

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

    SectionTitle("Подключение")
    SettingsHintText("Ключ хранится только на устройстве, в бэкап не попадает и в логи не пишется.")
    SettingsActionRow("Провайдер", preset.title, onClick = { providerSheet = true })
    SettingsActionRow("Адрес API", baseUrl.ifBlank { "не задан" }, onClick = { providerSheet = true })
    SettingsActionRow("Модель", model.ifBlank { "не задана" }, onClick = { modelsSheet = true })
    SettingsActionRow("Ключ API", maskKey(settings.aiApiKey), onClick = { keySheet = true })
    SettingsActionRow(
        title = if (checking) "Проверяю подключение…" else "Проверить подключение",
        subtitle = checkResult ?: "Отправить тестовый запрос выбранному провайдеру",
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
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Перевод")
    SettingsActionRow("Язык перевода", langLabel(settings.translateLang), onClick = { langSheet = true })
    val remaining = TranslationQuota.remaining(usage.chars, settings.translateLimitChars)
    val limitSummary = if (settings.translateLimitChars <= 0) {
        "Без ограничения · сегодня ${usage.chars}"
    } else {
        "${settings.translateLimitChars} в день · использовано ${usage.chars}" +
            if (remaining != null) " (осталось $remaining)" else ""
    }
    SettingsActionRow("Дневной лимит символов", limitSummary, onClick = { limitSheet = true })

    ChoiceRow(
        title = "Когда переводить",
        options = TranslateWhen.entries.map { it.id to it.label },
        selected = settings.translateWhen,
        onSelect = { id -> scope.launch { app.settings.setTranslateWhen(id) } },
    )
    ChoiceRow(
        title = "Какие статьи",
        options = TranslateScopeKind.entries.map { it.id to it.label },
        selected = settings.translateScope,
        onSelect = { id -> scope.launch { app.settings.setTranslateScope(id) } },
    )
    SwitchRow(
        title = "Переведённые заголовки в списке",
        checked = settings.translateTitles,
        onChange = { v -> scope.launch { app.settings.setTranslateTitles(v) } },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Очистка статей и кэш")
    SwitchRow(
        title = "Очищать статьи",
        subtitle = "Убирать рекламу, промо и «читайте также» ИИ-проходом вместе с переводом",
        checked = settings.cleanArticles,
        onChange = { v -> scope.launch { app.settings.setCleanArticles(v) } },
    )
    SettingsActionRow(
        title = "Очистить кэш переводов",
        subtitle = "В кэше: ${cache.first} статей · ${cache.second} знаков",
        onClick = {
            scope.launch {
                val cleared = app.feedRepository.clearTranslationCache()
                refreshFacts()
                snackbar.showSnackbar("Кэш переводов очищен: $cleared статей")
            }
        },
    )
    SettingsHintText(report?.let { "Последний проход: $it" } ?: "Проходов перевода ещё не было")

    if (providerSheet) {
        ProviderSheet(
            settings = settings,
            onDismiss = { providerSheet = false },
            onSave = { id, url, modelValue ->
                scope.launch {
                    app.settings.setAiProvider(id)
                    app.settings.setAiBaseUrl(url)
                    app.settings.setAiModel(modelValue)
                }
                providerSheet = false
            },
        )
    }

    if (modelsSheet) {
        ModelsSheet(
            app = app,
            settings = settings,
            onDismiss = { modelsSheet = false },
            onPick = { picked ->
                scope.launch { app.settings.setAiModel(picked) }
                modelsSheet = false
            },
        )
    }

    if (keySheet) {
        MinisInputSheet(
            title = "Ключ API",
            subtitle = "Хранится локально на устройстве и не попадает в бэкап.",
            label = "Новый ключ",
            initial = "",
            confirmLabel = "Сохранить",
            password = true,
            allowBlank = true,
            destructiveLabel = if (settings.aiApiKey.isNotBlank()) "Удалить ключ" else null,
            onDestructive = {
                scope.launch {
                    app.settings.setAiApiKey("")
                    snackbar.showSnackbar("Ключ удалён")
                }
            },
            onDismiss = { keySheet = false },
            onConfirm = { text ->
                keySheet = false
                scope.launch {
                    app.settings.setAiApiKey(text)
                    snackbar.showSnackbar(if (text.isBlank()) "Ключ не изменён" else "Ключ сохранён")
                }
            },
        )
    }

    if (langSheet) {
        MinisChoiceSheet(
            title = "Язык перевода",
            options = TranslateLangs.options.map { (code, label) -> label to (settings.translateLang == code) },
            onDismiss = { langSheet = false },
            onSelect = { idx ->
                TranslateLangs.options.getOrNull(idx)?.first?.let { code ->
                    scope.launch { app.settings.setTranslateLang(code) }
                }
            },
        )
    }

    if (limitSheet) {
        LimitSheet(
            currentLimit = settings.translateLimitChars,
            onDismiss = { limitSheet = false },
            onSave = { value ->
                limitSheet = false
                scope.launch { app.settings.setTranslateLimitChars(value) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProviderSheet(
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit,
) {
    val preset = AiProviders.byId(settings.aiProvider)
    var provider by remember { mutableStateOf(preset.id) }
    var url by remember { mutableStateOf(settings.aiBaseUrl.ifBlank { preset.baseUrl }) }
    var model by remember { mutableStateOf(settings.aiModel.ifBlank { preset.defaultModel }) }
    val scheme = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(
                    start = Dimensions.SheetPad,
                    end = Dimensions.SheetPad,
                    bottom = Dimensions.ScreenWide,
                ),
        ) {
            Text(
                text = "Провайдер ИИ",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(Dimensions.CardPadding))
            for (p in AiProviders.all) {
                val selected = provider == p.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(role = Role.RadioButton) {
                            provider = p.id
                            url = p.baseUrl
                            model = p.defaultModel
                        }
                        .heightIn(min = Dimensions.Touch)
                        .padding(horizontal = Dimensions.GapHalf, vertical = Dimensions.CardPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = p.title,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = scheme.onSurface,
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Выбрано",
                            tint = scheme.primary,
                            modifier = Modifier.size(Dimensions.FloatingBarIcon),
                        )
                    }
                }
            }
            Spacer(Modifier.height(Dimensions.CardPadding))
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                label = { Text("Адрес API") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dimensions.CardPadding))
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                label = { Text("Модель") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dimensions.Screen))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
            ) {
                FilledTonalButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) { Text("Отмена") }
                Button(
                    onClick = { onSave(provider, url, model) },
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) { Text("Сохранить") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelsSheet(
    app: App,
    settings: AppSettings,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    var loading by remember { mutableStateOf(true) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var custom by remember { mutableStateOf("") }
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(Unit) {
        val cfg = app.translationEngine.configOf(settings.toTranslationSettings())
        when (val r = app.aiClient.listModels(cfg)) {
            is AiResult.Ok -> models = r.value
            is AiResult.Failure -> error = r.message
        }
        loading = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(
                    start = Dimensions.SheetPad,
                    end = Dimensions.SheetPad,
                    bottom = Dimensions.ScreenWide,
                ),
        ) {
            Text(
                text = "Модель",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(Dimensions.CardPadding))
            if (loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Dimensions.CardPadding),
                    modifier = Modifier.padding(vertical = Dimensions.Gap),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(Dimensions.FloatingBarIcon))
                    Text("Загружаю список моделей…", style = MaterialTheme.typography.bodyMedium)
                }
            }
            error?.let {
                Text(
                    text = "Список моделей не получен: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = Dimensions.GapHalf),
                )
            }
            for (m in models) {
                val selected = m == settings.aiModel
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(role = Role.RadioButton) { onPick(m) }
                        .heightIn(min = Dimensions.Touch)
                        .padding(horizontal = Dimensions.GapHalf, vertical = Dimensions.CardPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = m,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Выбрано",
                            tint = scheme.primary,
                            modifier = Modifier.size(Dimensions.FloatingBarIcon),
                        )
                    }
                }
            }
            Spacer(Modifier.height(Dimensions.CardPadding))
            OutlinedTextField(
                value = custom,
                onValueChange = { custom = it },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                label = { Text("Другая модель…") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dimensions.Screen))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
            ) {
                FilledTonalButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) { Text("Отмена") }
                Button(
                    enabled = custom.isNotBlank(),
                    onClick = { onPick(custom.trim()) },
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) { Text("Сохранить") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LimitSheet(
    currentLimit: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
) {
    var custom by remember { mutableStateOf(currentLimit.toString()) }
    val scheme = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(
                    start = Dimensions.SheetPad,
                    end = Dimensions.SheetPad,
                    bottom = Dimensions.ScreenWide,
                ),
        ) {
            Text(
                text = "Дневной лимит символов",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = scheme.onSurface,
            )
            Spacer(Modifier.height(Dimensions.CardPadding))
            for ((value, label) in LIMIT_PRESETS) {
                val selected = currentLimit == value
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable(role = Role.RadioButton) { onSave(value) }
                        .heightIn(min = Dimensions.Touch)
                        .padding(horizontal = Dimensions.GapHalf, vertical = Dimensions.CardPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                    )
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Выбрано",
                            tint = scheme.primary,
                            modifier = Modifier.size(Dimensions.FloatingBarIcon),
                        )
                    }
                }
            }
            Spacer(Modifier.height(Dimensions.CardPadding))
            OutlinedTextField(
                value = custom,
                onValueChange = { custom = it.filter { c -> c.isDigit() } },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                label = { Text("Своё значение") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(Dimensions.Screen))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
            ) {
                FilledTonalButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) { Text("Отмена") }
                Button(
                    onClick = { onSave(custom.toIntOrNull() ?: 0) },
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = Dimensions.Touch),
                ) { Text("Сохранить") }
            }
        }
    }
}

private fun langLabel(code: String): String =
    TranslateLangs.options.firstOrNull { it.first == code }?.second ?: code
