package io.github.agaruppa.minisnews.parse

import android.util.Xml
import kotlinx.coroutines.CancellationException
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URI

/**
 * Толерантный разбор лент RSS 2.0 / Atom 1.0 / RDF (RSS 1.0) на XmlPullParser (4.1).
 *
 * Что терпим:
 * - битый XML: невалидные символы, одиночные `&`, HTML-сущности (`&nbsp;`, `&mdash;`),
 *   DOCTYPE, BOM, отсутствие XML-декларации. Два прохода: мягкая чистка → жёсткая;
 * - кодировки: BOM, XML-декларация, charset из Content-Type (см. [FeedCharsets]);
 * - даты: RFC 822/1123 и ISO 8601 (см. [DateParser]);
 * - относительные ссылки: разрешаются от адреса ленты;
 * - картинки: enclosure, media:content/media:thumbnail, первая `<img>` в тексте;
 * - `content:encoded` (полный текст), `dc:creator` (автор).
 *
 * Не разобрали — [FeedParseException]; вызывающий пишет текст в `feeds.error`, обновление
 * остальных каналов продолжается.
 */
class FeedParser(private val newParser: () -> XmlPullParser = { Xml.newPullParser() }) {

    fun parse(bytes: ByteArray, charsetHint: String? = null, baseUrl: String? = null): ParsedFeed {
        val charset = FeedCharsets.detect(bytes, charsetHint)
        var text = String(bytes, charset)
        if (text.contains('\uFFFD')) {
            // «кракозябры»: сервер объявил UTF-8, а байты — windows-1251
            FeedCharsets.forNameOrNull("windows-1251")?.let { alt ->
                val altText = String(bytes, alt)
                if (!altText.contains('\uFFFD')) text = altText
            }
        }
        var firstError: Throwable? = null
        for (aggressive in listOf(false, true)) {
            val cleaned = XmlSanitizer.sanitize(text, aggressive)
            try {
                return parseText(cleaned, baseUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (firstError == null) firstError = e
            }
        }
        throw FeedParseException(
            "Не удалось разобрать ленту: ${firstError?.message ?: "неизвестная ошибка"}",
            firstError,
        )
    }

    /** Разбор уже очищенного текста. */
    internal fun parseText(xml: String, baseUrl: String?): ParsedFeed {
        val parser = newParser()
        // На Android Xml.newPullParser() по умолчанию включает PROCESS_NAMESPACES = true,
        // из-за чего parser.name отрезает префиксы ("content:encoded" -> "encoded",
        // "media:content" -> "content", "media:group" -> "group"). Отключаем namespaces
        // явно, а ниже в readItemField дополнительно поддерживаем локальные имена.
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false) }
        parser.setInput(StringReader(xml))
        var format = FeedFormat.UNKNOWN
        var feedTitle: String? = null
        var feedSiteUrl: String? = null
        val items = ArrayList<ParsedItem>()
        var item: ItemBuilder? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val raw = parser.name?.lowercase().orEmpty()
                val local = raw.substringAfterLast(':')
                if (format == FeedFormat.UNKNOWN && raw.isNotEmpty()) {
                    format = when (local) {
                        "rss" -> FeedFormat.RSS2
                        "feed" -> FeedFormat.ATOM
                        "rdf" -> FeedFormat.RDF
                        else -> FeedFormat.UNKNOWN
                    }
                }
                if (local == "item" || local == "entry") {
                    item = ItemBuilder(baseUrl)
                } else if (item != null) {
                    readItemField(parser, raw, local, item)
                } else {
                    when {
                        // контейнеры: внутрь них надо зайти, а не пропускать целиком (в т.ч. <rdf:RDF>)
                        local == "channel" || local == "feed" || local == "rss" || local == "rdf" -> {}
                        raw == "title" -> if (feedTitle == null) feedTitle = Text.clean(readText(parser)) else skip(parser)
                        raw == "link" -> feedSiteUrl = feedSiteUrl ?: readLink(parser, baseUrl, null)
                        raw == "link:atom" || raw == "atom:link" -> readLink(parser, baseUrl, null)
                        else -> skip(parser)
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                val local = parser.name?.lowercase()?.substringAfterLast(':').orEmpty()
                if (local == "item" || local == "entry") {
                    item?.let { items.add(it.build()) }
                    item = null
                }
            }
            event = parser.next()
        }

