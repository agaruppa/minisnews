package io.github.agaruppa.minisnews.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.net.PageFetcher
import io.github.agaruppa.minisnews.parse.FeedFormat
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Регрессионные проверки аудита Minis News:
 * - удаление >999 статей не падает на лимите SQLite IN (:ids);
 * - PageFetcher.readBounded отсекает слишком большой поток до аллокации;
 * - AndroidManifest содержит <queries> для провайдера темы Minis Launcher и не содержит wildcard MIME.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuditFixesTest {

    private lateinit var db: AppDatabase
    private lateinit var repo: FeedRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        repo = FeedRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun deleteFeedAndPruneHandleMoreThan999Articles() = runBlocking {
        val feedId = repo.addFeed("https://example.org/big", "Big Feed")
        val items = (1..1100).map { i ->
            ParsedItem(
                guid = "big-$i",
                title = "Article $i",
                url = "https://example.org/a/$i",
                author = null,
                publishedAt = 1_600_000_000_000L + i * 1000L,
                summary = "Summary $i",
                contentHtml = "<p>Body $i</p>",
                imageUrl = null,
            )
        }
        val added = repo.saveParsedFeed(
            feedId = feedId,
            parsed = ParsedFeed(FeedFormat.RSS2, "Big Feed", null, items),
            etag = null,
            lastModified = null,
            now = 1_700_000_000_000L,
        )
        assertEquals(1100, added)

        val pruned = repo.deleteOldArticles(now = 1_700_000_000_000L, days = 1, includeUnread = true)
        assertEquals(1100, pruned)
        assertEquals(0, db.articleDao().countAll())
        assertTrue("осиротевших FTS нет", db.articleDao().orphanFtsIds().isEmpty())
        assertTrue("осиротевших тел нет", db.articleDao().orphanBodyIds().isEmpty())
    }

    @Test
    fun pageFetcherReadBoundedStopsAtLimit() {
        val small = ByteArray(100) { 65 }
        val ok = PageFetcher.readBounded(ByteArrayInputStream(small), 100)
        assertNotNull(ok)
        assertEquals(100, ok!!.size)

        val tooBig = ByteArray(101) { 65 }
        val rejected = PageFetcher.readBounded(ByteArrayInputStream(tooBig), 100)
        assertNull("поток больше лимита отбрасывается", rejected)
    }

    @Test
    fun manifestDeclaresLauncherThemeQueryAndDropsWildcardMime() {
        val manifest = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
            .firstOrNull { it.isFile }
            ?: error("не найден AndroidManifest.xml")
        val text = manifest.readText()
        assertTrue(
            "должен быть <queries> для провайдера темы Minis Launcher",
            text.contains("io.github.agaruppa.minislauncher.theme") && text.contains("<queries>"),
        )
        assertFalse(
            "не должно быть перехвата всех файлов через mimeType=*/*",
            text.contains("android:mimeType=\"*/*\""),
        )
        assertTrue(
            "должен поддерживаться application/octet-stream для .opml файлов",
            text.contains("android:mimeType=\"application/octet-stream\""),
        )
    }

    @Test
    fun themeDisablesNativeSystemActionBar() {
        val themes = listOf(File("src/main/res/values/themes.xml"), File("app/src/main/res/values/themes.xml"))
            .firstOrNull { it.isFile }
            ?: error("не найден themes.xml")
        val text = themes.readText()
        assertTrue("должен быть выключен windowActionBar", text.contains("android:windowActionBar\">false<"))
        assertTrue("должен быть включён windowNoTitle", text.contains("android:windowNoTitle\">true<"))
    }
}
