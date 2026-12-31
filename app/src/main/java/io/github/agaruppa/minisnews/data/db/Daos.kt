package io.github.agaruppa.minisnews.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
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

    @Query("UPDATE folders SET position = :position WHERE id = :id")
    suspend fun setPosition(id: Long, position: Int)

    @Query("SELECT COUNT(*) FROM folders")
    suspend fun count(): Int

    /** «Удалить все подписки» (5.1): папки сносятся вместе с каналами. */
    @Query("DELETE FROM folders")
    suspend fun deleteAll()
}

@Dao
interface FeedDao {
    @Query("SELECT * FROM feeds WHERE url NOT LIKE 'minis-topic://%' ORDER BY position, title")
    fun observeAll(): Flow<List<FeedEntity>>

    @Query("SELECT * FROM feeds WHERE url NOT LIKE 'minis-topic://%' ORDER BY position, title")
    suspend fun getAll(): List<FeedEntity>

    @Query("SELECT * FROM feeds WHERE id = :id")
    suspend fun getById(id: Long): FeedEntity?

    @Query("SELECT id FROM feeds WHERE url = :url")
    suspend fun idByUrl(url: String): Long?

    @Query("SELECT COUNT(*) FROM feeds WHERE url NOT LIKE 'minis-topic://%'")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(feed: FeedEntity): Long

    @Update
    suspend fun update(feed: FeedEntity)

