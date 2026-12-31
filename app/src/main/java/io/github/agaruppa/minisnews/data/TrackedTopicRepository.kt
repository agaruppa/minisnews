package io.github.agaruppa.minisnews.data

import androidx.room.withTransaction
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.data.db.ArticleBodyEntity
import io.github.agaruppa.minisnews.data.db.ArticleEntity
import io.github.agaruppa.minisnews.data.db.ArticleFtsEntity
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.TrackedTopicEntity
import io.github.agaruppa.minisnews.parse.ArticleBlocks
import io.github.agaruppa.minisnews.parse.Text
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.ZoneId
import java.util.UUID

/**
 * Доменная модель отслеживаемого сюжета (пакет `data`, не `data.db`):
 * экраны `ui` работают только с ней, не нарушая замороженный список `ui -> data.db`.
 */
data class TrackedTopic(
    val id: Long,
    val feedId: Long,
    val title: String,
    val query: String,
    val queryEn: String?,
    val chronicleArticleId: Long?,
    val chronicleSummary: String,
    val chronicleEntriesJson: String,
    val status: String,
    val createdAt: Long,
    val expiresAt: Long?,
    val checkIntervalHours: Int,
    val lastCheckedAt: Long?,
    val lastNewAt: Long?,
    val lastNote: String?,
) {
    val isActive: Boolean get() = status == TrackedTopicEntity.STATUS_ACTIVE
}

/** Цель перехода по пуш-уведомлению отслеживаемых сюжетов. */
sealed interface TrackingNavTarget {
    data object Folder : TrackingNavTarget
    data class Topic(val feedId: Long) : TrackingNavTarget
}

/**
 * Хранилище отслеживаемых новостных сюжетов и их живых «Хроник».
 * Каждая тема привязана к изолированному виртуальному каналу `minis-topic://<uuid>`.
 */
class TrackedTopicRepository(private val db: AppDatabase) {

    private val feedDao = db.feedDao()
    private val articleDao = db.articleDao()
    private val topicDao = db.trackedTopicDao()

    val topics: Flow<List<TrackedTopic>> = topicDao.observeAll().map { list -> list.map { it.toDomain() } }

    val trackedUnreadTotal: Flow<Int> = articleDao.observeTrackedUnreadTotal()

    suspend fun all(): List<TrackedTopic> = topicDao.getAll().map { it.toDomain() }

    suspend fun active(): List<TrackedTopic> = topicDao.getActive().map { it.toDomain() }

    suspend fun countActive(): Int = topicDao.countActive()

    suspend fun byId(id: Long): TrackedTopic? = topicDao.getById(id)?.toDomain()

    suspend fun byFeedId(feedId: Long): TrackedTopic? = topicDao.getByFeedId(feedId)?.toDomain()

    suspend fun byChronicleArticleId(articleId: Long): TrackedTopic? =
        topicDao.getByChronicleArticleId(articleId)?.toDomain()

    /** Все статьи темы (включая хронику), отсортированные от свежих к старым. */
    suspend fun articlesForTopic(feedId: Long): List<ArticleEntity> = articleDao.allForFeed(feedId)

