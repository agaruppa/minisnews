package io.github.agaruppa.minisnews.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Папка каналов (6.2). */
@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int = 0,
)

/**
 * Канал (6.2). `error` — текст последней ошибки загрузки (пусто/ null — всё хорошо),
 * `etag`/`lastModified` — для условных запросов (304 не переразбирается).
 */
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
        Index(value = ["url"], name = "idx_feeds_url", unique = true),
    ],
)
data class FeedEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String? = null,
    val siteUrl: String? = null,
    val folderId: Long? = null,
    val iconUrl: String? = null,
    /** 0 — без квоты; N — показывать не больше N статей канала в день (показ, не загрузка). */
    val dailyQuota: Int = 0,
    val position: Int = 0,
    val lastFetchedAt: Long? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    /** Текст последней ошибки загрузки/разбора. */
    val error: String? = null,
    val errorAt: Long? = null,
)

/**
 * Статья (6.2). Лёгкая проекция для ленты: тяжёлый HTML лежит в [ArticleBodyEntity].
 * `publishedDay` — локальная дата вида 20261225, заполняется при вставке (под квоту и журнал).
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
        Index(
            value = ["feed_id", "published_day", "published_at"],
            name = "idx_articles_feed_day",
        ),
        Index(value = ["is_read", "published_at"], name = "idx_articles_read"),
        Index(value = ["is_starred"], name = "idx_articles_starred"),
        Index(value = ["url"], name = "idx_articles_url"),
        Index(value = ["feed_id", "guid"], name = "idx_articles_feed_guid", unique = true),
    ],
)
data class ArticleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedId: Long,
    /** GUID из ленты; если его нет — ссылка или заголовок (дедупликация). */
    val guid: String,
    val url: String? = null,
    val title: String? = null,
    val author: String? = null,
    val publishedAt: Long,
    /** 20261225 — локальная дата публикации. */
    val publishedDay: Int,
    val fetchedAt: Long,
    val isRead: Boolean = false,
    val isStarred: Boolean = false,
    val readAt: Long? = null,
    val summary: String? = null,
    val imageUrl: String? = null,
    /** true — полный текст уже загружен в article_bodies. */
    val contentLoaded: Boolean = false,
    val translatedTitle: String? = null,
    val translatedLang: String? = null,
    val cleanedAt: Long? = null,
    val contentHash: String? = null,
)

/**
 * Тяжёлые поля статьи (6.2). `content_text` — резерв под FTS4 (unicode61) этапа 2:
 * таблица-индекс `articles_fts` будет ссылаться на этот столбец, схема БД уже готова.
 */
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
    @PrimaryKey val articleId: Long,
    val contentHtml: String? = null,
    val contentText: String? = null,
    val translatedHtml: String? = null,
)