        if (format == FeedFormat.UNKNOWN && items.isEmpty()) {
            throw FeedParseException("Документ не похож на ленту RSS/Atom/RDF")
        }
        return ParsedFeed(format, feedTitle, feedSiteUrl, items)
    }

    private fun readItemField(parser: XmlPullParser, raw: String, local: String, item: ItemBuilder) {
        when (raw) {
            "title" -> if (item.title == null) item.title = Text.clean(readText(parser)) else skip(parser)
            "link" -> {
                // читаем всегда: внутри может быть rel=enclosure с картинкой
                val link = readLink(parser, item.base, item)
                if (item.url == null && link != null) item.url = link
            }
            "guid", "id" -> {
                val v = readText(parser).trim()
                if (v.isNotEmpty() && item.guid == null) item.guid = v
            }
            "pubdate", "published", "updated", "issued", "created", "date",
            "dc:date", "dcterms:issued", "dcterms:modified", "lastbuilddate" -> {
                val raw0 = readText(parser)
                if (item.publishedAt == null) item.publishedAt = DateParser.parse(raw0)
            }
            "description", "summary" -> {
                val v = readText(parser).trim()
                if (v.isNotEmpty() && item.summary == null) item.summary = v
            }
            "content:encoded", "encoded" -> {
                val v = readText(parser).trim()
                if (v.isNotEmpty()) item.setContentIfRicher(v, allowPlainText = false)
            }
            "yandex:full-text", "full-text", "fulltext", "turbo:content" -> {
                val v = readText(parser).trim()
                if (v.isNotEmpty()) item.setContentIfRicher(v, allowPlainText = raw != "turbo:content")
            }
            "content" -> {
                // Может быть как Atom <content src=...>, так и <media:content url=...>
                // (если внешний парсер всё равно работает с PROCESS_NAMESPACES = true).
                val mediaUrl = parser.getAttributeValue(null, "url")
                val src = parser.getAttributeValue(null, "src")
                if (!mediaUrl.isNullOrBlank()) {
                    val type = parser.getAttributeValue(null, "type")
                    val medium = parser.getAttributeValue(null, "medium")
                    if (medium == "image" || type == null || type.startsWith("image")) {
                        item.imageUrl = item.imageUrl ?: item.resolve(mediaUrl)
                    }
                    skip(parser)
                } else if (!src.isNullOrBlank()) {
                    item.imageUrl = item.imageUrl ?: item.resolve(src)
                    skip(parser)
                } else {
                    val v = readText(parser).trim()
                    if (v.isNotEmpty()) item.setContentIfRicher(v, allowPlainText = false)
                }
            }
            "media:content", "media:thumbnail" -> {
                val url = parser.getAttributeValue(null, "url")
                val type = parser.getAttributeValue(null, "type")
                val medium = parser.getAttributeValue(null, "medium")
                if (!url.isNullOrBlank() && (medium == "image" || type == null || type.startsWith("image"))) {
                    item.imageUrl = item.imageUrl ?: item.resolve(url)
                }
                skip(parser)
            }
            // media:group — контейнер: картинка лежит во вложенных media:content/media:thumbnail
            "media:group", "group" -> readMediaGroup(parser, item)
            "enclosure" -> {
                val url = parser.getAttributeValue(null, "url")
                val type = parser.getAttributeValue(null, "type")
                if (!url.isNullOrBlank() && (type == null || type.startsWith("image"))) {
                    item.imageUrl = item.imageUrl ?: item.resolve(url)
                }
                skip(parser)
            }
            "dc:creator", "author", "creator" -> {
                val v = readAuthor(parser)
                if (v.isNotEmpty() && item.author == null) item.author = v
            }
            "itunes:image", "image" -> {
                val href = parser.getAttributeValue(null, "href") ?: parser.getAttributeValue(null, "url")
                if (!href.isNullOrBlank()) item.imageUrl = item.imageUrl ?: item.resolve(href)
                skip(parser)
            }
            else -> when (local) {
                "creator", "author" -> {
                    val v = readAuthor(parser)
                    if (v.isNotEmpty() && item.author == null) item.author = v
                }
                "full-text", "fulltext" -> {
                    val v = readText(parser).trim()
                    if (v.isNotEmpty()) item.setContentIfRicher(v, allowPlainText = true)
                }
                "thumbnail" -> {
                    val url = parser.getAttributeValue(null, "url")
                    if (!url.isNullOrBlank()) item.imageUrl = item.imageUrl ?: item.resolve(url)
                    skip(parser)
                }
                "enclosure" -> {
                    val url = parser.getAttributeValue(null, "url")
                    val type = parser.getAttributeValue(null, "type")
                    if (!url.isNullOrBlank() && (type == null || type.startsWith("image"))) {
                        item.imageUrl = item.imageUrl ?: item.resolve(url)
                    }
                    skip(parser)
                }
                else -> skip(parser)
            }
        }
    }

    /** Разбор `<media:group>`: берём первую картинку из вложенных content/thumbnail. */
    private fun readMediaGroup(parser: XmlPullParser, item: ItemBuilder) {
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    depth++
                    val local = parser.name?.lowercase()?.substringAfterLast(':').orEmpty()
                    if (local == "content" || local == "thumbnail") {
                        val url = parser.getAttributeValue(null, "url")
                        val type = parser.getAttributeValue(null, "type")
                        val medium = parser.getAttributeValue(null, "medium")
                        if (!url.isNullOrBlank() &&
                            (medium == "image" || type == null || type.startsWith("image"))
                        ) {
                            item.imageUrl = item.imageUrl ?: item.resolve(url)
                        }
                    }
                }
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
                else -> {}
            }
        }
    }

    /** `<link href=.../>` (Atom) или `<link>url</link>` (RSS/RDF). */
    private fun readLink(parser: XmlPullParser, base: String?, item: ItemBuilder?): String? {
        val href = parser.getAttributeValue(null, "href")
        val rel = parser.getAttributeValue(null, "rel")?.lowercase()
        val type = parser.getAttributeValue(null, "type")
        if (href != null) {
            skip(parser)
            val resolved = Urls.resolve(base, href) ?: return null
            if (item == null) {
                return if (rel == null || rel == "alternate") resolved else null
            }
            return when {
                rel == null || rel == "alternate" -> if (item.url == null) resolved else null
                rel == "enclosure" && type != null && type.startsWith("image") -> {
                    if (item.imageUrl == null) item.imageUrl = resolved
                    null
                }
                else -> null
            }
        }
        val text = readText(parser).trim()
        if (text.isEmpty()) return null
        return Urls.resolve(base, text)
    }

    private fun readAuthor(parser: XmlPullParser): String {
        // Atom: <author><name>Иван</name><uri>…</uri></author>; RSS: <author>mail (Имя)</author>
        val attrName = parser.getAttributeValue(null, "name")
        val all = StringBuilder()
        val name = StringBuilder()
        var depth = 1
        var nameDepth = -1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    depth++
                    if (nameDepth < 0 && parser.name?.lowercase()?.substringAfterLast(':') == "name") {
                        nameDepth = depth
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (depth == nameDepth) nameDepth = -1
                    depth--
                }
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> {
                    val t = parser.text ?: ""
                    if (nameDepth > 0 && depth == nameDepth) name.append(t) else if (nameDepth < 0) all.append(t)
                }
                XmlPullParser.END_DOCUMENT -> depth = 0
                else -> {}
            }
        }
        return Text.clean(name.toString())
            .ifEmpty { Text.clean(all.toString()) }
            .ifEmpty { attrName ?: "" }
    }

    /** Читает текст элемента (включая CDATA и текст вложенных тегов) до его END_TAG. */
    private fun readText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> if (depth >= 1) sb.append(parser.text ?: "")
                XmlPullParser.END_DOCUMENT -> return sb.toString()
                else -> {}
            }
        }
        return sb.toString()
    }

    /** Пропускает элемент целиком (со вложенными). */
    private fun skip(parser: XmlPullParser) {
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return
                else -> {}
            }
        }
    }

    private class ItemBuilder(val base: String?) {
        var guid: String? = null
        var url: String? = null
        var title: String? = null
        var author: String? = null
        var publishedAt: Long? = null
        var summary: String? = null
        var content: String? = null
        var imageUrl: String? = null

        fun resolve(href: String?): String? = Urls.resolve(base, href)

        /**
         * Сохраняет более длинный вариант тела статьи (если в ленте есть и короткий
         * `<content:encoded>`, и полный `<yandex:full-text>` / `<turbo:content>`).
         * Плоский текст без HTML-тегов из `<yandex:full-text>` оборачивается в `<p>`.
         */
        fun setContentIfRicher(raw: String, allowPlainText: Boolean) {
            val normalized = if (allowPlainText && !Text.looksLikeHtml(raw)) {
                Text.plainToHtml(raw)
            } else {
                raw
            }
            if (normalized.isBlank()) return
            val existing = content
            if (existing == null || Text.clean(normalized).length > Text.clean(existing).length) {
                content = normalized
            }
        }

        fun build(): ParsedItem {
            val cleanTitle = title?.let { Text.clean(it) }?.takeIf { it.isNotEmpty() }
            val link = url ?: Urls.resolve(base, guid)
            // Если в ленте нет отдельного content:encoded / yandex:full-text, но <description>
            // содержит полноценную HTML-статью (с разметкой абзацев, длиннее тизера и БЕЗ
            // признаков обрезки/ката вроде #habracut или «Читать далее») — сохраняем её и как contentHtml.
            val promotedSummaryHtml = if (content.isNullOrBlank() && summary != null &&
                Text.hasBlockHtml(summary!!) &&
                Text.clean(summary).length >= FULL_DESCRIPTION_MIN_CHARS &&
                !Text.isTruncatedTeaserHtml(summary!!)
            ) {
                summary
            } else {
                null
            }
            val html = (content ?: promotedSummaryHtml)?.takeIf { it.isNotBlank() }
            val image = imageUrl
                ?: Text.firstImage(html ?: summary)?.let { Urls.resolve(base, it) }
            return ParsedItem(
                guid = guid ?: link ?: cleanTitle,
                url = link,
                title = cleanTitle,
                author = author?.let { Text.clean(it) }?.takeIf { it.isNotEmpty() },
                publishedAt = publishedAt,
                summary = summary?.let { Text.toPlain(it, maxLength = 600) }?.takeIf { it.isNotEmpty() },
                contentHtml = html,
                imageUrl = image,
            )
        }
    }

    companion object {
        /** Порог длины плоского текста в HTML-`<description>`, выше которого считаем его полным телом. */
        private const val FULL_DESCRIPTION_MIN_CHARS = 600
    }
}

