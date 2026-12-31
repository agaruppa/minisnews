package io.github.agaruppa.minisnews.data.settings

/** Тип значения настройки в DataStore Preferences. */
enum class SettingType { BOOL, INT, LONG, STRING }

/** Раздел настроек для UI (названия — как в MyNews, 5.1–5.6). */
enum class SettingSection(val title: String) {
    /** 5.1: интервал обновления, Wi-Fi, обновление при открытии. */
    ACCOUNT("Аккаунт"),

    /** 5.2: список статей. */
    LIST("Список статей"),

    /** 5.3: читалка. */
    READER("Читалка"),

    /** 5.3/5.8: настраиваемые жесты читалки и списка статей (этап 6a). */
    GESTURES("Жесты"),

    /** 5.4: отображение и облик. */
    DISPLAY("Отображение и Облик"),

    /** 5.6: ИИ и перевод. */
    AI("ИИ и перевод"),

    /** Отслеживаемые новостные сюжеты: расписание, публичные источники, перевод, хроника, пуш. */
    TRACKING("Отслеживаемые сюжеты"),

    /** 5.5/обслуживание: очистка кэша статей, автоудаление, размер хранилища. */
    MAINTENANCE("Очистка статей"),

    /** 5.8: экспорт и импорт настроек в JSON-файл. */
    BACKUP("Бэкап"),

    /** 5.8: «О приложении» — версия, лицензия, что нового (настроек нет, только экран). */
    ABOUT("О приложении"),

    /** Служебные ключи: не настройки пользователя, в UI и в бэкап не попадают. */
    SERVICE("Служебные"),
}

/**
 * Реестр настроек — единственный список ключей DataStore (П1 из MinisNews-Modularity.md).
 *
 * Поля:
 * - [id] — строка ключа в DataStore Preferences (менять нельзя: это ключ уже сохранённых данных);
 * - [type] — тип значения;
 * - [default] — значение по умолчанию (Boolean / Int / Long / String под [type]);
 * - [section] — раздел настроек для UI;
 * - [backupEligible] — участвует ли ключ в JSON-бэкапе (5.8);
 * - [secret] — секрет (ключ ИИ): маскируется в UI, в бэкап не попадает никогда;
 * - [service] — служебный ключ (счётчики, кэш темы лончера), не настройка пользователя.
 *
 * Новый ключ заводится здесь одной строкой: чтение, запись, бэкап и паритет-тест
 * (`SettingsRegistryTest`) подхватывают его сами.
 */
