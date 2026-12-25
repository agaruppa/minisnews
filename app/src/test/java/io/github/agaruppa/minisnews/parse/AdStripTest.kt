package io.github.agaruppa.minisnews.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Своя очистка от рекламы (этап 3, п.2). Фрагменты взяты из реальных страниц корпуса
 * (`app/src/test/resources/pages/`: 9to5mac, appleinsider, macrumors, theverge, xakep) —
 * это куски вёрстки этих самых статей: бейдж «предпочтительный источник» Google,
 * блоки «Читайте также», подписки, баннеры, пиксели-трекеры.
 */
class AdStripTest {

    private fun strip(html: String) = AdStrip.strip(html)

    @Test
    fun removesGooglePreferredSourceBadge() {
        // 9to5mac.com: бейдж Google «предпочтительный источник» в шапке статьи
        val html = """
            <div class="post-content">
              <p>Основной абзац статьи, ради которого всё и читается.</p>
              <div class="google-preferred-source-badge">
                <a href="https://google.com/preferences/source?q=https://9to5mac.com" target="_blank">
                  <img src="https://9to5mac.com/wp-content/uploads/badge.svg" alt="Preferred Source" width="120" height="40">
                </a>
              </div>
              <p>Второй абзац статьи, тоже полезный.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse("бейдж google-preferred вырезан", out.contains("google-preferred-source-badge"))
        assertFalse("ссылка на preferences/source вырезана", out.contains("preferences/source"))
        assertTrue(out.contains("Основной абзац статьи"))
        assertTrue(out.contains("Второй абзац статьи"))
    }

    @Test
    fun removesLinkToGooglePreferencesSourceWithoutBadgeClass() {
        // Ссылка на google.com/preferences/source без говорящего класса — ловим по href
        val html = """
            <div class="entry">
              <p>Текст статьи про Apple и iOS.</p>
              <p><a href="https://www.google.com/preferences/source?q=appleinsider.ru">Мы в Google Новостях</a></p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse(out.contains("preferences/source"))
        assertFalse(out.contains("Мы в Google Новостях"))
        assertTrue(out.contains("Текст статьи про Apple и iOS"))
    }

    @Test
    fun removesAdContainersByClassAndId() {
        // типовые рекламные контейнеры российской и международной вёрстки
        val html = """
            <div class="entry-content">
              <p>Первый абзац про хакеров и ЦРУ.</p>
              <div class="ad-container ads-box" id="adfox-banner-1">
                <div class="advert"><span>Реклама. ООО «Ромашка»</span></div>
              </div>
              <ins class="adsbygoogle" data-ad-client="ca-pub-1234"></ins>
              <div id="div-gpt-ad-12345" class="banner-promo">
                <a href="https://adclick.example/promo">Купи слона</a>
              </div>
              <p>Второй абзац про уязвимости.</p>
              <div class="sponsored-block"><p>Партнёрский материал о кроссовках.</p></div>
              <p>Третий абзац, самый важный.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse(out.contains("adfox-banner-1"))
        assertFalse(out.contains("adsbygoogle"))
        assertFalse(out.contains("div-gpt-ad"))
        assertFalse(out.contains("Купи слона"))
        assertFalse(out.contains("Реклама. ООО"))
        assertFalse(out.contains("Партнёрский материал"))
        assertTrue(out.contains("Первый абзац про хакеров"))
        assertTrue(out.contains("Третий абзац, самый важный"))
    }

    @Test
    fun removesRelatedAndReadAlsoBlocks() {
        // «Читайте также» / related: и по классу, и по тексту (theverge/9to5mac-подобная вёрстка)
        val html = """
            <div class="article-body">
              <p>Абзац про GTA VI и Флориду, довольно длинный, чтобы его не тронуло.</p>
              <div class="related-posts">
                <h3>Читайте также</h3>
                <ul>
                  <li><a href="/a">Другая новость про Флориду</a></li>
                  <li><a href="/b">Третья новость про GTA</a></li>
                </ul>
              </div>
              <aside class="read-more">
                <a href="/c">Читать далее</a>
              </aside>
              <p>Финальный абзац статьи, где подводится итог.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse(out.contains("Читайте также"))
        assertFalse(out.contains("Другая новость про Флориду"))
        assertFalse(out.contains("Читать далее"))
        assertTrue(out.contains("Абзац про GTA VI"))
        assertTrue(out.contains("Финальный абзац статьи"))
    }