/** Разрешение относительных ссылок от адреса ленты. */
object Urls {
    fun resolve(base: String?, href: String?): String? {
        if (href.isNullOrBlank()) return null
        val h = href.trim().replace("\n", "").replace("\r", "")
        if (h.startsWith("data:")) return null
        if (h.startsWith("http://", true) || h.startsWith("https://", true)) return h
        if (base.isNullOrBlank()) return if (h.startsWith("//")) "https:$h" else h
        if (h.startsWith("//")) {
            val scheme = base.substringBefore("://", "https")
            return "$scheme:$h"
        }
        return try {
            val baseUri = URI(base.trim())
            if (!baseUri.isAbsolute) return h
            val resolved = baseUri.resolve(h)
            resolved.toString()
        } catch (_: Exception) {
            val root = base.substringBefore("://").let { scheme ->
                val rest = base.substringAfter("://")
                val host = rest.substringBefore('/')
                "$scheme://$host"
            }
            if (h.startsWith("/")) root + h else base.substringBeforeLast('/') + "/" + h
        }
    }
}

/** Текстовые утилиты: сущности, теги, первая картинка. */
object Text {

    private val TAGS = Regex("""<[^>]*>""")
    private val HTML_TAG = Regex("""<(?:p|div|br|img|a|h[1-6]|ul|ol|li|blockquote|figure|section|article|table|span|strong|em|b|i)\b""", RegexOption.IGNORE_CASE)
    private val BLOCK_HTML_TAG = Regex("""<(?:p|div|br|h[1-6]|ul|ol|li|blockquote|figure|section|article|table)\b""", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("""\s+""")
    private val IMG_TAG = Regex("""<(?:img|source)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val IMG_ATTRS = listOf(
        Regex("""\bdata-src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""\bdata-lazy-src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""\bdata-original\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""\bdata-hi-res-src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
        Regex("""\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
    )
    private val IMG_SRCSET = Regex("""\b(?:data-)?srcset\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)

    private val ENTITIES = mapOf(
        "nbsp" to " ", "mdash" to "—", "ndash" to "–", "laquo" to "«", "raquo" to "»",
        "hellip" to "…", "copy" to "©", "reg" to "®", "trade" to "™", "rsquo" to "’",
        "lsquo" to "‘", "ldquo" to "“", "rdquo" to "”", "sbquo" to "‚", "bdquo" to "„",
        "lsaquo" to "‹", "rsaquo" to "›", "bull" to "•", "middot" to "·",
        "deg" to "°", "euro" to "€", "pound" to "£", "times" to "×", "minus" to "−",
        "plusmn" to "±", "divide" to "÷", "sect" to "§", "para" to "¶",
        "frac12" to "½", "frac14" to "¼", "frac34" to "¾",
        "rarr" to "→", "larr" to "←", "uarr" to "↑", "darr" to "↓", "harr" to "↔",
        "prime" to "′", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "amp" to "&",
        "thinsp" to " ", "ensp" to " ", "emsp" to " ", "shy" to "",
    )

    private val NAMED = Regex("""&([A-Za-z][A-Za-z0-9]{1,31});""")
    private val NUMERIC = Regex("""&#(?:x([0-9A-Fa-f]{1,6})|([0-9]{1,7}));""")

    /** HTML-сущности (именованные и числовые `&#8212;` / `&#x2014;`) → символы. */
    fun unescapeHtml(s: String): String {
        val withNumeric = NUMERIC.replace(s) { m ->
            val hex = m.groupValues[1]
            val dec = m.groupValues[2]
            val cp = if (hex.isNotEmpty()) hex.toIntOrNull(16) else dec.toIntOrNull(10)
            if (cp != null && cp in 0x20..0x10FFFF && !Character.isISOControl(cp)) {
                runCatching { String(Character.toChars(cp)) }.getOrDefault(m.value)
            } else if (cp == 0x09 || cp == 0x0A || cp == 0x0D) {
                " "
            } else {
                m.value
            }
        }
        return NAMED.replace(withNumeric) { m ->
            ENTITIES[m.groupValues[1].lowercase()] ?: m.value
        }
    }

    /** Есть ли в строке HTML-разметка (а не просто плоский текст). */
    fun looksLikeHtml(s: String): Boolean = HTML_TAG.containsMatchIn(s)

    /** Есть ли в строке блочная HTML-разметка (абзацы, переносы, заголовки, списки). */
    fun hasBlockHtml(s: String): Boolean = BLOCK_HTML_TAG.containsMatchIn(s)

    private val CUT_HREF_OR_CLASS = Regex(
        """(?i)(?:#habracut\b|#more(?:-\d+)?\b|class\s*=\s*["'][^"']*\b(?:more-link|read-more|readmore|continue-reading|cut-link)\b)""",
    )

    private val LAST_ANCHOR = Regex("""(?is)<a\b[^>]*>(.*?)</a>""")

    private val CUT_LINK_TEXT = Regex(
        """(?iu)^\s*(?:""" +
            """читать\s+далее|читать\s+дальше|читать\s+полностью|читать\s+целиком|читать\s+на\s+сайте|""" +
            """развернуть(?:\s+статью)?|продолжить\s+чтение|полная\s+версия|перейти\s+к\s+статье|""" +
            """вся\s+статья|подробнее|далее(?:\s*[→»…]|\.{2,3})?|""" +
            """read\s+(?:the\s+)?full\s+(?:article|story|post)|read\s+more|continue\s+reading|""" +
            """keep\s+reading|view\s+full\s+(?:article|story)|full\s+(?:article|story)|""" +
            """read\s+the\s+rest|more(?:\s*[→»…]|\.{2,3})""" +
            """)[\s.!?,:»→…]*$""",
    )

    private val CUT_TAIL_PHRASE = Regex(
        """(?iu)(?:\[\s*(?:\.\.\.|…)\s*\]|\bthe\s+post\b.{0,120}\bappeared\s+first\s+on\b)""",
    )

    private val COMMENTS_ONLY_LINK = Regex("""(?iu)^\s*(?:comments?|комментари[ий]|обсуждение)\s*$""")

    /**
     * Признак того, что HTML из RSS/Atom — это обрезанный тизер (кат), а не полная статья:
     * - явный якорь/класс ката (`#habracut`, `#more-123`, `class="more-link"`),
     * - завершающая ссылка «Читать далее» / «Развернуть статью» / «Read full article» /
     *   «Read the full story at …» / «Continue reading»,
     * - хвостовое многоточие `[…]` / `…` перед ссылкой на оригинал.
     */
    fun isTruncatedTeaserHtml(html: String?): Boolean {
        if (html.isNullOrBlank()) return false
        val tail = if (html.length > 900) html.substring(html.length - 900) else html
        if (CUT_HREF_OR_CLASS.containsMatchIn(tail)) return true
        val anchors = LAST_ANCHOR.findAll(tail).toList()
        // Проверяем последние 2 ссылки (у Ars Technica последняя — "Comments", предпоследняя — "Read full article").
        for (m in anchors.takeLast(2)) {
            val anchorText = clean(m.groupValues[1])
            if (anchorText.isEmpty() || COMMENTS_ONLY_LINK.matches(anchorText)) continue
            if (CUT_LINK_TEXT.matches(anchorText)) return true
            if (anchorText.contains("read the full story", ignoreCase = true) ||
                anchorText.contains("read full article", ignoreCase = true) ||
                anchorText.contains("continue reading", ignoreCase = true) ||
                anchorText.contains("читать далее", ignoreCase = true) ||
                anchorText.contains("читать дальше", ignoreCase = true) ||
                anchorText.contains("читать полностью", ignoreCase = true) ||
                anchorText.contains("развернуть статью", ignoreCase = true)
            ) {
                return true
            }
        }
        val plainTail = clean(tail)
        if (CUT_TAIL_PHRASE.containsMatchIn(plainTail)) return true
        // Многоточие в конце текста прямо перед завершающей ссылкой на оригинал (как у The Verge: «… Read the full story»).
        if (anchors.isNotEmpty()) {
            val beforeLast = clean(tail.substring(0, anchors.last().range.first))
            if (beforeLast.endsWith("…") || beforeLast.endsWith("...")) return true
        }
        return false
    }

    /** Плоский текст (например, из `<yandex:full-text>`) → абзацы `<p>…</p>`. */
    fun plainToHtml(text: String): String {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val sb = StringBuilder(text.length + 64)
        for (raw in lines) {
            val line = SPACES.replace(unescapeHtml(raw), " ").trim()
            if (line.isEmpty()) continue
            sb.append("<p>")
            for (c in line) {
                when (c) {
                    '&' -> sb.append("&amp;")
                    '<' -> sb.append("&lt;")
                    '>' -> sb.append("&gt;")
                    '"' -> sb.append("&quot;")
                    else -> sb.append(c)
                }
            }
            sb.append("</p>")
        }
        return sb.toString()
    }

    /** Выбор лучшего кандидата из `srcset` (максимальная ширина ≤ 1600w, без `data:`). */
    fun pickFromSrcset(srcset: String?): String? {
        if (srcset.isNullOrBlank()) return null
        val candidates = ArrayList<Pair<String, Int>>()
        for (part in srcset.split(',')) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            val tokens = trimmed.split(SPACES)
            val url = tokens.firstOrNull()?.trim().orEmpty()
            if (url.isEmpty() || url.startsWith("data:", ignoreCase = true)) continue
            val descriptor = tokens.getOrNull(1)?.lowercase().orEmpty()
            val score = when {
                descriptor.endsWith("w") -> descriptor.dropLast(1).toIntOrNull() ?: 0
                descriptor.endsWith("x") -> ((descriptor.dropLast(1).toDoubleOrNull() ?: 1.0) * 600).toInt()
                else -> 0
            }
            candidates.add(url to score)
        }
        if (candidates.isEmpty()) return null
        val reasonable = candidates.filter { it.second in 1..1600 }.maxByOrNull { it.second }
        if (reasonable != null) return reasonable.first
        return candidates.maxByOrNull { it.second }?.first ?: candidates.first().first
    }

    /** Значение известной HTML-сущности по имени (без & и ;), null — если такой нет. */
    fun entityOrNull(name: String): String? = ENTITIES[name.lowercase()]

    /** Заголовок/автор: без тегов, без сущностей, без переводов строк. */
    fun clean(s: String?): String {
        if (s.isNullOrBlank()) return ""
        val noTags = TAGS.replace(s, " ")
        return SPACES.replace(unescapeHtml(noTags), " ").trim()
    }

    /** Описание: без тегов, схлопнутые пробелы, обрезано до maxLength. */
    fun toPlain(s: String?, maxLength: Int = 600): String {
        val plain = clean(s)
        if (plain.length <= maxLength) return plain
        return plain.take(maxLength).trimEnd() + "…"
    }

    /** Первая картинка из HTML (data-src, data-lazy-src, data-original, src, srcset; пропускает data: URI). */
    fun firstImage(html: String?): String? {
        if (html.isNullOrBlank()) return null
        for (match in IMG_TAG.findAll(html)) {
            val tag = match.value
            for (attr in IMG_ATTRS) {
                val url = attr.find(tag)?.groupValues?.getOrNull(1)?.trim()
                if (!url.isNullOrEmpty() && !url.startsWith("data:", ignoreCase = true)) {
                    return url
                }
            }
            val srcset = IMG_SRCSET.find(tag)?.groupValues?.getOrNull(1)?.trim()
            pickFromSrcset(srcset)?.let { return it }
        }
        return null
    }
}
