package io.github.agaruppa.minisnews.parse

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

/**
 * Результат разбора страницы статьи (4.3).
 *
 * [contentHtml] — очищенный HTML основного содержимого (то, что кладётся в `article_bodies`),
 * [contentText] — плоский текст для FTS и поиска, [blocks] — блоки читалки, [images] — адреса
 * картинок, прошедших фильтр (трекеры, баннеры и иконки отброшены).
 */
data class ExtractedArticle(
    val title: String?,
    val contentHtml: String,
    val contentText: String,
    val blocks: List<ArticleBlock>,
    val images: List<String>,
)

/**
 * Свой экстрактор полного текста статьи на jsoup (4.3), без Readability-библиотек.
 *
 * Конвейер: служебный мусор → выбор основного контейнера (article/main/наибольший текстовый
 * блок по абзацам) → [AdStrip] → фильтр картинок → [ArticleBlocks].
 *
 * Чистая логика без сети и Android: проверяется обычными JVM-тестами на сохранённых страницах.
 */
object ArticleExtractor {

    /** Меньше этого числа знаков кандидат не считается содержимым статьи. */
    private const val MIN_TEXT = 200

    /** Абзац короче этого не участвует в оценке контейнера (меню, подписи, кнопки). */
    private const val MIN_PARAGRAPH = 25

    /** Сколько уровней вниз максимум спускаемся к «настоящему» телу статьи. */
    private const val MAX_DESCENT = 6

    /** Ребёнок должен держать не меньше этой доли текста абзацев родителя. */
    private const val DESCENT_RATIO = 0.8

    /** Внутрь этих элементов не спускаемся: это уже само содержимое. */
    private val LEAF_TAGS = setOf("p", "pre", "blockquote", "figure", "ul", "ol", "table", "h1", "h2")

    /** Явные контейнеры статьи — проверяются первыми. */
    private val CONTENT_SELECTORS = listOf(
        "article",
        "main",
        "[itemprop=articleBody]",
        "[itemprop=articleBody] div",
        ".entry-content",
        ".post-content",
        ".article-content",
        ".article-body",
        ".post-body",
        ".entry",
        ".content",
        "#content",
        ".story",
        ".article__body",
    )

    /** Теги, из которых может состоять основной блок (для резервного скоринга). */
    private val SCORE_TAGS = setOf("div", "section", "article", "main", "td", "body")

    /** Мусор страницы: в содержимое не входит никогда. */
    private val PAGE_JUNK_TAGS = setOf(
        "script", "style", "noscript", "iframe", "form", "button", "input", "select", "textarea",
        "svg", "canvas", "template", "nav", "header", "footer", "aside", "dialog",
    )

    private val PAGE_JUNK_ROLES = setOf("navigation", "complementary", "banner", "contentinfo", "search")

    /** Классы/идентификаторы комментариев: их в статье быть не должно. */
    private val COMMENT_TOKEN = Regex(
        "(^|[-_ ])(comments?|commentlist|commentform|disqus|respond|replies|discussion)([-_ ]|$)",
    )

    /** Признаки иконок/баннеров/трекеров в alt, class, id и имени файла. */
    private val JUNK_IMAGE_TOKEN = Regex(
        "(?iu)(^|[-_ .])(icon|icons|ico|logo|logos|avatar|avatars|sprite|sprites|pixel|tracker|" +
            "spacer|blank|banner|badge|button|emoji|smiley|gravatar|favicon|thumb-?up|rating|star|" +
            // русские подписи: alt="Логотип сайта", "Иконка", "Баннер"
            "логотип|лого|иконка|иконки|аватар|баннер|реклама|значок)([-_ .]|$)",
    )

    /** Файлы-заглушки и счётчики в адресе картинки. */
    private val JUNK_IMAGE_FILE = Regex(
        "(?iu)(pixel\\.(gif|png)|1x1\\.(gif|png)|spacer\\.gif|blank\\.(gif|png)|clear\\.gif|" +
            "counter\\.(gif|php)|stat\\.gif|tracker\\.gif|beacon\\.(gif|png))",
    )

    /**
     * Разбирает HTML страницы статьи.
     * @return null, если осмысленного текста не нашлось вовсе.
     */
    fun extract(
        html: String?,
        url: String? = null,
        options: AdStripOptions = AdStripOptions(),
    ): ExtractedArticle? {
        if (html.isNullOrBlank()) return null
        val doc = runCatching { Jsoup.parse(html, url ?: "") }.getOrNull() ?: return null

        val title = titleOf(doc)
        dropPageJunk(doc)

        val candidate = pickCandidate(doc) ?: return null
        var cleaned = AdStrip.stripElement(candidate, options)

        // заголовок статьи уже показан читалкой отдельно — дублировать его в тексте не нужно
        if (!title.isNullOrBlank()) {
            cleaned.select("h1, h2").firstOrNull {
                it.text().trim().equals(title.trim(), ignoreCase = true)
            }?.remove()
        }

        dropJunkImages(cleaned, url)

        val blocks = AdStrip.stripBlocks(ArticleBlocks.fromHtml(cleaned.html(), url), options)
        val text = ArticleBlocks.plainText(blocks)
        if (text.isBlank()) return null

        val images = blocks.filterIsInstance<ArticleBlock.Image>().map { it.url }.distinct()
        return ExtractedArticle(
            title = title,
            contentHtml = cleaned.html(),
            contentText = text,
            blocks = blocks,
            images = images,
        )
    }

