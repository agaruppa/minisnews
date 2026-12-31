package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import io.github.agaruppa.minisnews.data.settings.Setting
import io.github.agaruppa.minisnews.data.settings.SettingKeys
import io.github.agaruppa.minisnews.data.settings.SettingsStore
import io.github.agaruppa.minisnews.data.settings.bool
import io.github.agaruppa.minisnews.data.settings.int
import io.github.agaruppa.minisnews.data.settings.long
import io.github.agaruppa.minisnews.data.settings.string
import io.github.agaruppa.minisnews.data.settings.value
import io.github.agaruppa.minisnews.data.settings.write
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Настройки приложения (DataStore Preferences). */
data class AppSettings(
    /** Интервал обновления по расписанию, минут; -1 — только вручную. */
    val refreshIntervalMinutes: Int = -1,
    val wifiOnly: Boolean = false,
    val refreshOnOpen: Boolean = true,
    /** dynamic — «Обои» (Material You); launcher — из Minis Launcher; system/light/dark. */
    val themeMode: String = "dynamic",
    /** Очистка кэша: статьи старше стольких дней (0 — не чистить). */
    val cleanupDays: Int = 30,
    /** Автоудаление старых статей (5.5, этап 6b). */
    val autoDeleteEnabled: Boolean = false,
    /** Сколько дней хранить статьи при автоудалении. */
    val autoDeleteDays: Int = 30,
    /** Удалять и непрочитанные старше autoDeleteDays (иначе только прочитанные). */
    val autoDeleteUnread: Boolean = false,
    /** Выполнять автоудаление в конце обновления лент. */
    val autoDeleteOnRefresh: Boolean = true,
    /** Читалка: автоматически тянуть полный текст статьи с сайта при открытии (по умолчанию выкл). */
    val autoloadFullText: Boolean = false,

    // --- список статей (5.2) ---
    /** journal — журнал, cards — карточки, compact — компактный. */
    val listLayout: String = "journal",
    /** newest — новые сверху, oldest — старые сверху, feed — по каналу. */
    val listSort: String = "newest",
    val shortenTitles: Boolean = false,
    /** Счётчики непрочитанных: в панели, у папок, у каналов. */
    val unreadBadgePanel: Boolean = true,
    val unreadBadgeFolders: Boolean = true,
    val unreadBadgeFeeds: Boolean = true,
    /** Показывать по умолчанию только непрочитанные. */
    val showUnreadOnly: Boolean = false,
    /** Отмечать статьи прочитанными при прокрутке вверх за экран. */
    val markReadOnScroll: Boolean = false,
    /** small — мелкие, medium — обычные, large — крупные. */
    val cardSize: String = "medium",
    /** Скругление углов карточек в журнальной сетке, dp (0…24). */
    val cardCornerRadius: Int = 16,
    val listImages: Boolean = true,
    /** «Не больше статей из одного канала за обновление»; 0 — без ограничения. */
    val feedRefreshLimit: Int = 0,

    // --- читалка (5.3) ---
    /** normal — обычный, bold — жирный, mono — моноширинный. */
    val readerFont: String = "normal",
    /** Размер шрифта, % от базового (80…160). */
    val readerFontSize: Int = 100,
    /** Межстрочный интервал, % (100…200). */
    val readerLineHeight: Int = 100,
    /** Поля читалки, dp. */
    val readerMargins: Int = 16,
    /** app — как в приложении, light, dark, sepia. */
    val readerTheme: String = "app",
    val readerImages: Boolean = true,
    val readerHorizontalScroll: Boolean = false,

    // --- жесты (5.3, 5.8; этап 6a) ---
    /** Свайп вверх в читалке: disabled / full_text / previous. */
    val readerSwipeUp: String = "previous",
    /** Свайп вниз в читалке: disabled / open_browser / next / full_text. */
    val readerSwipeDown: String = "next",
    /** Свайп влево в читалке. */
    val readerSwipeLeft: String = "next",
    /** Свайп вправо в читалке. */
    val readerSwipeRight: String = "back",
    /** Свайп влево в ленте (журнале). */
    val journalSwipeLeft: String = "next_feed",
    /** Свайп вправо в ленте (журнале). */
    val journalSwipeRight: String = "open_drawer",
    /** Свайп строки списка вправо: disabled / toggle_read / toggle_star / open_browser / share. */
    val listSwipeStart: String = "toggle_read",
    /** Свайп строки списка влево: те же варианты. */
    val listSwipeEnd: String = "toggle_read",
    /** Свайп вверх у конца списка: disabled / next_feed / mark_all_read. */
    val listSwipeBottom: String = "next_feed",

    // --- отображение и облик (5.4) ---
    /** Размер текста интерфейса, % (85…130). */
    val uiTextScale: Int = 100,
    val reduceMotion: Boolean = false,
    /** Полноэкранный режим: скрывать системные панели статуса и навигации. */
    val fullscreen: Boolean = false,

    // --- ИИ и перевод (5.6, 4.4) ---
    /** Ключ пресета провайдера ИИ: openai / anthropic / gemini / … / custom. */
    val aiProvider: String = "openai",
    /** Адрес API; пусто — берётся из пресета. */
    val aiBaseUrl: String = "",
    /** Модель; пусто — берётся из пресета. */
    val aiModel: String = "",
    /** Ключ API. В UI маскируется, в JSON-бэкап не попадает, в логи не пишется. */
    val aiApiKey: String = "",
    /** Язык перевода: system — как в системе, иначе код вида «ru». */
    val translateLang: String = "system",
    /** Дневной лимит символов; 0 — без ограничения. */
    val translateLimitChars: Int = 0,
    /** Когда переводить: onOpen / button / never / background. */
    val translateWhen: String = "button",
    /** Какие статьи: foreign — только на другом языке, all — все. */
    val translateScope: String = "foreign",
    /** Очищать статьи ИИ-проходом вместе с переводом (5.5). */
    val cleanArticles: Boolean = true,
    /** Показывать переведённые заголовки в списке статей. */
    val translateTitles: Boolean = true,

    // --- отслеживаемые сюжеты ---
    val trackCheckIntervalHours: Int = 24,
    val trackMaxArticles: Int = 1,
    val trackDefaultDays: Int = 14,
    val trackQuietPauseDays: Int = 7,
    val trackWifiOnly: Boolean = false,
    val trackSourceBing: Boolean = true,
    val trackSourceGoogle: Boolean = true,
    val trackSourceLocalRss: Boolean = true,
    val trackSearchLang: String = "both",
    val trackTranslateFinal: Boolean = true,
    val trackChronicleEnabled: Boolean = true,
    val trackChronicleStyle: String = "bullets",
    val trackNotifyEnabled: Boolean = true,
    val trackNotifyWindow: String = "day",
) {
    companion object {
        /** Снимок DataStore → настройки. Значения по умолчанию берутся из реестра [Setting]. */
        fun from(p: Preferences): AppSettings = AppSettings(
            refreshIntervalMinutes = p.int(Setting.REFRESH_INTERVAL),
            wifiOnly = p.bool(Setting.WIFI_ONLY),
            refreshOnOpen = p.bool(Setting.REFRESH_ON_OPEN),
            themeMode = p.string(Setting.THEME_MODE),
            cleanupDays = p.int(Setting.CLEANUP_DAYS),
            autoDeleteEnabled = p.bool(Setting.AUTO_DELETE_ENABLED),
            autoDeleteDays = p.int(Setting.AUTO_DELETE_DAYS),
            autoDeleteUnread = p.bool(Setting.AUTO_DELETE_UNREAD),
            autoDeleteOnRefresh = p.bool(Setting.AUTO_DELETE_ON_REFRESH),
            autoloadFullText = p.bool(Setting.AUTOLOAD_FULL_TEXT),
            listLayout = p.string(Setting.LIST_LAYOUT),
            listSort = p.string(Setting.LIST_SORT),
            shortenTitles = p.bool(Setting.SHORTEN_TITLES),
            unreadBadgePanel = p.bool(Setting.UNREAD_BADGE_PANEL),
            unreadBadgeFolders = p.bool(Setting.UNREAD_BADGE_FOLDERS),
            unreadBadgeFeeds = p.bool(Setting.UNREAD_BADGE_FEEDS),
            showUnreadOnly = p.bool(Setting.SHOW_UNREAD_ONLY),
            markReadOnScroll = p.bool(Setting.MARK_READ_ON_SCROLL),
            cardSize = p.string(Setting.CARD_SIZE),
            cardCornerRadius = p.int(Setting.CARD_CORNER_RADIUS),
            listImages = p.bool(Setting.LIST_IMAGES),
            feedRefreshLimit = p.int(Setting.FEED_REFRESH_LIMIT),
            readerFont = p.string(Setting.READER_FONT),
            readerFontSize = p.int(Setting.READER_FONT_SIZE),
            readerLineHeight = p.int(Setting.READER_LINE_HEIGHT),
            readerMargins = p.int(Setting.READER_MARGINS),
            readerTheme = p.string(Setting.READER_THEME),
            readerImages = p.bool(Setting.READER_IMAGES),
            readerHorizontalScroll = p.bool(Setting.READER_HORIZONTAL_SCROLL),
            readerSwipeUp = p.string(Setting.READER_SWIPE_UP),
            readerSwipeDown = p.string(Setting.READER_SWIPE_DOWN),
            readerSwipeLeft = p.string(Setting.READER_SWIPE_LEFT),
            readerSwipeRight = p.string(Setting.READER_SWIPE_RIGHT),
            journalSwipeLeft = p.string(Setting.JOURNAL_SWIPE_LEFT),
            journalSwipeRight = p.string(Setting.JOURNAL_SWIPE_RIGHT),
            listSwipeStart = p.string(Setting.LIST_SWIPE_START),
            listSwipeEnd = p.string(Setting.LIST_SWIPE_END),
            listSwipeBottom = p.string(Setting.LIST_SWIPE_BOTTOM),
            uiTextScale = p.int(Setting.UI_TEXT_SCALE),
            reduceMotion = p.bool(Setting.REDUCE_MOTION),
            fullscreen = p.bool(Setting.FULLSCREEN),
            aiProvider = p.string(Setting.AI_PROVIDER),
            aiBaseUrl = p.string(Setting.AI_BASE_URL),
            aiModel = p.string(Setting.AI_MODEL),
            aiApiKey = p.string(Setting.AI_API_KEY),
            translateLang = p.string(Setting.TRANSLATE_LANG),
            translateLimitChars = p.int(Setting.TRANSLATE_LIMIT_CHARS),
            translateWhen = p.string(Setting.TRANSLATE_WHEN),
            translateScope = p.string(Setting.TRANSLATE_SCOPE),
            cleanArticles = p.bool(Setting.CLEAN_ARTICLES),
            translateTitles = p.bool(Setting.TRANSLATE_TITLES),
            trackCheckIntervalHours = p.int(Setting.TRACK_CHECK_INTERVAL_HOURS),
            trackMaxArticles = p.int(Setting.TRACK_MAX_ARTICLES),
            trackDefaultDays = p.int(Setting.TRACK_DEFAULT_DAYS),
            trackQuietPauseDays = p.int(Setting.TRACK_QUIET_PAUSE_DAYS),
            trackWifiOnly = p.bool(Setting.TRACK_WIFI_ONLY),
            trackSourceBing = p.bool(Setting.TRACK_SOURCE_BING),
            trackSourceGoogle = p.bool(Setting.TRACK_SOURCE_GOOGLE),
            trackSourceLocalRss = p.bool(Setting.TRACK_SOURCE_LOCAL_RSS),
            trackSearchLang = p.string(Setting.TRACK_SEARCH_LANG),
            trackTranslateFinal = p.bool(Setting.TRACK_TRANSLATE_FINAL),
            trackChronicleEnabled = p.bool(Setting.TRACK_CHRONICLE_ENABLED),
            trackChronicleStyle = p.string(Setting.TRACK_CHRONICLE_STYLE),
            trackNotifyEnabled = p.bool(Setting.TRACK_NOTIFY_ENABLED),
            trackNotifyWindow = p.string(Setting.TRACK_NOTIFY_WINDOW),
        )
    }
}

