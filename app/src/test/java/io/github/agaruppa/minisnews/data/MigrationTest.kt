package io.github.agaruppa.minisnews.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.data.db.SavedSearchEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Миграция схемы 1 → 2 (этап 6c): появляется таблица `saved_searches`, данные версии 1
 * (папки, каналы, статьи, тела, FTS) остаются на месте.
 *
 * Базу версии 1 создаём руками по `app/schemas/.../1.json` (тот же SQL), затем открываем
 * её обычным [AppDatabase.build] — Room сам прогоняет `MIGRATION_1_2` и проверяет схему;
 * расхождение схемы Room валит исключением, поэтому тест ловит и опечатки в миграции.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {

    private lateinit var context: Context
    private val name = "migration-1-2.db"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(name)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(name)
    }

    /** Схема версии 1 из `1.json` плюс по одной строке в каждую таблицу. */
    private fun createVersion1() {
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `folders` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, `position` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `feeds` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`url` TEXT NOT NULL, `title` TEXT, `site_url` TEXT, `folder_id` INTEGER, `icon_url` TEXT, " +
                    "`daily_quota` INTEGER NOT NULL, `position` INTEGER NOT NULL, `last_fetched_at` INTEGER, " +
                    "`etag` TEXT, `last_modified` TEXT, `error` TEXT, `error_at` INTEGER, " +
                    "FOREIGN KEY(`folder_id`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_feeds_folder` ON `feeds` (`folder_id`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `idx_feeds_url` ON `feeds` (`url`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `articles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`feed_id` INTEGER NOT NULL, `guid` TEXT NOT NULL, `url` TEXT, `title` TEXT, `author` TEXT, " +
                    "`published_at` INTEGER NOT NULL, `published_day` INTEGER NOT NULL, `fetched_at` INTEGER NOT NULL, " +
                    "`is_read` INTEGER NOT NULL, `is_starred` INTEGER NOT NULL, `read_at` INTEGER, `summary` TEXT, " +
                    "`image_url` TEXT, `content_loaded` INTEGER NOT NULL, `translated_title` TEXT, " +
                    "`translated_lang` TEXT, `cleaned_at` INTEGER, `content_hash` TEXT, " +
                    "FOREIGN KEY(`feed_id`) REFERENCES `feeds`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_articles_feed_day` ON `articles` (`feed_id`, `published_day`, `published_at`)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `idx_articles_feed_guid` ON `articles` (`feed_id`, `guid`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_articles_read` ON `articles` (`is_read`, `published_at`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_articles_starred` ON `articles` (`is_starred`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_articles_url` ON `articles` (`url`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_articles_day` ON `articles` (`published_day`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `article_bodies` (`article_id` INTEGER NOT NULL, " +
                    "`content_html` TEXT, `content_text` TEXT, `translated_html` TEXT, PRIMARY KEY(`article_id`), " +
                    "FOREIGN KEY(`article_id`) REFERENCES `articles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `articles_fts` USING FTS4(`title` TEXT NOT NULL, " +
                    "`content_text` TEXT NOT NULL, tokenize=unicode61)"
            )

            db.execSQL("INSERT INTO `folders` (`id`, `name`, `position`) VALUES (1, 'Технологии', 0)")
            db.execSQL(
                "INSERT INTO `feeds` (`id`, `url`, `title`, `folder_id`, `daily_quota`, `position`) " +
                    "VALUES (1, 'https://a.example/rss', 'Канал А', 1, 0, 0)"
            )
            db.execSQL(
                "INSERT INTO `articles` (`id`, `feed_id`, `guid`, `url`, `title`, `author`, `published_at`, " +
                    "`published_day`, `fetched_at`, `is_read`, `is_starred`, `summary`, `content_loaded`) " +
                    "VALUES (1, 1, 'g-1', 'https://a.example/1', 'Луноход', 'Иван', 1800000000000, 20647, " +
                    "1800000000000, 0, 1, 'Кратко про луноход', 0)"
            )
            db.execSQL(
                "INSERT INTO `article_bodies` (`article_id`, `content_html`, `content_text`) " +
                    "VALUES (1, '<p>Полный текст про луноход</p>', 'Полный текст про луноход')"
            )
            db.execSQL("INSERT INTO `articles_fts` (`rowid`, `title`, `content_text`) VALUES (1, 'Луноход', 'Полный текст про луноход')")
            db.version = 1
        } finally {
            db.close()
        }
    }

    @Test
    fun migration1to2AddsSavedSearchesAndKeepsData() = runBlocking {
        createVersion1()
        val db = AppDatabase.build(context, name)
        try {
            // Открытие базы запускает миграцию и проверку схемы.
            assertEquals("папка версии 1 на месте", listOf("Технологии"), db.folderDao().getAll().map { it.name })
            val feeds = db.feedDao().getAll()
            assertEquals(1, feeds.size)
            assertEquals("Канал А", feeds.first().title)

            val cards = db.articleDao().cardsByIds(listOf(1L))
            assertEquals(1, cards.size)
            assertEquals("Луноход", cards.first().title)
            assertEquals("звезда сохранилась", true, cards.first().isStarred)
            assertNotNull("тело статьи на месте", db.articleDao().body(1L))
            assertEquals("FTS-поиск работает после миграции", listOf(1L), db.articleDao().searchRowIds("луноход*", 10))

            assertEquals("новая таблица пуста", 0, db.savedSearchDao().count())
            val id = db.savedSearchDao().insert(
                SavedSearchEntity(
                    name = "Луноход",
                    query = "луноход",
                    feedId = 1,
                    folderId = 1,
                    starredOnly = true,
                    periodDays = 7,
                    position = 0,
                )
            )
            assertTrue(id > 0)
            val row = db.savedSearchDao().getById(id)
            assertNotNull(row)
            assertEquals("Луноход", row!!.name)
            assertEquals("луноход", row.query)
            assertEquals(1L, row.feedId)
            assertEquals(1L, row.folderId)
            assertEquals(true, row.starredOnly)
            assertEquals(7, row.periodDays)
            assertEquals(0, row.position)

            val raw = db.openHelper.readableDatabase
            raw.query("PRAGMA user_version").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("версия схемы поднялась до 3", 3, c.getInt(0))
            }
            assertEquals(listOf(1L), db.savedSearchDao().getAll().map { it.id })
            assertEquals("новая таблица отслеживаемых сюжетов пуста", 0, db.trackedTopicDao().getAll().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun migrationIsRegisteredOnceInOrder() {
        assertEquals(2, AppDatabase.MIGRATIONS.size)
        assertEquals(1, AppDatabase.MIGRATIONS[0].startVersion)
        assertEquals(2, AppDatabase.MIGRATIONS[0].endVersion)
        assertEquals(2, AppDatabase.MIGRATIONS[1].startVersion)
        assertEquals(3, AppDatabase.MIGRATIONS[1].endVersion)
        assertEquals(3, AppDatabase.VERSION)
    }
}
