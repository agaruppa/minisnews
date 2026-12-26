package io.github.agaruppa.minisnews.net

import io.github.agaruppa.minisnews.parse.FeedCharsets
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Загрузка ленты по HTTP (4.1): условные запросы по ETag/Last-Modified, кодировка из
 * Content-Type, разумный Accept.
 *
 * 304 Not Modified → [FetchResult.NotModified]; 200 → [FetchResult.Body] с байтами и
 * подсказкой кодировки; всё остальное (включая сетевые ошибки) → [FetchResult.Failure]
 * с человекочитаемым текстом — он попадёт в `feeds.error`.
 */
class FeedFetcher(private val client: OkHttpClient) {

    sealed interface FetchResult {
        data class Body(
            val bytes: ByteArray,
            val charset: String?,
            val etag: String?,
            val lastModified: String?,
            val finalUrl: String,
            val contentType: String?,
        ) : FetchResult

        data class NotModified(
            val etag: String?,
            val lastModified: String?,
        ) : FetchResult

        data class Failure(val message: String) : FetchResult
    }

    fun fetch(url: String, etag: String? = null, lastModified: String? = null): FetchResult {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", HttpClient.USER_AGENT)
            .header(
                "Accept",
                "application/rss+xml, application/atom+xml, application/rdf+xml;q=0.9, " +
                    "application/xml;q=0.9, text/xml;q=0.9, */*;q=0.5",
            )
        if (!etag.isNullOrBlank()) builder.header("If-None-Match", etag)
        if (!lastModified.isNullOrBlank()) builder.header("If-Modified-Since", lastModified)

        return try {
            client.newCall(builder.build()).execute().use { response ->
                val newEtag = response.header("ETag")
                val newLastModified = response.header("Last-Modified")
                when {
                    response.code == 304 -> FetchResult.NotModified(newEtag, newLastModified)
                    response.isSuccessful -> {
                        val contentType = response.header("Content-Type")
                        val bytes = PageFetcher.readBounded(response.body.byteStream(), MAX_FEED_BYTES)
                            ?: return FetchResult.Failure("Лента слишком большая (> ${MAX_FEED_BYTES / (1024 * 1024)} МБ)")
                        FetchResult.Body(
                            bytes = bytes,
                            charset = FeedCharsets.charsetFromContentType(contentType),
                            etag = newEtag,
                            lastModified = newLastModified,
                            finalUrl = response.request.url.toString(),
                            contentType = contentType,
                        )
                    }
                    else -> FetchResult.Failure("HTTP ${response.code} ${response.message}".trim())
                }
            }
        } catch (e: IOException) {
            FetchResult.Failure("Сеть: ${e.message ?: e.javaClass.simpleName}")
        } catch (e: IllegalArgumentException) {
            FetchResult.Failure("Плохой адрес: ${e.message}")
        } catch (e: Exception) {
            FetchResult.Failure("Ошибка: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    companion object {
        /** Защита от OOM на аномально больших ответах лент. */
        const val MAX_FEED_BYTES = 10 * 1024 * 1024
    }
}
