package io.github.agaruppa.minisnews.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HTML → блоки читалки (3.2): абзацы, заголовки, списки, цитаты, картинки, ссылки,
 * жирный/курсив. Без Android — чистый JVM.
 */
class ArticleBlocksTest {

    @Test
    fun parsesParagraphsHeadingsListsQuotes() {
        val html = """
            <div>
              <h2>Подзаголовок</h2>
              <p>Первый <b>жирный</b> абзац со <a href="https://example.org/x">ссылкой</a>.</p>
              <p>Второй абзац, <i>курсив</i>.</p>
              <ul><li>Пункт один</li><li>Пункт два</li></ul>
              <ol><li>Шаг первый</li><li>Шаг второй</li></ol>
              <blockquote>Цитата дня</blockquote>
            </div>
        """.trimIndent()
        val blocks = ArticleBlocks.fromHtml(html, "https://example.org/article")

        val heading = blocks.filterIsInstance<ArticleBlock.Heading>().single()
        assertEquals(2, heading.level)
        assertEquals("Подзаголовок", heading.runs.joinToString("") { it.text })

        val paragraphs = blocks.filterIsInstance<ArticleBlock.Paragraph>()
        assertEquals(2, paragraphs.size)
        val first = paragraphs[0].runs
        assertTrue(first.any { it.text.contains("жирный") && it.bold })
        val link = first.single { it.linkUrl != null }
        assertEquals("https://example.org/x", link.linkUrl)
        assertEquals("ссылкой", link.text)
        assertTrue(paragraphs[1].runs.any { it.text.contains("курсив") && it.italic })

        val items = blocks.filterIsInstance<ArticleBlock.ListItem>()
        assertEquals(4, items.size)
        assertEquals(listOf("Пункт один", "Пункт два"), items.filter { !it.ordered }.map { it.runs.joinToString("") { r -> r.text } })
        assertEquals(listOf(1, 2), items.filter { it.ordered }.map { it.number })
        assertEquals("Шаг первый", items.filter { it.ordered }.first().runs.joinToString("") { it.text })

        val quote = blocks.filterIsInstance<ArticleBlock.Quote>().single()
        assertEquals("Цитата дня", quote.runs.joinToString("") { it.text })
    }

    @Test
    fun imagesAreBlocksAndRelativeUrlsResolved() {
        val html = """
            <p>Текст до картинки.</p>
            <img src="/img/photo.jpg" alt="Фото">
            <p>Текст после.</p>
            <img src="data:image/png;base64,AAAA">
            <img src="https://cdn.example.org/b.png">
        """.trimIndent()
        val blocks = ArticleBlocks.fromHtml(html, "https://example.org/news/1")
        val images = blocks.filterIsInstance<ArticleBlock.Image>()
        assertEquals(listOf("https://example.org/img/photo.jpg", "https://cdn.example.org/b.png"), images.map { it.url })
        assertEquals("Фото", images.first().alt)
        // data: URL не тащим в список картинок
        assertFalse(images.any { it.url.startsWith("data:") })
    }

    @Test
    fun inlineImageInsideParagraphBecomesSeparateBlock() {
        val html = "<p>До <img src=\"https://example.org/i.png\"> после</p>"
        val blocks = ArticleBlocks.fromHtml(html, null)
        assertEquals(1, blocks.filterIsInstance<ArticleBlock.Image>().size)
        assertEquals(1, blocks.filterIsInstance<ArticleBlock.Paragraph>().size)
    }

    @Test
    fun plainTextJoinsBlocksForSearch() {
        val html = "<h3>Заголовок</h3><p>Первый абзац.</p><p>Второй абзац.</p>"
        val text = ArticleBlocks.plainTextFromHtml(html, null)
        assertEquals("Заголовок\n\nПервый абзац.\n\nВторой абзац.", text)
    }

    @Test
    fun blankAndBrokenHtmlGiveEmptyList() {
        assertTrue(ArticleBlocks.fromHtml(null, null).isEmpty())
        assertTrue(ArticleBlocks.fromHtml("   ", null).isEmpty())
        assertTrue(ArticleBlocks.fromHtml("<p></p><div> </div>", null).isEmpty())
        assertEquals("", ArticleBlocks.plainTextFromHtml(null, null))
    }

    @Test
    fun scriptAndStyleAreDropped() {
        val html = "<style>.a{color:red}</style><script>alert(1)</script><p>Только текст</p>"
        val blocks = ArticleBlocks.fromHtml(html, null)
        val text = blocks.joinToString(" ") { b ->
            when (b) {
                is ArticleBlock.Paragraph -> b.runs.joinToString("") { it.text }
                is ArticleBlock.Heading -> b.runs.joinToString("") { it.text }
                is ArticleBlock.Quote -> b.runs.joinToString("") { it.text }
                is ArticleBlock.ListItem -> b.runs.joinToString("") { it.text }
                is ArticleBlock.Image -> ""
            }
        }
        assertEquals("Только текст", text.trim())
    }

    @Test
    fun plainTextBecomesParagraphBlocks() {
        // Текстовый контент из ленты (без HTML) — источник блоков для статьи без article_bodies.
        val text = "Первый абзац текста из ленты.\n\n  Второй   абзац,\nс переносом строки.\n   \n"
        val blocks = ArticleBlocks.fromPlainText(text)
        assertEquals(3, blocks.size)
        val texts = blocks.map { (it as ArticleBlock.Paragraph).runs.joinToString("") { run -> run.text } }
        assertEquals("Первый абзац текста из ленты.", texts[0])
        assertEquals("Второй абзац,", texts[1])
        assertEquals("с переносом строки.", texts[2])
    }

    @Test
    fun blankPlainTextGivesEmptyList() {
        assertTrue(ArticleBlocks.fromPlainText(null).isEmpty())
        assertTrue(ArticleBlocks.fromPlainText("   \n  \n").isEmpty())
    }
}
