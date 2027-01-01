package io.github.agaruppa.minisnews.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Экстрактор полного текста (этап 3, п.1) на реальных страницах корпуса из
 * `app/src/test/resources/pages/` (9to5mac, appleinsider, macrumors, theverge, xakep —
 * сохранённые страницы статей владельца, содержимое `<script>`/`<style>` вычищено,
 * вёрстка и классы настоящие).
 */
class ArticleExtractorTest {

    private fun page(name: String): String =
        javaClass.getResourceAsStream("/pages/$name.html")!!
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    private fun extract(name: String, url: String = "https://example.org/article") =
        ArticleExtractor.extract(page(name), url) ?: error("экстрактор вернул null для $name")

    @Test
    fun nineToFiveMacTitleTextAndNoAds() {
        val e = extract("9to5mac", "https://9to5mac.com/2026/11/26/sketchy-suggestion-of-ceramic-iphone-20-pro/")
        assertEquals("Sketchy suggestion of ceramic iPhone 20 Pro", e.title)
        assertTrue("текст статьи достаточно длинный", e.contentText.length > 300)
        assertTrue(e.contentText.contains("ceramic edition of the iPhone 20 Pro"))
        assertFalse("бейдж предпочтительного источника вырезан", e.contentHtml.contains("google-preferred"))
        assertFalse("реклама вырезана", e.contentHtml.contains("adsbygoogle"))
        assertFalse("скриптов в теле нет", e.contentHtml.contains("<script"))
        assertFalse("навигации нет", e.contentHtml.contains("<nav"))
        assertTrue("блоки читалки построены", e.blocks.isNotEmpty())
    }

    @Test
    fun appleInsiderKeepsRussianBody() {
        val e = extract("appleinsider", "https://appleinsider.ru/ios/raskryta-pervaya-funkcziya-ios-28.html")
        assertTrue(e.title!!.startsWith("Первые подробности об iOS 28"))
        assertTrue(e.contentText.length > 1000)
        assertTrue(e.contentText.contains("экраном блокировки iPhone"))
        assertFalse(e.contentHtml.contains("<footer"))
        assertFalse(e.contentHtml.contains("<aside"))
        assertTrue("картинки статьи найдены", e.images.isNotEmpty())
    }

    @Test
    fun macRumorsDropsAffiliateAndKeepsDeals() {
        val e = extract("macrumors", "https://www.macrumors.com/2026/11/26/macbook-air-black-friday-deals-3/")
        assertEquals("MacBook Air Black Friday Deals Now Live With Massive \$399 Savings", e.title)
        assertTrue(e.contentText.contains("MacBook Air"))
        assertTrue(e.contentText.length > 300)
        assertFalse(e.contentHtml.contains("<header"))
    }

    @Test
    fun wylsaExtractsArticleBody() {
        val e = extract("wylsa", "https://wylsa.com/populyarnyj-menedzher-parolej-1password-byl-vzloman-no-ne-sovsem/")
        assertTrue(e.title!!.contains("1Password"))
        assertTrue("текст статьи собран", e.contentText.length > 300)
        assertTrue(e.contentText.contains("хакер скомпрометировал данные их сотрудника"))
        assertFalse("скриптов нет", e.contentHtml.contains("<script"))
    }

    @Test
    fun xakepDropsSidebarAndPaywallBlocks() {
        val e = extract("xakep", "https://xakep.ru/2026/11/26/cia-hack/")
        assertTrue(e.title!!.contains("ЦРУ"))
        assertTrue(e.contentText.length > 800)
        assertTrue(e.contentText.contains("Центрального разведывательного управления"))
        assertFalse("подписка/журналы из сайдбара не попали", e.contentText.contains("Четыре толстых бумажных журнала"))
        assertFalse(e.contentHtml.contains("<aside"))
    }

    @Test
    fun imagesFromBodyOnlyAndNoTrackers() {
        val e = extract("9to5mac", "https://9to5mac.com/2026/11/26/sketchy-suggestion-of-ceramic-iphone-20-pro/")
        for (img in e.images) {
            assertFalse("пиксель-трекер не должен попасть: $img", img.contains("google-analytics"))
            assertFalse("счётчик не должен попасть: $img", img.contains("yandex.ru/watch"))
            assertFalse("рекламная сеть не должна попасть: $img", img.contains("doubleclick"))
            assertFalse("data: не должен попасть: $img", img.startsWith("data:"))
            assertTrue("адрес картинки абсолютный: $img", img.startsWith("http"))
        }
        // и в блоках читалки тоже
        val images = e.blocks.filterIsInstance<ArticleBlock.Image>()
        for (b in images) {
            assertFalse(b.url.contains("doubleclick"))
            assertTrue(b.url.startsWith("http"))
        }
    }