/** Сколько знаков израсходовано за день (5.6) — хранится в DataStore рядом с настройками. */
data class TranslationUsage(
    val day: Int = 0,
    val chars: Int = 0,
    val requests: Int = 0,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "minisnews_settings")

/** Прежний дефолт темы (0.1.1 и раньше): палитра Minis Launcher. */
private const val LEGACY_THEME_MODE = "launcher"

/**
 * Фасад настроек (П1, П3): чтение и запись идут через реестр [Setting] и [SettingsStore],
 * своих ключей DataStore здесь больше нет. Типизированные сеттеры — тонкие обёртки над
 * `put(Setting, value)`, поэтому новый ключ заводится одной строкой в реестре.
 */
class SettingsRepository(private val context: Context) {

    private val store = SettingsStore(context.dataStore)

    val settings: Flow<AppSettings> = store.data.map { AppSettings.from(it) }

    suspend fun current(): AppSettings = settings.first()

    // --- доступ по реестру (тесты паритета, бэкап 5.8) ---

    /** Записать настройку по реестру (тип значения сверяется с [Setting.type]). */
    suspend fun put(setting: Setting, value: Any) = store.put(setting, value)

    /** Прочитать настройку по реестру; ключа нет — значение по умолчанию из реестра. */
    suspend fun value(setting: Setting): Any = store.value(setting)