    @Test
    fun removesSubscriptionBlocks() {
        // подписки: newsletter, «поддержите редакцию», платный блок
        val html = """
            <div class="post-body">
              <p>Первый абзац материала про MacBook Air.</p>
              <div class="newsletter-signup">
                <p>Подпишитесь на нашу рассылку и получайте скидки!</p>
                <form><input type="email"><button>Подписаться</button></form>
              </div>
              <div class="subscribe-banner"><p>Оформите подписку за 99 ₽ в месяц.</p></div>
              <p>Второй абзац материала про скидки на MacBook.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse(out.contains("рассылку"))
        assertFalse(out.contains("Оформите подписку"))
        assertTrue(out.contains("Первый абзац материала про MacBook Air"))
        assertTrue(out.contains("Второй абзац материала про скидки"))
    }

    @Test
    fun removesTrackingPixelsAndAdImages() {
        val html = """
            <div class="content">
              <p>Текст статьи про новые iPhone.</p>
              <img src="https://www.google-analytics.com/collect?v=1&t=pageview" width="1" height="1">
              <img src="https://counter.yadro.ru/hit?r" width="1" height="1" alt="">
              <img src="https://mc.yandex.ru/watch/12345" width="2" height="2">
              <img src="https://example.org/banner-728.gif" width="728" height="90">
              <p>Ещё один абзац текста, чтобы статья осталась.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse("пиксель google-analytics", out.contains("google-analytics"))
        assertFalse("счётчик yadro", out.contains("yadro"))
        assertFalse("метрика", out.contains("mc.yandex.ru"))
        assertFalse("баннер 728x90", out.contains("banner-728"))
        assertTrue(out.contains("Текст статьи про новые iPhone"))
    }

    @Test
    fun removesEmptyBlocksAndComments() {
        val html = """
            <div class="content">
              <p>Живой абзац текста статьи.</p>
              <div class="spacer"></div>
              <p>&nbsp;</p>
              <div><span> </span></div>
              <!-- служебный комментарий вёрстки -->
              <p>Ещё живой абзац.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse("пустые блоки вычищены", out.contains("spacer"))
        assertFalse("комментарий вычищен", out.contains("служебный комментарий"))
        assertTrue(out.contains("Живой абзац текста статьи"))
        assertTrue(out.contains("Ещё живой абзац"))
    }

    @Test
    fun removesStructuralChromeAndJunkTags() {
        val html = """
            <div class="content">
              <nav><a href="/">Главная</a><a href="/news">Новости</a></nav>
              <header><h2>9to5Mac</h2></header>
              <script>window.ads = [];</script>
              <style>.ad { display: none }</style>
              <p>Абзац статьи, который нужен читателю.</p>
              <aside><p>Смотрите также: другие материалы.</p></aside>
              <footer><p>© 2026 9to5Mac. Все права защищены.</p></footer>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse(out.contains("Главная"))
        assertFalse(out.contains("window.ads"))
        assertFalse(out.contains("display: none"))
        assertFalse(out.contains("Все права защищены"))
        assertFalse(out.contains("Смотрите также"))
        assertTrue(out.contains("Абзац статьи, который нужен читателю"))
    }

    @Test
    fun keepsArticleWhenAlmostNothingButText() {
        // короткая статья: чистить нечего, текст остаётся целиком
        val html = "<div><p>Короткая заметка о погоде в Москве.</p><p>Второй абзац.</p></div>"
        val out = strip(html)
        assertTrue(out.contains("Короткая заметка о погоде в Москве"))
        assertTrue(out.contains("Второй абзац"))
    }

    @Test
    fun budgetGuardKeepsOriginalWhenCleanupEatsTooMuch() {
        // Вся вёрстка помечена как «promo» — чистить её целиком нельзя: теряем статью.
        val html = """
            <div class="promo-wrap">
              <p>Первый абзац большой статьи, которую нельзя потерять целиком.</p>
              <p>Второй абзац большой статьи, тоже довольно длинный и содержательный.</p>
              <p>Третий абзац большой статьи, где автор подводит итог всему сказанному.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertTrue("статья не должна исчезнуть целиком", out.contains("Первый абзац большой статьи"))
        assertTrue(out.contains("Третий абзац большой статьи"))
    }

    @Test
    fun disabledOptionsDoNothing() {
        val html = """<div class="content"><p>Текст.</p><div class="ad-container">Реклама</div></div>"""
        val out = AdStrip.strip(html, AdStripOptions(enabled = false))
        assertTrue(out.contains("ad-container"))
    }

    @Test
    fun stripsBlocksModelEmptiesAndImages() {
        val blocks = listOf(
            ArticleBlock.Paragraph(listOf(TextRun("Абзац живой"))),
            ArticleBlock.Paragraph(listOf(TextRun("   "))),
            ArticleBlock.Image("https://www.google-analytics.com/collect?v=1", null),
            ArticleBlock.Image("https://cdn.example.org/photo.jpg", "Фото"),
        )
        val out = AdStrip.stripBlocks(blocks)
        assertEquals(2, out.size)
        assertTrue(out[0] is ArticleBlock.Paragraph)
        assertTrue(out[1] is ArticleBlock.Image)
        assertEquals("https://cdn.example.org/photo.jpg", (out[1] as ArticleBlock.Image).url)
    }

    @Test
    fun noFalsePositiveOnReadableWords() {
        // «ad» внутри слов не должно считаться рекламой: header, shadow, reading, upload
        val html = """
            <div class="content">
              <div class="header-block"><p>Заголовок материала, не реклама.</p></div>
              <p class="shadow-text">Абзац с классом shadow-text, тоже не реклама.</p>
              <div class="reading-progress"><span>42%</span></div>
              <p>Обычный текст статьи.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertTrue(out.contains("Заголовок материала, не реклама"))
        assertTrue(out.contains("Абзац с классом shadow-text"))
        assertTrue(out.contains("Обычный текст статьи"))
    }

