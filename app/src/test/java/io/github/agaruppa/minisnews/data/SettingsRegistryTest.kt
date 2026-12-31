package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.settings.Setting
import io.github.agaruppa.minisnews.data.settings.SettingType
import io.github.agaruppa.minisnews.data.settings.value
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Паритет реестра настроек (П1 из MinisNews-Modularity.md):
 * (а) каждый ключ, реально используемый в DataStore, есть в реестре;
 * (б) каждый ключ реестра читается и пишется;
 * (в) у `secret`-ключей `backupEligible = false`; служебные — не в бэкап.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsRegistryTest {

    /** Корень main-исходников: рабочий каталог юнит-теста — каталог модуля `app/`. */
    private val srcRoot: File = listOf(File("src/main/java"), File("app/src/main/java"))
        .firstOrNull { it.isDirectory }
        ?: error("не найден src/main/java (user.dir=${File("").absolutePath})")

    private val repo = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())

    /** Ключи DataStore, которые были в SettingsRepository до введения реестра: терять их нельзя. */
    private val legacyKeys = listOf(
        "refresh_interval_minutes", "refresh_wifi_only", "refresh_on_open", "theme_mode",
        "cleanup_days", "autoload_full_text",
        "ai_provider", "ai_base_url", "ai_model", "ai_api_key", "translate_lang",
        "translate_limit_chars", "translate_when", "translate_scope", "clean_articles",
        "translate_titles",
        "translation_usage_day", "translation_usage_chars", "translation_usage_requests",
        "translation_last_report",
        "launcher_theme", "launcher_theme_at", "launcher_theme_night",
    )

    /** Соответствие «настройка реестра → поле AppSettings»: все настройки пользователя. */
    private val toAppSettings: Map<Setting, (AppSettings) -> Any> = mapOf(
        Setting.REFRESH_INTERVAL to { s: AppSettings -> s.refreshIntervalMinutes },
        Setting.WIFI_ONLY to { s: AppSettings -> s.wifiOnly },
        Setting.REFRESH_ON_OPEN to { s: AppSettings -> s.refreshOnOpen },
        Setting.THEME_MODE to { s: AppSettings -> s.themeMode },
        Setting.CLEANUP_DAYS to { s: AppSettings -> s.cleanupDays },
        Setting.AUTOLOAD_FULL_TEXT to { s: AppSettings -> s.autoloadFullText },
        Setting.LIST_LAYOUT to { s: AppSettings -> s.listLayout },
        Setting.LIST_SORT to { s: AppSettings -> s.listSort },
        Setting.SHORTEN_TITLES to { s: AppSettings -> s.shortenTitles },
        Setting.UNREAD_BADGE_PANEL to { s: AppSettings -> s.unreadBadgePanel },
        Setting.UNREAD_BADGE_FOLDERS to { s: AppSettings -> s.unreadBadgeFolders },
        Setting.UNREAD_BADGE_FEEDS to { s: AppSettings -> s.unreadBadgeFeeds },
        Setting.SHOW_UNREAD_ONLY to { s: AppSettings -> s.showUnreadOnly },
        Setting.MARK_READ_ON_SCROLL to { s: AppSettings -> s.markReadOnScroll },
        Setting.CARD_SIZE to { s: AppSettings -> s.cardSize },
        Setting.CARD_CORNER_RADIUS to { s: AppSettings -> s.cardCornerRadius },
        Setting.LIST_IMAGES to { s: AppSettings -> s.listImages },
        Setting.FEED_REFRESH_LIMIT to { s: AppSettings -> s.feedRefreshLimit },
        Setting.READER_FONT to { s: AppSettings -> s.readerFont },
        Setting.READER_FONT_SIZE to { s: AppSettings -> s.readerFontSize },
        Setting.READER_LINE_HEIGHT to { s: AppSettings -> s.readerLineHeight },
        Setting.READER_MARGINS to { s: AppSettings -> s.readerMargins },
        Setting.READER_THEME to { s: AppSettings -> s.readerTheme },
        Setting.READER_IMAGES to { s: AppSettings -> s.readerImages },
        Setting.READER_HORIZONTAL_SCROLL to { s: AppSettings -> s.readerHorizontalScroll },
        Setting.UI_TEXT_SCALE to { s: AppSettings -> s.uiTextScale },
        Setting.REDUCE_MOTION to { s: AppSettings -> s.reduceMotion },
        Setting.FULLSCREEN to { s: AppSettings -> s.fullscreen },
        Setting.AI_PROVIDER to { s: AppSettings -> s.aiProvider },
        Setting.AI_BASE_URL to { s: AppSettings -> s.aiBaseUrl },
        Setting.AI_MODEL to { s: AppSettings -> s.aiModel },
        Setting.AI_API_KEY to { s: AppSettings -> s.aiApiKey },
        Setting.TRANSLATE_LANG to { s: AppSettings -> s.translateLang },
        Setting.TRANSLATE_LIMIT_CHARS to { s: AppSettings -> s.translateLimitChars },
        Setting.TRANSLATE_WHEN to { s: AppSettings -> s.translateWhen },
        Setting.TRANSLATE_SCOPE to { s: AppSettings -> s.translateScope },
        Setting.CLEAN_ARTICLES to { s: AppSettings -> s.cleanArticles },
        Setting.TRANSLATE_TITLES to { s: AppSettings -> s.translateTitles },
        // 6a: жесты
        Setting.READER_SWIPE_UP to { s: AppSettings -> s.readerSwipeUp },
        Setting.READER_SWIPE_DOWN to { s: AppSettings -> s.readerSwipeDown },
        Setting.READER_SWIPE_LEFT to { s: AppSettings -> s.readerSwipeLeft },
        Setting.READER_SWIPE_RIGHT to { s: AppSettings -> s.readerSwipeRight },
        Setting.JOURNAL_SWIPE_LEFT to { s: AppSettings -> s.journalSwipeLeft },
        Setting.JOURNAL_SWIPE_RIGHT to { s: AppSettings -> s.journalSwipeRight },
        Setting.LIST_SWIPE_START to { s: AppSettings -> s.listSwipeStart },
        Setting.LIST_SWIPE_END to { s: AppSettings -> s.listSwipeEnd },
        Setting.LIST_SWIPE_BOTTOM to { s: AppSettings -> s.listSwipeBottom },
        // 6b: обслуживание — автоудаление старых статей
        Setting.AUTO_DELETE_ENABLED to { s: AppSettings -> s.autoDeleteEnabled },
        Setting.AUTO_DELETE_DAYS to { s: AppSettings -> s.autoDeleteDays },
        Setting.AUTO_DELETE_UNREAD to { s: AppSettings -> s.autoDeleteUnread },
        Setting.AUTO_DELETE_ON_REFRESH to { s: AppSettings -> s.autoDeleteOnRefresh },
        // Отслеживаемые сюжеты
        Setting.TRACK_CHECK_INTERVAL_HOURS to { s: AppSettings -> s.trackCheckIntervalHours },
        Setting.TRACK_MAX_ARTICLES to { s: AppSettings -> s.trackMaxArticles },
        Setting.TRACK_DEFAULT_DAYS to { s: AppSettings -> s.trackDefaultDays },
        Setting.TRACK_QUIET_PAUSE_DAYS to { s: AppSettings -> s.trackQuietPauseDays },
        Setting.TRACK_WIFI_ONLY to { s: AppSettings -> s.trackWifiOnly },
        Setting.TRACK_SOURCE_BING to { s: AppSettings -> s.trackSourceBing },
        Setting.TRACK_SOURCE_GOOGLE to { s: AppSettings -> s.trackSourceGoogle },
        Setting.TRACK_SOURCE_LOCAL_RSS to { s: AppSettings -> s.trackSourceLocalRss },
        Setting.TRACK_SEARCH_LANG to { s: AppSettings -> s.trackSearchLang },
        Setting.TRACK_TRANSLATE_FINAL to { s: AppSettings -> s.trackTranslateFinal },
        Setting.TRACK_CHRONICLE_ENABLED to { s: AppSettings -> s.trackChronicleEnabled },
        Setting.TRACK_CHRONICLE_STYLE to { s: AppSettings -> s.trackChronicleStyle },
        Setting.TRACK_NOTIFY_ENABLED to { s: AppSettings -> s.trackNotifyEnabled },
        Setting.TRACK_NOTIFY_WINDOW to { s: AppSettings -> s.trackNotifyWindow },
    )

    private fun sample(setting: Setting): Any = when (setting.type) {
        SettingType.BOOL -> !(setting.default as Boolean)
        SettingType.INT -> (setting.default as Int) + 7
        SettingType.LONG -> (setting.default as Long) + 11L
        SettingType.STRING -> (setting.default as String) + "-sample"
    }

    // --- (а) ключи DataStore только из реестра ---

    @Test
    fun dataStoreKeysComeOnlyFromRegistry() {
        val declared = Regex("""(?:boolean|int|long|string)PreferencesKey\(\s*"([^"]+)"\s*\)""")
        val found = ArrayList<String>()
        val outsideRegistry = ArrayList<String>()
        srcRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            val text = f.readText()
            for (m in declared.findAll(text)) {
                val key = m.groupValues[1]
                found += key
                if (Setting.byId(key) == null) outsideRegistry += "$key (${f.name})"
            }
        }
        assertTrue(
            "ключи DataStore вне реестра Setting:\n" + outsideRegistry.joinToString("\n"),
            outsideRegistry.isEmpty(),
        )
        // Сами ключи строятся из Setting.id в data/settings/SettingsStore.kt — больше нигде.
        val keyBuilders = srcRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("PreferencesKey(") }
            .map { it.relativeTo(srcRoot).path.replace('\\', '/') }
            .toList()
        assertEquals(
            "PreferencesKey( должен встречаться только в реестре ключей",
            listOf("io/github/agaruppa/minisnews/data/settings/SettingsStore.kt"),
            keyBuilders,
        )
    }

    @Test
    fun legacyKeysSurviveInRegistry() {
        val missing = legacyKeys.filter { Setting.byId(it) == null }
        assertTrue("ключи прежних версий потеряны (данные пользователя осиротеют): $missing", missing.isEmpty())
    }

    @Test
    fun registryIsWellFormed() {
        val ids = Setting.entries.map { it.id }
        assertEquals("id ключей должны быть уникальны", ids.size, ids.toSet().size)
        for (s in Setting.entries) {
            val ok = when (s.type) {
                SettingType.BOOL -> s.default is Boolean
                SettingType.INT -> s.default is Int
                SettingType.LONG -> s.default is Long
                SettingType.STRING -> s.default is String
            }
            assertTrue("${s.name}: значение по умолчанию не подходит под тип ${s.type}", ok)
            assertTrue("${s.name}: id не должен быть пустым", s.id.isNotBlank())
        }
        // (в) секрет никогда не попадает в бэкап; служебные ключи — тоже.
        val secrets = Setting.entries.filter { it.secret }
        assertTrue("секрет должен быть помечен", secrets.isNotEmpty())
        for (s in secrets) {
            assertFalse("${s.name}: secret не может быть backupEligible", s.backupEligible)
            assertFalse("${s.name}: secret не в бэкапе", s.inBackup)
        }
        for (s in Setting.entries.filter { it.service }) {
            assertFalse("${s.name}: служебный ключ не в бэкапе", s.inBackup)
            assertFalse("${s.name}: служебный ключ не настройка пользователя", s.isUserSetting)
        }
        assertEquals("секрет — только ключ ИИ", listOf(Setting.AI_API_KEY), secrets)
    }

    @Test
    fun everyUserSettingIsWiredIntoAppSettings() {
        val user = Setting.entries.filter { it.isUserSetting }.toSet()
        assertEquals(
            "AppSettings и реестр разошлись: ${user - toAppSettings.keys}",
            user,
            toAppSettings.keys,
        )
        val defaults = AppSettings()
        for ((setting, field) in toAppSettings) {
            assertEquals(
                "${setting.name}: значение по умолчанию в AppSettings не совпадает с реестром",
                setting.default,
                field(defaults),
            )
        }
    }

    // --- (б) каждый ключ реестра читается и пишется ---

    @Test
    fun everyRegistryKeyIsReadAndWritten() = runBlocking {
        val broken = ArrayList<String>()
        for (setting in Setting.entries) {
            val original = repo.value(setting)
            try {
                val sample = sample(setting)
                repo.put(setting, sample)
                if (repo.value(setting) != sample) {
                    broken += "${setting.name}: чтение после записи вернуло ${repo.value(setting)}"
                    continue
                }
                // Настройка пользователя должна доехать и до AppSettings (иначе ключ — мёртвый).
                toAppSettings[setting]?.let { field ->
                    val mapped = field(repo.current())
                    if (mapped != sample) broken += "${setting.name}: AppSettings = $mapped, ждали $sample"
                }
            } finally {
                repo.put(setting, original)
            }
        }
        assertTrue("реестр настроек не прошёл круговую проверку:\n" + broken.joinToString("\n"), broken.isEmpty())
    }

    @Test
    fun resetReturnsRegistryDefault() = runBlocking {
        val setting = Setting.READER_FONT_SIZE
        val original = repo.value(setting)
        try {
            repo.put(setting, 137)
            assertEquals(137, repo.value(setting))
            repo.reset(setting)
            assertEquals(setting.default, repo.value(setting))
            assertEquals(setting.default, repo.current().readerFontSize)
        } finally {
            repo.put(setting, original)
        }
    }

    /** 6c: папка экспорта в Markdown — ключ устройства, в бэкап не идёт, читается отдельно. */
    @Test
    fun markdownExportFolderIsDeviceServiceKey() = runBlocking {
        val key = Setting.MARKDOWN_EXPORT_FOLDER
        assertEquals("markdown_export_folder", key.id)
        assertEquals(SettingType.STRING, key.type)
        assertEquals("", key.default)
        assertTrue("служебный", key.service)
        assertFalse("не в бэкапе", key.backupEligible)
        assertFalse(key.inBackup)
        assertFalse("не настройка пользователя", key.isUserSetting)
        assertFalse("не в списке ключей бэкапа", BackupPlan.includes(key))

        val original = repo.markdownExportFolder()
        try {
            repo.setMarkdownExportFolder("content://com.android.externalstorage.documents/tree/primary%3ANews")
            assertEquals(
                "content://com.android.externalstorage.documents/tree/primary%3ANews",
                repo.markdownExportFolder(),
            )
            repo.setMarkdownExportFolder(null)
            assertEquals("сброс папки даёт пустую строку", "", repo.markdownExportFolder())
        } finally {
            repo.setMarkdownExportFolder(original)
        }
    }

    @Test
    fun backupExcludesSecretsAndServiceKeys() {
        val backup = Setting.entries.filter { it.inBackup }.map { it.id }
        assertTrue("ключ ИИ не должен попадать в бэкап", "ai_api_key" !in backup)
        assertTrue("адрес ИИ не в бэкапе (5.8)", "ai_base_url" !in backup)
        assertTrue("модель ИИ не в бэкапе (5.8)", "ai_model" !in backup)
        assertTrue("папка экспорта Markdown не в бэкапе", "markdown_export_folder" !in backup)
        assertTrue("счётчики расхода не в бэкапе", "translation_usage_chars" !in backup)
        assertTrue("кэш темы лончера не в бэкапе", "launcher_theme" !in backup)
        assertTrue("настройки пользователя в бэкапе", "list_layout" in backup && "reader_font_size" in backup)
    }
}
