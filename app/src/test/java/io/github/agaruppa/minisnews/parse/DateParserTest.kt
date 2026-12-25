package io.github.agaruppa.minisnews.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class DateParserTest {

    @Test
    fun `rfc822 with numeric offset`() {
        val expected = Instant.parse("2026-12-25T07:00:00Z").toEpochMilli()
        assertEquals(expected, DateParser.parse("Tue, 25 Dec 2026 10:00:00 +0300"))
    }

    @Test
    fun `rfc822 without weekday and with gmt`() {
        val expected = Instant.parse("2026-12-25T10:00:00Z").toEpochMilli()
        assertEquals(expected, DateParser.parse("25 Dec 2026 10:00:00 GMT"))
    }

    @Test
    fun `rfc822 with parenthesised comment and two digit year`() {
        val expected = Instant.parse("2026-12-25T10:00:00Z").toEpochMilli()
        assertEquals(expected, DateParser.parse("Fri, 25 Dec 26 10:00:00 +0000 (UTC)"))
    }

    @Test
    fun `rfc822 with named zone`() {
        val expected = Instant.parse("2026-12-25T15:00:00Z").toEpochMilli()
        assertEquals(expected, DateParser.parse("Thu, 25 Dec 2026 10:00:00 EST"))
    }

    @Test
    fun `rfc822 with prefix text`() {
        val expected = Instant.parse("2026-12-25T07:00:00Z").toEpochMilli()
        assertEquals(expected, DateParser.parse("Published: Tue, 25 Dec 2026 10:00:00 +0300"))
    }

    @Test
    fun `iso 8601 utc`() {
        val expected = Instant.parse("2026-12-25T10:00:00Z").toEpochMilli()
        assertEquals(expected, DateParser.parse("2026-12-25T10:00:00Z"))
        assertEquals(expected, DateParser.parse("2026-12-25T10:00:00+00:00"))
    }

    @Test
    fun `iso 8601 with offset and millis`() {
        val expected = Instant.parse("2026-12-25T07:00:00.500Z").toEpochMilli()
        assertEquals(expected, DateParser.parse("2026-12-25T10:00:00.500+03:00"))
        assertEquals(expected, DateParser.parse("2026-12-25T10:00:00.5+0300"))
    }

    @Test
    fun `iso 8601 without seconds`() {
        assertEquals(
            Instant.parse("2026-12-25T10:00:00Z").toEpochMilli(),
            DateParser.parse("2026-12-25T10:00Z"),
        )
    }

    @Test
    fun `iso date only`() {
        assertEquals(
            Instant.parse("2026-12-25T00:00:00Z").toEpochMilli(),
            DateParser.parse("2026-12-25"),
        )
    }

    @Test
    fun `garbage returns null`() {
        assertNull(DateParser.parse(null))
        assertNull(DateParser.parse(""))
        assertNull(DateParser.parse("   "))
        assertNull(DateParser.parse("вчера"))
        assertNull(DateParser.parse("2026-13-45T99:99:99Z"))
        assertNull(DateParser.parse("Sun, 99 Foo 2026 10:00:00 GMT"))
    }
}
