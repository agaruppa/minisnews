package io.github.agaruppa.minisnews.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * Ключи DataStore, построенные из реестра [Setting]. Руками `…PreferencesKey("…")`
 * в проекте не заводятся — это проверяет `SettingsRegistryTest`.
 */
object SettingKeys {
    private val bools: Map<Setting, Preferences.Key<Boolean>> =
        Setting.entries.filter { it.type == SettingType.BOOL }.associateWith { booleanPreferencesKey(it.id) }

    private val ints: Map<Setting, Preferences.Key<Int>> =
        Setting.entries.filter { it.type == SettingType.INT }.associateWith { intPreferencesKey(it.id) }

    private val longs: Map<Setting, Preferences.Key<Long>> =
        Setting.entries.filter { it.type == SettingType.LONG }.associateWith { longPreferencesKey(it.id) }

    private val strings: Map<Setting, Preferences.Key<String>> =
        Setting.entries.filter { it.type == SettingType.STRING }.associateWith { stringPreferencesKey(it.id) }

    fun bool(setting: Setting): Preferences.Key<Boolean> = bools.getValue(setting)

    fun int(setting: Setting): Preferences.Key<Int> = ints.getValue(setting)

    fun long(setting: Setting): Preferences.Key<Long> = longs.getValue(setting)

    fun string(setting: Setting): Preferences.Key<String> = strings.getValue(setting)

    fun any(setting: Setting): Preferences.Key<*> = when (setting.type) {
        SettingType.BOOL -> bool(setting)
        SettingType.INT -> int(setting)
        SettingType.LONG -> long(setting)
        SettingType.STRING -> string(setting)
    }
}

/** Чтение значения настройки из снимка DataStore; нет ключа — значение по умолчанию из реестра. */
fun Preferences.bool(setting: Setting): Boolean = this[SettingKeys.bool(setting)] ?: (setting.default as Boolean)

fun Preferences.int(setting: Setting): Int = this[SettingKeys.int(setting)] ?: (setting.default as Int)

fun Preferences.long(setting: Setting): Long = this[SettingKeys.long(setting)] ?: (setting.default as Long)

fun Preferences.string(setting: Setting): String = this[SettingKeys.string(setting)] ?: (setting.default as String)

/** Значение настройки как `Any` (для тестов паритета и бэкапа). */
fun Preferences.value(setting: Setting): Any = when (setting.type) {
    SettingType.BOOL -> bool(setting)
    SettingType.INT -> int(setting)
    SettingType.LONG -> long(setting)
    SettingType.STRING -> string(setting)
}

/** Запись значения настройки; тип значения сверяется с реестром. */
@Suppress("UNCHECKED_CAST")
fun MutablePreferences.write(setting: Setting, value: Any) {
    when (setting.type) {
        SettingType.BOOL -> this[SettingKeys.bool(setting)] = value as Boolean
        SettingType.INT -> this[SettingKeys.int(setting)] = value as Int
        SettingType.LONG -> this[SettingKeys.long(setting)] = value as Long
        SettingType.STRING -> this[SettingKeys.string(setting)] = value as String
    }
}

/**
 * Типизированный доступ к DataStore Preferences поверх реестра [Setting] (П1, П3):
 * одна точка чтения/записи, никаких ручных ключей и ручных «а если нет — то…».
 */
class SettingsStore(private val dataStore: DataStore<Preferences>) {

    /** Поток снимков всех настроек (DataStore сам шлёт обновления при записи). */
    val data: Flow<Preferences> = dataStore.data

    suspend fun read(): Preferences = dataStore.data.first()

    /** Значение одной настройки (по умолчанию — из реестра). */
    suspend fun value(setting: Setting): Any = read().value(setting)

    suspend fun put(setting: Setting, value: Any) {
        dataStore.edit { it.write(setting, value) }
    }

    /** Вернуть ключ к состоянию «не задано» (значение по умолчанию из реестра). */
    suspend fun remove(setting: Setting) {
        dataStore.edit { it.remove(SettingKeys.any(setting)) }
    }

    /** Несколько ключей одной транзакцией (счётчик расхода переводов, кэш темы лончера). */
    suspend fun edit(block: (MutablePreferences) -> Unit) {
        dataStore.edit { block(it) }
    }
}
