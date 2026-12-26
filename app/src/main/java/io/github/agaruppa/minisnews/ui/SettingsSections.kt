package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ListItem
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Настройки 5.2–5.4: список статей, читалка, отображение и облик.
 * Названия разделов и пунктов — как в MyNews (values-ru/strings.xml).
 */

/** Заголовок раздела настроек: над карточкой-секцией, `labelLarge` Medium. */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Dimensions.Screen, end = Dimensions.Screen, top = Dimensions.SectionTop, bottom = Dimensions.GapHalf),
    )
}

/** Переключатель «название — подпись — Switch»: строка [ListItem], зона касания ≥ 56 dp. */
@Composable
internal fun SwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    ListItem(
        modifier = Modifier.fillMaxWidth(),
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { text -> { Text(text) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
    )
}

/**
 * Выбор одного варианта: 2–4 варианта — сегментированные кнопки M3
 * ([SingleChoiceSegmentedButtonRow]), больше — чипы строкой с горизонтальной прокруткой.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChoiceRow(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    subtitle: String? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Dimensions.Gap, bottom = Dimensions.GapHalf),
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(horizontal = Dimensions.Screen),
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Dimensions.Screen),
            )
        }
        if (options.size in 2..4) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
            ) {
                options.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = selected == value,
                        onClick = { onSelect(value) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                        modifier = Modifier.weight(1f),
                        label = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        },
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
                horizontalArrangement = Arrangement.spacedBy(Dimensions.Gap),
            ) {
                for ((value, label) in options) {
                    FilterChip(
                        selected = selected == value,
                        onClick = { onSelect(value) },
                        label = { Text(label) },
                    )
                }
            }
        }
    }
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
    SwitchRow(
        title = "Сокращать заголовки",
        subtitle = "Короткий заголовок и одна строка описания",
        checked = settings.shortenTitles,
        onChange = { v -> scope.launch { app.settings.setShortenTitles(v) } },
    )
    SwitchRow(
        title = "Показывать непрочитанные",
        subtitle = "Открывать ленту с фильтром «Непрочитанные»",
        checked = settings.showUnreadOnly,
        onChange = { v -> scope.launch { app.settings.setShowUnreadOnly(v) } },
    )
    SwitchRow(
        title = "Картинки в списке",
        checked = settings.listImages,
        onChange = { v -> scope.launch { app.settings.setListImages(v) } },
    )
    ChoiceRow(
        title = "Размер карточек",
        options = CARD_SIZES,
        selected = settings.cardSize,
        onSelect = { v -> scope.launch { app.settings.setCardSize(v) } },
    )
    ChoiceRow(
        title = "Не больше статей с одного канала за обновление",
        subtitle = "Сколько записей ленты брать за один проход обновления",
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
    ChoiceRow(
        title = "Шрифт",
        subtitle = "Системные начертания — своих файлов шрифтов в приложении нет",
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
        title = "Включить горизонтальную прокрутку",
        subtitle = "Статья листается страницами влево-вправо",
        checked = settings.readerHorizontalScroll,
        onChange = { v -> scope.launch { app.settings.setReaderHorizontalScroll(v) } },
    )
    SwitchRow(
        title = "Автозагрузка полного текста",
        subtitle = "Полный текст скачивается с сайта при открытии статьи",
        checked = settings.autoloadFullText,
        onChange = { v -> scope.launch { app.settings.setAutoloadFullText(v) } },
    )
}

// --- 5.4 Отображение и Облик -------------------------------------------------

private val THEME_MODES = listOf(
    // «Обои» — режим по умолчанию (0.1.2), поэтому он первым в списке.
    "dynamic" to "Обои",
    "system" to "По системе",
    "launcher" to "Как в лончере",
    "light" to "Светлая",
    "dark" to "Тёмная",
)

private val UI_TEXT_SCALES = listOf(
    "85" to "Мельче",
    "100" to "Обычный",
    "115" to "Крупнее",
    "130" to "Самый крупный",
)

/** §5.4 Отображение и Облик: тема, размер текста интерфейса, уменьшить анимацию. */
@Composable
internal fun DisplaySettingsSection(
    app: App,
    settings: AppSettings,
    scope: CoroutineScope,
) {
    ChoiceRow(
        title = "Тема",
        subtitle = "«Обои» — цвета Material You на Android 12+, на Android 11 и ниже — своя палитра",
        options = THEME_MODES,
        selected = settings.themeMode,
        onSelect = { v -> scope.launch { app.settings.setThemeMode(v) } },
    )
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

/**
 * §5.3, §5.8 Жесты: свайпы читалки и списка статей. Варианты и подписи — из [Gestures],
 * значения хранятся строками в реестре настроек.
 */
@Composable
internal fun GesturesSettingsSection(
    app: App,
    settings: AppSettings,
    scope: CoroutineScope,
) {
    ChoiceRow(
        title = "Свайп вверх в читалке",
        subtitle = "Срабатывает у конца статьи",
        options = Gestures.readerUpOptions,
        selected = settings.readerSwipeUp,
        onSelect = { v -> scope.launch { app.settings.setReaderSwipeUp(v) } },
    )
    ChoiceRow(
        title = "Свайп вниз в читалке",
        subtitle = "Срабатывает у начала статьи",
        options = Gestures.readerDownOptions,
        selected = settings.readerSwipeDown,
        onSelect = { v -> scope.launch { app.settings.setReaderSwipeDown(v) } },
    )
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
    ChoiceRow(
        title = "Свайп вверх у конца списка",
        options = Gestures.listBottomOptions,
        selected = settings.listSwipeBottom,
        onSelect = { v -> scope.launch { app.settings.setListSwipeBottom(v) } },
    )
}
