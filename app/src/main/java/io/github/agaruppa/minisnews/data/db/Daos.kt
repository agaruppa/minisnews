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

    @Query("SELECT * FROM folders ORDER BY position, name")
    suspend fun getAll(): List<FolderEntity>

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

    /**
     * Итог успешной загрузки: мета канала, метки 304 и снятие ошибки.
     * etag/last_modified не затираются, если сервер их не прислал (COALESCE).
     */
    @Query(
        """
        UPDATE feeds SET
            title = COALESCE(:title, title),
            site_url = COALESCE(:siteUrl, site_url),
            last_fetched_at = :fetchedAt,
            etag = COALESCE(:etag, etag),
            last_modified = COALESCE(:lastModified, last_modified),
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

    @Query("UPDATE feeds SET folder_id = :folderId WHERE id = :id")
    suspend fun setFolder(id: Long, folderId: Long?)

    @Query("UPDATE feeds SET title = :title WHERE id = :id")
    suspend fun setTitle(id: Long, title: String)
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

    // --- журнал (3.1) ---

    /**
     * Журнал: лёгкая проекция без article_bodies, фильтры «все / непрочитанные / звёзды»,
     * канал или папка, жёсткий LIMIT с подгрузкой старых.
     */
    @Query(
        """
        SELECT a.id AS id, a.feed_id AS feedId, f.title AS feedTitle, f.url AS feedUrl,
               f.folder_id AS folderId, a.title AS title, a.author AS author, a.url AS url,
               a.published_at AS publishedAt, a.published_day AS publishedDay,
               a.is_read AS isRead, a.is_starred AS isStarred, a.summary AS summary,
               a.image_url AS imageUrl
        FROM articles a JOIN feeds f ON f.id = a.feed_id
        WHERE (:unreadOnly = 0 OR a.is_read = 0)
          AND (:starredOnly = 0 OR a.is_starred = 1)
          AND (:feedId IS NULL OR a.feed_id = :feedId)
          AND (:folderId IS NULL OR f.folder_id = :folderId)
        ORDER BY a.published_at DESC, a.id DESC
        LIMIT :limit
        """
    )
    fun observeJournal(
        unreadOnly: Boolean,
        starredOnly: Boolean,
        feedId: Long?,
        folderId: Long?,
        limit: Int,
    ): Flow<List<ArticleCard>>

    /** Непрочитанные по каналам (счётчики в списке подписок и в панели). */
    @Query("SELECT feed_id AS feedId, COUNT(*) AS unread FROM articles WHERE is_read = 0 GROUP BY feed_id")
    fun observeUnreadByFeed(): Flow<List<FeedUnread>>

    @Query("SELECT COUNT(*) FROM articles WHERE is_read = 0")
    fun observeUnreadTotal(): Flow<Int>

    /** «Прочитать всё» в текущем фильтре. */
    @Query(
        """
        UPDATE articles SET is_read = 1, read_at = :at
        WHERE is_read = 0
          AND (:feedId IS NULL OR feed_id = :feedId)
          AND (:folderId IS NULL OR feed_id IN (SELECT id FROM feeds WHERE folder_id = :folderId))
          AND (:starredOnly = 0 OR is_starred = 1)
        """
    )
    suspend fun markAllRead(at: Long, feedId: Long?, folderId: Long?, starredOnly: Boolean): Int

    /** Удаление старых статей (очистка кэша): звёзды и, по настройке, непрочитанные не трогаем. */
    @Query(
        """
        DELETE FROM articles
        WHERE published_at < :cutoff
          AND is_starred = 0
          AND (:keepUnread = 0 OR is_read = 1)
        """
    )
    suspend fun deleteOlderThan(cutoff: Long, keepUnread: Boolean): Int

    // --- поиск (FTS4 unicode61) ---

    @Query("SELECT rowid FROM articles_fts WHERE articles_fts MATCH :match LIMIT :limit")
    suspend fun searchRowIds(match: String, limit: Int): List<Long>

    @Query(
        """
        SELECT a.id AS id, a.feed_id AS feedId, f.title AS feedTitle, f.url AS feedUrl,
               f.folder_id AS folderId, a.title AS title, a.author AS author, a.url AS url,
               a.published_at AS publishedAt, a.published_day AS publishedDay,
               a.is_read AS isRead, a.is_starred AS isStarred, a.summary AS summary,
               a.image_url AS imageUrl
        FROM articles a JOIN feeds f ON f.id = a.feed_id
        WHERE a.id IN (:ids)
        ORDER BY a.published_at DESC, a.id DESC
        """
    )
    suspend fun cardsByIds(ids: List<Long>): List<ArticleCard>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFts(row: ArticleFtsEntity)

    @Query("DELETE FROM articles_fts WHERE rowid IN (:ids)")
    suspend fun deleteFts(ids: List<Long>)

    @Query("SELECT rowid FROM articles_fts WHERE rowid NOT IN (SELECT id FROM articles)")
    suspend fun orphanFtsIds(): List<Long>

    // --- суточная квота канала (4.2) ---

    @Query("SELECT COUNT(*) FROM articles WHERE feed_id = :feedId AND published_day = :day")
    suspend fun countForFeedDay(feedId: Long, day: Int): Int

    /** Сколько статей канала за день выходит за квоту (показ, а не загрузка). */
    @Query(
        """
        SELECT COUNT(*) FROM articles
        WHERE feed_id = :feedId AND published_day = :day
          AND id NOT IN (
              SELECT id FROM articles
              WHERE feed_id = :feedId AND published_day = :day
              ORDER BY published_at DESC LIMIT :quota
          )
        """
    )
    suspend fun countOverQuota(feedId: Long, day: Int, quota: Int): Int
}

/** Служебные запросы схемы (используются в тестах и обслуживании). */
@Dao
interface MetaDao {
    @Query("SELECT sqlite_version()")
    suspend fun sqliteVersion(): String
}
