package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.theme.ThemeRules
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Компоненты настроек по образцу Minis Launcher (`SettingsComponents.kt`):
 * чистый воздушный список прямо на фоне экрана без тяжёлых рамок, круглые 40 dp иконки,
 * `SwitchRow` (= `SettingsToggle`), `ChoiceRow` (= `SettingsAction` + шторка выбора),
 * `SettingsActionRow` без системных `AlertDialog` и `DropdownMenu`.
 */

/** Заголовок секции внутри раздела настроек (как `SectionHeader` в Minis Launcher). */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = Dimensions.SheetPad,
                end = Dimensions.SheetPad,
                top = Dimensions.Screen,
                bottom = Dimensions.GapHalf,
            ),
    )
}

/** Переключатель (как `SettingsToggle` в Minis Launcher): вся строка кликабельна. */
@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onChange(!checked) }
            .padding(horizontal = Dimensions.SheetPad, vertical = Dimensions.CardPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = Dimensions.Screen),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * Выбор одного варианта в стиле Minis Launcher: чистая строка с текущим значением
 * в подзаголовке и мягкой стрелкой; нажатие открывает современную нижнюю шторку [MinisChoiceSheet].
 */
@Composable
internal fun ChoiceRow(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    subtitle: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    val currentLabel = options.firstOrNull { it.first == selected }?.second ?: selected
    val scheme = MaterialTheme.colorScheme

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { open = true }
            .padding(horizontal = Dimensions.SheetPad, vertical = Dimensions.CardPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = Dimensions.CardPadding),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = scheme.onSurface,
            )
            Text(
                text = if (subtitle.isNullOrBlank()) currentLabel else "$currentLabel · $subtitle",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(Dimensions.FloatingBarIcon),
        )
    }

    if (open) {
        MinisChoiceSheet(
            title = title,
            subtitle = subtitle,
            options = options.map { (value, label) -> label to (value == selected) },
            onDismiss = { open = false },
            onSelect = { idx ->
                options.getOrNull(idx)?.first?.let(onSelect)
            },
        )
    }
}

/** Строка настройки с подписью-значением и стрелкой (как `SettingsAction` в Minis Launcher). */
@Composable
internal fun SettingsActionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    destructive: Boolean = false,
    enabled: Boolean = true,
    showChevron: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimensions.SheetPad, vertical = Dimensions.CardPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = Dimensions.CardPadding),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (destructive) scheme.error else scheme.onSurface,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showChevron) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = (if (destructive) scheme.error else scheme.onSurfaceVariant).copy(alpha = 0.6f),
                modifier = Modifier.size(Dimensions.FloatingBarIcon),
            )
        }
    }
}

/** Строка категории первого уровня (точная геометрия `SettingsCategoryRow` из Minis Launcher). */
@Composable
internal fun SettingsCategoryRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimensions.SheetPad, vertical = Dimensions.FloatingBarItemPadH),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = scheme.surfaceVariant,
            modifier = Modifier.size(Dimensions.IconBadge),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = scheme.onSurface,
                    modifier = Modifier.size(Dimensions.FloatingBarIcon),
                )
            }
        }
        Spacer(Modifier.width(Dimensions.Screen))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = Dimensions.CardPadding),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = scheme.onSurface,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = scheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(Dimensions.FloatingBarIcon),
        )
    }
}

/** Информационная подпись-подсказка в стиле Minis Launcher. */
@Composable
internal fun SettingsHintText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimensions.SheetPad, vertical = Dimensions.GapHalf),
    )
}

// --- 5.2 Список статей -------------------------------------------------------

private val LIST_LAYOUTS = listOf(
    ListLayouts.JOURNAL to "Журнал",
    ListLayouts.CARDS to "Карточки",
    ListLayouts.COMPACT to "Компактный",
)

private val LIST_SORTS = listOf(
    FeedRepository.SORT_NEWEST to "Новые сверху",
    FeedRepository.SORT_OLDEST to "Старые сверху",
    FeedRepository.SORT_FEED to "По каналу",
)

private val CARD_SIZES = listOf(
    CardSizes.SMALL to "Мелкие",
    CardSizes.MEDIUM to "Обычные",
    CardSizes.LARGE to "Крупные",
)

private val CARD_CORNERS = listOf(
    "0" to "Без скругления (0 dp)",
    "8" to "Малое (8 dp)",
    "12" to "Среднее (12 dp)",
    "16" to "Крупное (16 dp)",
    "24" to "Максимальное (24 dp)",
)