    /**
     * Создаёт виртуальный канал, запись сюжета и (если [chronicleHtml] задан)
     * стартовую закреплённую статью «Хроника: <title>» одной транзакцией.
     */
    suspend fun createTopic(
        title: String,
        query: String,
        queryEn: String?,
        checkIntervalHours: Int,
        expiresAt: Long?,
        chronicleSummary: String,
        chronicleEntriesJson: String,
        chronicleHtml: String?,
        chroniclePlain: String?,
        targetLang: String,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): TrackedTopic {
        val cleanTitle = title.trim().ifBlank { query.trim() }
        val cleanQuery = query.trim()
        val cleanQueryEn = queryEn?.trim()?.takeIf { it.isNotBlank() }
        val feedUrl = "${TrackedTopicEntity.FEED_URL_PREFIX}${UUID.randomUUID()}"

        var created: TrackedTopic? = null
        db.withTransaction {
            val feedId = feedDao.insert(
                FeedEntity(
                    url = feedUrl,
                    title = cleanTitle,
                    siteUrl = null,
                    folderId = null,
                    dailyQuota = 0,
                )
            )
            var chronicleId: Long? = null
            if (!chronicleHtml.isNullOrBlank()) {
                val chronicleTitle = chronicleTitleOf(cleanTitle)
                val ids = articleDao.insertAll(
                    listOf(
                        ArticleEntity(
                            feedId = feedId,
                            guid = TrackedTopicEntity.CHRONICLE_GUID,
                            url = null,
                            title = chronicleTitle,
                            author = "Хроника сюжета",
                            publishedAt = now,
                            publishedDay = FeedRepository.localDay(now, zone),
                            fetchedAt = now,
                            isRead = true,
                            isStarred = false,
                            summary = chronicleSummary.take(280),
                            imageUrl = null,
                            contentLoaded = true,
                            translatedTitle = chronicleTitle,
                            translatedLang = targetLang,
                        )
                    )
                )
                chronicleId = ids.firstOrNull()?.takeIf { it > 0 }
                if (chronicleId != null) {
                    val plain = chroniclePlain?.takeIf { it.isNotBlank() }
                        ?: ArticleBlocks.plainTextFromHtml(chronicleHtml, null)
                    articleDao.upsertBody(
                        ArticleBodyEntity(
                            articleId = chronicleId,
                            contentHtml = chronicleHtml,
                            contentText = plain.takeIf { it.isNotBlank() },
                        )
                    )
                    articleDao.upsertFts(
                        ArticleFtsEntity(
                            rowId = chronicleId,
                            title = chronicleTitle,
                            contentText = plain,
                        )
                    )
                }
            }

            val entity = TrackedTopicEntity(
                feedId = feedId,
                title = cleanTitle,
                query = cleanQuery,
                queryEn = cleanQueryEn,
                chronicleArticleId = chronicleId,
                chronicleSummary = chronicleSummary,
                chronicleEntriesJson = chronicleEntriesJson,
                status = TrackedTopicEntity.STATUS_ACTIVE,
                createdAt = now,
                expiresAt = expiresAt,
                checkIntervalHours = checkIntervalHours.coerceIn(6, 72),
                lastCheckedAt = null,
                lastNewAt = now,
                lastNote = null,
            )
            val topicId = topicDao.insert(entity)
            created = entity.copy(id = topicId).toDomain()
        }
        return created!!
    }

    /** Обновляет параметры сюжета и название его виртуального канала. */
    suspend fun updateTopicSettings(
        topicId: Long,
        title: String,
        query: String,
        queryEn: String?,
        checkIntervalHours: Int,
        expiresAt: Long?,
    ) {
        val current = topicDao.getById(topicId) ?: return
        val cleanTitle = title.trim().ifBlank { current.title }
        db.withTransaction {
            feedDao.setTitle(current.feedId, cleanTitle)
            topicDao.update(
                current.copy(
                    title = cleanTitle,
                    query = query.trim().ifBlank { current.query },
                    queryEn = queryEn?.trim()?.takeIf { it.isNotBlank() },
                    checkIntervalHours = checkIntervalHours.coerceIn(6, 72),
                    expiresAt = expiresAt,
                )
            )
        }
    }

    /** Поставить сюжет на паузу или возобновить отслеживание. */
    suspend fun setActive(topicId: Long, active: Boolean, note: String? = null) {
        val current = topicDao.getById(topicId) ?: return
        topicDao.update(
            current.copy(
                status = if (active) TrackedTopicEntity.STATUS_ACTIVE else TrackedTopicEntity.STATUS_PAUSED,
                lastNote = note ?: current.lastNote,
            )
        )
    }

    /** Зафиксировать результат фоновой проверки сюжета. */
    suspend fun markChecked(
        topicId: Long,
        checkedAt: Long,
        newFound: Boolean,
        note: String? = null,
        pauseReason: String? = null,
    ) {
        val current = topicDao.getById(topicId) ?: return
        topicDao.update(
            current.copy(
                status = if (pauseReason != null) TrackedTopicEntity.STATUS_PAUSED else current.status,
                lastCheckedAt = checkedAt,
                lastNewAt = if (newFound) checkedAt else current.lastNewAt,
                lastNote = pauseReason ?: note ?: current.lastNote,
            )
        )
    }