    @Query("DELETE FROM feeds WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** «Удалить все подписки» (5.1) — удаляет обычные подписки, не трогая отслеживаемые сюжеты. */
    @Query("DELETE FROM feeds WHERE url NOT LIKE 'minis-topic://%'")
    suspend fun deleteAll()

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

    /**
     * Порядок статей журнала (новые сверху) — только идентификаторы, для перехода
     * к соседней статье свайпом в читалке (этап 6a). Схема БД не меняется.
     */
    @Query("SELECT id FROM articles ORDER BY published_at DESC, id DESC LIMIT :limit")
    suspend fun idsByDateDesc(limit: Int): List<Long>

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
     *
     * Суточная квота канала (4.2) применяется прямо здесь, той же семантикой, что в MyNews:
     * на канал в один локальный день публикации (`published_day`) показываются N самых свежих
     * статей, всё, что старше внутри дня, скрыто; звёзды не считаются и не скрываются;
     * `daily_quota = 0` — без ограничения. Ранг считается коррелированным подзапросом
     * (COUNT более свежих в том же дне) — это тот же ROW_NUMBER() OVER (...), только без
     * оконной функции, чтобы работал индекс `feed_id, published_day, published_at`.
     * `ignoreQuota = 1` — обход квоты (отладка и тесты).
     */
    @Query(
        """
        SELECT a.id AS id, a.feed_id AS feedId, f.title AS feedTitle, f.url AS feedUrl,
               f.folder_id AS folderId, a.title AS title, a.author AS author, a.url AS url,
               a.published_at AS publishedAt, a.published_day AS publishedDay,
               a.is_read AS isRead, a.is_starred AS isStarred, a.summary AS summary,
               a.image_url AS imageUrl, a.translated_title AS translatedTitle,
               a.translated_lang AS translatedLang
        FROM articles a JOIN feeds f ON f.id = a.feed_id
        WHERE (:unreadOnly = 0 OR a.is_read = 0 OR (:hasRetained = 1 AND a.id IN (:retainedIds)))
          AND (:starredOnly = 0 OR a.is_starred = 1)
          AND (:feedId IS NULL OR a.feed_id = :feedId)
          AND (:folderId IS NULL OR f.folder_id = :folderId)
          AND (
              (:trackedOnly = 1 AND f.url LIKE 'minis-topic://%')
              OR (:trackedOnly = 0 AND (:feedId IS NOT NULL OR f.url NOT LIKE 'minis-topic://%'))
          )
          AND (
              :ignoreQuota = 1
              OR f.daily_quota <= 0
              OR a.is_starred = 1
              OR (
                  SELECT COUNT(*) FROM articles x
                  WHERE x.feed_id = a.feed_id
                    AND x.published_day = a.published_day
                    AND x.is_starred = 0
                    AND (
                        x.published_at > a.published_at
                        OR (x.published_at = a.published_at AND x.id > a.id)
                    )
              ) < f.daily_quota
          )
        ORDER BY
          CASE WHEN a.guid = 'chronicle' THEN 0 ELSE 1 END ASC,
          CASE WHEN :sort = 'oldest' THEN a.published_at END ASC,
          CASE WHEN :sort = 'feed' THEN f.title END ASC,
          CASE WHEN :sort = 'feed' THEN a.published_at END DESC,
          a.published_at DESC, a.id DESC
        LIMIT :limit
        """
    )
    fun observeJournal(
        unreadOnly: Boolean,
        starredOnly: Boolean,
        feedId: Long?,
        folderId: Long?,
        limit: Int,
        ignoreQuota: Boolean,
        sort: String,
        hasRetained: Boolean,
        retainedIds: List<Long>,
        trackedOnly: Boolean,
    ): Flow<List<ArticleCard>>

    /** Сколько статей канала приходится на день (для счётчика квоты в подписках). */
    @Query("SELECT feed_id AS feedId, COUNT(*) AS total FROM articles WHERE published_day = :day GROUP BY feed_id")
    fun observeDayCounts(day: Int): Flow<List<FeedDayCount>>

    /** Непрочитанные по каналам (счётчики в списке подписок, в панели и у отслеживаемых тем). */
    @Query("SELECT feed_id AS feedId, COUNT(*) AS unread FROM articles WHERE is_read = 0 GROUP BY feed_id")
    fun observeUnreadByFeed(): Flow<List<FeedUnread>>

    /** Непрочитанные только в обычных подписках (изолированы от «Отслеживаемых»). */
    @Query("SELECT COUNT(*) FROM articles a JOIN feeds f ON f.id = a.feed_id WHERE a.is_read = 0 AND f.url NOT LIKE 'minis-topic://%'")
    fun observeUnreadTotal(): Flow<Int>

    /** Непрочитанные только в папке «Отслеживаемые». */
    @Query("SELECT COUNT(*) FROM articles a JOIN feeds f ON f.id = a.feed_id WHERE a.is_read = 0 AND f.url LIKE 'minis-topic://%'")
    fun observeTrackedUnreadTotal(): Flow<Int>

    /** Пакетная отметка «прочитано» (для отметки при прокрутке). */
    @Query("UPDATE articles SET is_read = 1, read_at = :at WHERE id IN (:ids) AND is_read = 0")
    suspend fun markReadByIds(ids: List<Long>, at: Long): Int

    /** Пакетный возврат в «непрочитанные» (отмена «Прочитать всё»). */
    @Query("UPDATE articles SET is_read = 0, read_at = NULL WHERE id IN (:ids)")
    suspend fun markUnreadByIds(ids: List<Long>): Int

    /** Список непрочитанных ID в текущем фильтре (для Undo перед «Прочитать всё»). */
    @Query(
        """
        SELECT a.id FROM articles a JOIN feeds f ON f.id = a.feed_id
        WHERE a.is_read = 0
          AND (:feedId IS NULL OR a.feed_id = :feedId)
          AND (:folderId IS NULL OR f.folder_id = :folderId)
          AND (:starredOnly = 0 OR a.is_starred = 1)
          AND (
              (:trackedOnly = 1 AND f.url LIKE 'minis-topic://%')
              OR (:trackedOnly = 0 AND (:feedId IS NOT NULL OR f.url NOT LIKE 'minis-topic://%'))
          )
        """
    )
    suspend fun unreadIdsForScope(
        feedId: Long?,
        folderId: Long?,
        starredOnly: Boolean,
        trackedOnly: Boolean,
    ): List<Long>

    /** «Прочитать всё» в текущем фильтре. */
    @Query(
        """
        UPDATE articles SET is_read = 1, read_at = :at
        WHERE is_read = 0
          AND (:feedId IS NULL OR feed_id = :feedId)
          AND (:folderId IS NULL OR feed_id IN (SELECT id FROM feeds WHERE folder_id = :folderId))
          AND (:starredOnly = 0 OR is_starred = 1)
          AND (
              (:trackedOnly = 1 AND feed_id IN (SELECT id FROM feeds WHERE url LIKE 'minis-topic://%'))
              OR (:trackedOnly = 0 AND (:feedId IS NOT NULL OR feed_id IN (SELECT id FROM feeds WHERE url NOT LIKE 'minis-topic://%')))
          )
        """
    )
    suspend fun markAllRead(
        at: Long,
        feedId: Long?,
        folderId: Long?,
        starredOnly: Boolean,
        trackedOnly: Boolean,
    ): Int

    /** Удаление старых статей (очистка кэша): звёзды, хроники сюжетов и, по настройке, непрочитанные не трогаем. */
    @Query(
        """
        DELETE FROM articles
        WHERE published_at < :cutoff
          AND is_starred = 0
          AND guid != 'chronicle'
          AND (:keepUnread = 0 OR is_read = 1)
        """
    )
    suspend fun deleteOlderThan(cutoff: Long, keepUnread: Boolean): Int

    /** Те же статьи, но только их id — чтобы вычистить FTS и тела до удаления строк. */
    @Query(
        """
        SELECT id FROM articles
        WHERE published_at < :cutoff
          AND is_starred = 0
          AND guid != 'chronicle'
          AND (:keepUnread = 0 OR is_read = 1)
        """
    )
    suspend fun idsOlderThan(cutoff: Long, keepUnread: Boolean): List<Long>

    /** Обновление живой статьи «Хроника сюжета» при добавлении новых фактов. */
    @Query(
        """
        UPDATE articles
        SET title = :title,
            summary = :summary,
            published_at = :publishedAt,
            published_day = :publishedDay,
            is_read = CASE WHEN :markUnread = 1 THEN 0 ELSE is_read END,
            translated_title = :title,
            translated_lang = :lang
        WHERE id = :id
        """
    )
    suspend fun updateChronicle(
        id: Long,
        title: String,
        summary: String,
        publishedAt: Long,
        publishedDay: Int,
        markUnread: Boolean,
        lang: String,
    )

    /** Заголовок статьи (заполняется со страницы, если в ленте его не было). */
    @Query("UPDATE articles SET title = :title WHERE id = :id")
    suspend fun setTitle(id: Long, title: String)

    /** Полный текст загружен с сайта: отметка в статье (content_loaded, cleaned_at, content_hash). */
    @Query("UPDATE articles SET content_loaded = 1, cleaned_at = :at, content_hash = :hash WHERE id = :id")
    suspend fun markContentLoaded(id: Long, at: Long, hash: String?)

    /** Тела статей, оставшиеся без статьи (страховка после ручных правок). */
    @Query("SELECT article_id FROM article_bodies WHERE article_id NOT IN (SELECT id FROM articles)")
    suspend fun orphanBodyIds(): List<Long>

    @Query("DELETE FROM article_bodies WHERE article_id IN (:ids)")
    suspend fun deleteBodies(ids: List<Long>)

    // --- поиск (FTS4 unicode61) ---

    @Query("SELECT rowid FROM articles_fts WHERE articles_fts MATCH :match LIMIT :limit")
    suspend fun searchRowIds(match: String, limit: Int): List<Long>

    @Query(
        """
        SELECT a.id AS id, a.feed_id AS feedId, f.title AS feedTitle, f.url AS feedUrl,
               f.folder_id AS folderId, a.title AS title, a.author AS author, a.url AS url,
               a.published_at AS publishedAt, a.published_day AS publishedDay,
               a.is_read AS isRead, a.is_starred AS isStarred, a.summary AS summary,
               a.image_url AS imageUrl, a.translated_title AS translatedTitle,
               a.translated_lang AS translatedLang
        FROM articles a JOIN feeds f ON f.id = a.feed_id
        WHERE a.id IN (:ids)
        ORDER BY a.published_at DESC, a.id DESC
        """
    )
    suspend fun cardsByIds(ids: List<Long>): List<ArticleCard>

    /**
     * Поиск с фильтрами (3.1, этап 6c): SQL собирает чистая функция
     * [io.github.agaruppa.minisnews.data.SearchSql] — она же проверяется JVM-тестом.
     * Проекция колонок — та же, что у [cardsByIds].
     */
    @RawQuery
    suspend fun rawCards(query: SupportSQLiteQuery): List<ArticleCard>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFts(row: ArticleFtsEntity)

    @Query("DELETE FROM articles_fts WHERE rowid IN (:ids)")
    suspend fun deleteFts(ids: List<Long>)

    @Query("SELECT rowid FROM articles_fts WHERE rowid NOT IN (SELECT id FROM articles)")
    suspend fun orphanFtsIds(): List<Long>

    // --- суточная квота канала (4.2) ---

    /** Статьи без перевода тела — для фонового прохода после обновления (5.6). Хроники сюжетов пропускаем. */
    @Query(
        """
        SELECT * FROM articles
        WHERE guid != 'chronicle'
          AND id NOT IN (SELECT article_id FROM article_bodies WHERE translated_html IS NOT NULL)
        ORDER BY published_at DESC LIMIT :limit
        """
    )
    suspend fun untranslated(limit: Int): List<ArticleEntity>

    /** Свежие статьи без переведённого заголовка на нужный язык — для пакетного перевода заголовков. */
    @Query(
        """
        SELECT * FROM articles
        WHERE guid != 'chronicle'
          AND title IS NOT NULL AND title != ''
          AND (translated_title IS NULL OR translated_lang IS NULL OR translated_lang != :lang)
        ORDER BY published_at DESC LIMIT :limit
        """
    )
    suspend fun untranslatedTitles(lang: String, limit: Int): List<ArticleEntity>

    @Query("SELECT COUNT(*) FROM articles WHERE feed_id = :feedId AND published_day = :day")
    suspend fun countForFeedDay(feedId: Long, day: Int): Int

    /**
     * Сколько статей канала за день выходит за квоту (показ, а не загрузка).
     *
     * Ранжирование — ровно как в журнальном запросе: звёзды в квоту не входят и за квоту
     * не считаются (`is_starred = 0` в обоих местах). `quota <= 0` — без ограничения,
     * возвращаем 0, а не число всех статей.
     */
    @Query(
        """
        SELECT COUNT(*) FROM articles a
        WHERE a.feed_id = :feedId AND a.published_day = :day
          AND a.is_starred = 0
          AND :quota > 0
          AND a.id NOT IN (
              SELECT x.id FROM articles x
              WHERE x.feed_id = :feedId AND x.published_day = :day
                AND x.is_starred = 0
              ORDER BY x.published_at DESC, x.id DESC
              LIMIT :quota
          )
        """
    )
    suspend fun countOverQuota(feedId: Long, day: Int, quota: Int): Int

    // --- перевод и очистка (этап 4, 6.2) ---

    /** Переведённый заголовок и язык перевода — в articles (колонки уже есть в схеме). */
    @Query("UPDATE articles SET translated_title = :title, translated_lang = :lang WHERE id = :id")
    suspend fun setTranslatedTitle(id: Long, title: String?, lang: String)

    /** Переведённый HTML — в article_bodies (колонка translated_html). */
    @Query("UPDATE article_bodies SET translated_html = :html WHERE article_id = :articleId")
    suspend fun setTranslatedHtml(articleId: Long, html: String?)

    /** Размер кэша переводов: сколько знаков переведённого HTML лежит в БД. */
    @Query("SELECT COALESCE(SUM(LENGTH(translated_html)), 0) FROM article_bodies WHERE translated_html IS NOT NULL")
    suspend fun translatedChars(): Long

    @Query("SELECT COUNT(*) FROM article_bodies WHERE translated_html IS NOT NULL")
    suspend fun translatedCount(): Int

    /** Очистка кэша переводов: тела и заголовки. */
    @Query("UPDATE article_bodies SET translated_html = NULL")
    suspend fun clearTranslatedHtml()

    @Query("UPDATE articles SET translated_title = NULL, translated_lang = NULL")
    suspend fun clearTranslatedTitles()

    /** Дозаполнить обложку статьи, если при разборе ленты она была пустой. */
    @Query("UPDATE articles SET image_url = :imageUrl WHERE id = :id AND (image_url IS NULL OR image_url = '')")
    suspend fun setImageIfMissing(id: Long, imageUrl: String)

    /** Дозаполнить обложку существующей статьи при повторном обновлении ленты. */
    @Query(
        "UPDATE articles SET image_url = :imageUrl " +
            "WHERE feed_id = :feedId AND guid = :guid AND (image_url IS NULL OR image_url = '')"
    )
    suspend fun fillImageIfMissing(feedId: Long, guid: String, imageUrl: String)
}

/** Сохранённые поиски (3.1, этап 6c; таблица версии 2). */
@Dao
interface SavedSearchDao {
    @Query("SELECT * FROM saved_searches ORDER BY position ASC, id ASC")
    suspend fun getAll(): List<SavedSearchEntity>

