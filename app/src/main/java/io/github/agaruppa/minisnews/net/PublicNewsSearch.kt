package io.github.agaruppa.minisnews.net

import io.github.agaruppa.minisnews.parse.FeedParser
import io.github.agaruppa.minisnews.parse.NewsCandidate
import io.github.agaruppa.minisnews.parse.Text
import io.github.agaruppa.minisnews.parse.TopicDedup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Поиск новостей по отслеживаемым сюжетам через 100% публичные источники без API-ключей:
 * - **Bing News RSS** — прямые URL первоисточников + текстовые сниппеты;
 * - **Google News RSS** — максимальный охват RU/EN + фильтр свежести `when:<N>d`.
 */
class PublicNewsSearch(
    baseHttp: OkHttpClient,
    private val parser: FeedParser = FeedParser(),
    private val bingBaseUrl: String = BING_BASE_URL,
    private val googleBaseUrl: String = GOOGLE_BASE_URL,
) {
    private val client: OkHttpClient = baseHttp.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Поиск через Bing News RSS: извлекает прямой URL из `url=` параметра и чистый сниппет.
     */
    suspend fun searchBing(
        query: String,
        market: String = "ru-RU",
        now: Long = System.currentTimeMillis(),
        limit: Int = 15,
    ): List<NewsCandidate> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(cleanQuery, Charsets.UTF_8.name())
        val url = "$bingBaseUrl?q=$encoded&format=rss&mkt=$market"
        val bytes = fetchBytes(url) ?: return emptyList()
        val parsed = runCatching { parser.parse(bytes, url) }.getOrNull() ?: return emptyList()
        return parsed.items.take(limit).mapNotNull { item ->
            val title = item.title?.trim().orEmpty()
            val rawLink = item.url?.trim().orEmpty()
            if (title.isEmpty() || rawLink.isEmpty()) return@mapNotNull null
            val direct = TopicDedup.extractBingDirectUrl(rawLink) ?: rawLink
            val source = item.author?.trim()?.takeIf { it.isNotBlank() } ?: hostOf(direct)
            val summary = Text.clean(item.summary).takeIf { it.isNotBlank() }
            NewsCandidate(
                title = title,
                url = direct,
                source = source,
                publishedAt = item.publishedAt ?: now,
                summary = summary,
                origin = NewsCandidate.ORIGIN_BING,
                hasDirectUrl = !direct.contains("bing.com/news/apiclick", ignoreCase = true),
                imageUrl = item.imageUrl,
            )
        }
    }

    /**
     * Поиск через Google News RSS с нативным фильтром свежести `when:<daysBack>d`.
     */
    suspend fun searchGoogle(
        query: String,
        lang: String = "ru",
        daysBack: Int = 3,
        now: Long = System.currentTimeMillis(),
        limit: Int = 20,
    ): List<NewsCandidate> {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return emptyList()
        val fullQuery = if (daysBack > 0) "$cleanQuery when:${daysBack}d" else cleanQuery
        val encoded = URLEncoder.encode(fullQuery, Charsets.UTF_8.name())
        val (hl, gl, ceid) = when (lang.lowercase()) {
            "ru" -> Triple("ru", "RU", "RU:ru")
            else -> Triple("en-US", "US", "US:en")
        }
        val url = "$googleBaseUrl?q=$encoded&hl=$hl&gl=$gl&ceid=$ceid"
        val bytes = fetchBytes(url) ?: return emptyList()
        val parsed = runCatching { parser.parse(bytes, url) }.getOrNull() ?: return emptyList()
        return parsed.items.take(limit).mapNotNull { item ->
            val rawTitle = item.title?.trim().orEmpty()
            val link = item.url?.trim().orEmpty()
            if (rawTitle.isEmpty() || link.isEmpty()) return@mapNotNull null
            val (title, extractedSource) = TopicDedup.splitGoogleNewsTitle(rawTitle)
            val source = extractedSource
                ?: item.author?.trim()?.takeIf { it.isNotBlank() }
                ?: hostOf(link)
            val isGoogleWrapped = link.contains("news.google.com/rss/articles/", ignoreCase = true)
            NewsCandidate(
                title = title,
                url = link,
                source = source,
                publishedAt = item.publishedAt ?: now,
                summary = null,
                origin = NewsCandidate.ORIGIN_GOOGLE,
                hasDirectUrl = !isGoogleWrapped,
                imageUrl = item.imageUrl,
            )
        }
    }

    /**
     * Точечный поиск прямой ссылки для уже отобранной статьи Google News (вызывается только
     * для 1–2 финальных победителей, чтобы FullTextService мог загрузить полный текст).
     */
    suspend fun resolveDirectUrlViaBing(
        candidate: NewsCandidate,
        market: String = "ru-RU",
        now: Long = System.currentTimeMillis(),
    ): NewsCandidate? {
        if (candidate.hasDirectUrl) return candidate
        val query = buildString {
            append(candidate.title.take(100))
            if (candidate.source.isNotBlank() && !candidate.source.contains("google", ignoreCase = true)) {
                append(' ').append(candidate.source)
            }
        }
        val results = searchBing(query = query, market = market, now = now, limit = 5)
        if (results.isEmpty()) return null
        val targetTokens = TopicDedup.titleTokens(candidate.title)
        return results
            .filter { it.hasDirectUrl }
            .maxByOrNull { TopicDedup.jaccardSimilarity(targetTokens, TopicDedup.titleTokens(it.title)) }
            ?.takeIf { TopicDedup.jaccardSimilarity(targetTokens, TopicDedup.titleTokens(it.title)) >= 0.45 }
    }

    private suspend fun fetchBytes(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/rss+xml, application/xml, text/xml, */*")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body.bytes()
            }
        }.getOrNull()
    }

    private fun hostOf(url: String): String =
        runCatching { URI(url).host?.removePrefix("www.").orEmpty() }.getOrDefault("")

    companion object {
        const val BING_BASE_URL = "https://www.bing.com/news/search"
        const val GOOGLE_BASE_URL = "https://news.google.com/rss/search"
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 MinisNews/1.0"
    }
}