    /** Заголовок: h1 страницы → og:title → title с отрезанным именем сайта. */
    fun titleOf(doc: Document): String? {
        doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
            ?.takeIf { it.isNotEmpty() }?.let { return it }
        val raw = doc.title().trim()
        if (raw.isEmpty()) return null
        for (sep in listOf(" | ", " — ", " - ", " :: ", " / ")) {
            val i = raw.lastIndexOf(sep)
            if (i > 20) return raw.substring(0, i).trim()
        }
        return raw
    }

    // --- выбор основного контейнера ---------------------------------------------

    private fun pickCandidate(doc: Document): Element? {
        val body = doc.body()
        var best: Element? = null
        var bestScore = 0.0
        for (selector in CONTENT_SELECTORS) {
            for (el in body.select(selector)) {
                val score = scoreOf(el)
                if (score > bestScore) {
                    bestScore = score
                    best = el
                }
            }
        }
        if (best != null && best.text().length >= MIN_TEXT) return descend(best)
        val fallback = fallbackCandidate(body)
        if (fallback != null) return descend(fallback)
        if (best != null) return descend(best)
        // совсем короткая страница (заметка, тестовая фикстура) — берём тело целиком
        return body.takeIf { it.text().isNotBlank() }
    }

    /**
     * Спуск внутрь выбранного блока: если ребёнок держит почти весь текст абзацев
     * (≥ 80 %), берём его. Так из кандидата уходят шапка с автором и обвязка.
     */
    private fun descend(start: Element): Element {
        var current = start
        repeat(MAX_DESCENT) {
            val score = paragraphScore(current)
            if (score <= 0.0) return current
            val child = current.children()
                .maxByOrNull { paragraphScore(it) }
                ?: return current
            if (child.tagName().lowercase() in LEAF_TAGS) return current
            val childScore = paragraphScore(child)
            if (childScore < score * DESCENT_RATIO) return current
            if (child.text().length < MIN_TEXT) return current
            current = child
        }
        return current
    }

    /** Оценка только по абзацам: длина значимых абзацев плюс запятые. */
    private fun paragraphScore(el: Element): Double {
        var score = 0.0
        for (p in el.select("p")) {
            val text = p.text()
            if (text.length < MIN_PARAGRAPH) continue
            score += text.length + 25.0 * text.count { it == ',' }
        }
        return score
    }

    /** Резервный путь: скоринг блоков по абзацам (классическая идея Readability). */
    private fun fallbackCandidate(body: Element): Element? {
        val scores = HashMap<Element, Double>()
        for (p in body.select("p, pre, blockquote")) {
            val text = p.text()
            if (text.length < MIN_PARAGRAPH) continue
            val weight = text.length + 25.0 * text.count { it == ',' }
            val parent = p.parent() ?: continue
            if (parent.tagName().lowercase() !in SCORE_TAGS) continue
            scores[parent] = (scores[parent] ?: 0.0) + weight
            parent.parent()?.takeIf { it.tagName().lowercase() in SCORE_TAGS }?.let { gp ->
                scores[gp] = (scores[gp] ?: 0.0) + weight / 2.0
            }
        }
        val long = scores.entries
            .filter { it.key.text().length >= MIN_TEXT }
            .maxByOrNull { it.value }
        if (long != null) return long.key
        // страница короче порога — берём лучшего из того, что есть
        return scores.entries.maxByOrNull { it.value }?.key
    }

    /** Оценка кандидата: текст абзацев с бонусом за запятые, минус доля ссылок. */
    private fun scoreOf(el: Element): Double {
        val text = el.text()
        if (text.length < MIN_TEXT) return 0.0
        var score = 0.0
        for (p in el.select("p")) {
            val t = p.text()
            if (t.length < MIN_PARAGRAPH) continue
            score += t.length + 25.0 * t.count { it == ',' }
        }
        if (score == 0.0) score = text.length / 2.0
        val tag = el.tagName().lowercase()
        if (tag == "article" || tag == "main") score *= 1.25
        val linkChars = el.select("a").sumOf { it.text().length }
        val linkShare = (linkChars.toDouble() / text.length).coerceIn(0.0, 0.9)
        score *= (1.0 - linkShare)
        return score
    }

    // --- мусор страницы ---------------------------------------------------------