private val FEED_LIMITS = listOf(
    "0" to "Без ограничения",
    "5" to "5",
    "10" to "10",
    "20" to "20",
    "50" to "50",
)

/** §5.2 Список статей: макет, сортировка, заголовки, счётчики, фильтр, карточки, лимит. */
@Composable
internal fun ListSettingsSection(
    app: App,
    settings: AppSettings,
    scope: CoroutineScope,
) {
    SectionTitle("Оформление ленты")
    ChoiceRow(
        title = "Макет списка",
        options = LIST_LAYOUTS,
        selected = settings.listLayout,
        onSelect = { v -> scope.launch { app.settings.setListLayout(v) } },
    )
    ChoiceRow(
        title = "Сортировка",
        options = LIST_SORTS,
        selected = settings.listSort,
        onSelect = { v -> scope.launch { app.settings.setListSort(v) } },
    )
    ChoiceRow(
        title = "Размер карточек",
        options = CARD_SIZES,
        selected = settings.cardSize,
        onSelect = { v -> scope.launch { app.settings.setCardSize(v) } },
    )
    ChoiceRow(
        title = "Скругление карточек",
        subtitle = "Радиус углов карточек в журнальном режиме",
        options = CARD_CORNERS,
        selected = settings.cardCornerRadius.toString(),
        onSelect = { v -> scope.launch { app.settings.setCardCornerRadius(v.toIntOrNull() ?: 16) } },
    )
    SwitchRow(
        title = "Картинки в списке",
        subtitle = "Показывать обложки и иллюстрации в ленте",
        checked = settings.listImages,
        onChange = { v -> scope.launch { app.settings.setListImages(v) } },
    )
    SwitchRow(
        title = "Сокращать заголовки",
        subtitle = "Короткий заголовок и компактные карточки",
        checked = settings.shortenTitles,
        onChange = { v -> scope.launch { app.settings.setShortenTitles(v) } },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Фильтр и загрузка")
    SwitchRow(
        title = "Показывать непрочитанные",
        subtitle = "Открывать ленту с фильтром «Непрочитанные»",
        checked = settings.showUnreadOnly,
        onChange = { v -> scope.launch { app.settings.setShowUnreadOnly(v) } },
    )
    SwitchRow(
        title = "Отмечать прочитанным при прокрутке",
        subtitle = "Прокрученные за верхний край статьи автоматически отмечаются прочитанными",
        checked = settings.markReadOnScroll,
        onChange = { v -> scope.launch { app.settings.setMarkReadOnScroll(v) } },
    )
    ChoiceRow(
        title = "Лимит статей за обновление",
        subtitle = "Сколько записей брать с одного канала за раз",
        options = FEED_LIMITS,
        selected = settings.feedRefreshLimit.toString(),
        onSelect = { v -> scope.launch { app.settings.setFeedRefreshLimit(v.toIntOrNull() ?: 0) } },
    )
}

/** §5.2 Счётчики непрочитанных: панель, папки, каналы. */
@Composable
internal fun UnreadCountsSection(
    app: App,
    settings: AppSettings,
    scope: CoroutineScope,
) {
    SwitchRow(
        title = "В панели",
        checked = settings.unreadBadgePanel,
        onChange = { v -> scope.launch { app.settings.setUnreadBadgePanel(v) } },
    )
    SwitchRow(
        title = "У папок",
        checked = settings.unreadBadgeFolders,
        onChange = { v -> scope.launch { app.settings.setUnreadBadgeFolders(v) } },
    )
    SwitchRow(
        title = "У каналов",
        checked = settings.unreadBadgeFeeds,
        onChange = { v -> scope.launch { app.settings.setUnreadBadgeFeeds(v) } },
    )
}

// --- 5.3 Читалка ------------------------------------------------------------

private val READER_FONTS = listOf(
    ReaderFont.NORMAL to "Обычный",
    ReaderFont.BOLD to "Жирный",
    ReaderFont.MONO to "Моно",
)

private val READER_FONT_SIZES = listOf(
    "85" to "Мелкий",
    "100" to "Обычный",
    "115" to "Крупный",
    "130" to "Большой",
    "150" to "Очень большой",
)

private val READER_LINE_HEIGHTS = listOf(
    "100" to "Обычный",
    "125" to "Просторный",
    "150" to "Двойной",
    "175" to "Максимальный",
)

private val READER_MARGINS = listOf(
    "8" to "Узкие",
    "16" to "Обычные",
    "24" to "Широкие",
    "32" to "Очень широкие",
)

private val READER_THEMES = listOf(
    ReaderTheme.APP to "Как в приложении",
    ReaderTheme.LIGHT to "Светлая",
    ReaderTheme.DARK to "Тёмная",
    ReaderTheme.SEPIA to "Сепия",
)

/** §5.3 Читалка: шрифт, размер, интервал, поля, тема чтения, картинки, прокрутка. */
@Composable
internal fun ReaderSettingsSection(
    app: App,
    settings: AppSettings,
    scope: CoroutineScope,
) {
    SectionTitle("Типографика")
    ChoiceRow(
        title = "Шрифт",
        subtitle = "Системные начертания устройства",
        options = READER_FONTS,
        selected = settings.readerFont,
        onSelect = { v -> scope.launch { app.settings.setReaderFont(v) } },
    )
    ChoiceRow(
        title = "Размер шрифта",
        options = READER_FONT_SIZES,
        selected = settings.readerFontSize.toString(),
        onSelect = { v -> scope.launch { app.settings.setReaderFontSize(v.toIntOrNull() ?: 100) } },
    )
    ChoiceRow(
        title = "Межстрочный интервал",
        options = READER_LINE_HEIGHTS,
        selected = settings.readerLineHeight.toString(),
        onSelect = { v -> scope.launch { app.settings.setReaderLineHeight(v.toIntOrNull() ?: 100) } },
    )
    ChoiceRow(
        title = "Поля",
        options = READER_MARGINS,
        selected = settings.readerMargins.toString(),
        onSelect = { v -> scope.launch { app.settings.setReaderMargins(v.toIntOrNull() ?: 16) } },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Отображение и текст")
    ChoiceRow(
        title = "Тема чтения",
        options = READER_THEMES,
        selected = settings.readerTheme,
        onSelect = { v -> scope.launch { app.settings.setReaderTheme(v) } },
    )
    SwitchRow(
        title = "Показывать картинки",
        checked = settings.readerImages,
        onChange = { v -> scope.launch { app.settings.setReaderImages(v) } },
    )
    SwitchRow(
        title = "Горизонтальная прокрутка",
        subtitle = "Статья листается страницами влево-вправо",
        checked = settings.readerHorizontalScroll,
        onChange = { v -> scope.launch { app.settings.setReaderHorizontalScroll(v) } },
    )
    SwitchRow(
        title = "Автозагрузка полного текста",
        subtitle = "Скачивать полный текст статьи при открытии",
        checked = settings.autoloadFullText,
        onChange = { v -> scope.launch { app.settings.setAutoloadFullText(v) } },
    )
}

// --- 5.4 Отображение и Облик -------------------------------------------------

private val THEME_MODES = listOf(
    ThemeRules.MODE_LAUNCHER to "Как в Minis Launcher",
    ThemeRules.MODE_DYNAMIC to "Обои (Material You)",
    ThemeRules.MODE_SYSTEM to "По системе",
    ThemeRules.MODE_LIGHT to "Светлая",
    ThemeRules.MODE_DARK to "Тёмная",
)

private val UI_TEXT_SCALES = listOf(
    "85" to "Мельче",
    "100" to "Обычный",
    "115" to "Крупнее",
    "130" to "Самый крупный",
)

/** §5.4 Отображение и Облик: полноэкранный режим, тема, размер текста, анимация. */
@Composable
internal fun DisplaySettingsSection(
    app: App,
    settings: AppSettings,
    scope: CoroutineScope,
) {
    val palette by app.themeRepository.palette.collectAsStateWithLifecycle()
    val themeSubtitle = when (settings.themeMode) {
        ThemeRules.MODE_LAUNCHER -> if (palette.fromLauncher) {
            "Синхронизировано с Minis Launcher (${palette.preset})"
        } else {
            "Minis Launcher не найден, используется системная"
        }
        ThemeRules.MODE_DYNAMIC -> "Цвета обоев Material You (Android 12+)"
        else -> "Можно синхронизировать палитру с Minis Launcher"
    }

    SectionTitle("Экран")
    SwitchRow(
        title = "Полноэкранный режим",
        subtitle = "Скрывать системные панели; свайп от края покажет их",
        checked = settings.fullscreen,
        onChange = { v -> scope.launch { app.settings.setFullscreen(v) } },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Оформление")
    ChoiceRow(
        title = "Тема",
        subtitle = themeSubtitle,
        options = THEME_MODES,
        selected = settings.themeMode,
        onSelect = { v ->
            scope.launch {
                app.settings.setThemeMode(v)
                if (v == ThemeRules.MODE_LAUNCHER) {
                    app.themeRepository.refresh()
                }
            }
        },
    )
    if (settings.themeMode == ThemeRules.MODE_LAUNCHER && !palette.fromLauncher) {
        SettingsActionRow(
            title = "Повторить чтение темы из Minis Launcher",
            subtitle = "Запросить палитру у провайдера лончера",
            onClick = { scope.launch { app.themeRepository.refresh() } },
        )
    }
    ChoiceRow(
        title = "Размер текста интерфейса",
        options = UI_TEXT_SCALES,
        selected = settings.uiTextScale.toString(),
        onSelect = { v -> scope.launch { app.settings.setUiTextScale(v.toIntOrNull() ?: 100) } },
    )
    SwitchRow(
        title = "Уменьшить анимацию",
        subtitle = "Пропускать переходы и эффекты движения",
        checked = settings.reduceMotion,
        onChange = { v -> scope.launch { app.settings.setReduceMotion(v) } },
    )
}

// --- 5.3 / 5.8 Жесты (этап 6a) -----------------------------------------------

@Composable
internal fun GesturesSettingsSection(
    app: App,
    settings: AppSettings,
    scope: CoroutineScope,
) {
    SectionTitle("Читалка")
    ChoiceRow(
        title = "Свайп влево",
        subtitle = "Переход по статьям, меню или возврат",
        options = Gestures.readerHorizontalOptions,
        selected = settings.readerSwipeLeft,
        onSelect = { v -> scope.launch { app.settings.setReaderSwipeLeft(v) } },
    )
    ChoiceRow(
        title = "Свайп вправо",
        subtitle = "Возврат в ленту, предыдущая статья или меню",
        options = Gestures.readerHorizontalOptions,
        selected = settings.readerSwipeRight,
        onSelect = { v -> scope.launch { app.settings.setReaderSwipeRight(v) } },
    )
    ChoiceRow(
        title = "Свайп вверх",
        subtitle = "Срабатывает у конца статьи",
        options = Gestures.readerUpOptions,
        selected = settings.readerSwipeUp,
        onSelect = { v -> scope.launch { app.settings.setReaderSwipeUp(v) } },
    )
    ChoiceRow(
        title = "Свайп вниз",
        subtitle = "Срабатывает у начала статьи",
        options = Gestures.readerDownOptions,
        selected = settings.readerSwipeDown,
        onSelect = { v -> scope.launch { app.settings.setReaderSwipeDown(v) } },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Лента (журнал)")
    ChoiceRow(
        title = "Свайп влево",
        subtitle = "Переход вперёд/назад по каналам, вкладкам или меню",
        options = Gestures.journalHorizontalOptions,
        selected = settings.journalSwipeLeft,
        onSelect = { v -> scope.launch { app.settings.setJournalSwipeLeft(v) } },
    )
    ChoiceRow(
        title = "Свайп вправо",
        subtitle = "Вызов боковой шторки, меню или переход назад",
        options = Gestures.journalHorizontalOptions,
        selected = settings.journalSwipeRight,
        onSelect = { v -> scope.launch { app.settings.setJournalSwipeRight(v) } },
    )
    ChoiceRow(
        title = "Свайп вверх у конца списка",
        options = Gestures.listBottomOptions,
        selected = settings.listSwipeBottom,
        onSelect = { v -> scope.launch { app.settings.setListSwipeBottom(v) } },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Строки списка (Карточки / Компактный)")
    ChoiceRow(
        title = "Свайп строки вправо",
        options = Gestures.rowOptions,
        selected = settings.listSwipeStart,
        onSelect = { v -> scope.launch { app.settings.setListSwipeStart(v) } },
    )
    ChoiceRow(
        title = "Свайп строки влево",
        options = Gestures.rowOptions,
        selected = settings.listSwipeEnd,
        onSelect = { v -> scope.launch { app.settings.setListSwipeEnd(v) } },
    )
}