    @Query("SELECT * FROM saved_searches ORDER BY position ASC, id ASC")
    fun observeAll(): Flow<List<SavedSearchEntity>>

    @Query("SELECT * FROM saved_searches WHERE id = :id")
    suspend fun getById(id: Long): SavedSearchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(search: SavedSearchEntity): Long

    @Update
    suspend fun update(search: SavedSearchEntity)

    @Query("DELETE FROM saved_searches WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM saved_searches")
    suspend fun count(): Int

    /** Следующая позиция в списке: в конец, без дыр. */
    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM saved_searches")
    suspend fun nextPosition(): Int
}

/** Отслеживаемые новостные сюжеты (версия 3). */
@Dao
interface TrackedTopicDao {
    @Query(
        """
        SELECT * FROM tracked_topics
        ORDER BY CASE WHEN status = 'active' THEN 0 ELSE 1 END ASC,
                 COALESCE(last_new_at, created_at) DESC,
                 id DESC
        """
    )
    fun observeAll(): Flow<List<TrackedTopicEntity>>

    @Query(
        """
        SELECT * FROM tracked_topics
        ORDER BY CASE WHEN status = 'active' THEN 0 ELSE 1 END ASC,
                 COALESCE(last_new_at, created_at) DESC,
                 id DESC
        """
    )
    suspend fun getAll(): List<TrackedTopicEntity>

    @Query("SELECT * FROM tracked_topics WHERE status = 'active' ORDER BY created_at DESC")
    suspend fun getActive(): List<TrackedTopicEntity>

    @Query("SELECT * FROM tracked_topics WHERE id = :id")
    suspend fun getById(id: Long): TrackedTopicEntity?

    @Query("SELECT * FROM tracked_topics WHERE feed_id = :feedId")
    suspend fun getByFeedId(feedId: Long): TrackedTopicEntity?

    @Query("SELECT * FROM tracked_topics WHERE chronicle_article_id = :articleId")
    suspend fun getByChronicleArticleId(articleId: Long): TrackedTopicEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(topic: TrackedTopicEntity): Long

    @Update
    suspend fun update(topic: TrackedTopicEntity)

    @Query("DELETE FROM tracked_topics WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT COUNT(*) FROM tracked_topics WHERE status = 'active'")
    suspend fun countActive(): Int
}

/** Служебные запросы схемы (используются в тестах и обслуживании). */
@Dao
interface MetaDao {
    @Query("SELECT sqlite_version()")
    suspend fun sqliteVersion(): String
}
