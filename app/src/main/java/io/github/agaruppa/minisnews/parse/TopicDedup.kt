package io.github.agaruppa.minisnews.parse

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** Кандидат новости из публичного поиска (Bing News, Google News) или локальных RSS-подписок. */
data class NewsCandidate(
    val title: String,
    val url: String,
    val source: String,
    val publishedAt: Long,
    val summary: String? = null,
    val origin: String = ORIGIN_BING,
    val hasDirectUrl: Boolean = true,
    val imageUrl: String? = null,
    val existingContentHtml: String? = null,
) {
    companion object {
        const val ORIGIN_BING = "bing"
        const val ORIGIN_GOOGLE = "google"
        const val ORIGIN_LOCAL = "local"
    }
}

/**
 * Чистая дедупликация и эвристический отбор кандидатов новостей по отслеживаемому сюжету:
 * без Android-зависимостей, проверяется быстрыми JVM-тестами.
 */
object TopicDedup {

    private val TRACKING_PARAMS = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
        "fbclid", "gclid", "yclid", "ysclid", "mc_cid", "mc_eid", "ref", "oc", "ns_mchannel",
    )

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "are", "was", "were", "will", "have",
        "has", "about", "into", "over", "after", "news", "says", "said",
        "что", "как", "для", "при", "или", "это", "его", "она", "они", "все", "всё", "был", "была",
        "были", "будет", "после", "через", "также", "более", "из-за", "между", "вокруг", "против",
    )

    /** Извлекает прямой URL первоисточника из ссылки Bing News RSS (`apiclick.aspx?...&url=...`). */
    fun extractBingDirectUrl(rawLink: String): String? {
        val link = rawLink.trim()
        if (link.isEmpty()) return null
        val qIdx = link.indexOf('?')
        if (qIdx < 0) return link.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val query = link.substring(qIdx + 1)
        for (part in query.split('&')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val key = part.substring(0, eq).lowercase(Locale.US)
            if (key == "url") {
                val decoded = runCatching {
                    URLDecoder.decode(part.substring(eq + 1), Charsets.UTF_8.name())
                }.getOrNull()?.trim()
                if (!decoded.isNullOrBlank() && (decoded.startsWith("http://") || decoded.startsWith("https://"))) {
                    return decoded
                }
            }
        }
        return link.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    /** Канонизация URL для дедупликации: без utm/трекеров, якоря, www и завершающего слэша. */
    fun canonicalUrl(rawUrl: String?): String {
        val raw = rawUrl?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        return runCatching {
            val uri = URI(raw)
            val host = (uri.host ?: "").lowercase(Locale.US).removePrefix("www.")
            val path = (uri.path ?: "").trimEnd('/')
            val keptQuery = uri.rawQuery
                ?.split('&')
                ?.filter { param ->
                    val k = param.substringBefore('=').lowercase(Locale.US)
                    k.isNotBlank() && k !in TRACKING_PARAMS && !k.startsWith("utm_")
                }
                ?.sorted()
                ?.joinToString("&")
                ?.takeIf { it.isNotBlank() }
            buildString {
                append(host)
                append(path)
                if (keptQuery != null) append('?').append(keptQuery)
            }
        }.getOrElse { raw.lowercase(Locale.US).substringBefore('#').trimEnd('/') }
    }

    /** Нормализованный набор значимых слов заголовка (длина >= 3, без стоп-слов). */
    fun titleTokens(title: String?): Set<String> {
        if (title.isNullOrBlank()) return emptySet()
        val out = HashSet<String>()
        val sb = StringBuilder()
        for (ch in title.lowercase(Locale.ROOT)) {
            if (ch.isLetterOrDigit()) {
                sb.append(ch)
            } else if (sb.isNotEmpty()) {
                val word = sb.toString()
                sb.setLength(0)
                if (word.length >= 3 && word !in STOP_WORDS) out.add(word)
            }
        }
        if (sb.isNotEmpty()) {
            val word = sb.toString()
            if (word.length >= 3 && word !in STOP_WORDS) out.add(word)
        }
        return out
    }

    /** Коэффициент Жаккара по словам двух заголовков (0.0 .. 1.0). */
    fun jaccardSimilarity(a: Set<String>, b: Set<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var inter = 0
        for (t in a) if (t in b) inter++
        val union = a.size + b.size - inter
        return if (union <= 0) 0.0 else inter.toDouble() / union.toDouble()
    }

    /**
     * Убирает дубли относительно уже сохранённых статей темы (`existingUrls`, `existingTitles`)
     * и внутри самой свежей выборки. При совпадении приоритет отдаётся кандидату с прямой ссылкой
     * и более полным сниппетом (Bing/Local выше Google News).
     */
    fun deduplicate(
        candidates: List<NewsCandidate>,
        existingUrls: Collection<String>,
        existingTitles: Collection<String>,
        similarityThreshold: Double = 0.55,
    ): List<NewsCandidate> {
        if (candidates.isEmpty()) return emptyList()
        val seenUrls = existingUrls.map { canonicalUrl(it) }.filter { it.isNotEmpty() }.toHashSet()
        val seenTitleTokens = existingTitles.map { titleTokens(it) }.filter { it.isNotEmpty() }.toMutableList()

        // Сортируем так, чтобы при дубле побеждал кандидат с прямой ссылкой, более длинным сниппетом и свежее.
        val prioritized = candidates.sortedWith(
            compareByDescending<NewsCandidate> { it.hasDirectUrl }
                .thenByDescending { it.summary?.length ?: 0 }
                .thenByDescending { it.publishedAt }
        )

        val unique = ArrayList<NewsCandidate>(prioritized.size)
        for (cand in prioritized) {
            val title = cand.title.trim()
            val url = cand.url.trim()
            if (title.isEmpty() || url.isEmpty()) continue

            val canon = canonicalUrl(url)
            if (canon.isNotEmpty() && canon in seenUrls) continue

            val tokens = titleTokens(title)
            if (tokens.isNotEmpty() && seenTitleTokens.any { jaccardSimilarity(tokens, it) >= similarityThreshold }) {
                continue
            }

            if (canon.isNotEmpty()) seenUrls.add(canon)
            if (tokens.isNotEmpty()) seenTitleTokens.add(tokens)
            unique.add(cand)
        }
        return unique.sortedByDescending { it.publishedAt }
    }

    /**
     * Фоллбэк-отбор 1..[maxCount] наиболее релевантных статей без ИИ (если ключ ИИ не настроен):
     * оценивает пересечение слов с запросом, наличие прямой ссылки и свежесть.
     */
    fun heuristicPick(
        candidates: List<NewsCandidate>,
        query: String,
        queryEn: String? = null,
        maxCount: Int = 1,
    ): List<NewsCandidate> {
        if (candidates.isEmpty() || maxCount <= 0) return emptyList()
        val queryTokens = titleTokens(query) + titleTokens(queryEn)
        val newest = candidates.maxOfOrNull { it.publishedAt } ?: 0L
        return candidates
            .map { cand ->
                val textTokens = titleTokens(cand.title) + titleTokens(cand.summary)
                val overlap = if (queryTokens.isEmpty()) 0.0
                else queryTokens.count { it in textTokens }.toDouble() / queryTokens.size.toDouble()
                val directBonus = if (cand.hasDirectUrl) 0.25 else 0.0
                val summaryBonus = if (!cand.summary.isNullOrBlank()) 0.15 else 0.0
                val ageHours = ((newest - cand.publishedAt).coerceAtLeast(0L)) / 3_600_000.0
                val recencyBonus = (1.0 / (1.0 + ageHours / 24.0)) * 0.25
                cand to (overlap + directBonus + summaryBonus + recencyBonus)
            }
            .filter { (cand, score) ->
                queryTokens.isEmpty() || score >= 0.35 || cand.origin == NewsCandidate.ORIGIN_LOCAL
            }
            .sortedByDescending { it.second }
            .take(maxCount)
            .map { it.first }
    }

    /** Убирает хвост « - Название источника» из заголовков Google News и возвращает (title, source). */
    fun splitGoogleNewsTitle(rawTitle: String): Pair<String, String?> {
        val clean = rawTitle.trim()
        val idx = clean.lastIndexOf(" - ")
        if (idx <= 10 || idx >= clean.length - 3) return clean to null
        val source = clean.substring(idx + 3).trim()
        if (source.length > 60) return clean to null
        return clean.substring(0, idx).trim() to source
    }
}
