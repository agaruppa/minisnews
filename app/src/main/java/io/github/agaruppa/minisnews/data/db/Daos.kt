package io.github.agaruppa.minisnews.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY position, name")
    fun observeAll(): Flow<List<FolderEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(folder: FolderEntity): Long

    @Update
    suspend fun update(folder: FolderEntity)

    @Delete
    suspend fun delete(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM folders")
    suspend fun count(): Int
}

@Dao
interface FeedDao {
    @Query("SELECT * FROM feeds ORDER BY position, title")
    fun observeAll(): Flow<List<FeedEntity>>

    @Query("SELECT * FROM feeds ORDER BY position, title")
    suspend fun getAll(): List<FeedEntity>

    @Query("SELECT * FROM feeds WHERE id = :id")
    suspend fun getById(id: Long): FeedEntity?

    @Query("SELECT id FROM feeds WHERE url = :url")
    suspend fun idByUrl(url: String): Long?

    @Query("SELECT COUNT(*) FROM feeds")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(feed: FeedEntity): Long

    @Update
    suspend fun update(feed: FeedEntity)

    @Query("DELETE FROM feeds WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** Итог успешной загрузки: мета канала, метки 304 и снятие ошибки. */
    @Query(
        """
        UPDATE feeds SET
            title = COALESCE(:title, title),
            site_url = COALESCE(:siteUrl, site_url),
            last_fetched_at = :fetchedAt,
            etag = :etag,
            last_modified = :lastModified,
            error = NULL,
            error_at = NULL
        WHERE id = :id
        """
    )
    suspend fun markFetched(
        id: Long,
        title: String?,
        siteUrl: String?,
        fetchedAt: Long,
        etag: String?,
        lastModified: String?,
    )

    /** Итог неудачной загрузки: время обновления не двигаем, ошибку пишем. */
    @Query("UPDATE feeds SET error = :error, error_at = :errorAt WHERE id = :id")
    suspend fun markError(id: Long, error: String, errorAt: Long)

    @Query("UPDATE feeds SET daily_quota = :quota WHERE id = :id")
    suspend fun setDailyQuota(id: Long, quota: Int)
}

@Dao
interface ArticleDao {
    /** Вставка пакета с дедупликацией по (feed_id, guid); дубликаты молча пропускаются. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(articles: List<ArticleEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBody(body: ArticleBodyEntity)

    @Query("SELECT * FROM article_bodies WHERE article_id = :articleId")
    suspend fun body(articleId: Long): ArticleBodyEntity?

    @Query("SELECT * FROM articles WHERE feed_id = :feedId ORDER BY published_at DESC")
    suspend fun allForFeed(feedId: Long): List<ArticleEntity>

    @Query("SELECT COUNT(*) FROM articles WHERE feed_id = :feedId")
    suspend fun countForFeed(feedId: Long): Int

    @Query("SELECT COUNT(*) FROM articles")
    suspend fun countAll(): Int

    /** Лента: только свежие, с жёстким LIMIT (4.2), без чтения article_bodies. */
    @Query("SELECT * FROM articles ORDER BY published_at DESC LIMIT :limit")
    fun observeLatest(limit: Int): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE id = :id")
    suspend fun getById(id: Long): ArticleEntity?

    @Query("UPDATE articles SET is_read = :read, read_at = :readAt WHERE id = :id")
    suspend fun setRead(id: Long, read: Boolean, readAt: Long?)

    @Query("UPDATE articles SET is_starred = :starred WHERE id = :id")
    suspend fun setStarred(id: Long, starred: Boolean)

    @Query("DELETE FROM articles WHERE feed_id = :feedId")
    suspend fun deleteForFeed(feedId: Long)
}

/** Служебные запросы схемы (используются в тестах и обслуживании). */
@Dao
interface MetaDao {
    @Query("SELECT sqlite_version()")
    suspend fun sqliteVersion(): String
}
