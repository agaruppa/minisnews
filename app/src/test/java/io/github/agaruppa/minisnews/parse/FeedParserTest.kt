package io.github.agaruppa.minisnews.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Разбор реальных лент (образцы лежат в src/test/resources/feeds, взяты curl-ом 2026-12-25):
 * lenta (RSS 2.0, ru, content:encoded), 3dnews (RSS 2.0, enclosure-картинки),
 * theverge (Atom 1.0), slashdot (RDF/RSS 1.0, без дат), vz (windows-1251).
 *
 * Robolectric нужен только потому, что android.util.Xml — часть фреймворка.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FeedParserTest {

    private val parser = FeedParser()

    private fun sample(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("feeds/$name")!!.use { it.readBytes() }

    @Test
    fun `rss 2 - lenta ru`() {
        val feed = parser.parse(sample("lenta-rss2.xml"), baseUrl = "https://lenta.ru/rss/news")
        assertEquals(FeedFormat.RSS2, feed.format)
        assertEquals("Lenta.ru : Новости", feed.title)
        assertEquals("https://lenta.ru", feed.siteUrl)
        assertTrue("ожидалось не меньше 5 записей, было ${feed.items.size}", feed.items.size >= 5)

        val first = feed.items.first()
        assertTrue(first.title!!.isNotBlank())
        assertNotNull(first.url)
        assertTrue(first.url!!.startsWith("http"))
        assertNotNull("дата должна разобраться", first.publishedAt)
        assertNotNull(first.guid)
        assertFalse("guid не должен быть пустым", first.guid.isNullOrBlank())
    }

    @Test
    fun `rss 2 - 3dnews with enclosure images`() {
        val feed = parser.parse(sample("3dnews-rss2.xml"), baseUrl = "https://3dnews.ru/news/rss/")
        assertEquals(FeedFormat.RSS2, feed.format)
        assertEquals("3DNews:", feed.title)
        assertTrue(feed.items.size >= 5)
        val withImage = feed.items.count { !it.imageUrl.isNullOrBlank() }
        assertTrue("картинки из enclosure/img должны найтись (нашлось $withImage)", withImage >= 3)
        val first = feed.items.first()
        assertTrue(first.imageUrl!!.startsWith("https://"))
        assertNotNull(first.summary)
        // в 3dnews нет content:encoded — полный текст только в description
        assertNull(first.contentHtml)
    }

    @Test
    fun `atom 1 - the verge`() {
        val feed = parser.parse(sample("theverge-atom.xml"), baseUrl = "https://www.theverge.com/rss/index.xml")
        assertEquals(FeedFormat.ATOM, feed.format)
        assertEquals("The Verge", feed.title)
        assertEquals("https://www.theverge.com", feed.siteUrl)
        assertTrue(feed.items.size >= 5)
        val first = feed.items.first()
        assertEquals("Allison Johnson", first.author)
        assertTrue(first.url!!.startsWith("https://www.theverge.com/"))
        assertNotNull(first.publishedAt)
        assertNotNull(first.guid)
    }

    @Test
    fun `rdf rss 1 - slashdot without dates`() {
        val feed = parser.parse(sample("slashdot-rdf.xml"), baseUrl = "https://slashdot.org/slashdot.rdf")
        assertEquals(FeedFormat.RDF, feed.format)
        assertEquals("Slashdot", feed.title)
        assertEquals("https://slashdot.org/", feed.siteUrl)
        assertTrue(feed.items.size >= 5)
        val first = feed.items.first()
        assertTrue(first.title!!.contains("Plastic"))
        assertTrue(first.url!!.startsWith("https://science.slashdot.org/"))
        // даты в RDF нет — publishedAt пустой, но guid подставляется из ссылки
        assertEquals(null, first.publishedAt)
        assertEquals(first.url, first.guid)
    }

    @Test
    fun `windows-1251 decoded from xml declaration`() {
        val feed = parser.parse(sample("vz-cp1251.xml"), baseUrl = "https://vz.ru/rss.xml")
        assertEquals(FeedFormat.RSS2, feed.format)
        assertEquals("Взгляд", feed.title)
        assertEquals("https://vz.ru/", feed.siteUrl)
        assertTrue(feed.items.isNotEmpty())
        assertTrue("текст должен быть кириллицей", feed.items.first().title!!.any { it in 'А'..'я' })
    }

    @Test
    fun `windows-1251 decoded from content type hint`() {
        val raw = String(sample("vz-cp1251.xml"), Charsets.ISO_8859_1)
            .replace("windows-1251", "utf-8") // врём в декларации, как это делают живые сайты
        val bytes = raw.toByteArray(Charsets.ISO_8859_1)
        // байты остались cp1251-шными: без подсказки получится мусор, с подсказкой — текст
        val hinted = parser.parse(bytes, charsetHint = "windows-1251", baseUrl = "https://vz.ru/rss.xml")
        assertEquals("Взгляд", hinted.title)
    }

    @Test
    fun `lying utf-8 declaration with cp1251 bytes is repaired`() {
        val raw = String(sample("vz-cp1251.xml"), Charsets.ISO_8859_1).replace("windows-1251", "utf-8")
        val feed = parser.parse(raw.toByteArray(Charsets.ISO_8859_1), charsetHint = "utf-8", baseUrl = "https://vz.ru/rss.xml")
        assertEquals("Взгляд", feed.title)
    }

    @Test
    fun `broken xml with bare ampersands and html entities still parses`() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <rss version="2.0"><channel>
              <title>T &amp; T & Co</title>
              <link>https://example.com</link>
              <item>
                <title>Tom&nbsp;&amp;&nbsp;Jerry</title>
                <link>https://example.com/1?a=1&b=2</link>
                <description>5 &lt; 6 &unknownentity; ok</description>
                <pubDate>25 Dec 2026 10:00 GMT</pubDate>
              </item>
            </channel></rss>
        """.trimIndent()
        val feed = parser.parse(xml.toByteArray(), baseUrl = "https://example.com/feed.xml")
        assertEquals(FeedFormat.RSS2, feed.format)
        assertEquals("T & T & Co", feed.title)
        assertEquals(1, feed.items.size)
        val item = feed.items.first()
        assertEquals("Tom & Jerry", item.title)
        assertEquals("https://example.com/1?a=1&b=2", item.url)
        assertNotNull(item.publishedAt)
    }

    @Test
    fun `relative links resolved against feed url`() {
        val xml = """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Rel</title>
              <link rel="alternate" href="/site"/>
              <entry>
                <title>Post</title>
                <link rel="alternate" href="post/42"/>
                <id>tag:example.com,2026:42</id>
                <updated>2026-12-25T10:00:00Z</updated>
              </entry>
            </feed>
        """.trimIndent()
        val feed = parser.parse(xml.toByteArray(), baseUrl = "https://example.com/blog/feed.xml")
        assertEquals(FeedFormat.ATOM, feed.format)
        assertEquals("https://example.com/site", feed.siteUrl)
        assertEquals("https://example.com/blog/post/42", feed.items.first().url)
        assertEquals("tag:example.com,2026:42", feed.items.first().guid)
    }

    @Test
    fun `html page is not a feed`() {
        val html = "<!DOCTYPE html><html><head><title>Error</title></head><body>502</body></html>"
        try {
            parser.parse(html.toByteArray(), baseUrl = "https://example.com")
            fail("ожидалось FeedParseException")
        } catch (e: FeedParseException) {
            assertTrue(e.message!!.isNotBlank())
        }
    }

    @Test
    fun `empty input is not a feed`() {
        try {
            parser.parse(ByteArray(0))
            fail("ожидалось FeedParseException")
        } catch (e: FeedParseException) {
            assertTrue(e.message!!.isNotBlank())
        }
    }

    @Test
    fun `namespace aware parser extracts content encoded and media content images`() {
        // Имитируем Android Xml.newPullParser(), у которого PROCESS_NAMESPACES = true по умолчанию
        val nsParser = FeedParser {
            val f = org.xmlpull.v1.XmlPullParserFactory.newInstance()
            f.isNamespaceAware = true
            f.newPullParser()
        }
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"
                 xmlns:content="http://purl.org/rss/1.0/modules/content/"
                 xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <title>MacStories</title>
                <item>
                  <title>Lifetime Achievement</title>
                  <guid>https://www.macstories.net/?p=199932</guid>
                  <link>https://www.macstories.net/stories/award/</link>
                  <description><![CDATA[Plain text without images]]></description>
                  <content:encoded><![CDATA[<div class="media-wrapper"><img decoding="async" src="https://cdn.macstories.net/award.jpg" alt=""></div><p>Body</p>]]></content:encoded>
                </item>
                <item>
                  <title>Media Content Post</title>
                  <guid>media-1</guid>
                  <link>https://example.com/media-1</link>
                  <description>No img in description</description>
                  <media:content url="https://cdn.example.com/hero.webp" medium="image" />
                </item>
                <item>
                  <title>Media Group Post</title>
                  <guid>group-1</guid>
                  <link>https://example.com/group-1</link>
                  <media:group>
                    <media:thumbnail url="https://cdn.example.com/thumb.png" />
                  </media:group>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val feed = nsParser.parse(xml.toByteArray(), baseUrl = "https://www.macstories.net/feed/")
        assertEquals(3, feed.items.size)
        assertEquals("https://cdn.macstories.net/award.jpg", feed.items[0].imageUrl)
        assertTrue(feed.items[0].contentHtml.orEmpty().contains("award.jpg"))
        assertEquals("https://cdn.example.com/hero.webp", feed.items[1].imageUrl)
        assertEquals("https://cdn.example.com/thumb.png", feed.items[2].imageUrl)
    }

    @Test
    fun `firstImage skips data uri placeholder and picks data lazy src`() {
        val html = """
            <p><img src="data:image/svg+xml;base64,PHN2Zz4=" data-lazy-src="https://cdn.example.com/real.jpg" alt="ok"></p>
        """.trimIndent()
        assertEquals("https://cdn.example.com/real.jpg", Text.firstImage(html))
    }

    @Test
    fun `yandex full-text and turbo content extracted as full html`() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"
                 xmlns:yandex="http://news.yandex.ru"
                 xmlns:turbo="http://turbo.yandex.ru">
              <channel>
                <title>RuNews</title>
                <item>
                  <title>Новость &#8212; проверка &amp;#x2014; сущностей &#8217;ok</title>
                  <link>https://example.ru/1</link>
                  <description>Короткий анонс</description>
                  <yandex:full-text>Первый абзац полной новости из yandex:full-text.

Второй абзац с подробностями &amp; деталями.</yandex:full-text>
                </item>
                <item>
                  <title>Турбо новость</title>
                  <link>https://example.ru/2</link>
                  <description>Тизер</description>
                  <turbo:content><![CDATA[<p>Полный текст из turbo:content с картинкой.</p><picture><source srcset="https://cdn.example.ru/s-400.jpg 400w, https://cdn.example.ru/s-1200.jpg 1200w"></picture>]]></turbo:content>
                </item>
              </channel>
            </rss>
        """.trimIndent()
        val feed = parser.parse(xml.toByteArray(), baseUrl = "https://example.ru/rss")
        assertEquals(2, feed.items.size)
        val first = feed.items[0]
        assertTrue("числовая сущность тире декодирована: ${first.title}", first.title!!.contains("—"))
        assertTrue("числовая сущность апострофа декодирована: ${first.title}", first.title.contains("’"))
        assertNotNull(first.contentHtml)
        assertTrue(first.contentHtml!!.contains("<p>Первый абзац полной новости"))
        assertTrue(first.contentHtml.contains("<p>Второй абзац с подробностями"))

        val second = feed.items[1]
        assertTrue(second.contentHtml.orEmpty().contains("Полный текст из turbo:content"))
        assertEquals("https://cdn.example.ru/s-1200.jpg", second.imageUrl)
    }

    @Test
    fun `rich long html description promoted to contentHtml`() {
        val para = "Длинный содержательный абзац статьи из блога, опубликованной целиком в description с тегами и форматированием. ".repeat(4)
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel>
              <title>FullDescBlog</title>
              <item>
                <title>Пост</title>
                <link>https://blog.example.org/post-1</link>
                <description><![CDATA[<p>$para</p><p>$para</p>]]></description>
              </item>
            </channel></rss>
        """.trimIndent()
        val feed = parser.parse(xml.toByteArray(), baseUrl = "https://blog.example.org/rss")
        val item = feed.items.single()
        assertNotNull("полный HTML из description должен попасть в contentHtml", item.contentHtml)
        assertTrue(item.contentHtml!!.contains("<p>"))
    }

    @Test
    fun `long habr and ars teasers with cut markers are not treated as full articles`() {
        val longTeaser = "Длинный вводный текст статьи с Хабра, больше шестисот знаков, который заканчивается катом habracut и не является полной статьёй. ".repeat(7)
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel>
              <title>Habr</title>
              <item>
                <title>Статья с катом</title>
                <link>https://habr.com/ru/articles/1127416/</link>
                <description><![CDATA[<p>$longTeaser</p> <a href="https://habr.com/ru/articles/1127416/#habracut">Развернуть статью</a>]]></description>
              </item>
            </channel></rss>
        """.trimIndent()
        val feed = parser.parse(xml.toByteArray(), baseUrl = "https://habr.com/ru/rss/articles/")
        val item = feed.items.single()
        assertNull("тизер с #habracut не должен промоутиться в contentHtml", item.contentHtml)

        val arsHtml = "<p>${"Long Ars Technica intro paragraph. ".repeat(35)}</p>" +
            "<p><a href=\"https://arstechnica.com/ai/2027/01/test/\">Read full article</a></p>" +
            "<p><a href=\"https://arstechnica.com/ai/2027/01/test/#comments\">Comments</a></p>"
        assertTrue(Text.isTruncatedTeaserHtml(arsHtml))

        val vergeHtml = "<p>${"Long Verge intro paragraph. ".repeat(25)} …</p>" +
            "<p><a href=\"https://www.theverge.com/news/1\">Read the full story at The Verge.</a></p>"
        assertTrue(Text.isTruncatedTeaserHtml(vergeHtml))

        val fullHtml = "<p>${"Полноценная статья целиком без ката и ссылок на продолжение. ".repeat(20)}</p>"
        assertFalse(Text.isTruncatedTeaserHtml(fullHtml))
    }
}