    /** Вернуть ключ к значению по умолчанию. */
    suspend fun reset(setting: Setting) = store.remove(setting)

    // --- 5.1: обновление ---

    suspend fun setRefreshInterval(minutes: Int) = put(Setting.REFRESH_INTERVAL, minutes)

    suspend fun setWifiOnly(enabled: Boolean) = put(Setting.WIFI_ONLY, enabled)

    suspend fun setRefreshOnOpen(enabled: Boolean) = put(Setting.REFRESH_ON_OPEN, enabled)

    suspend fun setThemeMode(mode: String) = put(Setting.THEME_MODE, mode)

    /**
     * Разовая миграция темы 0.1.2: старый дефолт «launcher» (палитра лончера, у владельца
     * зелёная) переписывается на новый дефолт «dynamic» — один раз, по отметке
     * [Setting.THEME_MODE_MIGRATED]. Ключ, которого в prefs нет, не трогаем: он и так
     * читается как новый дефолт. Дальнейший выбор пользователя миграция не меняет.
     */
    suspend fun migrateThemeModeDefault() {
        val p = store.read()
        if (p.bool(Setting.THEME_MODE_MIGRATED)) return
        val stored = p[SettingKeys.string(Setting.THEME_MODE)]
        store.edit { prefs ->
            if (stored == LEGACY_THEME_MODE) prefs.write(Setting.THEME_MODE, Setting.THEME_MODE.default as String)
            prefs.write(Setting.THEME_MODE_MIGRATED, true)
        }
    }

