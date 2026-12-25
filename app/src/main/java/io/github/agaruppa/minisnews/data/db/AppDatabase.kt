package io.github.agaruppa.minisnews.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

/**
 * База Minis News (6.2), версия схемы 1.
 *
 * Состав:
 * - `folders`, `feeds`, `articles`, `article_bodies` — данные (6.2);
 * - `articles_fts` — FTS4 `unicode61` по `title` и `content_text` (rowid = articles.id);
 * - индексы под квоту/журнал (`feed_id, published_day, published_at`), прочитанное, звёзды, url.
 *
 * Схема экспортируется в `app/schemas` (room.schemaLocation), миграции — через [MIGRATIONS].
 * Миграции только добавляем в конец списка; destructive fallback не включаем.
 */
@Database(
    entities = [
        FolderEntity::class,
        FeedEntity::class,
        ArticleEntity::class,
        ArticleBodyEntity::class,
        ArticleFtsEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun folderDao(): FolderDao
    abstract fun feedDao(): FeedDao
    abstract fun articleDao(): ArticleDao
    abstract fun metaDao(): MetaDao

    companion object {
        const val NAME = "minisnews.db"

        /** Миграции добавляются сюда по одной на версию (пока пусто — версия 1). */
        val MIGRATIONS: Array<Migration> = emptyArray()

        fun build(context: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
