package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Настройки приложения (DataStore Preferences). */
data class AppSettings(
    /** Интервал обновления по расписанию, минут; -1 — только вручную. */
    val refreshIntervalMinutes: Int = -1,
    val wifiOnly: Boolean = false,
    val refreshOnOpen: Boolean = true,
    /** launcher — тема из Minis Launcher; system — по системе; light/dark — вручную. */
    val themeMode: String = "launcher",
    /** Очистка кэша: статьи старше стольких дней (0 — не чистить). */
    val cleanupDays: Int = 30,
    /** Читалка: автоматически тянуть полный текст статьи с сайта при открытии (по умолчанию выкл). */
    val autoloadFullText: Boolean = false,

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
)

/** Сколько знаков израсходовано за день (5.6) — хранится в DataStore рядом с настройками. */
data class TranslationUsage(
    val day: Int = 0,
    val chars: Int = 0,
    val requests: Int = 0,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "minisnews_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val REFRESH_INTERVAL = intPreferencesKey("refresh_interval_minutes")
        val WIFI_ONLY = booleanPreferencesKey("refresh_wifi_only")
        val REFRESH_ON_OPEN = booleanPreferencesKey("refresh_on_open")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val CLEANUP_DAYS = intPreferencesKey("cleanup_days")
        val AUTOLOAD_FULL_TEXT = booleanPreferencesKey("autoload_full_text")

        // ИИ и перевод (этап 4)
        val AI_PROVIDER = stringPreferencesKey("ai_provider")
        val AI_BASE_URL = stringPreferencesKey("ai_base_url")
        val AI_MODEL = stringPreferencesKey("ai_model")
        val AI_API_KEY = stringPreferencesKey("ai_api_key")
        val TRANSLATE_LANG = stringPreferencesKey("translate_lang")
        val TRANSLATE_LIMIT_CHARS = intPreferencesKey("translate_limit_chars")
        val TRANSLATE_WHEN = stringPreferencesKey("translate_when")
        val TRANSLATE_SCOPE = stringPreferencesKey("translate_scope")
        val CLEAN_ARTICLES = booleanPreferencesKey("clean_articles")
        val TRANSLATE_TITLES = booleanPreferencesKey("translate_titles")

        // Счётчик расхода символов за день и отчёт последнего прохода
        val USAGE_DAY = intPreferencesKey("translation_usage_day")
        val USAGE_CHARS = intPreferencesKey("translation_usage_chars")
        val USAGE_REQUESTS = intPreferencesKey("translation_usage_requests")
        val LAST_REPORT = stringPreferencesKey("translation_last_report")

        // Кэш темы лончера (контракт темы, п. 5): строка палитры, время записи, маска ночи.
        val LAUNCHER_THEME = stringPreferencesKey("launcher_theme")
        val LAUNCHER_THEME_AT = longPreferencesKey("launcher_theme_at")
        val LAUNCHER_THEME_NIGHT = intPreferencesKey("launcher_theme_night")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            refreshIntervalMinutes = p[Keys.REFRESH_INTERVAL] ?: -1,
            wifiOnly = p[Keys.WIFI_ONLY] ?: false,
            refreshOnOpen = p[Keys.REFRESH_ON_OPEN] ?: true,
            themeMode = p[Keys.THEME_MODE] ?: "launcher",
            cleanupDays = p[Keys.CLEANUP_DAYS] ?: 30,
            autoloadFullText = p[Keys.AUTOLOAD_FULL_TEXT] ?: false,
            aiProvider = p[Keys.AI_PROVIDER] ?: "openai",
            aiBaseUrl = p[Keys.AI_BASE_URL] ?: "",
            aiModel = p[Keys.AI_MODEL] ?: "",
            aiApiKey = p[Keys.AI_API_KEY] ?: "",
            translateLang = p[Keys.TRANSLATE_LANG] ?: "system",
            translateLimitChars = p[Keys.TRANSLATE_LIMIT_CHARS] ?: 0,
            translateWhen = p[Keys.TRANSLATE_WHEN] ?: "button",
            translateScope = p[Keys.TRANSLATE_SCOPE] ?: "foreign",
            cleanArticles = p[Keys.CLEAN_ARTICLES] ?: true,
            translateTitles = p[Keys.TRANSLATE_TITLES] ?: true,
        )
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setRefreshInterval(minutes: Int) {
        context.dataStore.edit { it[Keys.REFRESH_INTERVAL] = minutes }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setRefreshOnOpen(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REFRESH_ON_OPEN] = enabled }
    }

    suspend fun setThemeMode(mode: String) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode }
    }

    suspend fun setCleanupDays(days: Int) {
        context.dataStore.edit { it[Keys.CLEANUP_DAYS] = days }
    }

    suspend fun setAutoloadFullText(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTOLOAD_FULL_TEXT] = enabled }
    }

    // --- ИИ и перевод (5.6) ---

    suspend fun setAiProvider(id: String) = context.dataStore.edit { it[Keys.AI_PROVIDER] = id }

    suspend fun setAiBaseUrl(url: String) = context.dataStore.edit { it[Keys.AI_BASE_URL] = url.trim() }

    suspend fun setAiModel(model: String) = context.dataStore.edit { it[Keys.AI_MODEL] = model.trim() }

    suspend fun setAiApiKey(key: String) = context.dataStore.edit { it[Keys.AI_API_KEY] = key.trim() }

    suspend fun setTranslateLang(lang: String) = context.dataStore.edit { it[Keys.TRANSLATE_LANG] = lang }

    suspend fun setTranslateLimitChars(chars: Int) =
        context.dataStore.edit { it[Keys.TRANSLATE_LIMIT_CHARS] = chars.coerceAtLeast(0) }

    suspend fun setTranslateWhen(mode: String) = context.dataStore.edit { it[Keys.TRANSLATE_WHEN] = mode }

    suspend fun setTranslateScope(scope: String) = context.dataStore.edit { it[Keys.TRANSLATE_SCOPE] = scope }

    suspend fun setCleanArticles(enabled: Boolean) =
        context.dataStore.edit { it[Keys.CLEAN_ARTICLES] = enabled }

    suspend fun setTranslateTitles(enabled: Boolean) =
        context.dataStore.edit { it[Keys.TRANSLATE_TITLES] = enabled }

    /** Расход символов за день; при смене дня счётчик обнуляется на чтении. */
    suspend fun translationUsage(day: Int): TranslationUsage =
        context.dataStore.data.map { p ->
            val stored = p[Keys.USAGE_DAY] ?: 0
            if (stored != day) TranslationUsage(day = day) else TranslationUsage(
                day = stored,
                chars = p[Keys.USAGE_CHARS] ?: 0,
                requests = p[Keys.USAGE_REQUESTS] ?: 0,
            )
        }.first()

    /** Списать израсходованные символы; смена дня — сброс счётчика. */
    suspend fun addTranslationUsage(chars: Int, requests: Int, day: Int): TranslationUsage {
        var result = TranslationUsage(day = day)
        context.dataStore.edit { p ->
            val stored = p[Keys.USAGE_DAY] ?: 0
            val base = if (stored != day) TranslationUsage(day = day) else TranslationUsage(
                day = stored,
                chars = p[Keys.USAGE_CHARS] ?: 0,
                requests = p[Keys.USAGE_REQUESTS] ?: 0,
            )
            result = TranslationUsage(
                day = day,
                chars = base.chars + chars.coerceAtLeast(0),
                requests = base.requests + requests.coerceAtLeast(0),
            )
            p[Keys.USAGE_DAY] = day
            p[Keys.USAGE_CHARS] = result.chars
            p[Keys.USAGE_REQUESTS] = result.requests
        }
        return result
    }

    /** Отчёт последнего прохода перевода/очистки (5.6). */
    suspend fun lastTranslationReport(): String? =
        context.dataStore.data.map { it[Keys.LAST_REPORT] }.first()

    suspend fun setLastTranslationReport(text: String?) {
        context.dataStore.edit { p ->
            if (text.isNullOrBlank()) p.remove(Keys.LAST_REPORT) else p[Keys.LAST_REPORT] = text
        }
    }

    // --- кэш темы лончера ---

    suspend fun launcherTheme(): String? = context.dataStore.data.map { it[Keys.LAUNCHER_THEME] }.first()

    suspend fun launcherThemeAt(): Long = context.dataStore.data.map { it[Keys.LAUNCHER_THEME_AT] ?: 0L }.first()

    suspend fun launcherThemeNight(): Int = context.dataStore.data.map { it[Keys.LAUNCHER_THEME_NIGHT] ?: -1 }.first()

    suspend fun writeLauncherTheme(value: String, at: Long, nightMask: Int) {
        context.dataStore.edit {
            it[Keys.LAUNCHER_THEME] = value
            it[Keys.LAUNCHER_THEME_AT] = at
            it[Keys.LAUNCHER_THEME_NIGHT] = nightMask
        }
    }

    /**
     * Отметка «провайдер лончера опрошен, палитры нет»: значение палитры не пишем,
     * но время проверки и маска ночи обновляются — чтобы не опрашивать провайдер на каждый
     * пересчёт темы, когда лончера нет.
     */
    suspend fun markLauncherThemeChecked(at: Long, nightMask: Int) {
        context.dataStore.edit {
            it[Keys.LAUNCHER_THEME_AT] = at
            it[Keys.LAUNCHER_THEME_NIGHT] = nightMask
        }
    }

    /** Сброс кэша (пришёл notifyChange от лончера). */
    suspend fun clearLauncherTheme() {
        context.dataStore.edit {
            it.remove(Keys.LAUNCHER_THEME)
            it[Keys.LAUNCHER_THEME_AT] = 0L
            it.remove(Keys.LAUNCHER_THEME_NIGHT)
        }
    }
}
