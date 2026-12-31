package io.github.agaruppa.minisnews.parse

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** Кусок текста с оформлением (жирный/курсив/ссылка). */
data class TextRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val linkUrl: String? = null,
)

/** Блок статьи для читалки на Compose (3.2): без WebView. */
sealed interface ArticleBlock {
    data class Heading(val level: Int, val runs: List<TextRun>) : ArticleBlock
    data class Paragraph(val runs: List<TextRun>) : ArticleBlock
    data class Quote(val runs: List<TextRun>) : ArticleBlock
    data class ListItem(val runs: List<TextRun>, val ordered: Boolean, val number: Int?) : ArticleBlock
    data class Image(val url: String, val alt: String?) : ArticleBlock
}

/**
 * HTML статьи → плоские блоки для LazyColumn (3.2). Поддерживает p, h1–h6, ul/ol/li,
 * blockquote, img, a, strong/em/b/i; всё остальное разворачивается в абзацы.
 *
 * Чистая логика на jsoup: проверяется обычными JVM-тестами.
 */
object ArticleBlocks {

    private val SPACES = Regex("""[\s\u00A0]+""")

    fun fromHtml(html: String?, baseUrl: String? = null): List<ArticleBlock> {
        if (html.isNullOrBlank()) return emptyList()
        val doc = runCatching { Jsoup.parse(html, baseUrl ?: "") }.getOrNull() ?: return emptyList()
        val out = ArrayList<ArticleBlock>()
        collect(doc.body(), baseUrl, out)
        return out
    }

    /** Чистый текст статьи (для FTS и для поиска) — абзацы через пустую строку. */
    fun plainText(blocks: List<ArticleBlock>): String = blocks.mapNotNull { block ->
        val runs = when (block) {
            is ArticleBlock.Heading -> block.runs
            is ArticleBlock.Paragraph -> block.runs
            is ArticleBlock.Quote -> block.runs
            is ArticleBlock.ListItem -> block.runs
            is ArticleBlock.Image -> null
        } ?: return@mapNotNull null
        runs.joinToString("") { it.text }.trim().takeIf { it.isNotEmpty() }
    }.joinToString("\n\n")

    /** Чистый текст прямо из HTML (без промежуточных блоков). */
    fun plainTextFromHtml(html: String?, baseUrl: String? = null): String =
        plainText(fromHtml(html, baseUrl))

    /**
     * Чистый текст (без разметки) → блоки: по абзацу на непустую строку. Нужен для статей,
     * у которых нет тела в `article_bodies` — в ленте пришёл только текст, и читалка
     * показывает его как `plainFallback`; переводить такой текст тоже надо.
     */
    fun fromPlainText(text: String?): List<ArticleBlock> {
        if (text.isNullOrBlank()) return emptyList()
        val out = ArrayList<ArticleBlock>()
        for (raw in text.split('\n')) {
            val line = SPACES.replace(raw, " ").trim()
            if (line.isEmpty()) continue
            out.add(ArticleBlock.Paragraph(listOf(TextRun(line))))
        }
        return out
    }

    /**
     * Блоки → HTML (для кэша перевода в article_bodies.translated_html). Текст
     * экранируется, ссылки и оформление не сохраняются: переведённый текст приходит
     * от модели простым.
     */
    fun toHtml(blocks: List<ArticleBlock>): String {
        val sb = StringBuilder()
        for (block in blocks) {
            when (block) {
                is ArticleBlock.Heading -> {
                    val level = block.level.coerceIn(1, 6)
                    sb.append("<h").append(level).append(">")
                        .append(escapeHtml(block.runs.joinToString("") { it.text }))
                        .append("</h").append(level).append(">")
                }

                is ArticleBlock.Paragraph ->
                    sb.append("<p>").append(escapeHtml(block.runs.joinToString("") { it.text })).append("</p>")

                is ArticleBlock.Quote ->
                    sb.append("<blockquote>").append(escapeHtml(block.runs.joinToString("") { it.text }))
                        .append("</blockquote>")

                is ArticleBlock.ListItem ->
                    sb.append("<p>").append(escapeHtml(block.runs.joinToString("") { it.text })).append("</p>")

                is ArticleBlock.Image -> {
                    sb.append("<img src=\"").append(escapeHtml(block.url)).append("\"")
                    if (!block.alt.isNullOrBlank()) sb.append(" alt=\"").append(escapeHtml(block.alt)).append("\"")
                    sb.append(">")
                }
            }
        }
        return sb.toString()
    }