    suspend fun setCleanupDays(days: Int) = put(Setting.CLEANUP_DAYS, days.coerceAtLeast(0))

    // --- обслуживание: автоудаление старых статей (5.5, этап 6b) ---

    suspend fun setAutoDeleteEnabled(enabled: Boolean) = put(Setting.AUTO_DELETE_ENABLED, enabled)

    suspend fun setAutoDeleteDays(days: Int) = put(Setting.AUTO_DELETE_DAYS, days.coerceIn(1, 3650))

    suspend fun setAutoDeleteUnread(enabled: Boolean) = put(Setting.AUTO_DELETE_UNREAD, enabled)

    suspend fun setAutoDeleteOnRefresh(enabled: Boolean) = put(Setting.AUTO_DELETE_ON_REFRESH, enabled)

    suspend fun setAutoloadFullText(enabled: Boolean) = put(Setting.AUTOLOAD_FULL_TEXT, enabled)

    // --- 5.2: список статей ---

    suspend fun setListLayout(layout: String) = put(Setting.LIST_LAYOUT, layout)

    suspend fun setListSort(sort: String) = put(Setting.LIST_SORT, sort)

    suspend fun setShortenTitles(enabled: Boolean) = put(Setting.SHORTEN_TITLES, enabled)

    suspend fun setUnreadBadgePanel(enabled: Boolean) = put(Setting.UNREAD_BADGE_PANEL, enabled)

    suspend fun setUnreadBadgeFolders(enabled: Boolean) = put(Setting.UNREAD_BADGE_FOLDERS, enabled)

