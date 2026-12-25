package io.github.agaruppa.minisnews.parse

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Толерантный разбор дат лент (4.1): RFC 822/1123 (RSS 2.0, RDF) и ISO 8601 (Atom).
 *
 * Живые ленты присылают «Tue, 25 Dec 2026 10:00:00 +0300», «25 Dec 2026 10:00 GMT»,
 * «2026-12-25T10:00:00Z», «2026-12-25T10:00:00.123+03:00», «2026-12-25»,
 * «Tue, 25 Dec 26 10:00:00 EST», «2026-12-25 10:00:00» и «… (UTC)» в хвосте.
 * Не разобрали — null (статья всё равно сохраняется, дата берётся как «сейчас»).
 */
object DateParser {

    private val ISO_PREFIX = Regex("""^\d{4}-\d{2}-\d{2}""")
    private val ISO_DATETIME = Regex(
        """^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})(?::(\d{2}))?(?:[.,](\d+))?\s*(Z|z|[+-]\d{2}:?\d{2})?$"""
    )
    private val ISO_DATE = Regex("""^(\d{4})-(\d{2})-(\d{2})$""")

    private val MONTHS = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )

    private val ZONES = mapOf(
        // значения — смещения в минутах от UTC
        "gmt" to 0, "ut" to 0, "utc" to 0, "z" to 0,
        "est" to -300, "edt" to -240, "cst" to -360, "cdt" to -300,
        "mst" to -420, "mdt" to -360, "pst" to -480, "pdt" to -420,
        "cet" to 60, "cest" to 120, "msk" to 180, "eet" to 120, "wet" to 0, "bst" to 60,
        "ist" to 330, "jst" to 540,
    )

    /** epoch-миллисекунды или null. */
    fun parse(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val s = clean(raw)
        if (s.isEmpty()) return null
        return parseIso(s) ?: parseRfc822(s)
    }

    /** Убирает комментарии в скобках, лишние пробелы, мусор по краям. */
    private fun clean(raw: String): String {
        var s = raw.trim()
        s = s.replace(Regex("""\([^)]*\)"""), " ")
        s = s.replace('\u00A0', ' ').replace('\u200B', ' ')
        s = s.replace(Regex("""\s+"""), " ").trim()
        // иногда дату заворачивают в кавычки или приписывают «Published:»
        s = s.trim('"', '\'', '.', ',', ' ')
        s = s.substringAfterLast(": ", s)
        return s.trim()
    }

    private fun parseIso(s: String): Long? {
        ISO_DATE.matchEntire(s)?.let { m ->
            return runCatching {
                LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
                    .atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
            }.getOrNull()
        }
        if (!ISO_PREFIX.containsMatchIn(s)) return null
        val m = ISO_DATETIME.matchEntire(s) ?: return null
        val g = m.groupValues
        return runCatching {
            val date = LocalDate.of(g[1].toInt(), g[2].toInt(), g[3].toInt())
            val time = LocalDateTime.of(
                date,
                java.time.LocalTime.of(
                    g[4].toInt(),
                    g[5].toInt(),
                    if (g[6].isEmpty()) 0 else g[6].toInt(),
                    if (g[7].isEmpty()) 0 else g[7].take(9).padEnd(9, '0').toInt(),
                ),
            )
            val offset = offsetOf(g[8])
            OffsetDateTime.of(time, offset).toInstant().toEpochMilli()
        }.getOrNull()
    }

    private fun offsetOf(tz: String): ZoneOffset {
        if (tz.isEmpty() || tz.equals("z", true)) return ZoneOffset.UTC
        val sign = if (tz.startsWith("-")) -1 else 1
        val digits = tz.drop(1).replace(":", "")
        val hours = digits.take(2).toIntOrNull() ?: 0
        val minutes = digits.drop(2).take(2).toIntOrNull() ?: 0
        return ZoneOffset.ofHoursMinutes(sign * hours, sign * minutes)
    }

    private fun parseRfc822(s: String): Long? {
        // «Tue, 25 Dec 2026 10:00:00 +0300»
        var t = s
        val comma = t.indexOf(',')
        if (comma in 0..12) t = t.substring(comma + 1).trim()
        val parts = t.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        if (parts.size < 3) return null
        // Бывает «25 Dec 2026», бывает «Dec 25 2026» (американский порядок).
        val day: Int
        val month: Int
        val yearIdx: Int
        val m0 = MONTHS[parts[0].take(3).lowercase()]
        if (m0 != null) {
            month = m0
            day = parts.getOrNull(1)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: return null
            yearIdx = 2
        } else {
            day = parts[0].takeWhile { it.isDigit() }.toIntOrNull() ?: return null
            month = MONTHS[parts.getOrNull(1)?.take(3)?.lowercase() ?: return null] ?: return null
            yearIdx = 2
        }
        val yearRaw = parts.getOrNull(yearIdx)?.takeWhile { it.isDigit() } ?: return null
        val year = when (yearRaw.length) {
            4 -> yearRaw.toInt()
            3 -> 1900 + yearRaw.toInt()
            2 -> {
                val y = yearRaw.toInt()
                if (y < 50) 2000 + y else 1900 + y
            }
            else -> return null
        }
        var hour = 0
        var minute = 0
        var second = 0
        var offset: ZoneOffset = ZoneOffset.UTC
        for (p in parts.drop(yearIdx + 1)) {
            val tm = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""").matchEntire(p)
            if (tm != null) {
                hour = tm.groupValues[1].toInt()
                minute = tm.groupValues[2].toInt()
                second = if (tm.groupValues[3].isEmpty()) 0 else tm.groupValues[3].toInt()
                continue
            }
            val numericTz = Regex("""^([+-])(\d{2}):?(\d{2})$""").matchEntire(p)
            if (numericTz != null) {
                val sign = if (numericTz.groupValues[1] == "-") -1 else 1
                offset = ZoneOffset.ofHoursMinutes(
                    sign * numericTz.groupValues[2].toInt(),
                    sign * numericTz.groupValues[3].toInt(),
                )
                continue
            }
            val z = ZONES[p.lowercase().trimEnd('.')]
            if (z != null) {
                offset = ZoneOffset.ofHoursMinutes(z / 60, z % 60)
            }
        }
        return runCatching {
            ZonedDateTime.of(
                LocalDateTime.of(year, month, day, hour, minute, second), offset
            ).toInstant().toEpochMilli()
        }.getOrNull()
    }
}