enum class Setting(
    val id: String,
    val type: SettingType,
    val default: Any,
    val section: SettingSection,
    val backupEligible: Boolean = true,
    val secret: Boolean = false,
    val service: Boolean = false,
) {
    // --- 5.1: обновление ---
    REFRESH_INTERVAL("refresh_interval_minutes", SettingType.INT, -1, SettingSection.ACCOUNT),
    WIFI_ONLY("refresh_wifi_only", SettingType.BOOL, false, SettingSection.ACCOUNT),
    REFRESH_ON_OPEN("refresh_on_open", SettingType.BOOL, true, SettingSection.ACCOUNT),

    // --- 5.2: список статей ---
    /** Макет списка: journal — журнал, cards — карточки, compact — компактный. */
    LIST_LAYOUT("list_layout", SettingType.STRING, "journal", SettingSection.LIST),

    /** Сортировка: newest — новые сверху, oldest — старые сверху, feed — по каналу. */
    LIST_SORT("list_sort", SettingType.STRING, "newest", SettingSection.LIST),
    SHORTEN_TITLES("shorten_titles", SettingType.BOOL, false, SettingSection.LIST),
    UNREAD_BADGE_PANEL("unread_badge_panel", SettingType.BOOL, true, SettingSection.LIST),
    UNREAD_BADGE_FOLDERS("unread_badge_folders", SettingType.BOOL, true, SettingSection.LIST),
    UNREAD_BADGE_FEEDS("unread_badge_feeds", SettingType.BOOL, true, SettingSection.LIST),
    /** Показывать только непрочитанные по умолчанию (фильтр «Непрочитанные» при старте). */
    SHOW_UNREAD_ONLY("show_unread_only", SettingType.BOOL, false, SettingSection.LIST),
    /** Автоматически отмечать статьи прочитанными при прокрутке за верхний край экрана. */
    MARK_READ_ON_SCROLL("mark_read_on_scroll", SettingType.BOOL, false, SettingSection.LIST),

    /** Размер карточек: small — мелкие, medium — обычные, large — крупные. */
    CARD_SIZE("card_size", SettingType.STRING, "medium", SettingSection.LIST),
    /** Скругление углов карточек в журнальном режиме, dp (0 / 8 / 12 / 16 / 24). */
    CARD_CORNER_RADIUS("card_corner_radius", SettingType.INT, 16, SettingSection.LIST),
    LIST_IMAGES("list_images", SettingType.BOOL, true, SettingSection.LIST),

    /** «Не больше статей из одного канала за обновление»; 0 — без ограничения. */
    FEED_REFRESH_LIMIT("feed_refresh_limit", SettingType.INT, 0, SettingSection.LIST),

    // --- 5.3: читалка ---
    /** Шрифт: normal — обычный, bold — жирный, mono — моноширинный (системные начертания). */
    READER_FONT("reader_font", SettingType.STRING, "normal", SettingSection.READER),

    /** Размер шрифта читалки, % от базового (80…160). */
    READER_FONT_SIZE("reader_font_size", SettingType.INT, 100, SettingSection.READER),

    /** Межстрочный интервал, % от базового (100…200). */
    READER_LINE_HEIGHT("reader_line_height", SettingType.INT, 100, SettingSection.READER),

    /** Поля читалки, dp (8 / 16 / 24 / 32). */
    READER_MARGINS("reader_margins", SettingType.INT, 16, SettingSection.READER),

    /** Тема чтения: app — как в приложении, light, dark, sepia. */
    READER_THEME("reader_theme", SettingType.STRING, "app", SettingSection.READER),
    READER_IMAGES("reader_images", SettingType.BOOL, true, SettingSection.READER),
    READER_HORIZONTAL_SCROLL("reader_horizontal_scroll", SettingType.BOOL, false, SettingSection.READER),

    /** Автозагрузка полного текста статьи при открытии (4.3). */
    AUTOLOAD_FULL_TEXT("autoload_full_text", SettingType.BOOL, false, SettingSection.READER),

    // --- 5.3/5.8: жесты (этап 6a) ---
    /** Свайп вверх в области текста читалки: disabled / full_text / previous. */
    READER_SWIPE_UP("reader_swipe_up", SettingType.STRING, "previous", SettingSection.GESTURES),

    /** Свайп вниз в области текста читалки: disabled / open_browser / next / full_text. */
    READER_SWIPE_DOWN("reader_swipe_down", SettingType.STRING, "next", SettingSection.GESTURES),

    /** Свайп влево в читалке: next / previous / back / open_menu / full_text / open_browser / disabled. */
    READER_SWIPE_LEFT("reader_swipe_left", SettingType.STRING, "next", SettingSection.GESTURES),

    /** Свайп вправо в читалке: back / previous / next / open_menu / full_text / open_browser / disabled. */
    READER_SWIPE_RIGHT("reader_swipe_right", SettingType.STRING, "back", SettingSection.GESTURES),

    /** Свайп влево в ленте: next_feed / prev_feed / next_filter / prev_filter / open_drawer / toggle_menu / ... */
    JOURNAL_SWIPE_LEFT("journal_swipe_left", SettingType.STRING, "next_feed", SettingSection.GESTURES),

    /** Свайп вправо в ленте: open_drawer / toggle_menu / prev_feed / next_feed / ... */
    JOURNAL_SWIPE_RIGHT("journal_swipe_right", SettingType.STRING, "open_drawer", SettingSection.GESTURES),

    /** Свайп строки списка вправо: disabled / toggle_read / toggle_star / open_browser / share. */
    LIST_SWIPE_START("list_swipe_start", SettingType.STRING, "toggle_read", SettingSection.GESTURES),

    /** Свайп строки списка влево: те же варианты, что у [LIST_SWIPE_START]. */
    LIST_SWIPE_END("list_swipe_end", SettingType.STRING, "toggle_read", SettingSection.GESTURES),

    /** Свайп вверх у конца списка статей: disabled / next_feed / mark_all_read. */
    LIST_SWIPE_BOTTOM("list_swipe_bottom", SettingType.STRING, "next_feed", SettingSection.GESTURES),

    // --- 5.4: отображение и облик ---
    /**
     * Тема: dynamic — «Обои» (Material You, Android 12+; по умолчанию), launcher — из
     * Minis Launcher, system — по системе, light / dark — вручную.
     */
    THEME_MODE("theme_mode", SettingType.STRING, "dynamic", SettingSection.DISPLAY),

    /** Размер текста интерфейса, % (85…130). */
    UI_TEXT_SCALE("ui_text_scale", SettingType.INT, 100, SettingSection.DISPLAY),
    REDUCE_MOTION("reduce_motion", SettingType.BOOL, false, SettingSection.DISPLAY),
    /** Полноэкранный режим (скрывать системные панели статуса и навигации). */
    FULLSCREEN("fullscreen", SettingType.BOOL, false, SettingSection.DISPLAY),

    // --- 5.6: ИИ и перевод ---
    AI_PROVIDER("ai_provider", SettingType.STRING, "openai", SettingSection.AI),

    /**
     * Адрес и модель ИИ — привязка к ключу (5.8: «Ключ ИИ и адрес/модель в JSON-бэкап не
     * включаются»). Ключ в бэкап не идёт, поэтому адрес и модель тоже: иначе чужой
     * бэкап увёл бы запросы с ключом владельца на чужой сервер.
     */
    AI_BASE_URL("ai_base_url", SettingType.STRING, "", SettingSection.AI, backupEligible = false),
    AI_MODEL("ai_model", SettingType.STRING, "", SettingSection.AI, backupEligible = false),
    AI_API_KEY(
        "ai_api_key", SettingType.STRING, "", SettingSection.AI,
        backupEligible = false, secret = true,
    ),
    TRANSLATE_LANG("translate_lang", SettingType.STRING, "system", SettingSection.AI),
    TRANSLATE_LIMIT_CHARS("translate_limit_chars", SettingType.INT, 0, SettingSection.AI),
    TRANSLATE_WHEN("translate_when", SettingType.STRING, "button", SettingSection.AI),
    TRANSLATE_SCOPE("translate_scope", SettingType.STRING, "foreign", SettingSection.AI),
    CLEAN_ARTICLES("clean_articles", SettingType.BOOL, true, SettingSection.AI),
    TRANSLATE_TITLES("translate_titles", SettingType.BOOL, true, SettingSection.AI),

    // --- отслеживаемые сюжеты ---
    /** Интервал фоновой проверки тем, часов: 24 (1 раз в день) или 12 (2 раза в день). */
    TRACK_CHECK_INTERVAL_HOURS("track_check_interval_hours", SettingType.INT, 24, SettingSection.TRACKING),
    /** Максимум финальных статей за одну проверку темы (1 или 2). */
    TRACK_MAX_ARTICLES("track_max_articles", SettingType.INT, 1, SettingSection.TRACKING),
    /** Срок отслеживания по умолчанию в днях (7, 14, 30; 0 — бессрочно). */
    TRACK_DEFAULT_DAYS("track_default_days", SettingType.INT, 14, SettingSection.TRACKING),
    /** Авто-пауза темы после N дней без новых событий (0 — выкл, 5, 7). */
    TRACK_QUIET_PAUSE_DAYS("track_quiet_pause_days", SettingType.INT, 7, SettingSection.TRACKING),
    /** Проверять отслеживаемые сюжеты только по Wi-Fi. */
    TRACK_WIFI_ONLY("track_wifi_only", SettingType.BOOL, false, SettingSection.TRACKING),
    /** Публичный источник: Bing News RSS (прямые ссылки и сниппеты). */
    TRACK_SOURCE_BING("track_source_bing", SettingType.BOOL, true, SettingSection.TRACKING),
    /** Публичный источник: Google News RSS (широкий охват RU/EN). */
    TRACK_SOURCE_GOOGLE("track_source_google", SettingType.BOOL, true, SettingSection.TRACKING),
    /** Локальный источник: поиск совпадений в собственных RSS-подписках (FTS). */
    TRACK_SOURCE_LOCAL_RSS("track_source_local_rss", SettingType.BOOL, true, SettingSection.TRACKING),
    /** Языки поиска сюжетов: both — RU + EN, ru — только русский, en — только английский. */
    TRACK_SEARCH_LANG("track_search_lang", SettingType.STRING, "both", SettingSection.TRACKING),
    /** Сразу переводить только финальные 1–2 отобранные статьи (не переводя пул кандидатов). */
    TRACK_TRANSLATE_FINAL("track_translate_final", SettingType.BOOL, true, SettingSection.TRACKING),
    /** Вести закреплённую живую «Хронику сюжета» с фактами и ссылками. */
    TRACK_CHRONICLE_ENABLED("track_chronicle_enabled", SettingType.BOOL, true, SettingSection.TRACKING),
    /** Стиль хроники: bullets — краткие факты, detailed — подробный разбор. */
    TRACK_CHRONICLE_STYLE("track_chronicle_style", SettingType.STRING, "bullets", SettingSection.TRACKING),
    /** Пуш-уведомления об обновлениях сюжетов (не чаще 1 раза в сутки после ИИ-проверки). */
    TRACK_NOTIFY_ENABLED("track_notify_enabled", SettingType.BOOL, true, SettingSection.TRACKING),
    /** Разрешённое окно отправки пуш-уведомлений: day (09–21), morning (08–12), evening (18–22), any. */
    TRACK_NOTIFY_WINDOW("track_notify_window", SettingType.STRING, "day", SettingSection.TRACKING),

    // --- обслуживание ---
    /** Статьи старше стольких дней удаляются очисткой кэша (0 — не чистить). */
    CLEANUP_DAYS("cleanup_days", SettingType.INT, 30, SettingSection.MAINTENANCE),

    /** Автоудаление старых статей (5.5, этап 6b). */
    AUTO_DELETE_ENABLED("auto_delete_enabled", SettingType.BOOL, false, SettingSection.MAINTENANCE),

    /** Сколько дней хранить статьи при автоудалении. */
    AUTO_DELETE_DAYS("auto_delete_days", SettingType.INT, 30, SettingSection.MAINTENANCE),

    /** Удалять и непрочитанные старше [AUTO_DELETE_DAYS] (иначе только прочитанные). */
    AUTO_DELETE_UNREAD("auto_delete_unread", SettingType.BOOL, false, SettingSection.MAINTENANCE),

    /** Выполнять автоудаление в конце обновления лент (этап 6b). */
    AUTO_DELETE_ON_REFRESH("auto_delete_on_refresh", SettingType.BOOL, true, SettingSection.MAINTENANCE),

    /**
     * Папка SAF для экспорта статей в Markdown (3.1, этап 6c): строка URI дерева
     * (`content://…/tree/…`), пусто — папка не выбрана. Привязана к устройству
     * (выданный доступ SAF на другом устройстве недействителен), поэтому не в бэкап.
     */
    MARKDOWN_EXPORT_FOLDER(
        "markdown_export_folder", SettingType.STRING, "", SettingSection.MAINTENANCE,
        backupEligible = false, service = true,
    ),

    // --- служебные ключи (не настройки пользователя, не в бэкап) ---
    USAGE_DAY(
        "translation_usage_day", SettingType.INT, 0, SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    USAGE_CHARS(
        "translation_usage_chars", SettingType.INT, 0, SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    USAGE_REQUESTS(
        "translation_usage_requests", SettingType.INT, 0, SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    LAST_REPORT(
        "translation_last_report", SettingType.STRING, "", SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    LAUNCHER_THEME(
        "launcher_theme", SettingType.STRING, "", SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    LAUNCHER_THEME_AT(
        "launcher_theme_at", SettingType.LONG, 0L, SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    LAUNCHER_THEME_NIGHT(
        "launcher_theme_night", SettingType.INT, -1, SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),

    /**
     * Отметка разовой миграции темы (0.1.2): сохранённое «launcher» — старый дефолт —
     * один раз переписывается на «dynamic». Дальше выбор пользователя не трогаем.
     */
    THEME_MODE_MIGRATED(
        "theme_mode_migrated", SettingType.BOOL, false, SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    TRACK_LAST_CHECK_AT(
        "track_last_check_at", SettingType.LONG, 0L, SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    TRACK_LAST_PUSH_AT(
        "track_last_push_at", SettingType.LONG, 0L, SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    TRACK_LAST_REPORT(
        "track_last_report", SettingType.STRING, "", SettingSection.SERVICE,
        backupEligible = false, service = true,
    ),
    ;

    /** Настройки пользователя (то, что показывается в UI). */
    val isUserSetting: Boolean get() = !service

    /** Ключи, попадающие в JSON-бэкап (5.8): не секрет и не служебный. */
    val inBackup: Boolean get() = backupEligible && !secret && !service

    companion object {
        private val byKey: Map<String, Setting> = entries.associateBy { it.id }

        /** Настройка по строке ключа DataStore (null — ключа нет в реестре). */
        fun byId(id: String): Setting? = byKey[id]

        fun section(section: SettingSection): List<Setting> =
            entries.filter { it.section == section && it.isUserSetting }

        /**
         * Разделы экрана настроек (первый уровень навигации): все, кроме служебного
         * [SettingSection.SERVICE]. Порядок — как объявлены в enum. Новый ключ попадает
         * в свой раздел сам, по полю [Setting.section]; новый раздел — строкой в enum.
         */
        fun uiSections(): List<SettingSection> =
            SettingSection.entries.filter { it != SettingSection.SERVICE }
    }
}