    suspend fun setUnreadBadgeFeeds(enabled: Boolean) = put(Setting.UNREAD_BADGE_FEEDS, enabled)

    suspend fun setShowUnreadOnly(enabled: Boolean) = put(Setting.SHOW_UNREAD_ONLY, enabled)

    suspend fun setMarkReadOnScroll(enabled: Boolean) = put(Setting.MARK_READ_ON_SCROLL, enabled)

    suspend fun setCardSize(size: String) = put(Setting.CARD_SIZE, size)

    suspend fun setCardCornerRadius(dp: Int) = put(Setting.CARD_CORNER_RADIUS, dp.coerceIn(0, 32))

    suspend fun setListImages(enabled: Boolean) = put(Setting.LIST_IMAGES, enabled)

    suspend fun setFeedRefreshLimit(limit: Int) = put(Setting.FEED_REFRESH_LIMIT, limit.coerceAtLeast(0))

    // --- 5.3: читалка ---

    suspend fun setReaderFont(font: String) = put(Setting.READER_FONT, font)

    suspend fun setReaderFontSize(percent: Int) = put(Setting.READER_FONT_SIZE, percent.coerceIn(80, 160))

    suspend fun setReaderLineHeight(percent: Int) = put(Setting.READER_LINE_HEIGHT, percent.coerceIn(100, 200))

    suspend fun setReaderMargins(dp: Int) = put(Setting.READER_MARGINS, dp.coerceIn(0, 48))

    suspend fun setReaderTheme(theme: String) = put(Setting.READER_THEME, theme)

    suspend fun setReaderImages(enabled: Boolean) = put(Setting.READER_IMAGES, enabled)

    suspend fun setReaderHorizontalScroll(enabled: Boolean) = put(Setting.READER_HORIZONTAL_SCROLL, enabled)

    // --- жесты (5.3, 5.8; этап 6a) ---

    suspend fun setReaderSwipeUp(action: String) = put(Setting.READER_SWIPE_UP, action)

    suspend fun setReaderSwipeDown(action: String) = put(Setting.READER_SWIPE_DOWN, action)

    suspend fun setReaderSwipeLeft(action: String) = put(Setting.READER_SWIPE_LEFT, action)

    suspend fun setReaderSwipeRight(action: String) = put(Setting.READER_SWIPE_RIGHT, action)

    suspend fun setJournalSwipeLeft(action: String) = put(Setting.JOURNAL_SWIPE_LEFT, action)

    suspend fun setJournalSwipeRight(action: String) = put(Setting.JOURNAL_SWIPE_RIGHT, action)

    suspend fun setListSwipeStart(action: String) = put(Setting.LIST_SWIPE_START, action)

    suspend fun setListSwipeEnd(action: String) = put(Setting.LIST_SWIPE_END, action)

    suspend fun setListSwipeBottom(action: String) = put(Setting.LIST_SWIPE_BOTTOM, action)

    // --- 5.4: отображение и облик ---

    suspend fun setUiTextScale(percent: Int) = put(Setting.UI_TEXT_SCALE, percent.coerceIn(85, 130))

    suspend fun setReduceMotion(enabled: Boolean) = put(Setting.REDUCE_MOTION, enabled)

    suspend fun setFullscreen(enabled: Boolean) = put(Setting.FULLSCREEN, enabled)

    // --- ИИ и перевод (5.6) ---

    suspend fun setAiProvider(id: String) = put(Setting.AI_PROVIDER, id)

    suspend fun setAiBaseUrl(url: String) = put(Setting.AI_BASE_URL, url.trim())

    suspend fun setAiModel(model: String) = put(Setting.AI_MODEL, model.trim())

    suspend fun setAiApiKey(key: String) = put(Setting.AI_API_KEY, key.trim())

    suspend fun setTranslateLang(lang: String) = put(Setting.TRANSLATE_LANG, lang)

    suspend fun setTranslateLimitChars(chars: Int) = put(Setting.TRANSLATE_LIMIT_CHARS, chars.coerceAtLeast(0))

    suspend fun setTranslateWhen(mode: String) = put(Setting.TRANSLATE_WHEN, mode)

    suspend fun setTranslateScope(scope: String) = put(Setting.TRANSLATE_SCOPE, scope)

