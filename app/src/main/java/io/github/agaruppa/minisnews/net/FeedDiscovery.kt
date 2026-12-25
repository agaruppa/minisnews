package io.github.agaruppa.minisnews.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException

/**
 * Автопоиск ленты по адресу сайта (4.1, простой вариант).
 *
 * 1. Адрес уже похож на ленту (.xml/.rss/.rdf/.atom, /feed, /rss, ?feed=) — отдаём как есть.
 * 2. Иначе тянем HTML и ищем `<link rel="alternate" type="application/rss+xml|atom+xml">`.
 * 3. Сервер сам ответил лентой (Content-Type rss/atom/xml) — берём тот же адрес.
 *
 * Ничего не нашлось или сайт не открылся — null (тогда канал добавится по введённому адресу
 * и ошибка разбора покажется в списке подписок).
 */
class FeedDiscovery(private val client: OkHttpClient) {

    fun discover(input: String): String? {
        val url = normalize(input) ?: return null
        if (looksLikeFeed(url)) return url
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", HttpClient.USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.5")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                if (isFeedContentType(contentType)) return response.request.url.toString()
                val html = response.body.string()
                findAlternateLink(html, response.request.url.toString())
            }
        } catch (_: IOException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /** Находит ссылку на ленту в HTML страницы (null — если нет). */
    fun findAlternateLink(html: String, baseUrl: String): String? {
        val doc = runCatching { Jsoup.parse(html, baseUrl) }.getOrNull() ?: return null
        var fallback: String? = null
        for (link in doc.select("link[rel~=(?i)alternate], link[type]")) {
            val type = link.attr("type").lowercase()
            val href = link.attr("href").trim()
            if (href.isEmpty()) continue
            val abs = link.absUrl("href").ifEmpty { resolve(baseUrl, href) } ?: continue
            when {
                type.contains("rss") || type.contains("atom") || type.contains("rdf") -> return abs
                type.contains("xml") && fallback == null -> fallback = abs
            }
        }
        return fallback
    }

    companion object {
        private val FEED_EXT = Regex(
            """(\.(xml|rss|rdf|atom)(\?.*)?$)|(/feed/?(\?.*)?$)|(/rss/?(\?.*)?$)|([?&](feed|rss)=)""",
            RegexOption.IGNORE_CASE,
        )

        fun looksLikeFeed(url: String): Boolean = FEED_EXT.containsMatchIn(url)

        fun isFeedContentType(contentType: String): Boolean =
            contentType.contains("rss") || contentType.contains("atom") ||
                contentType.contains("rdf") || contentType.contains("xml")

        /** Приводит «example.com» к https://example.com; null — если это не адрес. */
        fun normalize(input: String): String? {
            val raw = input.trim()
            if (raw.isEmpty()) return null
            val withScheme = when {
                raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
                raw.startsWith("//") -> "https:$raw"
                // чужую схему (ftp://, file://, content://) не переделываем в https
                raw.contains("://") -> return null
                else -> "https://$raw"
            }
            return try {
                withScheme.toHttpUrl().toString()
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        fun resolve(base: String, href: String): String? = try {
            base.toHttpUrl().resolve(href)?.toString()
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
