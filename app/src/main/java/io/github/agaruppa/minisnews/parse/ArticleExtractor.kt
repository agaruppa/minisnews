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
    private const val DESCENT_RATIO = 0.85

    /** Если у соседей дочернего блока есть абзац не короче этого — не спускаемся, чтобы не потерять лид/часть статьи. */
    private const val SIBLING_LEAD_MIN = 120

    /** Внутрь этих элементов не спускаемся: это уже само содержимое. */
    private val LEAF_TAGS = setOf("p", "pre", "blockquote", "figure", "ul", "ol", "table", "h1", "h2")

    /** Явные контейнеры статьи — проверяются наравне с резервным скорингом (не перебивают вслепую). */
    private val CONTENT_SELECTORS = listOf(
        "article",
        "main",
        "[itemprop=articleBody]",
        "[itemprop=articleBody] div",
        "[itemtype*=NewsArticle]",
        "[itemtype*=Article]",
        ".article-formatted-body",
        ".tm-article-presenter__body",
        ".tm-article-body",
        ".material-content",
        ".entry-content",
        ".entry__content",
        ".post-content",
        ".post__body",
        ".post__text",
        ".post-text",
        ".article-content",
        ".article__content",
        ".article-body",
        ".article__body",
        ".article__text",
        ".article-text",
        ".article_text",
        ".articleBody",
        ".post-body",
        ".topic-body__content",
        ".js-mediator-article",
        ".news-text",
        ".news__text",
        ".story__content",
        ".content-body",
        ".rich-text",
        ".markdown-body",
        ".prose",
        ".b-article",
        "#r_memo",
        ".chtext",
        ".entry",
        ".story",
    )

    /** Теги, из которых может состоять основной блок (для резервного скоринга). */
    private val SCORE_TAGS = setOf("div", "section", "article", "main", "td", "body")

    /** Положительные токены class/id для скоринга кандидатов. */
    private val POSITIVE_TOKEN = Regex(
        "(?i)(^|[-_ ])(article|body|content|entry|main|page|post|text|blog|story|news|prose|markdown|richtext|material|chtext|memo)([-_ ]|$)",
    )

    /** Отрицательные токены class/id: списки карточек, сайдбары, попапы, куки-баннеры. */
    private val NEGATIVE_TOKEN = Regex(
        "(?i)(^|[-_ ])(sidebar|side[-_ ]?bar|widget|related|recirc|recommended|popular|trending|" +
            "teaser|teasers|card[-_ ]?list|news[-_ ]?list|feed[-_ ]?list|menu|navbar|breadcrumb|" +
            "footer|header|popup|modal|overlay|dialog|cookie|consent|gdpr|banner|promo|sponsor|paywall|subscribe|newsletter)([-_ ]|$)",
    )

    /** Мусор страницы: в содержимое не входит никогда (кроме `<form>`, которая проверяется отдельно). */
    private val PAGE_JUNK_TAGS = setOf(
        "script", "style", "noscript", "iframe", "button", "input", "select", "textarea",
        "svg", "canvas", "template", "nav", "header", "footer", "aside", "dialog",
    )

    private val PAGE_JUNK_ROLES = setOf("navigation", "complementary", "banner", "contentinfo", "search", "dialog", "alertdialog")

    /** Классы/идентификаторы комментариев, модалок и оверлеев: их в статье быть не должно. */
    private val COMMENT_TOKEN = Regex(
        "(?i)(^|[-_ ])(comments?|commentlist|commentform|disqus|respond|replies|discussion|" +
            "modal|popup|cookie[-_ ]?banner|cookie[-_ ]?consent|cookie[-_ ]?notice|gdpr[-_ ]?banner)([-_ ]|$)",
    )

    private val HIDDEN_STYLE = Regex("""(?i)\b(?:display\s*:\s*none|visibility\s*:\s*hidden)\b""")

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
     * Ищет официальную AMP-версию статьи (`<link rel="amphtml" href="…">`), если издатель
     * её объявил. Используется как резерв, когда основная 200-OK страница оказалась пустой SPA.
     */
    fun ampUrlOf(html: String?, baseUrl: String?): String? {
        if (html.isNullOrBlank() || !html.contains("amphtml", ignoreCase = true)) return null
        val doc = runCatching { Jsoup.parse(html, baseUrl ?: "") }.getOrNull() ?: return null
        val href = doc.selectFirst("link[rel~=\\bamphtml\\b][href]")?.attr("href")?.trim()
            ?.takeIf { it.isNotEmpty() } ?: return null
        val resolved = resolve(baseUrl, href) ?: return null
        if (!resolved.startsWith("http://", true) && !resolved.startsWith("https://", true)) return null
        if (!baseUrl.isNullOrBlank() && resolved.equals(baseUrl, ignoreCase = true)) return null
        return resolved
    }

    /**
     * Разбирает HTML страницы статьи.
     * @return null, если осмысленного текста не нашлось вовсе.
     */
    fun extract(
        html: String?,
        url: String? = null,
        options: AdStripOptions = AdStripOptions(),
    ): ExtractedArticle? {
        if (html.isNullOrBlank() || !html.contains('<')) return null
        val doc = runCatching { Jsoup.parse(html, url ?: "") }.getOrNull() ?: return null

        // JSON-LD и og:image снимаем ДО dropPageJunk, пока <script> и <head> не тронуты.
        val jsonLd = JsonLdExtractor.extract(doc, url)
        val ogImage = doc.selectFirst("meta[property=og:image], meta[name=twitter:image]")
            ?.attr("content")?.trim()?.let { resolve(url, it) }
            ?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
        val title = titleOf(doc) ?: jsonLd?.headline

        unwrapNoscriptImages(doc)
        dropPageJunk(doc)

        val htmlResult = extractFromDom(doc, title, url, options)

        // Резерв JSON-LD: если DOM не дал текста или SPA отдала лишь короткую заглушку,
        // а в JSON-LD лежит полноценная статья (≥ 2× длиннее и ≥ 500 знаков) — берём её.
        if (jsonLd != null && jsonLd.body.length >= MIN_TEXT) {
            val useJsonLd = htmlResult == null ||
                htmlResult.contentText.length < MIN_TEXT ||
                (jsonLd.body.length >= htmlResult.contentText.length * 2 && jsonLd.body.length >= 500)
            if (useJsonLd) {
                buildFromJsonLd(jsonLd, title, ogImage, url, options)?.let { return it }
            }
        }
        return htmlResult
    }

    private fun extractFromDom(
        doc: Document,
        title: String?,
        url: String?,
        options: AdStripOptions,
    ): ExtractedArticle? {
        val candidate = pickCandidate(doc) ?: return null
        val cleaned = AdStrip.stripElement(candidate, options)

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

    private fun buildFromJsonLd(
        data: JsonLdExtractor.ArticleData,
        title: String?,
        ogImage: String?,
        url: String?,
        options: AdStripOptions,
    ): ExtractedArticle? {
        val bodyHtml = if (Text.looksLikeHtml(data.body)) {
            AdStrip.strip(data.body, options)
        } else {
            Text.plainToHtml(data.body)
        }
        val leadImage = (data.image ?: ogImage)?.takeIf {
            !JUNK_IMAGE_FILE.containsMatchIn(it) && !AdStrip.isTrackerUrl(it) && !AdStrip.isAdUrl(it)
        }
        val fullHtml = if (leadImage != null && !bodyHtml.contains(leadImage)) {
            "<img src=\"$leadImage\">$bodyHtml"
        } else {
            bodyHtml
        }
        val blocks = AdStrip.stripBlocks(ArticleBlocks.fromHtml(fullHtml, url), options)
        val text = ArticleBlocks.plainText(blocks)
        if (text.isBlank()) return null
        val images = blocks.filterIsInstance<ArticleBlock.Image>().map { it.url }.distinct()
        return ExtractedArticle(
            title = data.headline ?: title,
            contentHtml = fullHtml,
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
        var bestSelector: Element? = null
        var bestSelectorScore = 0.0
        for (selector in CONTENT_SELECTORS) {
            for (el in body.select(selector)) {
                val score = scoreOf(el)
                if (score > bestSelectorScore) {
                    bestSelectorScore = score
                    bestSelector = el
                }
            }
        }
        val fallback = fallbackCandidate(body)
        val fallbackScore = fallback?.let { scoreOf(it) } ?: 0.0

        // Сравниваем явный селектор и скоринг всего документа честно: мелкий блок/попап
        // с подходящим классом никогда не должен перебить настоящее тело статьи в 5 раз длиннее.
        val winner = when {
            bestSelector != null && fallback != null -> {
                if (fallbackScore > bestSelectorScore * 1.15) fallback else bestSelector
            }
            bestSelector != null -> bestSelector
            fallback != null -> fallback
            else -> null
        }
        if (winner != null && winner.text().length >= MIN_TEXT) return descend(winner)
        if (winner != null) return descend(winner)
        // совсем короткая страница (заметка, тестовая фикстура) — берём тело целиком
        return body.takeIf { it.text().isNotBlank() }
    }

    /**
     * Спуск внутрь выбранного блока: если ребёнок держит почти весь текст абзацев
     * (≥ 85 %) и у соседей нет полноценных абзацев статьи, берём его.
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
            // Не отбрасываем соседние блоки, если там лежит лид или часть текста статьи.
            val siblingHasLead = current.children().any { sib ->
                sib !== child && sib.select("p").any { it.text().trim().length >= SIBLING_LEAD_MIN }
            }
            if (siblingHasLead) return current
            current = child
        }
        return current
    }

    /** Оценка по абзацам: `<p>`, цитаты, длинные `<li>` и текстовые `<div>`/`<td>` без вложенных `<p>`. */
    private fun paragraphScore(el: Element): Double {
        var score = 0.0
        for (p in el.select("p, blockquote")) {
            val text = p.text()
            if (text.length < MIN_PARAGRAPH) continue
            score += text.length + 25.0 * text.count { it == ',' }
        }
        // Списки изменений и релиз-ноты (OpenNET, Habr и др.): длинные пункты <li> с текстом, не меню.
        for (li in el.select("li")) {
            if (li.selectFirst("p") != null) continue
            val text = li.text()
            if (text.length < 40) continue
            val linkLen = li.select("a").sumOf { it.text().length }
            if (linkLen * 2 > text.length) continue
            score += text.length * 0.8 + 15.0 * text.count { it == ',' }
        }
        // Сайты без <p>: абзацы прямо в <div>/<td> через <br> или голый текст.
        for (box in el.select("div, td")) {
            if (box.selectFirst("p, div, article, section, table") != null) continue
            val text = box.ownText().trim()
            if (text.length < MIN_PARAGRAPH) continue
            score += text.length + 25.0 * text.count { it == ',' }
        }
        return score
    }

    /** Резервный путь: скоринг блоков по абзацам и текстовым `<div>`/`<td>` (идея Readability). */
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
        // Запасной сбор для вёрстки на <div>/<td> + <br> без тегов <p>.
        for (box in body.select("div, section, td")) {
            val own = box.ownText().trim()
            if (own.length < MIN_PARAGRAPH) continue
            val weight = own.length + 25.0 * own.count { it == ',' }
            scores[box] = (scores[box] ?: 0.0) + weight
            box.parent()?.takeIf { it.tagName().lowercase() in SCORE_TAGS }?.let { parent ->
                scores[parent] = (scores[parent] ?: 0.0) + weight / 2.0
            }
        }
        // Корректируем оценки на долю ссылок и class/id-подсказки.
        val adjusted = scores.entries.map { (el, raw) ->
            val len = el.text().length.coerceAtLeast(1)
            val linkChars = el.select("a").sumOf { it.text().length }
            val linkShare = (linkChars.toDouble() / len).coerceIn(0.0, 0.9)
            val weighted = raw * (1.0 - linkShare) * classWeight(el)
            el to weighted
        }
        val long = adjusted
            .filter { it.first.text().length >= MIN_TEXT }
            .maxByOrNull { it.second }
        if (long != null) return long.first
        // страница короче порога — берём лучшего из того, что есть
        return adjusted.maxByOrNull { it.second }?.first
    }

    /** Оценка кандидата: текст абзацев с бонусом за запятые, минус доля ссылок, учёт class/id. */
    private fun scoreOf(el: Element): Double {
        val text = el.text()
        if (text.length < MIN_TEXT) return 0.0
        var score = paragraphScore(el)
        if (score == 0.0) score = text.length / 2.0
        val tag = el.tagName().lowercase()
        if (tag == "article" || tag == "main") score *= 1.25
        score *= classWeight(el)
        val linkChars = el.select("a").sumOf { it.text().length }
        val linkShare = (linkChars.toDouble() / text.length).coerceIn(0.0, 0.9)
        score *= (1.0 - linkShare)
        return score
    }

    private fun classWeight(el: Element): Double {
        val cls = el.attr("class")
        val id = el.attr("id")
        if (cls.isBlank() && id.isBlank()) return 1.0
        val combined = "$cls $id"
        var mult = 1.0
        if (POSITIVE_TOKEN.containsMatchIn(combined)) mult *= 1.2
        if (NEGATIVE_TOKEN.containsMatchIn(combined)) mult *= 0.25
        return mult
    }

    // --- мусор страницы ---------------------------------------------------------

    /**
     * Разворачивает `<noscript>` с lazy-load картинками (`<noscript><img src="…"></noscript>`),
     * пока `dropPageJunk` не удалил `<noscript>` целиком.
     */
    private fun unwrapNoscriptImages(doc: Document) {
        val noscripts = doc.body().select("noscript").toList()
        for (ns in noscripts) {
            val inner = ns.data().ifBlank { ns.html() }.trim()
            if (inner.isEmpty() || !inner.contains("<img", ignoreCase = true)) continue
            if (inner.contains("<script", ignoreCase = true) || inner.contains("<iframe", ignoreCase = true)) continue
            val frag = runCatching { Jsoup.parseBodyFragment(inner) }.getOrNull() ?: continue
            val imgs = frag.body().select("picture, img")
            if (imgs.isEmpty()) continue
            val prev = ns.previousElementSibling()
            if (prev != null && prev.tagName().lowercase() == "img") {
                val prevSrc = prev.attr("src").trim()
                if (prevSrc.isEmpty() || prevSrc.startsWith("data:", true)) {
                    prev.remove()
                }
            }
            for (media in imgs) {
                ns.before(media.clone())
            }
            ns.remove()
        }
    }

    private fun dropPageJunk(doc: Document) {
        val body = doc.body()
        val bodyTextLen = body.text().length.coerceAtLeast(1)
        val bodyParaScore = paragraphScore(body)
        val found = ArrayList<Element>()
        for (el in body.allElements) {
            if (el === body) continue
            val tag = el.tagName().lowercase()
            val role = el.attr("role").trim().lowercase()
            if (tag in PAGE_JUNK_TAGS || role in PAGE_JUNK_ROLES) {
                found.add(el)
                continue
            }
            // <form>: мелкие формы (поиск, логин, подписка) сносим, но обёртки всей статьи
            // (OpenNET, ASP.NET WebForms и т. п.) сохраняем — контролы внутри уже удаляются выше.
            if (tag == "form") {
                val formText = el.text().length
                val wrapsArticle = formText >= 300 && (el.selectFirst("p, article, main, table") != null || formText >= bodyTextLen / 3)
                if (!wrapsArticle) {
                    found.add(el)
                    continue
                }
            }
            // Предохранитель: блок, содержащий ≥ 40% абзацев всей страницы или явный контейнер статьи
            // (например, обёртка `oc-material-discussion` на Overclockers), не может быть мусором/модалкой.
            val protectsArticle = (bodyParaScore > 0.0 && paragraphScore(el) >= bodyParaScore * 0.4) ||
                el.selectFirst("article, main, [itemprop=articleBody], .material-content, .article-formatted-body") != null
            // Скрытые и модальные блоки (hidden, aria-modal, display:none)
            val hidden = el.hasAttr("hidden") ||
                el.attr("aria-hidden").equals("true", ignoreCase = true) ||
                el.attr("aria-modal").equals("true", ignoreCase = true) ||
                HIDDEN_STYLE.containsMatchIn(el.attr("style"))
            if (hidden && el.text().length < bodyTextLen / 2 && !protectsArticle) {
                found.add(el)
                continue
            }
            if (el.hasAttr("class") || el.hasAttr("id")) {
                val classTokens = el.attr("class").split(' ', '\t', '\n').filter { it.isNotBlank() }
                val idTokens = el.attr("id").split(' ', '\t', '\n').filter { it.isNotBlank() }
                if ((classTokens + idTokens).any { COMMENT_TOKEN.containsMatchIn(camelToDashes(it)) } &&
                    el.text().length < bodyTextLen / 2 &&
                    !protectsArticle
                ) {
                    found.add(el)
                }
            }
        }
        for (el in found) el.remove()
        // комментарии HTML
        for (node in body.childNodes().toList()) removeComments(node)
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

    private fun srcOf(img: Element): String? = ArticleBlocks.pickImageSrc(img)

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