    suspend fun setCleanArticles(enabled: Boolean) = put(Setting.CLEAN_ARTICLES, enabled)

    suspend fun setTranslateTitles(enabled: Boolean) = put(Setting.TRANSLATE_TITLES, enabled)

    // --- отслеживаемые сюжеты ---

    suspend fun setTrackCheckIntervalHours(hours: Int) = put(Setting.TRACK_CHECK_INTERVAL_HOURS, hours.coerceIn(6, 72))

    suspend fun setTrackMaxArticles(count: Int) = put(Setting.TRACK_MAX_ARTICLES, count.coerceIn(1, 3))

    suspend fun setTrackDefaultDays(days: Int) = put(Setting.TRACK_DEFAULT_DAYS, days.coerceAtLeast(0))

    suspend fun setTrackQuietPauseDays(days: Int) = put(Setting.TRACK_QUIET_PAUSE_DAYS, days.coerceAtLeast(0))

    suspend fun setTrackWifiOnly(enabled: Boolean) = put(Setting.TRACK_WIFI_ONLY, enabled)

    suspend fun setTrackSourceBing(enabled: Boolean) = put(Setting.TRACK_SOURCE_BING, enabled)

    suspend fun setTrackSourceGoogle(enabled: Boolean) = put(Setting.TRACK_SOURCE_GOOGLE, enabled)

    suspend fun setTrackSourceLocalRss(enabled: Boolean) = put(Setting.TRACK_SOURCE_LOCAL_RSS, enabled)

    suspend fun setTrackSearchLang(lang: String) = put(Setting.TRACK_SEARCH_LANG, lang)

    suspend fun setTrackTranslateFinal(enabled: Boolean) = put(Setting.TRACK_TRANSLATE_FINAL, enabled)

    suspend fun setTrackChronicleEnabled(enabled: Boolean) = put(Setting.TRACK_CHRONICLE_ENABLED, enabled)

    suspend fun setTrackChronicleStyle(style: String) = put(Setting.TRACK_CHRONICLE_STYLE, style)

    suspend fun setTrackNotifyEnabled(enabled: Boolean) = put(Setting.TRACK_NOTIFY_ENABLED, enabled)

    suspend fun setTrackNotifyWindow(window: String) = put(Setting.TRACK_NOTIFY_WINDOW, window)

    suspend fun trackLastCheckAt(): Long = store.read().long(Setting.TRACK_LAST_CHECK_AT)

    suspend fun setTrackLastCheckAt(at: Long) = put(Setting.TRACK_LAST_CHECK_AT, at)

    suspend fun trackLastPushAt(): Long = store.read().long(Setting.TRACK_LAST_PUSH_AT)

    suspend fun setTrackLastPushAt(at: Long) = put(Setting.TRACK_LAST_PUSH_AT, at)

    suspend fun trackLastReport(): String? =
        store.read().string(Setting.TRACK_LAST_REPORT).takeIf { it.isNotBlank() }

    suspend fun setTrackLastReport(text: String?) {
        store.edit { p ->
            if (text.isNullOrBlank()) p.remove(SettingKeys.string(Setting.TRACK_LAST_REPORT))
            else p.write(Setting.TRACK_LAST_REPORT, text)
        }
    }

    /** Расход символов за день; при смене дня счётчик обнуляется на чтении. */
    suspend fun translationUsage(day: Int): TranslationUsage {
        val p = store.read()
        val stored = p.int(Setting.USAGE_DAY)
        return if (stored != day) TranslationUsage(day = day) else TranslationUsage(
            day = stored,
            chars = p.int(Setting.USAGE_CHARS),
            requests = p.int(Setting.USAGE_REQUESTS),
        )
    }

    /** Списать израсходованные символы; смена дня — сброс счётчика. */
    suspend fun addTranslationUsage(chars: Int, requests: Int, day: Int): TranslationUsage {
        var result = TranslationUsage(day = day)
        store.edit { p ->
            val stored = p.int(Setting.USAGE_DAY)
            val base = if (stored != day) TranslationUsage(day = day) else TranslationUsage(
                day = stored,
                chars = p.int(Setting.USAGE_CHARS),
                requests = p.int(Setting.USAGE_REQUESTS),
            )
            result = TranslationUsage(
                day = day,
                chars = base.chars + chars.coerceAtLeast(0),
                requests = base.requests + requests.coerceAtLeast(0),
            )
            p.write(Setting.USAGE_DAY, day)
            p.write(Setting.USAGE_CHARS, result.chars)
            p.write(Setting.USAGE_REQUESTS, result.requests)
        }
        return result
    }

