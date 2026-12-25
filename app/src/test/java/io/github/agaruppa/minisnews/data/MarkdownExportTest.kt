package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.TextRun
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Экспорт статьи в Markdown (3.1, этап 6c): front matter, экранирование, имя файла,
 * статья без тела, пустые поля. Чистый JVM-тест, без Android.
 */
class MarkdownExportTest {

    private val zone = ZoneId.of("UTC")
    private val at = 1_800_000_000_000L // 2027-01-15T08:00:00Z

    private fun article(
        title: String? = "Как читать RSS",
        feed: String? = "Канал",
        author: String? = "Иван Петров",
        publishedAt: Long = at,
        url: String? = "https://example.org/a",
        starred: Boolean = true,
        blocks: List<ArticleBlock> = emptyList(),
        plain: String? = null,
    ) = MarkdownArticle(title, feed, author, publishedAt, url, starred, blocks, plain)

    @Test
    fun frontMatterHasSixFieldsInOrder() {
        val md = MarkdownExport.article(article(), zone)
        val lines = md.lines()
        assertEquals("---", lines[0])
        assertEquals("title: \"Как читать RSS\"", lines[1])
        assertEquals("feed: \"Канал\"", lines[2])
        assertEquals("author: \"Иван Петров\"", lines[3])
        assertEquals("published: \"2027-01-15T08:00:00Z\"", lines[4])
        assertEquals("url: \"https://example.org/a\"", lines[5])
        assertEquals("starred: true", lines[6])
        assertEquals("---", lines[7])
    }

    @Test
    fun starredFalseIsWrittenAsYamlBoolean() {
        val md = MarkdownExport.frontMatter(article(starred = false), zone)
        assertTrue(md.contains("starred: false\n"))
        assertFalse(md.contains("\"false\""))
    }

    @Test
    fun emptyFieldsBecomeEmptyQuotedStrings() {
        val md = MarkdownExport.article(
            article(title = null, feed = "  ", author = null, publishedAt = 0, url = null),
            zone,
        )
        assertTrue(md.contains("title: \"\"\n"))
        assertTrue(md.contains("feed: \"\"\n"))
        assertTrue(md.contains("author: \"\"\n"))
        assertTrue(md.contains("published: \"\"\n"))
        assertTrue(md.contains("url: \"\"\n"))
        assertEquals("без тела файл — только front matter", 8, md.trimEnd('\n').lines().size)
    }

    @Test
    fun quotesAndNewlinesInTitleDoNotBreakFrontMatter() {
        val md = MarkdownExport.frontMatter(article(title = "Он сказал \"да\"\nи ушёл"), zone)
        assertTrue(md.contains("title: \"Он сказал \\\"да\\\" и ушёл\"\n"))
        assertEquals("front matter остаётся восемью строками", 8, md.trimEnd('\n').lines().size)
    }

    @Test
    fun articleWithoutBodyHasNoTrailingGarbage() {
        val md = MarkdownExport.article(article(plain = "   "), zone)
        assertTrue(md.endsWith("---\n"))
        assertFalse("нет пустых абзацев", md.contains("---\n\n\n"))
    }

    @Test
    fun plainTextFallsBackToParagraphs() {
        val md = MarkdownExport.article(article(plain = "Первый абзац.\n\nВторой абзац."), zone)
        assertTrue(md.endsWith("---\n\nПервый абзац.\n\nВторой абзац.\n"))
    }

    @Test
    fun blocksBecomeMarkdownWithImagesAsLinks() {
        val blocks = listOf(
            ArticleBlock.Heading(2, listOf(TextRun("Подзаголовок"))),
            ArticleBlock.Paragraph(listOf(TextRun("Обычный "), TextRun("жирный", bold = true))),
            ArticleBlock.Paragraph(listOf(TextRun("ссылка", linkUrl = "https://example.org/x"))),
            ArticleBlock.ListItem(listOf(TextRun("пункт")), ordered = false, number = null),
            ArticleBlock.ListItem(listOf(TextRun("второй")), ordered = true, number = 2),
            ArticleBlock.Quote(listOf(TextRun("цитата"))),
            ArticleBlock.Image("https://example.org/pic.jpg", "Схема"),
        )
        val body = MarkdownExport.blocks(blocks)
        assertTrue(body.contains("## Подзаголовок"))
        assertTrue(body.contains("Обычный **жирный**"))
        assertTrue(body.contains("[ссылка](https://example.org/x)"))
        assertTrue(body.contains("- пункт"))
        assertTrue(body.contains("2. второй"))
        assertTrue(body.contains("> цитата"))
        assertTrue("картинка — ссылкой, без скачивания", body.contains("![Схема](https://example.org/pic.jpg)"))
    }

    @Test
    fun markdownSpecialCharsInTextAreEscaped() {
        val body = MarkdownExport.blocks(
            listOf(ArticleBlock.Paragraph(listOf(TextRun("2 * 3 = 6 и _подчёркивание_ [не ссылка]"))))
        )
        assertTrue(body.contains("2 \\* 3 = 6"))
        assertTrue(body.contains("\\_подчёркивание\\_"))
        assertTrue(body.contains("\\[не ссылка\\]"))
    }

    @Test
    fun imageWithoutAltStillValid() {
        val body = MarkdownExport.blocks(listOf(ArticleBlock.Image("https://example.org/p.jpg", null)))
        assertEquals("![](https://example.org/p.jpg)\n", body)
    }

    @Test
    fun fileNameFromTitleAndDate() {
        // Транслитерации нет намеренно: кириллица в имени файла читается человеком.
        assertEquals("20270115-как-читать-rss.md", MarkdownExport.fileName("Как читать RSS", at, zone))
        assertEquals("как-читать-rss.md", MarkdownExport.fileName("Как читать RSS", 0, zone))
        assertEquals("20270115-article.md", MarkdownExport.fileName("   ", at, zone))
        assertEquals("article.md", MarkdownExport.fileName(null, 0, zone))
    }

    @Test
    fun fileNameStripsForbiddenCharactersAndLongTail() {
        val name = MarkdownExport.fileName("Отчёт: 100% / \"итог\"?  <да>|нет*", at, zone)
        assertTrue(name.startsWith("20270115-"))
        assertTrue(name.endsWith(".md"))
        for (bad in listOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')) {
            assertFalse("запрещённый знак $bad в имени", name.contains(bad))
        }
        assertTrue("длинный заголовок обрезан", name.length <= MarkdownExport.MAX_SLUG + 12)
        assertEquals("слаг не длиннее MAX_SLUG", MarkdownExport.MAX_SLUG, MarkdownExport.slug("я".repeat(200)).length)
    }

    @Test
    fun fileNameNeverCollidesInFolder() {
        assertEquals("a.md", MarkdownExport.uniqueName("a.md", emptySet()))
        assertEquals("a-2.md", MarkdownExport.uniqueName("a.md", setOf("a.md")))
        assertEquals("a-3.md", MarkdownExport.uniqueName("a.md", setOf("a.md", "a-2.md")))
        assertEquals("регистр не важен", "A-2.md", MarkdownExport.uniqueName("A.md", setOf("a.md")))
    }

    @Test
    fun folderLabelFromSafTreeUri() {
        assertEquals(
            "Documents/News",
            MarkdownExport.folderLabel(
                "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FNews"
            ),
        )
        assertEquals("", MarkdownExport.folderLabel(""))
        assertEquals("", MarkdownExport.folderLabel(null))
    }

    @Test
    fun exportReportSummary() {
        assertEquals("Сохранено 3, пропущено 1", ExportReport(saved = 3, skipped = 1).summary())
    }
}
