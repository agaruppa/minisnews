package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.db.AppDatabase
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
 * Импорт OPML в подписки (3.3): структура MyNews, вложенные папки, дубликаты
 * (в подписках и внутри файла), битый файл и не-OPML. Robolectric, БД in-memory.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpmlImportTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = FeedRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    /** Формат MyNews: папка → канал; канал без папки — на верхнем уровне. */
    private val mynewsOpml = """
        <opml version="1.0">
          <head><title>MyNews</title></head>
          <body>
            <outline text="Папка">
              <outline text="Канал" xmlUrl="https://example.org/rss" htmlUrl="https://example.org/"/>
              <outline text="Второй" xmlUrl="https://second.example/feed"/>
            </outline>
            <outline text="Без папки" xmlUrl="https://solo.example/rss"/>
          </body>
        </opml>
    """.trimIndent()

    @Test
    fun importsMyNewsStructureWithFolders() = runBlocking {
        val res = repo.importOpml(mynewsOpml)
        assertEquals(3, res.added)
        assertEquals(0, res.skipped)

        val feeds = repo.feedList()
        assertEquals(3, feeds.size)
        val folders = repo.folderList()
        assertEquals(1, folders.size)
        assertEquals("Папка", folders.single().name)

        val канал = feeds.single { it.url == "https://example.org/rss" }
        assertEquals("Канал", канал.title)
        assertEquals("https://example.org/", канал.siteUrl)
        assertEquals(folders.single().id, канал.folderId)
        assertEquals(folders.single().id, feeds.single { it.url == "https://second.example/feed" }.folderId)
        assertEquals(null, feeds.single { it.url == "https://solo.example/rss" }.folderId)
    }

    @Test
    fun nestedFolderBecomesNearestParentFolder() = runBlocking {
        val xml = """
            <opml version="2.0"><body>
              <outline text="Технологии">
                <outline text="Вложенная">
                  <outline text="Внутри" xmlUrl="https://deep.example/rss"/>
                </outline>
              </outline>
            </body></opml>
        """.trimIndent()
        val res = repo.importOpml(xml)
        assertEquals(1, res.added)
        val folder = repo.folderList().single { it.name == "Вложенная" }
        assertEquals(folder.id, repo.feedList().single().folderId)
    }

    @Test
    fun duplicatesAreSkipped() = runBlocking {
        val first = repo.importOpml(mynewsOpml)
        assertEquals(3, first.added)

        // Повторный импорт того же файла: всё уже есть.
        val second = repo.importOpml(mynewsOpml)
        assertEquals(0, second.added)
        assertEquals(3, second.skipped)

        // Повтор внутри одного файла: один канал добавляется, второй пропущен.
        val withDup = """
            <opml version="2.0"><body>
              <outline text="Новый" xmlUrl="https://new.example/rss"/>
              <outline text="Новый ещё раз" xmlUrl="https://new.example/rss"/>
            </body></opml>
        """.trimIndent()
        val third = repo.importOpml(withDup)
        assertEquals(1, third.added)
        assertEquals(1, third.skipped)
        assertEquals(4, repo.feedList().size)
        // Папки не размножились.
        assertEquals(1, repo.folderList().size)
    }

    @Test
    fun brokenAndNonOpmlFilesGiveNothing() = runBlocking {
        for (bad in listOf("", "   ", "не xml вовсе", "<opml><body><outline text=\"без ссылки\"/>", "<opml><body>")) {
            val res = repo.importOpml(bad)
            assertEquals("файл: $bad", 0, res.added)
        }
        assertTrue(repo.feedList().isEmpty())
        assertTrue(repo.folderList().isEmpty())
    }

    @Test
    fun exportRoundTripKeepsFolders() = runBlocking {
        repo.importOpml(mynewsOpml)
        val xml = repo.exportOpml()
        assertNotNull(xml)
        repo.deleteAllFeeds()
        assertTrue(repo.feedList().isEmpty())

        val back = repo.importOpml(xml)
        assertEquals(3, back.added)
        assertEquals(3, repo.feedList().size)
        assertEquals(1, repo.folderList().size)
    }
}
