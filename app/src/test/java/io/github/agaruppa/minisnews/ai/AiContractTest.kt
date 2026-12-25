package io.github.agaruppa.minisnews.ai

import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.TextRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ИИ-контракт (6.4) без сети: сборка входа из блоков, фильтр картинок, толерантный
 * разбор ответа (обёртки, мусор, битый JSON) и сборка блоков читалки обратно.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AiContractTest {

    private fun p(text: String) = ArticleBlock.Paragraph(listOf(TextRun(text)))

    private fun articleBlocks() = listOf(
        ArticleBlock.Heading(1, listOf(TextRun("Apple переписала уведомления"))),
        p("Первый абзац про уведомления в iOS."),
        ArticleBlock.Image("https://img.example.org/big.jpg", "Скриншот"),
        p("Второй абзац про то, как это работает."),
    )

    private val htmlWithDims = """
        <html><body>
          <img src="https://img.example.org/big.jpg" width="1200" height="675">
        </body></html>
    """.trimIndent()

    // --- разбор ответа ---------------------------------------------------------

    @Test
    fun parsesNormalResponse() {
        val raw = """
            {"title":"Apple переписала уведомления","blocks":[
              {"type":"text","text":"Первый абзац про уведомления в iOS."},
              {"type":"image","id":1},
              {"type":"text","text":"Второй абзац про то, как это работает."}],
             "keep_images":[1]}
        """.trimIndent()
        val out = AiContract.parse(raw)
        assertNotNull(out)
        assertEquals("Apple переписала уведомления", out!!.title)
        assertEquals(3, out.blocks.size)
        assertEquals(OutBlock.Img(1), out.blocks[1])
        assertEquals(listOf(1), out.keepImages)
    }

    @Test
    fun parsesResponseInJsonFence() {
        val raw = "```json\n{\"title\":\"Заголовок\",\"blocks\":[{\"type\":\"text\",\"text\":\"Текст\"}],\"keep_images\":[]}\n```"
        val out = AiContract.parse(raw)
        assertNotNull(out)
        assertEquals("Текст", (out!!.blocks.first() as OutBlock.Text).text)
    }

    @Test
    fun parsesResponseWithGarbageAround() {
        val raw = "Вот перевод:\n{\"title\":\"Т\",\"blocks\":[{\"type\":\"text\",\"text\":\"Абзац\"}],\"keep_images\":[]}\nГотово!"
        val out = AiContract.parse(raw)
        assertNotNull(out)
        assertEquals("Абзац", (out!!.blocks.first() as OutBlock.Text).text)
    }

    @Test
    fun brokenJsonGivesNull() {
        assertNull("обрезанный JSON", AiContract.parse("{\"title\":\"Т\",\"blocks\":[{\"type\":\"text\","))
        assertNull("вовсе не JSON", AiContract.parse("Извините, не могу помочь с этим запросом."))
        assertNull("пустая строка", AiContract.parse(""))
    }

    @Test
    fun jsonWithoutBlocksIsBroken() {
        assertNull(AiContract.parse("{\"title\":\"Только заголовок\"}"))
    }

    @Test
    fun jsonWithoutAnyTextBlockIsBroken() {
        assertNull(AiContract.parse("{\"title\":\"Т\",\"blocks\":[{\"type\":\"image\",\"id\":1}],\"keep_images\":[1]}"))
    }

    @Test
    fun emptyKeepImagesMeansNoImages() {
        val raw = "{\"title\":\"Т\",\"blocks\":[{\"type\":\"text\",\"text\":\"Абзац\"},{\"type\":\"image\",\"id\":1}],\"keep_images\":[]}"
        val out = AiContract.parse(raw)!!
        assertTrue(out.keepImages.isEmpty())
    }

    @Test
    fun missingKeepImagesTreatedAsEmpty() {
        val raw = "{\"title\":\"Т\",\"blocks\":[{\"type\":\"text\",\"text\":\"Абзац\"}]}"
        val out = AiContract.parse(raw)!!
        assertTrue(out.keepImages.isEmpty())
    }

    @Test
    fun extractJsonCutsFenceAndProse() {
        val json = AiContract.extractJson("```json\n{\"a\":1}\n```")
        assertEquals("{\"a\":1}", json)
        assertEquals("{\"a\":2}", AiContract.extractJson("до {\"a\":2} после"))
    }

    // --- сборка блоков обратно -------------------------------------------------

    @Test
    fun renderKeepsTextOrderAndHeadingKind() {
        val input = AiContract.buildInput("Apple переписала уведомления", articleBlocks(), htmlWithDims, "https://example.org/a")
        val out = TranslationOutput(
            title = "Apple переписала уведомления",
            blocks = listOf(
                OutBlock.Text("Apple переписала уведомления"),
                OutBlock.Text("Первый абзац про уведомления в iOS."),
                OutBlock.Img(1),
                OutBlock.Text("Второй абзац про то, как это работает."),
            ),
            keepImages = listOf(1),
        )
        val blocks = AiContract.render(input, out)
        assertEquals(4, blocks.size)
        assertTrue("заголовок остался заголовком", blocks[0] is ArticleBlock.Heading)
        assertTrue(blocks[1] is ArticleBlock.Paragraph)
        val img = blocks[2] as ArticleBlock.Image
        assertEquals("https://img.example.org/big.jpg", img.url)
        assertEquals("Скриншот", img.alt)
    }

    @Test
    fun renderDropsImagesNotInKeepList() {
        val input = AiContract.buildInput("Заголовок", articleBlocks(), htmlWithDims, "https://example.org/a")
        val out = TranslationOutput(
            title = "Заголовок",
            blocks = listOf(OutBlock.Text("Абзац"), OutBlock.Img(1)),
            keepImages = emptyList(),
        )
        val blocks = AiContract.render(input, out)
        assertTrue("картинки без keep_images не показываем", blocks.none { it is ArticleBlock.Image })
    }

    @Test
    fun renderIgnoresUnknownImageId() {
        val input = AiContract.buildInput("Заголовок", articleBlocks(), htmlWithDims, "https://example.org/a")
        val out = TranslationOutput(
            title = "Заголовок",
            blocks = listOf(OutBlock.Text("Абзац"), OutBlock.Img(99)),
            keepImages = listOf(99),
        )
        val blocks = AiContract.render(input, out)
        assertEquals("несуществующий id молча отброшен", 1, blocks.size)
        assertEquals("Абзац", AiContract.textOf(blocks[0]))
    }

    // --- сборка входа ----------------------------------------------------------

    @Test
    fun buildInputMakesJsonWithTitleTextsAndImages() {
        val input = AiContract.buildInput("Заголовок", articleBlocks(), htmlWithDims, "https://example.org/a")
        assertEquals("Заголовок", input.title)
        assertEquals("два текстовых блока", 3, input.texts.size)
        assertEquals("одна картинка-кандидат", 1, input.images.size)
        assertEquals(1, input.images.first().id)
        assertEquals(1200, input.images.first().w)
        assertEquals(675, input.images.first().h)
        assertTrue(input.json.contains("\"type\":\"image\""))
        assertTrue(input.json.contains("\"type\":\"text\""))
        assertTrue(input.json.contains("\"images\""))
        assertTrue("вход содержит id картинки", input.json.contains("\"id\":1"))
        assertTrue("знаки считаются по тексту и заголовку", input.chars > 50)
        assertTrue(input.entries.any { it is InputEntry.Img })
    }

    @Test
    fun buildInputSkipsSmallImages() {
        val html = """<html><body><img src="https://img.example.org/big.jpg" width="90" height="675"></body></html>"""
        val input = AiContract.buildInput("Заголовок", articleBlocks(), html, "https://example.org/a")
        assertTrue("картинка меньше 100px по стороне отброшена", input.images.isEmpty())
        assertFalse(input.json.contains("\"type\":\"image\""))
    }

    @Test
    fun buildInputSkipsDataUrlImages() {
        val blocks = listOf(p("Абзац текста статьи."), ArticleBlock.Image("data:image/png;base64,iVBORw0KGgo=", null))
        val input = AiContract.buildInput("Заголовок", blocks, null, null)
        assertTrue("data:-URL не отправляем", input.images.isEmpty())
    }

    @Test
    fun buildInputSkipsAdDomainImages() {
        val blocks = listOf(
            p("Абзац текста статьи."),
            ArticleBlock.Image("https://ads.doubleclick.net/banner.jpg", null),
            ArticleBlock.Image("https://www.google-analytics.com/collect.gif", null),
        )
        val input = AiContract.buildInput("Заголовок", blocks, null, null)
        assertTrue("рекламные домены отброшены: ${input.images.map { it.url }}", input.images.isEmpty())
    }

    @Test
    fun buildInputKeepsNormalImageWithNearText() {
        val blocks = listOf(p("Подпись перед картинкой."), ArticleBlock.Image("https://cdn.example.org/photo.jpg", "Фото"))
        val input = AiContract.buildInput("Заголовок", blocks, null, null)
        assertEquals(1, input.images.size)
        assertEquals("https://cdn.example.org/photo.png".replace("png", "jpg"), input.images.first().url)
        assertTrue(input.images.first().near!!.contains("Подпись перед картинкой"))
        assertNull("размеров нет — null", input.images.first().w)
    }

    @Test
    fun systemPromptAsksForJsonOnlyWithoutSchema() {
        val prompt = AiContract.systemPrompt("русский (ru)", clean = true)
        assertTrue(prompt.contains("русский (ru)"))
        assertTrue(prompt.contains("ТОЛЬКО JSON"))
        assertTrue("очистка упомянута", prompt.contains("рекламу"))
        assertFalse("никакого json_schema", prompt.contains("json_schema"))
        assertFalse("никакого structured output", prompt.contains("response_format"))
    }

    @Test
    fun systemPromptWithoutCleaningDoesNotAskToDropText() {
        val prompt = AiContract.systemPrompt("английский (en)", clean = false)
        assertTrue(prompt.contains("ничего не выбрасывай"))
        assertFalse(prompt.contains("вычисти статью"))
    }
}
