package io.github.agaruppa.minisnews.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Папка (раздел подписок). Схема БД — по документу проекта, раздел 6.2.
 * Имена колонок в SQL — snake_case, свойства Kotlin — camelCase.
 */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "position") val position: Int = 0,
)

/** Канал (лента). */
@Entity(
    tableName = "feeds",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folder_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["folder_id"], name = "idx_feeds_folder"),
        Index(value = ["url"], unique = true, name = "idx_feeds_url"),
    ],
)
data class FeedEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "url") val url: String,
    @ColumnInfo(name = "title") val title: String? = null,
    @ColumnInfo(name = "site_url") val siteUrl: String? = null,
    @ColumnInfo(name = "folder_id") val folderId: Long? = null,
    @ColumnInfo(name = "icon_url") val iconUrl: String? = null,
    /** 0 — без ограничения; иначе максимум новых статей в сутки. */
    @ColumnInfo(name = "daily_quota") val dailyQuota: Int = 0,
    @ColumnInfo(name = "position") val position: Int = 0,
    @ColumnInfo(name = "last_fetched_at") val lastFetchedAt: Long? = null,
    @ColumnInfo(name = "etag") val etag: String? = null,
    @ColumnInfo(name = "last_modified") val lastModified: String? = null,
    /** Текст последней ошибки загрузки/разбора; null — всё хорошо. */
    @ColumnInfo(name = "error") val error: String? = null,
    @ColumnInfo(name = "error_at") val errorAt: Long? = null,
)

/**
 * Статья.
 * [publishedDay] — локальный день публикации в виде 20261225 (для быстрых выборок по дням).
 */
@Entity(
    tableName = "articles",
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feed_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["feed_id", "published_day", "published_at"], name = "idx_articles_feed_day"),
        Index(value = ["feed_id", "guid"], unique = true, name = "idx_articles_feed_guid"),
        Index(value = ["is_read", "published_at"], name = "idx_articles_read"),
        Index(value = ["is_starred"], name = "idx_articles_starred"),
        Index(value = ["url"], name = "idx_articles_url"),
        Index(value = ["published_day"], name = "idx_articles_day"),
    ],
)
data class ArticleEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "feed_id") val feedId: Long,
    /** GUID из ленты; если его нет — ссылка на статью. Уникален внутри канала. */
    @ColumnInfo(name = "guid") val guid: String,
    @ColumnInfo(name = "url") val url: String? = null,
    @ColumnInfo(name = "title") val title: String? = null,
    @ColumnInfo(name = "author") val author: String? = null,
    @ColumnInfo(name = "published_at") val publishedAt: Long,
    @ColumnInfo(name = "published_day") val publishedDay: Int,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
    @ColumnInfo(name = "is_read") val isRead: Boolean = false,
    @ColumnInfo(name = "is_starred") val isStarred: Boolean = false,
    @ColumnInfo(name = "read_at") val readAt: Long? = null,
    @ColumnInfo(name = "summary") val summary: String? = null,
    @ColumnInfo(name = "image_url") val imageUrl: String? = null,
    /** true — полный текст уже лежит в article_bodies. */
    @ColumnInfo(name = "content_loaded") val contentLoaded: Boolean = false,
    // --- резерв под этап 2 (перевод, очистка, дедупликация по содержимому) ---
    @ColumnInfo(name = "translated_title") val translatedTitle: String? = null,
    @ColumnInfo(name = "translated_lang") val translatedLang: String? = null,
    @ColumnInfo(name = "cleaned_at") val cleanedAt: Long? = null,
    @ColumnInfo(name = "content_hash") val contentHash: String? = null,
)

