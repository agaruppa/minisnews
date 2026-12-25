package io.github.agaruppa.minisnews.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Дневной лимит символов и язык перевода (5.6) — чистая арифметика и эвристика языка,
 * без сети и без Android.
 */
class TranslationQuotaTest {

    @Test
    fun limitZeroMeansUnlimited() {
        assertTrue(TranslationQuota.allows(used = 10_000_000, need = 500_000, limit = 0))
        assertNull(TranslationQuota.remaining(used = 10_000, limit = 0))
    }

    @Test
    fun allowsWhenEnoughRoom() {
        assertTrue(TranslationQuota.allows(used = 1_000, need = 2_000, limit = 5_000))
        assertEquals(2_000, TranslationQuota.remaining(used = 3_000, limit = 5_000))
    }

    @Test
    fun deniesWhenLimitWouldBeExceeded() {
        assertFalse(TranslationQuota.allows(used = 4_500, need = 1_000, limit = 5_000))
        assertEquals("остаток не уходит в минус", 0, TranslationQuota.remaining(used = 9_000, limit = 5_000))
    }

    @Test
    fun exactFitIsAllowed() {
        assertTrue(TranslationQuota.allows(used = 4_000, need = 1_000, limit = 5_000))
    }

    @Test
    fun langSystemFallsBackToSystemLanguage() {
        assertEquals("ru", TranslateLangs.resolve("system", system = "ru"))
        assertEquals("en", TranslateLangs.resolve("system", system = "en"))
        assertEquals("de", TranslateLangs.resolve("de", system = "ru"))
        assertEquals("пустая настройка — язык системы", "ru", TranslateLangs.resolve("", system = "ru"))
    }

    @Test
    fun langPromptNameIsHumanReadable() {
        assertEquals("русский (ru)", TranslateLangs.promptName("ru"))
        assertEquals("английский (en)", TranslateLangs.promptName("en"))
        assertEquals("неизвестный код остаётся как есть", "xx", TranslateLangs.promptName("xx"))
    }

    @Test
    fun detectsRussianAndEnglishText() {
        assertEquals("ru", TranslateLangs.detect("Компания Apple переписала уведомления в iOS и объяснила, зачем это нужно пользователям."))
        assertEquals("en", TranslateLangs.detect("Apple rewrote notifications in iOS and explained why users need this change."))
    }

    @Test
    fun detectReturnsNullOnTooShortOrMixedText() {
        assertNull("слишком коротко", TranslateLangs.detect("Apple"))
        assertNull("числа без букв", TranslateLangs.detect("12345 67890 11121314"))
    }
}
