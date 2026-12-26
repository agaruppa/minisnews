package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.settings.Setting
import io.github.agaruppa.minisnews.data.settings.SettingSection
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.CoroutineScope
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
 * Настройки, первый уровень (корень вкладки «Настройки»): список разделов реестра
 * (`Setting.section`) с иконкой, подзаголовком и числом настроек. Тап по разделу открывает его экран
 * ([SettingsSectionScreen]); группировка автоматическая — новый ключ попадает в свой раздел
 * сам, служебный раздел `SERVICE` в списке не показывается.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: App, onOpenSection: (SettingSection) -> Unit) {
    val scrollBehavior = rememberMinisTopBarScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            MinisMediumTopAppBar(title = "Настройки", scrollBehavior = scrollBehavior)
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(
                top = Dimensions.GapHalf,
                bottom = Dimensions.PageBottom,
            ),
            verticalArrangement = Arrangement.spacedBy(Dimensions.SectionTop),
        ) {
            items(settingsGroups(), key = { it.first }) { (groupTitle, sections) ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    SectionTitle(groupTitle)
                    // Разделы одной группы — в общей карточке, между строками разделитель.
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Dimensions.Screen),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            sections.forEachIndexed { index, section ->
                                if (index > 0) {
                                    HorizontalDivider(modifier = Modifier.padding(start = Dimensions.Touch))
                                }
                                SettingsSectionRow(
                                    section = section,
                                    count = Setting.section(section).size,
                                    onClick = { onOpenSection(section) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Разделы реестра по группам первого уровня. Новый раздел реестра не теряется:
 * всё, чего нет в списке групп, показывается в группе «Прочее».
 */
private fun settingsGroups(): List<Pair<String, List<SettingSection>>> {
    val known = SECTION_GROUPS.flatMap { it.second }.toSet()
    val rest = Setting.uiSections().filter { it !in known }
    return if (rest.isEmpty()) SECTION_GROUPS else SECTION_GROUPS + ("Прочее" to rest)
}

/** Группы разделов настроек: заголовок карточки → разделы в ней. */
private val SECTION_GROUPS: List<Pair<String, List<SettingSection>>> = listOf(
    "Лента и чтение" to listOf(
        SettingSection.LIST,
        SettingSection.READER,
        SettingSection.GESTURES,
        SettingSection.DISPLAY,
    ),
    "Данные и сервисы" to listOf(
        SettingSection.ACCOUNT,
        SettingSection.AI,
        SettingSection.MAINTENANCE,
        SettingSection.BACKUP,
    ),
    "О приложении" to listOf(SettingSection.ABOUT),
)

/** Строка раздела: иконка, название, подпись, счётчик настроек и стрелка (touch target ≥ 56dp). */
@Composable
private fun SettingsSectionRow(section: SettingSection, count: Int, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = Dimensions.RowMin),
        leadingContent = {
            Icon(
                imageVector = sectionIcon(section),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        headlineContent = { Text(section.title) },
        supportingContent = sectionSubtitle(section)?.let { text -> { Text(text) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (count > 0) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(Dimensions.GapHalf))
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

/** Иконка раздела; для нового раздела реестра — нейтральная шестерёнка. */
private fun sectionIcon(section: SettingSection): ImageVector = when (section) {
    SettingSection.ACCOUNT -> Icons.Default.Person
    SettingSection.LIST -> Icons.AutoMirrored.Filled.List
    SettingSection.READER -> Icons.Default.Edit
    SettingSection.GESTURES -> Icons.AutoMirrored.Filled.ArrowForward
    SettingSection.DISPLAY -> Icons.Default.Settings
    SettingSection.AI -> Icons.AutoMirrored.Filled.Send
    SettingSection.MAINTENANCE -> Icons.Default.Build
    SettingSection.BACKUP -> Icons.Default.Share
    SettingSection.ABOUT -> Icons.Default.Info
    else -> Icons.Default.MoreVert
}

/** Короткая подпись раздела (что внутри). */
private fun sectionSubtitle(section: SettingSection): String? = when (section) {
    SettingSection.ACCOUNT -> "Автообновление, Wi-Fi, подписки"
    SettingSection.LIST -> "Макет, сортировка, карточки, счётчики"
    SettingSection.READER -> "Шрифт, размер, тема чтения"
    SettingSection.GESTURES -> "Свайпы в списке и читалке"
    SettingSection.DISPLAY -> "Тема, размер текста, облик"
    SettingSection.AI -> "Провайдер, ключ, перевод, очистка"
    SettingSection.MAINTENANCE -> "Автоудаление, хранилище, кэш"
    SettingSection.BACKUP -> "Экспорт и импорт настроек в JSON"
    SettingSection.ABOUT -> "Версия, лицензия, что нового"
    else -> null
}

/**
 * Настройки, второй уровень: один раздел реестра. Содержимое — прежние контролы
 * (Switch/чипы/диалоги), заголовок — название раздела, «Назад» возвращает к списку.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSectionScreen(app: App, section: SettingSection, onBack: () -> Unit) {
    var settings by remember { mutableStateOf(AppSettings()) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        app.settings.settings.collectLatest { settings = it }
    }

    Scaffold(
        topBar = { MinisTopAppBar(title = section.title, onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = Dimensions.PageBottom),
        ) {
            when (section) {
                SettingSection.ACCOUNT -> AccountSection(app, settings, scope, snackbar)
                SettingSection.LIST -> {
                    ListSettingsSection(app = app, settings = settings, scope = scope)
                    SectionTitle("Счётчики непрочитанных")
                    UnreadCountsSection(app = app, settings = settings, scope = scope)
                }
                SettingSection.READER -> ReaderSettingsSection(app = app, settings = settings, scope = scope)
                SettingSection.GESTURES -> GesturesSettingsSection(app = app, settings = settings, scope = scope)
                SettingSection.DISPLAY -> DisplaySettingsSection(app = app, settings = settings, scope = scope)
                SettingSection.AI -> AiSettingsSection(app = app, settings = settings, snackbar = snackbar, scope = scope)
                SettingSection.MAINTENANCE -> MaintenanceSection(app = app, settings = settings, snackbar = snackbar, scope = scope)
                SettingSection.BACKUP -> BackupSection(app = app, snackbar = snackbar, scope = scope)
                SettingSection.ABOUT -> AboutSection(app)
                // Служебный раздел в UI не показывается (см. Setting.uiSections).
                SettingSection.SERVICE -> Text(
                    text = "Служебные ключи устройства — в интерфейс не выводятся.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(Dimensions.Screen),
                )
            }
        }
    }
}

/**
 * Раздел «Аккаунт» (5.1): последнее обновление, автообновление, Wi-Fi и «Удалить все подписки».
 */
@Composable
private fun AccountSection(
    app: App,
    settings: AppSettings,
    scope: CoroutineScope,
    snackbar: SnackbarHostState,
) {
    var showRemoveAll by remember { mutableStateOf(false) }
    val feeds by app.feedRepository.feeds.collectAsStateWithLifecycle(initialValue = emptyList())

    // «Последнее обновление» (5.1): самая свежая метка успешной загрузки среди каналов.
    val lastRefreshedAt = feeds.mapNotNull { it.lastFetchedAt }.maxOrNull()

    SectionTitle("Последнее обновление")
    Text(
        text = if (lastRefreshedAt == null) "Ещё не обновлялось"
        else "Обновлено: ${fullDateLabel(lastRefreshedAt)}",
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    )

    HorizontalDivider(modifier = Modifier.padding(vertical = Dimensions.SectionTop))

    SectionTitle("Автообновление")
    ChoiceRow(
        title = "Интервал",
        options = INTERVALS.map { (minutes, label) -> minutes.toString() to label },
        selected = settings.refreshIntervalMinutes.toString(),
        onSelect = { value ->
            val minutes = value.toIntOrNull() ?: return@ChoiceRow
            scope.launch { app.settings.setRefreshInterval(minutes) }
        },
    )
    Text(
        text = "Фоновое обновление идёт через WorkManager, минимальный шаг — 15 минут.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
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

    HorizontalDivider(modifier = Modifier.padding(vertical = Dimensions.SectionTop))

    SectionTitle("Подписки")
    OutlinedButton(
        onClick = { showRemoveAll = true },
        enabled = feeds.isNotEmpty(),
        modifier = Modifier.padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap),
    ) {
        Text("Удалить все подписки")
    }
    Spacer(Modifier.height(Dimensions.Gap))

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
