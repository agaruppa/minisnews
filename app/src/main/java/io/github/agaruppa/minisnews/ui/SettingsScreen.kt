package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

/** Шапка настроек по образцу Minis Launcher (`SettingsTopBar`): стрелка + жирный заголовок на чистом фоне. */
@Composable
private fun LauncherStyleSettingsTopBar(
    title: String,
    onBack: (() -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
            .padding(horizontal = Dimensions.Gap, vertical = Dimensions.CardPadding),
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Назад",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.width(Dimensions.Gap))
        } else {
            Spacer(Modifier.width(Dimensions.CardPadding))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Настройки, первый уровень — по образцу Minis Launcher:
 * чистый воздушный список категорий с круглыми 40 dp иконками, подзаголовками и стрелками,
 * без коробок, разделителей и счётчиков-отладок.
 */
@Composable
fun SettingsScreen(
    app: App,
    onOpenSection: (SettingSection) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val sections = remember { orderedSettingsSections() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        LauncherStyleSettingsTopBar(title = "Настройки", onBack = onBack)
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(
                top = Dimensions.GapHalf,
                bottom = Dimensions.PageBottom,
            ),
        ) {
            items(sections, key = { it.name }) { section ->
                SettingsCategoryRow(
                    icon = sectionIcon(section),
                    title = section.title,
                    subtitle = sectionSubtitle(section).orEmpty(),
                    onClick = { onOpenSection(section) },
                )
            }
        }
    }
}

private fun orderedSettingsSections(): List<SettingSection> {
    val preferred = listOf(
        SettingSection.DISPLAY,
        SettingSection.LIST,
        SettingSection.READER,
        SettingSection.GESTURES,
        SettingSection.ACCOUNT,
        SettingSection.AI,
        SettingSection.TRACKING,
        SettingSection.MAINTENANCE,
        SettingSection.BACKUP,
        SettingSection.ABOUT,
    )
    val known = preferred.toSet()
    val extra = Setting.uiSections().filter { it !in known }
    return preferred.filter { it in Setting.uiSections() } + extra
}

private fun sectionIcon(section: SettingSection): ImageVector = when (section) {
    SettingSection.ACCOUNT -> Icons.Default.Person
    SettingSection.LIST -> Icons.AutoMirrored.Filled.List
    SettingSection.READER -> Icons.Default.Edit
    SettingSection.GESTURES -> Icons.AutoMirrored.Filled.ArrowForward
    SettingSection.DISPLAY -> Icons.Default.Settings
    SettingSection.AI -> Icons.AutoMirrored.Filled.Send
    SettingSection.TRACKING -> Icons.Default.Notifications
    SettingSection.MAINTENANCE -> Icons.Default.Build
    SettingSection.BACKUP -> Icons.Default.Share
    SettingSection.ABOUT -> Icons.Default.Info
    else -> Icons.Default.MoreVert
}

private fun sectionSubtitle(section: SettingSection): String? = when (section) {
    SettingSection.ACCOUNT -> "Автообновление, Wi-Fi, подписки"
    SettingSection.LIST -> "Макет, сортировка, карточки, счётчики"
    SettingSection.READER -> "Шрифт, размер, тема чтения"
    SettingSection.GESTURES -> "Свайпы в списке и читалке"
    SettingSection.DISPLAY -> "Полноэкранный режим, тема, размер текста"
    SettingSection.AI -> "Провайдер, ключ, перевод, очистка"
    SettingSection.TRACKING -> "Публичный поиск, отбор ИИ, хроника, пуш"
    SettingSection.MAINTENANCE -> "Автоудаление, хранилище, кэш, Markdown"
    SettingSection.BACKUP -> "Экспорт и импорт настроек в JSON"
    SettingSection.ABOUT -> "Версия, лицензия, что нового"
    else -> null
}

/**
 * Настройки, второй уровень: один раздел реестра в едином воздушном стиле Minis Launcher.
 */
@Composable
fun SettingsSectionScreen(app: App, section: SettingSection, onBack: () -> Unit) {
    var settings by remember { mutableStateOf(AppSettings()) }
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        app.settings.settings.collectLatest { settings = it }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        LauncherStyleSettingsTopBar(title = section.title, onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = Dimensions.PageBottom),
        ) {
            when (section) {
                SettingSection.ACCOUNT -> AccountSection(app, settings, scope, snackbar)
                SettingSection.LIST -> {
                    ListSettingsSection(app = app, settings = settings, scope = scope)
                    Spacer(Modifier.height(Dimensions.Gap))
                    SectionTitle("Счётчики непрочитанных")
                    UnreadCountsSection(app = app, settings = settings, scope = scope)
                }
                SettingSection.READER -> ReaderSettingsSection(app = app, settings = settings, scope = scope)
                SettingSection.GESTURES -> GesturesSettingsSection(app = app, settings = settings, scope = scope)
                SettingSection.DISPLAY -> DisplaySettingsSection(app = app, settings = settings, scope = scope)
                SettingSection.AI -> AiSettingsSection(app = app, settings = settings, snackbar = snackbar, scope = scope)
                SettingSection.TRACKING -> TrackingSettingsSection(app = app, settings = settings, snackbar = snackbar, scope = scope)
                SettingSection.MAINTENANCE -> MaintenanceSection(app = app, settings = settings, snackbar = snackbar, scope = scope)
                SettingSection.BACKUP -> BackupSection(app = app, snackbar = snackbar, scope = scope)
                SettingSection.ABOUT -> AboutSection(app)
                SettingSection.SERVICE -> SettingsHintText(
                    "Служебные ключи устройства — в интерфейс не выводятся."
                )
            }
        }
    }
}