    private fun dropPageJunk(doc: Document) {
        val found = ArrayList<Element>()
        for (el in doc.body().allElements) {
            val tag = el.tagName().lowercase()
            val role = el.attr("role").trim().lowercase()
            if (tag in PAGE_JUNK_TAGS || role in PAGE_JUNK_ROLES) {
                found.add(el)
                continue
            }
            if (el.hasAttr("class") || el.hasAttr("id")) {
                val classTokens = el.attr("class").split(' ', '\t', '\n').filter { it.isNotBlank() }
                val idTokens = el.attr("id").split(' ', '\t', '\n').filter { it.isNotBlank() }
                if ((classTokens + idTokens).any { COMMENT_TOKEN.containsMatchIn(camelToDashes(it)) }) {
                    found.add(el)
                }
            }
        }
        for (el in found) el.remove()
        // комментарии HTML
        for (node in doc.body().childNodes().toList()) removeComments(node)
    }

    private fun removeComments(node: org.jsoup.nodes.Node) {
        for (child in node.childNodes().toList()) {
            when (child) {
                is org.jsoup.nodes.Comment -> child.remove()
                is Element -> removeComments(child)
            }
        }
    }

    private fun camelToDashes(token: String): String {
        val out = StringBuilder(token.length + 4)
        token.forEachIndexed { i, c ->
            if (i > 0 && c.isUpperCase() && !token[i - 1].isUpperCase()) out.append('-')
            out.append(c)
        }
        return out.toString()
    }

    // --- картинки ---------------------------------------------------------------

    /** Убирает из содержимого трекеры, баннеры и иконки (по размерам, alt, классу и домену). */
    private fun dropJunkImages(root: Element, baseUrl: String?) {
        val found = ArrayList<Element>()
        for (img in root.select("img")) {
            if (isJunkImage(img, baseUrl)) found.add(img)
        }
        for (img in found) {
            val parent = img.parent()
            img.remove()
            // <figure>, оставшийся без картинки и подписи, тоже не нужен
            if (parent != null && parent.tagName().lowercase() == "figure" && parent.text().isBlank()) {
                parent.remove()
            }
        }
    }

    /** Отбрасывать ли картинку. */
    fun isJunkImage(img: Element, baseUrl: String? = null): Boolean {
        val src = srcOf(img) ?: return true
        if (src.startsWith("data:", ignoreCase = true)) return true
        val absolute = resolve(baseUrl, src)
        if (absolute != null) {
            if (JUNK_IMAGE_FILE.containsMatchIn(absolute)) return true
            if (AdStrip.isTrackerUrl(absolute)) return true
            if (AdStrip.isAdUrl(absolute)) return true
        }
        // размеры из атрибутов/стиля: пиксель-трекер или иконка
        val w = dimension(img, "width")
        val h = dimension(img, "height")
        if (w != null && h != null) {
            if (w <= 2 && h <= 2) return true
            if (w < MIN_IMAGE_SIDE || h < MIN_IMAGE_SIDE) return true
        } else if ((w != null && w <= 2) || (h != null && h <= 2)) {
            return true
        }
        // alt/class/id: иконки, логотипы, аватары, баннеры
        val tokens = listOf(img.attr("alt"), img.attr("class"), img.attr("id"))
            .flatMap { it.split(' ', '\t', '\n').filter { t -> t.isNotBlank() } }
            .map { camelToDashes(it).lowercase() }
        if (tokens.any { JUNK_IMAGE_TOKEN.containsMatchIn(it) }) return true
        return false
    }

    /** Меньшая сторона нормальной картинки статьи, px. */
    private const val MIN_IMAGE_SIDE = 100

    private fun srcOf(img: Element): String? {
        for (name in listOf("src", "data-src", "data-original", "data-lazy-src", "data-url")) {
            val v = img.attr(name).trim()
            if (v.isNotEmpty() && !v.startsWith("data:", ignoreCase = true)) return v
        }
        val srcset = img.attr("srcset").trim()
        if (srcset.isNotEmpty()) {
            return srcset.split(',').firstOrNull()?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() }
        }
        return null
    }

    private fun dimension(el: Element, name: String): Int? {
        sizeOf(el.attr(name))?.let { return it }
        val style = el.attr("style")
        if (style.isBlank()) return null
        for (part in style.split(';')) {
            val kv = part.split(':', limit = 2)
            if (kv.size != 2) continue
            if (!kv[0].trim().equals(name, ignoreCase = true)) continue
            sizeOf(kv[1])?.let { return it }
        }
        return null
    }

    private fun sizeOf(raw: String): Int? = raw.trim().lowercase().removeSuffix("px").trim().toIntOrNull()

    private fun resolve(baseUrl: String?, href: String): String? {
        if (href.startsWith("http://", true) || href.startsWith("https://", true)) return href
        if (href.startsWith("//")) return "https:$href"
        if (baseUrl.isNullOrBlank()) return null
        return Urls.resolve(baseUrl, href)
    }

    /** Хост адреса — для тестов и диагностики (не бросает исключений). */
    fun hostOf(url: String): String? = runCatching { URI(url).host }.getOrNull()?.lowercase()
}
