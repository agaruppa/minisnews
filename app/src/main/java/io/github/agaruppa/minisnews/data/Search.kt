package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.parse.FtsQuery
import java.time.Instant
import java.time.ZoneId

/**
 * Поиск с фильтрами (3.1, этап 6c): запрос + канал / папка / звёзды / период.
 *
 * Чистые данные и чистые функции без Android — проверяются обычным JVM-тестом
 * ([io.github.agaruppa.minisnews.data.SearchFilterTest]). SQL собирает [SearchSql],
 * исполняет — `FeedRepository.search(query, limit)` через `@RawQuery`.
 */
data class SearchQuery(
    /** Текст запроса; пусто — ищем только по фильтрам. */
    val text: String = "",
    /** Канал (`feeds.id`); null — все каналы. */
    val feedId: Long? = null,
    /** Папка (`folders.id`); null — все папки. */
    val folderId: Long? = null,
    /** Только звёздные статьи. */
    val starredOnly: Boolean = false,
    /** Период в днях ([SearchPeriod]); 0 — любой. */
    val periodDays: Int = SearchPeriod.ANY,
) {

    /** Причёсанный вид: текст без крайних пробелов, период — только из списка. */
    val normalized: SearchQuery
        get() = copy(text = text.trim(), periodDays = SearchPeriod.normalize(periodDays))

    /** Включён ли хоть один фильтр (не считая текста). */
    val hasFilters: Boolean
        get() = feedId != null || folderId != null || starredOnly || periodDays != SearchPeriod.ANY

    /** Сколько фильтров включено — для подписи кнопки «Фильтр (2)». */
    val filterCount: Int
        get() = listOf(feedId != null, folderId != null, starredOnly, periodDays != SearchPeriod.ANY)
            .count { it }

    /** Есть ли что искать: слова запроса или хотя бы один фильтр. */
    val searchable: Boolean
        get() = FtsQuery.build(text) != null || hasFilters

    companion object {
        /** Пустой запрос без фильтров. */
        val EMPTY = SearchQuery()
    }
}

/** Период поиска (3.1): «любой / сегодня / 7 дней / 30 дней / год». */
object SearchPeriod {
    const val ANY = 0
    const val TODAY = 1
    const val WEEK = 7
    const val MONTH = 30
    const val YEAR = 365

    /** Варианты для UI: значение (дни) — подпись. */
    val options: List<Pair<Int, String>> = listOf(
        ANY to "Любой",
        TODAY to "Сегодня",
        WEEK to "7 дней",
        MONTH to "30 дней",
        YEAR to "Год",
    )

    /** Подпись периода; незнакомое значение — «Любой». */
    fun label(days: Int): String = options.firstOrNull { it.first == days }?.second ?: "Любой"

    /** Незнакомое значение (старый бэкап, чужая правка) — «любой». */
    fun normalize(days: Int): Int = if (options.any { it.first == days }) days else ANY
}

/** Подпись активных фильтров для экрана поиска (чистая функция, проверяется тестом). */
object SearchFilterSummary {

    /**
     * Строка «Канал: 3DNews · Только звёзды · Период: 7 дней». Пустая строка — фильтров нет.
     * Имя канала/папки передаёт UI (он знает списки); null — фильтр выбран, но имени нет
     * (канал или папка удалены) — пишем «выбранный».
     */
    fun describe(query: SearchQuery, feedName: String? = null, folderName: String? = null): String {
        val q = query.normalized
        val parts = ArrayList<String>()
        q.feedId?.let { parts += "Канал: " + (feedName?.takeIf { it.isNotBlank() } ?: "выбранный") }
        q.folderId?.let { parts += "Папка: " + (folderName?.takeIf { it.isNotBlank() } ?: "выбранная") }
        if (q.starredOnly) parts += "Только звёзды"
        if (q.periodDays != SearchPeriod.ANY) parts += "Период: " + SearchPeriod.label(q.periodDays)
        return parts.joinToString(" · ")
    }
}

/** Готовый SQL поиска с аргументами по порядку `?`. */
data class SearchStatement(val sql: String, val args: List<Any>)

/**
 * Сборка SQL поиска (3.1, этап 6c): FTS4 `unicode61` + фильтры по каналу, папке,
 * звёздам и периоду. Индексы: `idx_articles_feed_day` (feed_id, published_day, published_at)
 * закрывает фильтр по каналу и сортировку по дате, `idx_feeds_folder` — папку,
 * `idx_articles_starred` — звёзды; новых индексов схема не требует.
 */
object SearchSql {

    /** Проекция под [io.github.agaruppa.minisnews.data.db.ArticleCard] — как в `cardsByIds`. */
    const val COLUMNS: String =
        "a.id AS id, a.feed_id AS feedId, f.title AS feedTitle, f.url AS feedUrl, " +
            "f.folder_id AS folderId, a.title AS title, a.author AS author, a.url AS url, " +
            "a.published_at AS publishedAt, a.published_day AS publishedDay, " +
            "a.is_read AS isRead, a.is_starred AS isStarred, a.summary AS summary, " +
            "a.image_url AS imageUrl, a.translated_title AS translatedTitle, " +
            "a.translated_lang AS translatedLang"

    /** Жёсткий потолок выдачи (3.1: без Paging, но с LIMIT). */
    const val MAX_LIMIT = 500

    private const val DAY_MS = 24L * 60L * 60L * 1000L

    /**
     * SQL для запроса. null — искать нечего (пустой текст и ни одного фильтра).
     * Слова запроса уходят в FTS как есть (через [FtsQuery.build]) и в SQL не попадают
     * ничем, кроме `?` — инъекция невозможна.
     */
    fun build(
        query: SearchQuery,
        now: Long,
        limit: Int = 200,
        zone: ZoneId = ZoneId.systemDefault(),
    ): SearchStatement? {
        val q = query.normalized
        val match = FtsQuery.build(q.text)
        if (match == null && !q.hasFilters) return null

        val where = ArrayList<String>()
        val args = ArrayList<Any>()
        if (match != null) {
            where += "a.id IN (SELECT rowid FROM articles_fts WHERE articles_fts MATCH ?)"
            args += match
        }
        q.feedId?.let { where += "a.feed_id = ?"; args += it }
        q.folderId?.let { where += "f.folder_id = ?"; args += it }
        if (q.starredOnly) where += "a.is_starred = 1"
        val since = sinceMillis(q.periodDays, now, zone)
        if (since > 0L) {
            where += "a.published_at >= ?"
            args += since
        }
        args += limit.coerceIn(1, MAX_LIMIT)

        val sql = buildString {
            append("SELECT ").append(COLUMNS)
            append(" FROM articles a JOIN feeds f ON f.id = a.feed_id")
            if (where.isNotEmpty()) append(" WHERE ").append(where.joinToString(" AND "))
            append(" ORDER BY a.published_at DESC, a.id DESC LIMIT ?")
        }
        return SearchStatement(sql, args)
    }

    /**
     * Нижняя граница даты публикации, мс; 0 — без ограничения.
     * «Сегодня» — с начала текущих суток в поясе [zone], остальные периоды — ровно N суток назад.
     */
    fun sinceMillis(periodDays: Int, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val days = SearchPeriod.normalize(periodDays)
        if (days == SearchPeriod.ANY) return 0L
        if (days == SearchPeriod.TODAY) {
            return Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                .atStartOfDay(zone).toInstant().toEpochMilli()
        }
        return now - days.toLong() * DAY_MS
    }
}