/** Раздел «Аккаунт» (5.1): статус обновления, автообновление, Wi-Fi и «Удалить все подписки». */
@Composable
private fun AccountSection(
    app: App,
    settings: AppSettings,
    scope: CoroutineScope,
    snackbar: SnackbarHostState,
) {
    var showRemoveAll by remember { mutableStateOf(false) }
    val feeds by app.feedRepository.feeds.collectAsStateWithLifecycle(initialValue = emptyList())
    val lastRefreshedAt = feeds.mapNotNull { it.lastFetchedAt }.maxOrNull()

    SectionTitle("Автообновление")
    SettingsHintText(
        if (lastRefreshedAt == null) "Лента ещё не обновлялась"
        else "Последнее обновление: ${fullDateLabel(lastRefreshedAt)}"
    )
    ChoiceRow(
        title = "Интервал",
        subtitle = "Фоновое обновление через WorkManager",
        options = INTERVALS.map { (minutes, label) -> minutes.toString() to label },
        selected = settings.refreshIntervalMinutes.toString(),
        onSelect = { value ->
            val minutes = value.toIntOrNull() ?: return@ChoiceRow
            scope.launch { app.settings.setRefreshInterval(minutes) }
        },
    )
    SwitchRow(
        title = "Обновлять при открытии",
        subtitle = "Подгружать свежие статьи при запуске",
        checked = settings.refreshOnOpen,
        onChange = { v -> scope.launch { app.settings.setRefreshOnOpen(v) } },
    )
    SwitchRow(
        title = "Только по Wi-Fi",
        subtitle = "Не тратить мобильный трафик в фоне",
        checked = settings.wifiOnly,
        onChange = { v -> scope.launch { app.settings.setWifiOnly(v) } },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Подписки")
    SettingsActionRow(
        title = "Удалить все подписки",
        subtitle = if (feeds.isEmpty()) "Подписок сейчас нет" else "Удалить каналы (${feeds.size}), папки и кэш статей",
        destructive = true,
        enabled = feeds.isNotEmpty(),
        onClick = { showRemoveAll = true },
    )

    if (showRemoveAll) {
        MinisConfirmSheet(
            title = "Удалить все подписки?",
            message = "Будут удалены все каналы, папки и скачанные статьи (включая звёзды). Отменить это действие нельзя.",
            confirmLabel = "Удалить",
            destructive = true,
            onDismiss = { showRemoveAll = false },
            onConfirm = {
                scope.launch {
                    val removed = app.feedRepository.deleteAllFeeds()
                    snackbar.showSnackbar("Удалено каналов: $removed")
                }
            },
        )
    }
}