    /**
     * Сохраняет отобранную статью в канал темы. Возвращает ID новой статьи или -1L при дубликате.
     */
    suspend fun saveWinnerArticle(
        feedId: Long,
        guid: String,
        title: String,
        url: String,
        sourceName: String?,
        publishedAt: Long,
        summary: String?,
        contentHtml: String? = null,
        imageUrl: String? = null,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        var insertedId = -1L
        db.withTransaction {
            val cleanSummary = Text.clean(summary).takeIf { it.isNotBlank() }
            val ids = articleDao.insertAll(
                listOf(
                    ArticleEntity(
                        feedId = feedId,
                        guid = guid,
                        url = url,
                        title = title.trim(),
                        author = sourceName?.trim()?.takeIf { it.isNotBlank() },
                        publishedAt = publishedAt,
                        publishedDay = FeedRepository.localDay(publishedAt, zone),
                        fetchedAt = now,
                        isRead = false,
                        isStarred = false,
                        summary = cleanSummary,
                        imageUrl = imageUrl?.takeIf { it.isNotBlank() },
                        contentLoaded = FeedRepository.isLikelyFullContent(contentHtml),
                    )
                )
            )
            insertedId = ids.firstOrNull() ?: -1L
            if (insertedId > 0L) {
                val plain = if (!contentHtml.isNullOrBlank()) {
                    ArticleBlocks.plainTextFromHtml(contentHtml, url).ifBlank { cleanSummary.orEmpty() }
                } else {
                    cleanSummary.orEmpty()
                }
                if (!contentHtml.isNullOrBlank()) {
                    articleDao.upsertBody(
                        ArticleBodyEntity(
                            articleId = insertedId,
                            contentHtml = contentHtml,
                            contentText = plain.takeIf { it.isNotBlank() },
                        )
                    )
                }
                articleDao.upsertFts(
                    ArticleFtsEntity(
                        rowId = insertedId,
                        title = title.trim(),
                        contentText = plain,
                    )
                )
            }
        }
        return insertedId
    }

    /**
     * Создаёт или обновляет закреплённую «Хронику сюжета» (summary + entries JSON + HTML тела).
     */
    suspend fun saveChronicle(
        topicId: Long,
        summary: String,
        entriesJson: String,
        html: String,
        plainText: String,
        targetLang: String,
        markUnread: Boolean,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        val current = topicDao.getById(topicId) ?: return
        val chronicleTitle = chronicleTitleOf(current.title)
        db.withTransaction {
            var chronicleId = current.chronicleArticleId
            if (chronicleId != null && articleDao.getById(chronicleId) != null) {
                articleDao.updateChronicle(
                    id = chronicleId,
                    title = chronicleTitle,
                    summary = summary.take(280),
                    publishedAt = now,
                    publishedDay = FeedRepository.localDay(now, zone),
                    markUnread = markUnread,
                    lang = targetLang,
                )
            } else {
                val ids = articleDao.insertAll(
                    listOf(
                        ArticleEntity(
                            feedId = current.feedId,
                            guid = TrackedTopicEntity.CHRONICLE_GUID,
                            url = null,
                            title = chronicleTitle,
                            author = "Хроника сюжета",
                            publishedAt = now,
                            publishedDay = FeedRepository.localDay(now, zone),
                            fetchedAt = now,
                            isRead = !markUnread,
                            isStarred = false,
                            summary = summary.take(280),
                            imageUrl = null,
                            contentLoaded = true,
                            translatedTitle = chronicleTitle,
                            translatedLang = targetLang,
                        )
                    )
                )
                chronicleId = ids.firstOrNull()?.takeIf { it > 0 }
            }
            if (chronicleId != null) {
                articleDao.upsertBody(
                    ArticleBodyEntity(
                        articleId = chronicleId,
                        contentHtml = html,
                        contentText = plainText.takeIf { it.isNotBlank() },
                    )
                )
                articleDao.upsertFts(
                    ArticleFtsEntity(
                        rowId = chronicleId,
                        title = chronicleTitle,
                        contentText = plainText,
                    )
                )
            }
            topicDao.update(
                current.copy(
                    chronicleArticleId = chronicleId,
                    chronicleSummary = summary,
                    chronicleEntriesJson = entriesJson,
                )
            )
        }
    }

    /** Удалить отслеживаемый сюжет вместе с виртуальным каналом, статьями, хроникой и FTS. */
    suspend fun deleteTopic(topicId: Long) {
        val current = topicDao.getById(topicId) ?: return
        db.withTransaction {
            val articleIds = articleDao.allForFeed(current.feedId).map { it.id }
            for (chunk in articleIds.chunked(FeedRepository.SQLITE_BIND_CHUNK)) {
                articleDao.deleteBodies(chunk)
                articleDao.deleteFts(chunk)
            }
            feedDao.deleteById(current.feedId)
        }
    }

    private fun TrackedTopicEntity.toDomain() = TrackedTopic(
        id = id,
        feedId = feedId,
        title = title,
        query = query,
        queryEn = queryEn,
        chronicleArticleId = chronicleArticleId,
        chronicleSummary = chronicleSummary,
        chronicleEntriesJson = chronicleEntriesJson,
        status = status,
        createdAt = createdAt,
        expiresAt = expiresAt,
        checkIntervalHours = checkIntervalHours,
        lastCheckedAt = lastCheckedAt,
        lastNewAt = lastNewAt,
        lastNote = lastNote,
    )

    companion object {
        fun chronicleTitleOf(topicTitle: String): String = "Хроника: ${topicTitle.trim()}"
    }
}
