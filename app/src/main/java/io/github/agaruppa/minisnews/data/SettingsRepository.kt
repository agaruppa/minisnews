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