    private fun escapeHtml(text: String): String = buildString(text.length + 8) {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                else -> append(c)
            }
        }
    }

    private fun collect(container: Element, baseUrl: String?, out: MutableList<ArticleBlock>) {
        val pending = ArrayList<TextRun>()

        fun flushPending() {
            if (pending.isEmpty()) return
            emitSplitRuns(pending, out) { runs -> ArticleBlock.Paragraph(runs) }
            pending.clear()
        }

        for (node in container.childNodes()) {
            when (node) {
                is TextNode -> {
                    val t = SPACES.replace(node.text(), " ")
                    if (t.isNotEmpty()) pending.add(TextRun(t))
                }
                is Element -> {
                    val tag = node.tagName().lowercase()
                    when (tag) {
                        "script", "style", "noscript", "template", "svg", "canvas" -> {}
                        "hr" -> flushPending()
                        "br" -> {
                            // Двойной <br><br> — граница абзаца (частая вёрстка без <p>).
                            if (pending.lastOrNull()?.text?.endsWith("\n") == true) {
                                flushPending()
                            } else if (pending.isNotEmpty()) {
                                pending.add(TextRun("\n"))
                            }
                        }
                        "p" -> {
                            flushPending()
                            addText(node, baseUrl, out) { runs -> ArticleBlock.Paragraph(runs) }
                        }
                        "h1", "h2", "h3", "h4", "h5", "h6" -> {
                            flushPending()
                            val level = tag.substring(1).toIntOrNull() ?: 2
                            addText(node, baseUrl, out) { runs -> ArticleBlock.Heading(level, runs) }
                        }
                        "blockquote" -> {
                            flushPending()
                            addText(node, baseUrl, out) { runs -> ArticleBlock.Quote(runs) }
                        }
                        "pre" -> {
                            flushPending()
                            addPreformatted(node, out)
                        }
                        "ul", "ol" -> {
                            flushPending()
                            collectList(node, baseUrl, out)
                        }
                        "dl" -> {
                            flushPending()
                            collectDefinitionList(node, baseUrl, out)
                        }
                        "table" -> {
                            flushPending()
                            collectTable(node, baseUrl, out)
                        }
                        "img" -> {
                            flushPending()
                            imageOf(node, baseUrl)?.let { out.add(it) }
                        }
                        "picture" -> {
                            flushPending()
                            pictureOf(node, baseUrl)?.let { out.add(it) }
                        }
                        "figure" -> {
                            flushPending()
                            collectFigure(node, baseUrl, out)
                        }
                        else -> {
                            val isInline = tag !in BLOCK_TAGS && !hasBlockChildren(node)
                            if (isInline && node.selectFirst("img, picture") == null) {
                                // Строчный элемент (a, b, i, span, code…) — клеим в текущий абзац.
                                appendInlineElement(node, baseUrl, false, false, null, pending)
                            } else if (isInline) {
                                // Строчный элемент с картинкой внутри (например, <a href=...><img ...></a>).
                                appendInlineElement(node, baseUrl, false, false, null, pending)
                                flushPending()
                                addMedia(node, baseUrl, out)
                            } else if (hasBlockChildren(node)) {
                                flushPending()
                                collect(node, baseUrl, out)
                            } else {
                                flushPending()
                                addText(node, baseUrl, out) { runs -> ArticleBlock.Paragraph(runs) }
                            }
                        }
                    }
                }
            }
        }
        flushPending()
    }

    private fun collectFigure(figure: Element, baseUrl: String?, out: MutableList<ArticleBlock>) {
        for (c in figure.children()) {
            when (c.tagName().lowercase()) {
                "img" -> imageOf(c, baseUrl)?.let { out.add(it) }
                "picture" -> pictureOf(c, baseUrl)?.let { out.add(it) }
                "figcaption" -> addText(c, baseUrl, out) { runs -> ArticleBlock.Paragraph(runs) }
                else -> collect(c, baseUrl, out)
            }
        }
    }

    private fun collectDefinitionList(dl: Element, baseUrl: String?, out: MutableList<ArticleBlock>) {
        for (c in dl.children()) {
            when (c.tagName().lowercase()) {
                "dt" -> {
                    val runs = runsOf(c, baseUrl).map { it.copy(bold = true) }
                    if (runs.isNotEmpty()) out.add(ArticleBlock.Paragraph(runs))
                }
                "dd" -> {
                    if (hasBlockChildren(c)) collect(c, baseUrl, out)
                    else addText(c, baseUrl, out) { runs -> ArticleBlock.Paragraph(runs) }
                }
            }
        }
    }

    private fun collectTable(table: Element, baseUrl: String?, out: MutableList<ArticleBlock>) {
        // Таблица-верстка с абзацами/блоками внутри — разбираем как обычный контейнер.
        if (table.selectFirst("p, article, section, ul, ol, h1, h2, h3, blockquote") != null) {
            for (cell in table.select("td, th")) {
                collect(cell, baseUrl, out)
            }
            return
        }
        for (tr in table.select("tr")) {
            val cells = tr.children()
                .filter { it.tagName().lowercase() in setOf("td", "th") }
                .map { SPACES.replace(it.text(), " ").trim() }
                .filter { it.isNotEmpty() }
            if (cells.isNotEmpty()) {
                val isHeader = tr.children().all { it.tagName().lowercase() == "th" }
                out.add(ArticleBlock.Paragraph(listOf(TextRun(cells.joinToString(" · "), bold = isHeader))))
            }
            addMedia(tr, baseUrl, out)
        }
    }

    private fun addPreformatted(pre: Element, out: MutableList<ArticleBlock>) {
        val raw = pre.wholeText().replace("\r\n", "\n").replace('\r', '\n').trim('\n')
        if (raw.isBlank()) return
        out.add(ArticleBlock.Paragraph(listOf(TextRun(raw))))
    }

    private fun collectList(list: Element, baseUrl: String?, out: MutableList<ArticleBlock>) {
        val ordered = list.tagName().lowercase() == "ol"
        var number = 0
        for (li in list.children()) {
            if (li.tagName().lowercase() != "li") continue
            number++
            // вложенные списки разбираем отдельно, в текст пункта они не входят
            val own = li.clone().also { it.select("ul, ol").remove() }
            val runs = runsOf(own, baseUrl)
            if (runs.isNotEmpty()) {
                out.add(ArticleBlock.ListItem(runs, ordered, if (ordered) number else null))
            }
            addMedia(own, baseUrl, out)
            for (nested in li.children()) {
                val nt = nested.tagName().lowercase()
                if (nt == "ul" || nt == "ol") collectList(nested, baseUrl, out)
            }
        }
    }

    private fun hasBlockChildren(el: Element): Boolean =
        el.children().any {
            it.tagName().lowercase() in BLOCK_TAGS
        }

    private fun addText(
        el: Element,
        baseUrl: String?,
        out: MutableList<ArticleBlock>,
        make: (List<TextRun>) -> ArticleBlock,
    ) {
        val raw = ArrayList<TextRun>()
        appendRuns(el, baseUrl, false, false, null, raw)
        emitSplitRuns(raw, out, make)
        addMedia(el, baseUrl, out)
    }

    /** Разделяет поток runs на отдельные блоки при двойном переносе (`<br><br>`). */
    private fun emitSplitRuns(
        raw: List<TextRun>,
        out: MutableList<ArticleBlock>,
        make: (List<TextRun>) -> ArticleBlock,
    ) {
        if (raw.isEmpty()) return
        val current = ArrayList<TextRun>()
        var consecutiveBreaks = 0
        for (run in raw) {
            if (run.text == "\n") {
                consecutiveBreaks++
                if (consecutiveBreaks >= 2) {
                    val cleaned = tidy(current)
                    if (cleaned.isNotEmpty()) out.add(make(cleaned))
                    current.clear()
                }
            } else {
                if (consecutiveBreaks == 1 && current.isNotEmpty()) {
                    current.add(TextRun("\n", run.bold, run.italic, run.linkUrl))
                }
                consecutiveBreaks = 0
                current.add(run)
            }
        }
        val cleaned = tidy(current)
        if (cleaned.isNotEmpty()) out.add(make(cleaned))
    }

    private fun addMedia(
        el: Element,
        baseUrl: String?,
        out: MutableList<ArticleBlock>,
    ) {
        val seenImgs = java.util.IdentityHashMap<Element, Boolean>()
        for (pic in el.select("picture")) {
            for (img in pic.select("img")) seenImgs[img] = true
            pictureOf(pic, baseUrl)?.let { out.add(it) }
        }
        for (img in el.select("img")) {
            if (seenImgs.containsKey(img)) continue
            imageOf(img, baseUrl)?.let { out.add(it) }
        }
    }

    private fun pictureOf(picture: Element, baseUrl: String?): ArticleBlock.Image? {
        val img = picture.selectFirst("img")
        val alt = img?.attr("alt")?.trim()?.takeIf { it.isNotEmpty() }
        if (img != null) {
            val fromImg = pickImageSrc(img)
            if (fromImg != null) {
                val abs = resolveUrl(baseUrl, fromImg)
                if (abs != null && !abs.startsWith("data:", true)) {
                    return ArticleBlock.Image(abs, alt)
                }
            }
        }
        for (source in picture.select("source")) {
            val candidate = Text.pickFromSrcset(source.attr("data-srcset"))
                ?: Text.pickFromSrcset(source.attr("srcset"))
                ?: source.attr("src").trim().takeIf { it.isNotEmpty() }
            if (candidate != null) {
                val abs = resolveUrl(baseUrl, candidate)
                if (abs != null && !abs.startsWith("data:", true)) {
                    return ArticleBlock.Image(abs, alt)
                }
            }
        }
        return null
    }

    private fun imageOf(img: Element, baseUrl: String?): ArticleBlock.Image? {
        val src = pickImageSrc(img) ?: return null
        val abs = resolveUrl(baseUrl, src) ?: return null
        if (abs.startsWith("data:", true)) return null
        val alt = img.attr("alt").trim().takeIf { it.isNotEmpty() }
        return ArticleBlock.Image(abs, alt)
    }

    internal fun pickImageSrc(img: Element): String? {
        // Сначала lazy-атрибуты: у сайтов с lazy-load в `src` часто лежит заглушка-плейсхолдер.
        for (name in listOf(
            "data-src", "data-original", "data-lazy-src", "data-hi-res-src",
            "data-actualsrc", "data-url", "data-echo", "data-image",
        )) {
            val v = img.attr(name).trim()
            if (v.isNotEmpty() && !v.startsWith("data:", true)) return v
        }
        Text.pickFromSrcset(img.attr("data-srcset"))?.let { return it }
        val src = img.attr("src").trim()
        if (src.isNotEmpty() && !src.startsWith("data:", true) && !isPlaceholderSrc(src)) {
            return src
        }
        Text.pickFromSrcset(img.attr("srcset"))?.let { return it }
        return src.takeIf { it.isNotEmpty() && !it.startsWith("data:", true) }
    }

    private fun isPlaceholderSrc(src: String): Boolean {
        val lower = src.lowercase()
        return lower.contains("placeholder") || lower.contains("spacer.gif") ||
            lower.contains("blank.gif") || lower.contains("1x1.") || lower.endsWith("/loading.gif")
    }

    private fun resolveUrl(base: String?, href: String): String? {
        if (href.startsWith("http://", true) || href.startsWith("https://", true)) return href
        if (base.isNullOrBlank()) return if (href.startsWith("//")) "https:$href" else null
        return Urls.resolve(base, href)
    }

    /** Текстовые куски элемента с оформлением. */
    private fun runsOf(el: Element, baseUrl: String?): List<TextRun> {
        val raw = ArrayList<TextRun>()
        appendRuns(el, baseUrl, false, false, null, raw)
        return tidy(raw)
    }

    private fun appendRuns(
        node: Node,
        baseUrl: String?,
        bold: Boolean,
        italic: Boolean,
        link: String?,
        out: MutableList<TextRun>,
    ) {
        for (child in node.childNodes()) {
            when (child) {
                is TextNode -> {
                    val t = SPACES.replace(child.text(), " ")
                    if (t.isNotEmpty()) out.add(TextRun(t, bold, italic, link))
                }
                is Element -> {
                    appendInlineElement(child, baseUrl, bold, italic, link, out)
                }
            }
        }
    }

    private fun appendInlineElement(
        child: Element,
        baseUrl: String?,
        bold: Boolean,
        italic: Boolean,
        link: String?,
        out: MutableList<TextRun>,
    ) {
        val tag = child.tagName().lowercase()
        when (tag) {
            "br" -> out.add(TextRun("\n", bold, italic, link))
            "img", "picture", "script", "style", "noscript", "svg" -> {}
            else -> {
                val nb = bold || tag == "b" || tag == "strong"
                val ni = italic || tag == "i" || tag == "em"
                val nl = if (tag == "a") {
                    val href = child.attr("href").trim()
                    if (href.isEmpty()) link
                    else resolveUrl(baseUrl, href) ?: link
                } else link
                appendRuns(child, baseUrl, nb, ni, nl, out)
            }
        }
    }

    /** Склеивает одинаково оформленные куски и убирает пробелы по краям. */
    private fun tidy(raw: List<TextRun>): List<TextRun> {
        val merged = ArrayList<TextRun>()
        for (run in raw) {
            val last = merged.lastOrNull()
            if (last != null && last.bold == run.bold && last.italic == run.italic && last.linkUrl == run.linkUrl) {
                merged[merged.size - 1] = last.copy(text = last.text + run.text)
            } else {
                merged.add(run)
            }
        }
        // обрезаем пробелы в начале/конце всего абзаца
        val result = ArrayList<TextRun>(merged.size)
        for ((i, run) in merged.withIndex()) {
            var t = run.text
            if (i == 0) t = t.trimStart()
            if (i == merged.lastIndex) t = t.trimEnd()
            if (t.isNotEmpty()) result.add(run.copy(text = t))
        }
        return result
    }

    private val BLOCK_TAGS = setOf(
        "p", "div", "section", "article", "main", "header", "footer", "aside",
        "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "ul", "ol", "li",
        "dl", "dt", "dd", "figure", "figcaption", "picture", "table", "tr", "td", "th", "pre",
        "details", "summary", "hr",
    )
}