    /** Отчёт последнего прохода перевода/очистки (5.6). */
    suspend fun lastTranslationReport(): String? =
        store.read().string(Setting.LAST_REPORT).takeIf { it.isNotBlank() }

    suspend fun setLastTranslationReport(text: String?) {
        store.edit { p ->
            if (text.isNullOrBlank()) p.remove(SettingKeys.string(Setting.LAST_REPORT))
            else p.write(Setting.LAST_REPORT, text)
        }
    }

    // --- бэкап настроек (5.8, этап 6b) ---

    /**
     * Снимок настроек для экспорта: только ключи плана бэкапа ([BackupPlan.keys]).
     * Секреты и служебные ключи сюда не попадают по построению.
     */
    suspend fun backupValues(): Map<Setting, Any> {
        val p = store.read()
        return BackupPlan.keys.associateWith { p.value(it) }
    }

    /**
     * Применить разобранный бэкап: пишет только ключи из [BackupPlan.keys] одной транзакцией
     * DataStore. @return сколько настроек применено.
     */
    suspend fun applyBackup(result: BackupResult): Int {
        val typed = BackupCodec.typed(result)
        if (typed.isEmpty()) return 0
        store.edit { prefs -> for ((setting, value) in typed) prefs.write(setting, value) }
        return typed.size
    }

    // --- экспорт в Markdown (3.1, этап 6c) ---

    /**
     * Папка SAF для экспорта статей в Markdown: строка URI дерева, пусто — не выбрана.
     * Служебный ключ устройства (не в бэкапе), поэтому читается отдельно, а не из [AppSettings].
     */
    suspend fun markdownExportFolder(): String =
        store.read().string(Setting.MARKDOWN_EXPORT_FOLDER).trim()

    suspend fun setMarkdownExportFolder(treeUri: String?) {
        store.edit { p ->
            val v = treeUri?.trim().orEmpty()
            if (v.isEmpty()) p.remove(SettingKeys.string(Setting.MARKDOWN_EXPORT_FOLDER))
            else p.write(Setting.MARKDOWN_EXPORT_FOLDER, v)
        }
    }

    // --- кэш темы лончера ---

    suspend fun launcherTheme(): String? {
        val p = store.read()
        return if (p.contains(SettingKeys.string(Setting.LAUNCHER_THEME))) p.string(Setting.LAUNCHER_THEME) else null
    }

    suspend fun launcherThemeAt(): Long = store.read().long(Setting.LAUNCHER_THEME_AT)

    suspend fun launcherThemeNight(): Int = store.read().int(Setting.LAUNCHER_THEME_NIGHT)

    suspend fun writeLauncherTheme(value: String, at: Long, nightMask: Int) {
        store.edit {
            it.write(Setting.LAUNCHER_THEME, value)
            it.write(Setting.LAUNCHER_THEME_AT, at)
            it.write(Setting.LAUNCHER_THEME_NIGHT, nightMask)
        }
    }

    /**
     * Отметка «провайдер лончера опрошен, палитры нет»: значение палитры не пишем,
     * но время проверки и маска ночи обновляются — чтобы не опрашивать провайдер на каждый
     * пересчёт темы, когда лончера нет.
     */
    suspend fun markLauncherThemeChecked(at: Long, nightMask: Int) {
        store.edit {
            it.write(Setting.LAUNCHER_THEME_AT, at)
            it.write(Setting.LAUNCHER_THEME_NIGHT, nightMask)
        }
    }

    /** Сброс кэша (пришёл notifyChange от лончера). */
    suspend fun clearLauncherTheme() {
        store.edit {
            it.remove(SettingKeys.string(Setting.LAUNCHER_THEME))
            it.write(Setting.LAUNCHER_THEME_AT, 0L)
            it.remove(SettingKeys.int(Setting.LAUNCHER_THEME_NIGHT))
        }
    }
}
