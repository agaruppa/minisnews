package io.github.agaruppa.minisnews.data

import androidx.room.withTransaction
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.data.db.ArticleBodyEntity
import io.github.agaruppa.minisnews.data.db.ArticleEntity
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.ZoneId

/**
 * Каналы и статьи: единственная точка записи в БД (4.1, 4.2).
 *
 * Запись ленты — одна транзакция на канал; дубликаты отсекаются уникальным индексом
 * (feed_id, guid). Лента читает лёгкую проекцию статей без `article_bodies`.
 */
class FeedRepository(private val db: AppDatabase) {

    private val feedDao = db.feedDao()
    private val articleDao = db.articleDao()

    val feeds: Flow<List<FeedEntity>> = feedDao.observeAll()

    suspend fun feedList(): List<FeedEntity> = feedDao.getAll()

    suspend fun feed(id: Long): FeedEntity? = feedDao.getById(id)

    /** Добавляет канал по адресу; если такой уже есть — возвращает его id. */
    suspend fun addFeed(url: String, title: String? = null, siteUrl: String? = null): Long {
        feedDao.idByUrl(url)?.let { return it }
        val id = feedDao.insert(FeedEntity(url = url, title = title, siteUrl = siteUrl))
        return if (id > 0) id else feedDao.idByUrl(url) ?: -1L
    }

    suspend fun updateFeed(feed: FeedEntity) = feedDao.update(feed)

    suspend fun deleteFeed(feedId: Long) = feedDao.deleteById(feedId)

    suspend fun markError(feedId: Long, message: String, at: Long = System.currentTimeMillis()) =
        feedDao.markError(feedId, message.take(500), at)

    suspend fun markNotModified(feedId: Long, etag: String?, lastModified: String?, now: Long) =
        feedDao.markFetched(feedId, null, null, now, etag, lastModified)

    /**
     * Сохраняет разобранную ленту: статьи + их тела + мета канала — одной транзакцией.
     * @return число новых статей.
     */
    suspend fun saveParsedFeed(
        feedId: Long,
        parsed: ParsedFeed,
        etag: String?,
        lastModified: String?,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Int {
        var added = 0
        db.withTransaction {
            val pairs = parsed.items.mapNotNull { item ->
                toArticle(feedId, item, now, zone)?.let { article -> article to item }
            }
            val articles = pairs.map { it.first }
            if (articles.isNotEmpty()) {
                val ids = articleDao.insertAll(articles)
                for (i in articles.indices) {
                    val newId = ids.getOrNull(i) ?: -1L
                    if (newId == -1L) continue
                    added++
                    val html = pairs[i].second.contentHtml
                    if (!html.isNullOrBlank()) {
                        articleDao.upsertBody(ArticleBodyEntity(articleId = newId, contentHtml = html))
                    }
                }
            }
            feedDao.markFetched(
                id = feedId,
                title = parsed.title?.takeIf { it.isNotBlank() },
                siteUrl = parsed.siteUrl?.takeIf { it.isNotBlank() },
                fetchedAt = now,
                etag = etag,
                lastModified = lastModified,
            )
        }
        return added
    }

    private fun toArticle(feedId: Long, item: ParsedItem, now: Long, zone: ZoneId): ArticleEntity? {
        val guid = item.guid?.takeIf { it.isNotBlank() }
            ?: item.url?.takeIf { it.isNotBlank() }
            ?: item.title?.takeIf { it.isNotBlank() }
            ?: return null
        val publishedAt = item.publishedAt ?: now
        return ArticleEntity(
            feedId = feedId,
            guid = guid,
            url = item.url,
            title = item.title,
            author = item.author,
            publishedAt = publishedAt,
            publishedDay = localDay(publishedAt, zone),
            fetchedAt = now,
            summary = item.summary,
            imageUrl = item.imageUrl,
            contentLoaded = !item.contentHtml.isNullOrBlank(),
        )
    }

    companion object {
        /** Дата вида 20261225 в локальной зоне (под квоту и журнал). */
        fun localDay(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
            val d = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
            return d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
        }
    }
}