/** Полный текст статьи (вынесен из articles, чтобы список читался быстро). */
@Entity(
    tableName = "article_bodies",
    foreignKeys = [
        ForeignKey(
            entity = ArticleEntity::class,
            parentColumns = ["id"],
            childColumns = ["article_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ArticleBodyEntity(
    @PrimaryKey
    @ColumnInfo(name = "article_id") val articleId: Long,
    @ColumnInfo(name = "content_html") val contentHtml: String? = null,
    /** Чистый текст статьи — источник полнотекстового поиска (FTS4). */
    @ColumnInfo(name = "content_text") val contentText: String? = null,
    @ColumnInfo(name = "translated_html") val translatedHtml: String? = null,
)

/**
 * Полнотекстовый поиск (4.2, решение 11.1): FTS4 с токенизатором `unicode61`
 * (корректно с кириллицей). `rowid` = `articles.id`.
 *
 * Таблица наполняется вручную в [io.github.agaruppa.minisnews.data.FeedRepository] при
 * сохранении статьи (заголовок + чистый текст) и чистится вместе с удалением статей.
 */
@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "articles_fts")
data class ArticleFtsEntity(
    @PrimaryKey
    @ColumnInfo(name = "rowid") val rowId: Long,
    @ColumnInfo(name = "title") val title: String = "",
    @ColumnInfo(name = "content_text") val contentText: String = "",
)

/**
 * Сохранённый поиск (3.1, этап 6c): имя + запрос + фильтры. Таблица появилась в версии 2
 * (`MIGRATION_1_2`). Внешних ключей нет намеренно: удаление канала или папки не должно
 * молча стирать сохранённый поиск — он просто перестанет находить статьи по этому фильтру.
 */
@Entity(tableName = "saved_searches")
data class SavedSearchEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "name") val name: String,
    /** Текст запроса (как введён пользователем; пусто — фильтр без слов). */
    @ColumnInfo(name = "query") val query: String = "",
    @ColumnInfo(name = "feed_id") val feedId: Long? = null,
    @ColumnInfo(name = "folder_id") val folderId: Long? = null,
    @ColumnInfo(name = "starred_only") val starredOnly: Boolean = false,
    /** Период в днях: 0 — любой, 1 — сегодня, 7 / 30 / 365. */
    @ColumnInfo(name = "period_days") val periodDays: Int = 0,
    @ColumnInfo(name = "position") val position: Int = 0,
)

/**
 * Отслеживаемый новостной сюжет (версия 3, `MIGRATION_2_3`).
 * Каждая тема связана с виртуальным каналом (`feeds.url = minis-topic://<uuid>`),
 * изолированным от основной ленты подписок и отображаемым во временной папке «Отслеживаемые».
 */
@Entity(
    tableName = "tracked_topics",
    foreignKeys = [
        ForeignKey(
            entity = FeedEntity::class,
            parentColumns = ["id"],
            childColumns = ["feed_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["feed_id"], unique = true, name = "idx_tracked_topics_feed"),
    ],
)
data class TrackedTopicEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id") val id: Long = 0,
    @ColumnInfo(name = "feed_id") val feedId: Long,
    @ColumnInfo(name = "title") val title: String,
    /** Основной поисковый запрос (на языке пользователя / RU). */
    @ColumnInfo(name = "query") val query: String,
    /** Дополнительный поисковый запрос на английском (опционально, для мировых источников). */
    @ColumnInfo(name = "query_en") val queryEn: String? = null,
    /** ID закреплённой живой статьи «Хроника сюжета» в `articles`. */
    @ColumnInfo(name = "chronicle_article_id") val chronicleArticleId: Long? = null,
    /** Актуальное краткое резюме сюжета (верхний блок хроники). */
    @ColumnInfo(name = "chronicle_summary") val chronicleSummary: String = "",
    /** JSON-массив датированных записей хроники. */
    @ColumnInfo(name = "chronicle_entries_json") val chronicleEntriesJson: String = "[]",
    /** `active` или `paused`. */
    @ColumnInfo(name = "status") val status: String = STATUS_ACTIVE,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** null — бессрочно; иначе момент авто-остановки отслеживания. */
    @ColumnInfo(name = "expires_at") val expiresAt: Long? = null,
    /** Интервал проверки в часах: 12 (2 раза в день) или 24 (1 раз в день). */
    @ColumnInfo(name = "check_interval_hours") val checkIntervalHours: Int = 24,
    @ColumnInfo(name = "last_checked_at") val lastCheckedAt: Long? = null,
    @ColumnInfo(name = "last_new_at") val lastNewAt: Long? = null,
    @ColumnInfo(name = "last_note") val lastNote: String? = null,
) {
    companion object {
        const val FEED_URL_PREFIX = "minis-topic://"
        const val CHRONICLE_GUID = "chronicle"
        const val STATUS_ACTIVE = "active"
        const val STATUS_PAUSED = "paused"
    }
}

/** Лёгкая проекция статьи для списков (без article_bodies) — журнал и поиск. */
data class ArticleCard(
    val id: Long,
    val feedId: Long,
    val feedTitle: String?,
    val feedUrl: String,
    val folderId: Long?,
    val title: String?,
    val author: String?,
    val url: String?,
    val publishedAt: Long,
    val publishedDay: Int,
    val isRead: Boolean,
    val isStarred: Boolean,
    val summary: String?,
    val imageUrl: String?,
    /** Переведённый заголовок (этап 4); null — перевода нет. */
    val translatedTitle: String? = null,
    /** Язык перевода заголовка (код вида «ru»); null — перевода нет. */
    val translatedLang: String? = null,
)

/** Счётчик непрочитанных по каналу. */
data class FeedUnread(
    val feedId: Long,
    val unread: Int,
)

/** Сколько статей канала приходится на один день — для счётчика суточной квоты (4.2). */
data class FeedDayCount(
    val feedId: Long,
    val total: Int,
)