    @Test
    fun keepsLeadParagraphInsidePromoWrapperEvenWhenShort() {
        // Замечание приёмки этапа 4: обёртка лид-абзаца с рекламным токеном в class/id
        // (`promo-block`) и коротким текстом (≤200 знаков) уходила вместе с лидом.
        // Внутри обёртки нет ничего, кроме лида, — значит её защищаем, а не сносим.
        val html = """
            <div class="entry-content">
              <div class="promo-block">
                <p>Короткий лид: ЦРУ и АНБ десять лет читали чужую переписку.</p>
              </div>
              <p>Первый абзац статьи, в котором раскрываются подробности операции и приводятся числа. Он достаточно длинный, чтобы считаться телом статьи.</p>
              <p>Второй абзац статьи, продолжающий рассказ и добавляющий новые детали, имена и даты событий прошлых лет.</p>
              <p>Третий абзац статьи, завершающий материал и подводящий итог всему сказанному выше в тексте.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertTrue("лид в обёртке promo-block выжил", out.contains("Короткий лид: ЦРУ и АНБ"))
        assertTrue(out.contains("Первый абзац статьи"))
        assertTrue(out.contains("Третий абзац статьи"))
    }

    @Test
    fun keepsLeadParagraphInsideNeutralWrapperEvenWhenShort() {
        // Прежний случай приёмки этапа 3 (нейтральный class="lead-wrap") остаётся покрытым.
        val html = """
            <div class="entry-content">
              <div class="lead-wrap">
                <p>Короткий лид: ЦРУ и АНБ десять лет читали чужую переписку.</p>
              </div>
              <p>Первый абзац статьи, в котором раскрываются подробности операции и приводятся числа. Он достаточно длинный, чтобы считаться телом статьи.</p>
              <p>Второй абзац статьи, продолжающий рассказ и добавляющий новые детали, имена и даты событий прошлых лет.</p>
              <p>Третий абзац статьи, завершающий материал и подводящий итог всему сказанному выше в тексте.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertTrue("лид в обёртке lead-wrap выжил", out.contains("Короткий лид: ЦРУ и АНБ"))
        assertTrue(out.contains("Первый абзац статьи"))
        assertTrue(out.contains("Третий абзац статьи"))
    }

    @Test
    fun removesPromoWrapperWithFormInsideEvenWhenItHoldsLead() {
        // Настоящий рекламно-подписной контейнер: внутри форма — сносим вместе с содержимым,
        // даже если первым абзацем внутри стоит лид.
        val html = """
            <div class="entry-content">
              <div class="promo-block">
                <p>Короткий лид: ЦРУ и АНБ десять лет читали чужую переписку.</p>
                <form><input type="email"><button>Подписаться на рассылку</button></form>
              </div>
              <p>Первый абзац статьи, в котором раскрываются подробности операции и приводятся числа. Он достаточно длинный, чтобы считаться телом статьи.</p>
              <p>Второй абзац статьи, продолжающий рассказ и добавляющий новые детали, имена и даты событий прошлых лет.</p>
              <p>Третий абзац статьи, завершающий материал и подводящий итог всему сказанному выше в тексте.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse("обёртка с формой снесена", out.contains("promo-block"))
        assertFalse("текст формы снесён", out.contains("Подписаться на рассылку"))
        assertFalse("лид из рекламного контейнера снесён", out.contains("Короткий лид: ЦРУ и АНБ"))
        assertTrue(out.contains("Первый абзац статьи"))
        assertTrue(out.contains("Третий абзац статьи"))
    }

    @Test
    fun removesPromoWrapperWithButtonInsideEvenWhenItHoldsLead() {
        // Кнопка «купить» внутри обёртки — тоже настоящий рекламный контейнер.
        val html = """
            <div class="entry-content">
              <div class="promo-block">
                <p>Короткий лид: ЦРУ и АНБ десять лет читали чужую переписку.</p>
                <button>Купить со скидкой</button>
              </div>
              <p>Первый абзац статьи, в котором раскрываются подробности операции и приводятся числа. Он достаточно длинный, чтобы считаться телом статьи.</p>
              <p>Второй абзац статьи, продолжающий рассказ и добавляющий новые детали, имена и даты событий прошлых лет.</p>
              <p>Третий абзац статьи, завершающий материал и подводящий итог всему сказанному выше в тексте.</p>
            </div>
        """.trimIndent()
        val out = strip(html)
        assertFalse("обёртка с кнопкой снесена", out.contains("promo-block"))
        assertFalse("кнопка снесена", out.contains("Купить со скидкой"))
        assertFalse("лид из рекламного контейнера снесён", out.contains("Короткий лид: ЦРУ и АНБ"))
        assertTrue(out.contains("Первый абзац статьи"))
        assertTrue(out.contains("Третий абзац статьи"))
    }
}
