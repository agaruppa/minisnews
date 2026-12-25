package io.github.agaruppa.minisnews.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Счётчик расхода символов за день (5.6) в DataStore: списание, накопление и сброс
 * при смене дня.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranslationUsageTest {

    private val settings = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun usageStartsAtZero() = runBlocking {
        val usage = settings.translationUsage(20260101)
        assertEquals(0, usage.chars)
        assertEquals(0, usage.requests)
        assertEquals(20260101, usage.day)
    }

    @Test
    fun usageAccumulatesWithinTheDay() = runBlocking {
        settings.addTranslationUsage(1_000, 1, 20260102)
        val usage = settings.addTranslationUsage(2_500, 2, 20260102)
        assertEquals(3_500, usage.chars)
        assertEquals(3, usage.requests)
        assertEquals(3_500, settings.translationUsage(20260102).chars)
    }

    @Test
    fun usageResetsOnDayChange() = runBlocking {
        settings.addTranslationUsage(9_000, 4, 20260103)
        val next = settings.addTranslationUsage(100, 1, 20260153)
        assertEquals("новый день — счёт с нуля", 100, next.chars)
        assertEquals(1, next.requests)
        assertEquals(20260153, next.day)
        assertEquals("для нового дня старый расход не виден", 0, settings.translationUsage(20260163).chars)
    }

    @Test
    fun negativeChargeIsIgnored() = runBlocking {
        settings.addTranslationUsage(-500, -1, 20260104)
        assertTrue(settings.translationUsage(20260104).chars == 0)
    }

    @Test
    fun lastReportRoundTrip() = runBlocking {
        settings.setLastTranslationReport("Перевод · 12:30 · готово 1")
        assertEquals("Перевод · 12:30 · готово 1", settings.lastTranslationReport())
        settings.setLastTranslationReport(null)
        assertEquals(null, settings.lastTranslationReport())
    }
}
