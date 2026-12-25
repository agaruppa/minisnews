package io.github.agaruppa.minisnews.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * База Minis News (6.2), версия схемы 2.
 *
 * Состав:
 * - `folders`, `feeds`, `articles`, `article_bodies` — данные (6.2);
 * - `articles_fts` — FTS4 `unicode61` по `title` и `content_text` (rowid = articles.id);
 * - `saved_searches` — сохранённые поиски с фильтрами (3.1, этап 6c, версия 2);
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
        SavedSearchEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun folderDao(): FolderDao
    abstract fun feedDao(): FeedDao
    abstract fun articleDao(): ArticleDao
    abstract fun metaDao(): MetaDao
    abstract fun savedSearchDao(): SavedSearchDao

    companion object {
        const val NAME = "minisnews.db"

        /** Версия схемы — дублирует `@Database(version = …)` для тестов и проверок. */
        const val VERSION = 2

        /**
         * Миграция 1 → 2 (этап 6c): новая таблица сохранённых поисков. Данные не трогаются,
         * индексы новых колонок не нужны — таблица маленькая (порядок задаёт `position`).
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `saved_searches` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`query` TEXT NOT NULL, " +
                        "`feed_id` INTEGER, " +
                        "`folder_id` INTEGER, " +
                        "`starred_only` INTEGER NOT NULL, " +
                        "`period_days` INTEGER NOT NULL, " +
                        "`position` INTEGER NOT NULL)"
                )
            }
        }

        /** Миграции добавляются сюда по одной на версию. */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)

        fun build(context: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
