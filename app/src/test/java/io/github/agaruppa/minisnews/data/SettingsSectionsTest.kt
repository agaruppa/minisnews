package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.data.settings.Setting
import io.github.agaruppa.minisnews.data.settings.SettingSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Группировка настроек по разделам (двухуровневый экран настроек):
 * каждый ключ пользователя попадает ровно в один раздел списка, служебные — ни в один.
 */
class SettingsSectionsTest {

    private val sections = Setting.uiSections()

    @Test
    fun uiSectionsExcludeServiceOnly() {
        assertFalse(SettingSection.SERVICE in sections)
        assertEquals(SettingSection.entries.size - 1, sections.size)
        assertEquals(sections, sections.distinct())
    }

    @Test
    fun everyUserSettingIsInExactlyOneSection() {
        val userSettings = Setting.entries.filter { it.isUserSetting }
        val grouped = sections.flatMap { Setting.section(it) }
        // Ни одного повтора: раздел у ключа один.
        assertEquals(grouped.size, grouped.distinct().size)
        // Ни одного потерянного ключа.
        assertEquals(userSettings.toSet(), grouped.toSet())
        // И каждый ключ лежит в своём разделе.
        for (s in sections) {
            for (key in Setting.section(s)) assertEquals(s, key.section)
        }
    }

    @Test
    fun serviceKeysAreNotInAnySection() {
        val serviceKeys = Setting.entries.filter { !it.isUserSetting }
        assertTrue(serviceKeys.isNotEmpty())
        for (s in sections) {
            assertTrue(
                "служебный ключ в разделе $s",
                Setting.section(s).none { !it.isUserSetting },
            )
        }
    }

    @Test
    fun everySectionHasTitle() {
        for (s in sections) assertTrue("у раздела $s нет названия", s.title.isNotBlank())
        // Раздел без ключей — это экран-действие (бэкап, «О приложении»), он всё равно в списке.
        val empty = sections.filter { Setting.section(it).isEmpty() }
        assertTrue(empty.all { it == SettingSection.BACKUP || it == SettingSection.ABOUT })
    }
}