    @Test
    fun tinyAndIconImagesAreRejected() {
        val html = """
            <html><head><title>Тест</title></head><body>
            <article>
              <h1>Заголовок статьи</h1>
              <p>Первый абзац достаточно длинный, чтобы статья считалась настоящей, с запятыми, словами и смыслом.</p>
              <img src="https://example.org/pixel.gif" width="1" height="1">
              <img src="https://example.org/icon.svg" width="32" height="32" alt="icon">
              <img src="https://example.org/logo.png" alt="Логотип сайта" width="400" height="200">
              <img src="https://example.org/banner.jpg" width="728" height="90">
              <img src="https://ads.doubleclick.net/ad.jpg" width="600" height="400">
              <img src="https://cdn.example.org/photo-800.jpg" width="800" height="600" alt="Фото из статьи">
              <p>Второй абзац, тоже длинный и содержательный, с продолжением мысли и деталями.</p>
            </article>
            </body></html>
        """.trimIndent()
        val e = ArticleExtractor.extract(html, "https://example.org/a")!!
        assertEquals(listOf("https://cdn.example.org/photo-800.jpg"), e.images)
    }

    @Test
    fun picksMainContentOverNavigationAndComments() {
        val html = """
            <html><head><title>Сайт — Заголовок статьи</title></head><body>
              <header><nav><a href="/">Главная</a><a href="/x">Раздел</a></nav></header>
              <main>
                <article class="post">
                  <h1>Настоящий заголовок</h1>
                  <p>Первый абзац настоящей статьи, в котором много слов, запятых, и он длиннее всего остального.</p>
                  <p>Второй абзац настоящей статьи, продолжающий мысль первого абзаца и добавляющий подробности.</p>
                  <div class="ad-container"><p>Реклама: купите слона со скидкой, только сегодня, успейте заказать!</p></div>
                  <p>Третий абзац настоящей статьи, завершающий материал.</p>
                </article>
              </main>
              <aside class="sidebar"><p>Свежие новости: ещё десять ссылок на другие материалы сайта.</p></aside>
              <section id="comments"><p>Комментарий читателя: автор ничего не понимает, всё было иначе.</p></section>
              <footer><p>© 2026 Сайт. Все права защищены.</p></footer>
            </body></html>
        """.trimIndent()
        val e = ArticleExtractor.extract(html, "https://example.org/a")!!
        assertEquals("Настоящий заголовок", e.title)
        assertTrue(e.contentText.contains("Первый абзац настоящей статьи"))
        assertTrue(e.contentText.contains("Третий абзац настоящей статьи"))
        assertFalse("реклама вырезана", e.contentText.contains("купите слона"))
        assertFalse("комментарии не попали", e.contentText.contains("Комментарий читателя"))
        assertFalse("подвал не попал", e.contentText.contains("Все права защищены"))
        assertFalse("боковая колонка не попала", e.contentText.contains("ещё десять ссылок"))
    }

    @Test
    fun fallsBackToLargestTextBlockWhenNoSemanticTags() {
        val html = """
            <html><head><title>Без разметки</title></head><body>
              <div class="wrapper">
                <div class="tiny">Меню: Главная Новости Контакты</div>
                <div class="story">
                  <p>Первый абзац статьи без семантических тегов, но с большим количеством текста, запятыми и деталями.</p>
                  <p>Второй абзац той же статьи, продолжающий рассказ и добавляющий новые подробности.</p>
                  <p>Третий абзац, в котором автор подводит итог и делает выводы.</p>
                </div>
                <div class="tiny">Реклама</div>
              </div>
            </body></html>
        """.trimIndent()
        val e = ArticleExtractor.extract(html, "https://example.org/a")!!
        assertTrue(e.contentText.contains("Первый абзац статьи без семантических тегов"))
        assertTrue(e.contentText.contains("Третий абзац"))
        assertFalse(e.contentText.contains("Меню: Главная"))
    }

