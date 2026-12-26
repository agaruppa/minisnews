package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.settings.Setting
import io.github.agaruppa.minisnews.data.settings.SettingKeys
import io.github.agaruppa.minisnews.data.settings.SettingsStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Разовая миграция темы 0.1.2 (`SettingsRepository.migrateThemeModeDefault`):
 * старый дефолт «launcher» (палитра лончера) переписывается на новый «dynamic» (обои),
 * отсутствующий ключ не создаётся, явный выбор пользователя не трогается, повторный
 * запуск — early return по отметке `theme_mode_migrated`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeModeMigrationTest {

    private val repo = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())

    /**
     * Сырой доступ к DataStore: [SettingsStore.read] отдаёт снимок целиком, поэтому видно,
     * есть ли ключ в prefs вообще, а не только значение по умолчанию из реестра.
     * Поле `store` приватное — в тесте достаём его один раз.
     */
    private val store: SettingsStore by lazy {
        val field = SettingsRepository::class.java.getDeclaredField("store")
        field.isAccessible = true
        field.get(repo) as SettingsStore
    }

    /** Есть ли ключ `theme_mode` в prefs (а не «какое значение вернул реестр»). */
    private fun hasThemeModeKey(): Boolean = runBlocking {
        store.read().contains(SettingKeys.string(Setting.THEME_MODE))
    }

    /** Чистое состояние перед каждым тестом: ни ключа темы, ни отметки о миграции. */
    @Before
    fun resetState() {
        val marked = runBlocking {
            repo.reset(Setting.THEME_MODE)
            repo.reset(Setting.THEME_MODE_MIGRATED)
            repo.value(Setting.THEME_MODE_MIGRATED) as Boolean
        }
        assertFalse("перед тестом ключа theme_mode нет", hasThemeModeKey())
        assertFalse("перед тестом отметки нет", marked)
    }

    /** После теста — как было: ключи не должны влиять на соседние тесты в том же JVM. */
    @After
    fun cleanUp() {
        runBlocking {
            repo.reset(Setting.THEME_MODE)
            repo.reset(Setting.THEME_MODE_MIGRATED)
        }
    }

    @Test
    fun missingKeyIsNotWrittenButMarked() = runBlocking {
        repo.migrateThemeModeDefault()

        assertFalse("ключа не было — миграция его не пишет", hasThemeModeKey())
        assertTrue("отметка о миграции поставлена", repo.value(Setting.THEME_MODE_MIGRATED) as Boolean)
        assertEquals("читается новый дефолт", "dynamic", repo.current().themeMode)
    }

    @Test
    fun legacyLauncherBecomesDynamic() = runBlocking {
        repo.put(Setting.THEME_MODE, "launcher")

        repo.migrateThemeModeDefault()

        assertEquals("старый дефолт переписан на обои", "dynamic", repo.value(Setting.THEME_MODE))
        assertEquals("и в AppSettings тоже", "dynamic", repo.current().themeMode)
        assertTrue("отметка о миграции поставлена", repo.value(Setting.THEME_MODE_MIGRATED) as Boolean)
    }

    @Test
    fun explicitChoiceIsNotTouched() = runBlocking {
        repo.put(Setting.THEME_MODE, "dark")

        repo.migrateThemeModeDefault()

        assertEquals("явный выбор пользователя не тронут", "dark", repo.value(Setting.THEME_MODE))
        assertTrue("но отметка ставится", repo.value(Setting.THEME_MODE_MIGRATED) as Boolean)
    }

    @Test
    fun secondRunReturnsEarly() = runBlocking {
        repo.put(Setting.THEME_MODE, "launcher")
        repo.migrateThemeModeDefault()
        assertEquals("dynamic", repo.value(Setting.THEME_MODE))

        // Пользователь уже после миграции сам выбрал «launcher» — второй запуск не должен
        // переписывать его снова: работает early return по отметке.
        repo.put(Setting.THEME_MODE, "launcher")
        repo.migrateThemeModeDefault()

        assertEquals("повторный запуск значение не меняет", "launcher", repo.value(Setting.THEME_MODE))
    }
}
