package io.github.agaruppa.minisnews.parse

import org.jsoup.nodes.Document

/**
 * Структурированные данные статьи из `<script type="application/ld+json">` (Schema.org).
 *
 * Чистый Kotlin без зависимости от `org.json` (работает и в Android, и в чистых JVM-тестах).
 * Поддерживает одиночные объекты, массивы `[…]`, графы `@graph` и вложенные объекты `image`.
 */
internal object JsonLdExtractor {

    data class ArticleData(
        val headline: String?,
        val body: String,
        val image: String?,
    )

    private val ARTICLE_TYPES = setOf(
        "article", "newsarticle", "blogposting", "reportagenewsarticle",
        "techarticle", "analysisnewsarticle", "opinionnewsarticle", "reviewnewsarticle",
        "socialmediaposting", "liveblogposting", "scholarlyarticle", "webpage",
    )

    private val HTML_COMMENTS = Regex("""^\s*<!--|--\s*>\s*$""")

    fun extract(doc: Document, baseUrl: String?): ArticleData? {
        var best: ArticleData? = null
        for (script in doc.select("script[type]")) {
            val type = script.attr("type").trim().lowercase()
            if (!type.contains("ld+json")) continue
            val raw = script.data().trim()
            if (raw.isEmpty()) continue
            val cleaned = HTML_COMMENTS.replace(raw, "").trim()
            val parsed = parseJson(cleaned) ?: continue
            collectCandidates(parsed, baseUrl) { candidate ->
                if (best == null || candidate.body.length > best!!.body.length) {
                    best = candidate
                }
            }
        }
        return best
    }

    private fun collectCandidates(node: Any?, baseUrl: String?, onFound: (ArticleData) -> Unit) {
        when (node) {
            is List<*> -> for (item in node) collectCandidates(item, baseUrl, onFound)
            is Map<*, *> -> {
                val graph = node["@graph"]
                if (graph != null) collectCandidates(graph, baseUrl, onFound)

                val body = extractBody(node["articleBody"]) ?: extractBody(node["text"])
                if (body != null && isArticleType(node["@type"])) {
                    val headline = (node["headline"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                        ?: (node["name"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
                    val image = extractImage(node["image"], baseUrl)
                        ?: extractImage(node["thumbnailUrl"], baseUrl)
                    onFound(ArticleData(headline = headline, body = body, image = image))
                }

                // Иногда статья лежит внутри mainEntity / mainEntityOfPage
                node["mainEntity"]?.let { collectCandidates(it, baseUrl, onFound) }
            }
        }
    }

    private fun isArticleType(typeNode: Any?): Boolean = when (typeNode) {
        is String -> normalizeType(typeNode) in ARTICLE_TYPES
        is List<*> -> typeNode.any { it is String && normalizeType(it) in ARTICLE_TYPES }
        null -> true // если @type не указан, но есть articleBody — берём
        else -> false
    }

    private fun normalizeType(raw: String): String =
        raw.trim().substringAfterLast('/').substringAfterLast(':').lowercase()

    private fun extractBody(value: Any?): String? = when (value) {
        is String -> Text.unescapeHtml(value).trim().takeIf { it.isNotEmpty() }
        is List<*> -> value.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .joinToString("\n\n")
            .let { Text.unescapeHtml(it).trim() }
            .takeIf { it.isNotEmpty() }
        else -> null
    }

    private fun extractImage(value: Any?, baseUrl: String?): String? = when (value) {
        is String -> resolveHttpImage(value, baseUrl)
        is List<*> -> value.firstNotNullOfOrNull { extractImage(it, baseUrl) }
        is Map<*, *> -> {
            (value["url"] as? String)?.let { resolveHttpImage(it, baseUrl) }
                ?: (value["contentUrl"] as? String)?.let { resolveHttpImage(it, baseUrl) }
                ?: extractImage(value["url"], baseUrl)
        }
        else -> null
    }

    private fun resolveHttpImage(raw: String, baseUrl: String?): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("data:", ignoreCase = true)) return null
        val abs = Urls.resolve(baseUrl, trimmed) ?: return null
        return abs.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }

    // --- минимальный устойчивый JSON-парсер (pure Kotlin, без зависимостей) -----

    internal fun parseJson(input: String): Any? = runCatching {
        val reader = JsonReader(input)
        val value = reader.readValue()
        value
    }.getOrNull()

    private class JsonReader(private val s: String) {
        private var pos = 0
        private var depth = 0

        fun readValue(): Any? {
            skipWs()
            if (pos >= s.length) return null
            if (depth > MAX_DEPTH) error("json too deep")
            return when (val c = s[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                '-', in '0'..'9' -> readNumber()
                else -> error("unexpected char '$c' at $pos")
            }
        }

        private fun readObject(): Map<String, Any?> {
            depth++
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                depth--
                return map
            }
            while (pos < s.length) {
                skipWs()
                if (pos < s.length && s[pos] == '}') {
                    pos++
                    break
                }
                val key = readString()
                skipWs()
                if (pos >= s.length || s[pos] != ':') error("expected ':' at $pos")
                pos++
                val value = readValue()
                map[key] = value
                skipWs()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < s.length && s[pos] == '}') {
                    pos++
                    break
                }
                error("expected ',' or '}' at $pos")
            }
            depth--
            return map
        }

        private fun readArray(): List<Any?> {
            depth++
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                depth--
                return list
            }
            while (pos < s.length) {
                skipWs()
                if (pos < s.length && s[pos] == ']') {
                    pos++
                    break
                }
                list.add(readValue())
                skipWs()
                if (pos < s.length && s[pos] == ',') {
                    pos++
                    continue
                }
                if (pos < s.length && s[pos] == ']') {
                    pos++
                    break
                }
                error("expected ',' or ']' at $pos")
            }
            depth--
            return list
        }

        private fun readString(): String {
            if (pos >= s.length || s[pos] != '"') error("expected '\"' at $pos")
            pos++
            val sb = StringBuilder()
            while (pos < s.length) {
                val c = s[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) error("unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) error("short unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                pos += 4
                                val code = hex.toIntOrNull(16) ?: error("bad unicode escape")
                                sb.append(code.toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    // Реальные сайты иногда вставляют сырые переводы строк внутри JSON-LD строк — терпим.
                    else -> sb.append(c)
                }
            }
            error("unterminated string")
        }

        private fun readLiteral(expected: String, value: Any?): Any? {
            if (!s.startsWith(expected, pos)) error("expected $expected at $pos")
            pos += expected.length
            return value
        }

        private fun readNumber(): Number {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < s.length && s[pos] == '.') {
                isFloat = true
                pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            val raw = s.substring(start, pos)
            return if (isFloat) raw.toDoubleOrNull() ?: 0.0 else raw.toLongOrNull() ?: 0L
        }

        private fun skipWs() {
            while (pos < s.length) {
                val c = s[pos]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\uFEFF') pos++
                else break
            }
        }

        companion object {
            private const val MAX_DEPTH = 32
        }
    }
}