    @Test
    fun emptyOrNonArticlePageReturnsNull() {
        assertEquals(null, ArticleExtractor.extract("<html><body></body></html>", "https://example.org/"))
        assertEquals(null, ArticleExtractor.extract("не html вовсе", "https://example.org/"))
    }

    @Test
    fun duplicateTitleHeadingRemovedFromBody() {
        val html = """
            <html><head><title>Дубль</title></head><body><article>
              <h1>Заголовок статьи</h1>
              <p>Первый абзац текста статьи, длинный и осмысленный, с деталями.</p>
              <p>Второй абзац текста статьи, тоже длинный и осмысленный.</p>
            </article></body></html>
        """.trimIndent()
        val e = ArticleExtractor.extract(html, "https://example.org/a")!!
        val headings = e.blocks.filterIsInstance<ArticleBlock.Heading>()
        assertTrue("заголовок не дублируется в теле", headings.none { it.runs.joinToString("") { r -> r.text }.contains("Заголовок статьи") })
    }

    @Test
    fun charsetFromMetaIsRespected() {
        // страница в windows-1251: без учёта <meta charset> текст превратится в кракозябры
        val text = "Привет, это тест кодировки"
        val bytes = text.toByteArray(charset("windows-1251"))
        val html = "<html><head><meta charset=\"windows-1251\"></head><body><p>$text</p></body></html>"
        val charset = io.github.agaruppa.minisnews.net.PageFetcher.charsetOf(
            html.toByteArray(charset("windows-1251")),
            "text/html",
        )
        assertEquals("windows-1251", charset.name().lowercase())
        assertNotNull(bytes)
    }

    @Test
    fun jsonLdArticleBodyRescuesJsShellPage() {
        val body = "Первый длинный абзац статьи из JSON-LD, который присутствует даже на SPA-странице без серверного рендера DOM.\n\n" +
            "Второй абзац с подробностями, фактами, запятыми и числами, чтобы длина уверенно превышала порог."
        val html = """
            <html>
              <head>
                <title>SPA Сайт</title>
                <meta property="og:image" content="https://cdn.example.org/hero.jpg">
                <script type="application/ld+json">
                {
                  "@context": "https://schema.org",
                  "@graph": [
                    { "@type": "WebSite", "name": "SPA Сайт" },
                    {
                      "@type": "NewsArticle",
                      "headline": "Заголовок из JSON-LD",
                      "articleBody": "${body.replace("\n", "\\n")}",
                      "image": { "@type": "ImageObject", "url": "https://cdn.example.org/ld-hero.jpg" }
                    }
                  ]
                }
                </script>
              </head>
              <body><div id="root">Загрузка…</div></body>
            </html>
        """.trimIndent()
        val e = ArticleExtractor.extract(html, "https://example.org/spa-news")!!
        assertEquals("Заголовок из JSON-LD", e.title)
        assertTrue(e.contentText.contains("Первый длинный абзац статьи из JSON-LD"))
        assertTrue(e.contentText.contains("Второй абзац с подробностями"))
        assertEquals(listOf("https://cdn.example.org/ld-hero.jpg"), e.images)
    }

    @Test
    fun divWithBrLayoutWithoutParagraphTagsIsExtracted() {
        val html = """
            <html><head><title>Старый сайт</title></head><body>
              <div class="sidebar"><a href="/1">Новость 1</a><a href="/2">Новость 2</a></div>
              <div class="js-mediator-article">
                <h1>Статья на дивах</h1>
                Первый большой абзац статьи без тега p, зато с запятыми, подробностями и длинным осмысленным текстом для читателя.<br><br>
                Второй большой абзац после двойного переноса строки, который продолжает рассказ и раскрывает тему.<br><br>
                <img src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///ywAAAAAAQABAAACAUwAOw=="><noscript><img src="https://cdn.example.org/photo.jpg" width="800" height="500"></noscript>
                Третий абзац после картинки из noscript.
              </div>
              <div style="display:none">Скрытый мусорный текст для ботов и диалогов.</div>
            </body></html>
        """.trimIndent()
        val e = ArticleExtractor.extract(html, "https://example.org/old")!!
        assertTrue(e.contentText.contains("Первый большой абзац статьи без тега p"))
        assertTrue(e.contentText.contains("Второй большой абзац после двойного переноса"))
        assertTrue(e.contentText.contains("Третий абзац после картинки"))
        assertFalse("скрытый блок вырезан", e.contentText.contains("Скрытый мусорный текст"))
        assertEquals(listOf("https://cdn.example.org/photo.jpg"), e.images)
    }

