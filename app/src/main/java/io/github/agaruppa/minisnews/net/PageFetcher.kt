package io.github.agaruppa.minisnews.net

import io.github.agaruppa.minisnews.parse.FeedCharsets
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Загрузка страницы статьи по URL (4.3) через общий [HttpClient]: таймауты, редиректы и
 * gzip — штатно (OkHttp сам просит и распаковывает gzip), кодировка — из BOM, заголовка
 * Content-Type, `<meta charset>` и, если ничего не сказано, UTF-8.
 */
class PageFetcher(private val client: OkHttpClient) {

    sealed interface Result {
        data class Ok(val html: String, val finalUrl: String, val charset: String) : Result
        data class Failure(val message: String) : Result
    }

    fun fetch(url: String): Result {
        val request = try {
            Request.Builder()
                .url(url)
                .header("User-Agent", HttpClient.USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.5")
                .header("Accept-Language", "ru,en;q=0.8")
                .build()
        } catch (e: IllegalArgumentException) {
            return Result.Failure("Плохой адрес: ${e.message}")
        }

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return Result.Failure("HTTP ${response.code} ${response.message}".trim())
                }
                val bytes = readBounded(response.body.byteStream(), MAX_BYTES)
                    ?: return Result.Failure("Страница слишком большая (> ${MAX_BYTES / 1024} КБ)")
                if (bytes.isEmpty()) return Result.Failure("Пустая страница")
                val charset = charsetOf(bytes, FeedCharsets.charsetFromContentType(response.header("Content-Type")))
                val html = String(bytes, charset)
                Result.Ok(html, response.request.url.toString(), charset.name())
            }
        } catch (e: CancellationException) {
            // отмена корутины — не ошибка загрузки: пробрасываем наверх
            throw e
        } catch (e: IOException) {
            Result.Failure("Сеть: ${e.message ?: e.javaClass.simpleName}")
        } catch (e: Exception) {
            Result.Failure("Ошибка: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    companion object {
        /** Предел размера страницы: больше — не статья, а свалка. */
        const val MAX_BYTES = 4 * 1024 * 1024

        /** Потоковое чтение с жёсткой отсечкой до аллокации всего тела в памяти; null — превышен лимит. */
        internal fun readBounded(stream: java.io.InputStream, maxBytes: Int): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            stream.use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
            }
            return out.toByteArray()
        }

        private val META_CHARSET = Regex(
            """<meta[^>]+charset\s*=\s*["']?([A-Za-z0-9._\-]+)""",
            RegexOption.IGNORE_CASE,
        )

        /**
         * Кодировка страницы: BOM → Content-Type → `<meta charset>` в первых 4 КБ → UTF-8.
         */
        fun charsetOf(bytes: ByteArray, contentTypeCharset: String?): Charset {
            FeedCharsets.bomCharset(bytes)?.let { return it }
            contentTypeCharset?.let { name ->
                FeedCharsets.forNameOrNull(name)?.let { return it }
            }
            val head = String(bytes, 0, minOf(bytes.size, 4096), StandardCharsets.ISO_8859_1)
            META_CHARSET.find(head)?.let { m ->
                FeedCharsets.forNameOrNull(m.groupValues[1])?.let { return it }
            }
            return StandardCharsets.UTF_8
        }
    }
}
