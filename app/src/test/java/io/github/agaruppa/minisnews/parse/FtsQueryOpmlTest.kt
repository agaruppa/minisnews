package io.github.agaruppa.minisnews.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Запрос к FTS4 и OPML (3.3, 3.4). */
class FtsQueryOpmlTest {

    @Test
    fun ftsQueryQuotesWordsAndAddsPrefix() {
        assertEquals("привет*", FtsQuery.build("привет"))
        assertEquals("привет* AND мир*", FtsQuery.build("  привет   мир "))
        assertEquals("привет* AND мир*", FtsQuery.build("привет мир привет"))
        // операторы FTS не проходят
        assertEquals("слово* AND \"or\"", FtsQuery.build("\"слово*\" OR ()"))
        assertEquals("a1*", FtsQuery.build("a1"))
    }

    @Test
    fun emptyOrPunctuationOnlyQueryIsNull() {
        assertNull(FtsQuery.build(null))
        assertNull(FtsQuery.build(""))
        assertNull(FtsQuery.build("   "))
        assertNull(FtsQuery.build("\"*() - :"))
    }

    @Test
    fun opmlParsesFoldersAndFeeds() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <head><title>Мои подписки</title></head>
              <body>
                <outline text="Без папки" type="rss" xmlUrl="https://a.example/rss" htmlUrl="https://a.example/"/>
                <outline text="Технологии" title="Технологии">
                  <outline text="Хабр" type="rss" xmlUrl="https://habr.com/ru/rss/all/all/"/>
                  <outline text="Вложенная">
                    <outline text="Внутри" xmlUrl="https://deep.example/rss"/>
                  </outline>
                </outline>
              </body>
            </opml>
        """.trimIndent()
        val list = Opml.parse(xml)
        assertEquals(3, list.size)
        assertEquals("https://a.example/rss", list[0].xmlUrl)
        assertEquals("Без папки", list[0].title)
        assertNull(list[0].folder)
        assertEquals("https://a.example/", list[0].htmlUrl)
        assertEquals("Хабр", list[1].title)
        assertEquals("Технологии", list[1].folder)
        assertEquals("Вложенная", list[2].folder)
        assertEquals("Внутри", list[2].title)
    }

    @Test
    fun opmlExportRoundTrips() {
        val folders = listOf(
            io.github.agaruppa.minisnews.data.db.FolderEntity(id = 1, name = "Технологии", position = 0),
        )
        val feeds = listOf(
            io.github.agaruppa.minisnews.data.db.FeedEntity(
                id = 1, url = "https://habr.com/ru/rss/all/all/", title = "Хабр & Ко",
                siteUrl = "https://habr.com/", folderId = 1,
            ),
            io.github.agaruppa.minisnews.data.db.FeedEntity(
                id = 2, url = "https://b.example/rss", title = "Без папки", siteUrl = null, folderId = null,
            ),
        )
        val xml = io.github.agaruppa.minisnews.data.OpmlMapper.export(folders, feeds, "Minis News")
        assertTrue(xml.contains("<opml version=\"2.0\">"))
        assertTrue(xml.contains("Хабр &amp; Ко"))

        val back = Opml.parse(xml)
        assertEquals(2, back.size)
        assertEquals(setOf("https://habr.com/ru/rss/all/all/", "https://b.example/rss"), back.map { it.xmlUrl }.toSet())
        assertEquals("Технологии", back.single { it.xmlUrl.contains("habr") }.folder)
        assertNull(back.single { it.xmlUrl.contains("b.example") }.folder)
        assertEquals("Хабр & Ко", back.single { it.xmlUrl.contains("habr") }.title)
    }

    @Test
    fun brokenOpmlGivesEmptyList() {
        assertTrue(Opml.parse("").isEmpty())
        assertTrue(Opml.parse("не xml вовсе").isEmpty())
    }
}