    @Test
    fun descendKeepsLeadParagraphInSiblingBlock() {
        val html = """
            <html><head><title>Лид и тело</title></head><body>
              <article>
                <div class="lead">
                  <p>Очень важный вводный абзац статьи, который лежит в отдельном блоке перед основным телом и не должен потеряться при спуске.</p>
                </div>
                <div class="article-body">
                  <p>${"Длинный основной абзац статьи с деталями, фактами и запятыми, который занимает большую часть текста. ".repeat(6)}</p>
                  <p>${"Второй длинный основной абзац статьи с выводами, цифрами и дополнительным контекстом. ".repeat(6)}</p>
                </div>
              </article>
            </body></html>
        """.trimIndent()
        val e = ArticleExtractor.extract(html, "https://example.org/lead")!!
        assertTrue("лид сохранён", e.contentText.contains("Очень важный вводный абзац"))
        assertTrue("основное тело сохранено", e.contentText.contains("Длинный основной абзац"))
    }

    @Test
    fun ampUrlOfFindsAndResolvesAmpLink() {
        val html = """
            <html><head>
              <link rel="canonical" href="https://example.org/news/42">
              <link rel="amphtml" href="/amp/news/42">
            </head><body></body></html>
        """.trimIndent()
        assertEquals("https://example.org/amp/news/42", ArticleExtractor.ampUrlOf(html, "https://example.org/news/42"))
    }

    @Test
    fun preservesArticleWrappedInFormTagLikeOpenNet() {
        val html = """
            <html><head><title>Релиз дистрибутива</title></head><body>
              <div class="dropdown-menu"><div class="menu-item">Информационное сотрудничество</div></div>
              <form action="/cat.cgi" method="POST">
                <input type="hidden" name="id" value="1">
                <table class="ttxt2">
                  <tr><td class="chtext" id="r_memo">
                    <p>Представлен выпуск дистрибутива EndeavourOS с новым ядром Linux, обновлённым инсталлятором и поддержкой Wayland.</p>
                    <p>В новой версии переработаны профили установки, улучшена работа с NVIDIA и добавлена настройка окружений рабочего стола.</p>
                    <ul>
                      <li>Ядро Linux обновлено до свежей стабильной ветки с улучшениями планировщика и файловых систем.</li>
                      <li>Инсталлятор Calamares получил упрощённый мастер разметки дисков и поддержку шифрования.</li>
                    </ul>
                  </td></tr>
                </table>
              </form>
            </body></html>
        """.trimIndent()
        val e = ArticleExtractor.extract(html, "https://www.opennet.ru/opennews/art.shtml?num=67047")!!
        assertTrue("текст из <form> сохранён: ${e.contentText}", e.contentText.contains("Представлен выпуск дистрибутива"))
        assertTrue("список изменений сохранён", e.contentText.contains("Инсталлятор Calamares"))
        assertFalse("меню не попало", e.contentText.contains("Информационное сотрудничество"))
    }

    @Test
    fun ignoresModalContentAndDiscussionWrapperLikeOverclockers() {
        val html = """
            <html><head><title>Новости игр</title></head><body>
              <div class="oc-material-discussion">
                <div class="sixteen wide column nl-text material-content">
                  <div class="fr-view">
                    <p>${"Команда разработчиков рассказала о планах на новую кампанию, балансных правках и обновлении редактора карт. ".repeat(4)}</p>
                    <p>${"Также были представлены подробности о новых объектах, улучшении генератора случайных карт и сроках тестирования. ".repeat(4)}</p>
                  </div>
                </div>
              </div>
              <div class="ui tiny modal">
                <div class="content">
                  <p>Данный сервис работает пока только для зарегистрированных пользователей. Регистрация займет у вас всего 5 минут, но вы получите доступ к дополнительным функциям и скрытым разделам сайта.</p>
                </div>
              </div>
            </body></html>
        """.trimIndent()
        val e = ArticleExtractor.extract(html, "https://overclockers.ru/games/show/1/news")!!
        assertTrue("настоящая статья извлечена: ${e.contentText}", e.contentText.contains("Команда разработчиков рассказала"))
        assertFalse("модалка регистрации не перехватила статью", e.contentText.contains("только для зарегистрированных"))
    }
}
