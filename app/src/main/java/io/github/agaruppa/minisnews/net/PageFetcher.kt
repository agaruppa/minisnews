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
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7")
                .build()
        } catch (e: IllegalArgumentException) {
            return Result.Failure("Плохой адрес: ${e.message}")
        }

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val detail = when (response.code) {
                        401, 403 -> "HTTP ${response.code} — сайт ограничил прямую загрузку"
                        else -> "HTTP ${response.code} ${response.message}".trim()
                    }
                    return Result.Failure(detail)
                }
                val contentType = response.header("Content-Type")
                if (!isTextualContentType(contentType)) {
                    return Result.Failure("Страница не в формате HTML (${contentType?.substringBefore(';')?.trim()})")
                }
                val bytes = readBounded(response.body.byteStream(), MAX_BYTES)
                    ?: return Result.Failure("Страница слишком большая (> ${MAX_BYTES / 1024} КБ)")
                if (bytes.isEmpty()) return Result.Failure("Пустая страница")
                val (html, charset) = decodeHtml(bytes, FeedCharsets.charsetFromContentType(contentType))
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

        /** Отсекаем заведомо бинарные ответы (PDF, картинки, архивы). */
        internal fun isTextualContentType(contentType: String?): Boolean {
            if (contentType.isNullOrBlank()) return true
            val mime = contentType.substringBefore(';').trim().lowercase()
            return mime.startsWith("text/") ||
                mime.contains("html") ||
                mime.contains("xml") ||
                mime == "application/json"
        }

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
         * Кодировка страницы: BOM → Content-Type → `<meta charset>` в первых 8 КБ → UTF-8.
         */
        fun charsetOf(bytes: ByteArray, contentTypeCharset: String?): Charset {
            FeedCharsets.bomCharset(bytes)?.let { return it }
            contentTypeCharset?.let { name ->
                FeedCharsets.forNameOrNull(name)?.let { return it }
            }
            metaCharset(bytes)?.let { return it }
            return StandardCharsets.UTF_8
        }

        private fun metaCharset(bytes: ByteArray): Charset? {
            val head = String(bytes, 0, minOf(bytes.size, 8192), StandardCharsets.ISO_8859_1)
            return META_CHARSET.find(head)?.let { m -> FeedCharsets.forNameOrNull(m.groupValues[1]) }
        }

        /**
         * Декодирует HTML с автопочинкой «врущего» заголовка `Content-Type: charset=utf-8`
         * на реальных байтах `windows-1251` (или кодировке из `<meta charset>`).
         */
        internal fun decodeHtml(bytes: ByteArray, contentTypeCharset: String?): Pair<String, Charset> {
            val primary = charsetOf(bytes, contentTypeCharset)
            val text = String(bytes, primary)
            if (!text.contains('\uFFFD')) return text to primary
            val fallbacks = listOfNotNull(
                metaCharset(bytes),
                FeedCharsets.forNameOrNull("windows-1251"),
            ).distinct().filter { it != primary }
            for (alt in fallbacks) {
                val decoded = String(bytes, alt)
                if (!decoded.contains('\uFFFD')) return decoded to alt
            }
            return text to primary
        }
    }
}
