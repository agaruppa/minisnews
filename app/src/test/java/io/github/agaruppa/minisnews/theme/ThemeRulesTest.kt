package io.github.agaruppa.minisnews.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Правила выбора темы и палитра — чистый JVM (порт логики Minis Weather ThemeManager). */
class ThemeRulesTest {

    private fun launcher(dark: Boolean) = MinisPalette(
        preset = "midnight",
        dark = dark,
        background = 0xFF101214L,
        surface = 0xFF1A1D22L,
        surfaceVariant = 0xFF23272EL,
        primary = 0xFF7DD3B8L,
        onPrimary = 0xFF00251CL,
        cardContainer = 0xFF1D2127L,
        textColor = 0xFFE6E9E4L,
        textColorMode = "auto",
        updatedAt = 1_700_000_000_000L,
        fromLauncher = true,
    )

    @Test
    fun modeDecidesPolarity() {
        assertFalse(ThemeRules.effectiveDark(ThemeRules.MODE_LIGHT, launcher(true), systemDark = true))
        assertTrue(ThemeRules.effectiveDark(ThemeRules.MODE_DARK, launcher(false), systemDark = false))
        assertTrue(ThemeRules.effectiveDark(ThemeRules.MODE_SYSTEM, launcher(false), systemDark = true))
        assertFalse(ThemeRules.effectiveDark(ThemeRules.MODE_SYSTEM, launcher(true), systemDark = false))
    }

    @Test
    fun launcherModeFollowsLauncherPalette() {
        assertTrue(ThemeRules.effectiveDark(ThemeRules.MODE_LAUNCHER, launcher(true), systemDark = false))
        assertFalse(ThemeRules.effectiveDark(ThemeRules.MODE_LAUNCHER, launcher(false), systemDark = true))
    }

    @Test
    fun dynamicModeFollowsSystemPolarity() {
        // «Обои» (Material You): полярность — по системе, даже если лончер отдал свою палитру.
        assertFalse(ThemeRules.effectiveDark(ThemeRules.MODE_DYNAMIC, launcher(true), systemDark = false))
        assertTrue(ThemeRules.effectiveDark(ThemeRules.MODE_DYNAMIC, launcher(false), systemDark = true))
        // Фолбэк для Android 11 и ниже — своя палитра, а не лончера.
        val dark = ThemeRules.resolve(ThemeRules.MODE_DYNAMIC, launcher(false), systemDark = true)
        assertTrue(dark.dark)
        assertEquals("minis", dark.preset)
        assertFalse(dark.fromLauncher)
    }

    @Test
    fun dynamicModeIsRecognised() {
        assertTrue(ThemeRules.usesDynamicColors(ThemeRules.MODE_DYNAMIC))
        assertFalse(ThemeRules.usesDynamicColors(ThemeRules.MODE_LAUNCHER))
        assertFalse(ThemeRules.usesDynamicColors(ThemeRules.MODE_SYSTEM))
        assertTrue(ThemeRules.MODE_DYNAMIC in ThemeRules.MODES)
        assertEquals(5, ThemeRules.MODES.size)
        assertFalse(ThemeRules.resolve(ThemeRules.MODE_DYNAMIC, null, systemDark = false).dark)
    }

    @Test
    fun withoutLauncherFallsBackToSystem() {
        assertTrue(ThemeRules.effectiveDark(ThemeRules.MODE_LAUNCHER, null, systemDark = true))
        assertFalse(ThemeRules.effectiveDark(ThemeRules.MODE_LAUNCHER, null, systemDark = false))
        assertTrue(ThemeRules.resolve(ThemeRules.MODE_LAUNCHER, null, true).dark)
        assertFalse(ThemeRules.resolve(ThemeRules.MODE_LAUNCHER, null, false).dark)
        assertEquals("minis", ThemeRules.resolve(ThemeRules.MODE_LAUNCHER, null, false).preset)
    }

    @Test
    fun resolveReturnsLauncherPaletteWhenPresent() {
        val p = ThemeRules.resolve(ThemeRules.MODE_LAUNCHER, launcher(true), systemDark = false)
        assertEquals("midnight", p.preset)
        assertTrue(p.fromLauncher)
        assertTrue(p.dark)
    }

    @Test
    fun cacheFreshness() {
        val now = 1_700_000_000_000L
        assertFalse(ThemeRules.isCacheFresh(0L, now))
        assertTrue(ThemeRules.isCacheFresh(now - 1000L, now))
        assertFalse(ThemeRules.isCacheFresh(now - ThemeRules.CACHE_TTL_MS - 1L, now))
        assertFalse(ThemeRules.isCacheFresh(now + 5000L, now)) // из будущего — не верим
    }

    @Test
    fun refreshTriggers() {
        val now = 1_700_000_000_000L
        assertTrue(ThemeRules.shouldRefresh(0L, 0, 0, now))
        assertFalse(ThemeRules.shouldRefresh(now - 1000L, 1, 1, now))
        assertTrue(ThemeRules.shouldRefresh(now - 1000L, 0, 1, now)) // система ушла в ночь
        assertTrue(ThemeRules.shouldRefresh(now - ThemeRules.CACHE_TTL_MS - 1L, 1, 1, now))
    }

    @Test
    fun nightMaskFromUiMode() {
        assertEquals(1, ThemeRules.nightMask(0x20))
        assertEquals(1, ThemeRules.nightMask(0x21))
        assertEquals(0, ThemeRules.nightMask(0x10))
        assertEquals(0, ThemeRules.nightMask(0))
    }

    @Test
    fun paletteEncodeDecodeRoundTrip() {
        val p = launcher(true)
        val restored = MinisPalette.decode(p.encode())
        assertNotNull(restored)
        assertEquals(p.preset, restored!!.preset)
        assertEquals(p.dark, restored.dark)
        assertEquals(p.background, restored.background)
        assertEquals(p.cardContainer, restored.cardContainer)
        assertEquals(p.textColor, restored.textColor)
        assertEquals(p.textColorMode, restored.textColorMode)
        assertEquals(p.updatedAt, restored.updatedAt)
        assertEquals(11, p.encode().split('|').size)
    }

    @Test
    fun paletteDecodeRejectsGarbage() {
        assertNull(MinisPalette.decode(null))
        assertNull(MinisPalette.decode(""))
        assertNull(MinisPalette.decode("minis|1|#FF000000"))
        assertNull(MinisPalette.decode("minis|1|zz|zz|zz|zz|zz|zz|zz|auto|0"))
    }

    @Test
    fun hexParsing() {
        assertEquals(0xFF102030L, MinisPalette.parseHex("#FF102030"))
        assertEquals(0xFF102030L, MinisPalette.parseHex("#102030"))
        assertEquals(0xFF102030L, MinisPalette.parseHex(" #102030 "))
        assertNull(MinisPalette.parseHex(null))
        assertNull(MinisPalette.parseHex("#12345"))
        assertEquals("#FF102030", MinisPalette.hex(0xFF102030L))
    }
}
