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
        TrackedTopicEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun folderDao(): FolderDao
    abstract fun feedDao(): FeedDao
    abstract fun articleDao(): ArticleDao
    abstract fun metaDao(): MetaDao
    abstract fun savedSearchDao(): SavedSearchDao
    abstract fun trackedTopicDao(): TrackedTopicDao

    companion object {
        const val NAME = "minisnews.db"

        /** Версия схемы — дублирует `@Database(version = …)` для тестов и проверок. */
        const val VERSION = 3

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

        /**
         * Миграция 2 → 3: таблица отслеживаемых новостных сюжетов `tracked_topics` с привязкой
         * к виртуальному каналу `feeds(id)` (ON DELETE CASCADE). Существующие данные не затрагиваются.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `tracked_topics` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`feed_id` INTEGER NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`query` TEXT NOT NULL, " +
                        "`query_en` TEXT, " +
                        "`chronicle_article_id` INTEGER, " +
                        "`chronicle_summary` TEXT NOT NULL, " +
                        "`chronicle_entries_json` TEXT NOT NULL, " +
                        "`status` TEXT NOT NULL, " +
                        "`created_at` INTEGER NOT NULL, " +
                        "`expires_at` INTEGER, " +
                        "`check_interval_hours` INTEGER NOT NULL, " +
                        "`last_checked_at` INTEGER, " +
                        "`last_new_at` INTEGER, " +
                        "`last_note` TEXT, " +
                        "FOREIGN KEY(`feed_id`) REFERENCES `feeds`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `idx_tracked_topics_feed` ON `tracked_topics` (`feed_id`)"
                )
            }
        }

        /** Миграции добавляются сюда по одной на версию. */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)

        fun build(context: Context, name: String = NAME): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
