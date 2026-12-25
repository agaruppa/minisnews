package io.github.agaruppa.minisnews.parse

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Определение кодировки ленты (4.1): BOM → XML-декларация → charset из Content-Type → UTF-8.
 *
 * Порядок именно такой: у живых сайтов Content-Type часто врёт («text/xml» без charset или
 * charset=utf-8 при windows-1251 внутри), а XML-декларация совпадает с реальными байтами.
 * Любая неизвестная/неподдерживаемая кодировка — молча UTF-8, без падения.
 */
object FeedCharsets {

    /** Кодировка по байтам и подсказке из заголовка Content-Type. */
    fun detect(bytes: ByteArray, contentTypeCharset: String? = null): Charset {
        bomCharset(bytes)?.let { return it }
        // Явный charset в HTTP-заголовке главнее XML-декларации (RFC 7303);
        // если сервер врёт — FeedParser пробует windows-1251 при «кракозябрах».
        contentTypeCharset?.let { hint ->
            val name = charsetFromContentType(hint) ?: hint.trim()
            forNameOrNull(name)?.let { return it }
        }
        xmlDeclarationCharset(bytes)?.let { return it }
        return StandardCharsets.UTF_8
    }

    /** BOM в начале файла (UTF-8, UTF-16LE/BE). */
    fun bomCharset(bytes: ByteArray): Charset? {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return StandardCharsets.UTF_8
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return StandardCharsets.UTF_16LE
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return StandardCharsets.UTF_16BE
        }
        return null
    }

    private val DECL = Regex("""<\?xml[^>]*?encoding\s*=\s*["']([A-Za-z0-9._\-]+)["']""")

    /** encoding="..." из XML-декларации (первые 2 КБ читаем как Latin-1 — этого хватает). */
    fun xmlDeclarationCharset(bytes: ByteArray): Charset? {
        val head = String(bytes, 0, minOf(bytes.size, 2048), StandardCharsets.ISO_8859_1)
        val m = DECL.find(head) ?: return null
        return forNameOrNull(m.groupValues[1])
    }

    /** charset=... из заголовка Content-Type. */
    fun charsetFromContentType(contentType: String?): String? {
        if (contentType.isNullOrBlank()) return null
        val m = Regex("""charset\s*=\s*"?([A-Za-z0-9._\-]+)"?""", RegexOption.IGNORE_CASE)
            .find(contentType) ?: return null
        return m.groupValues[1]
    }

    fun forNameOrNull(name: String?): Charset? {
        if (name.isNullOrBlank()) return null
        val cleaned = name.trim().trim('"', '\'')
        val alias = when (cleaned.lowercase().replace("_", "-")) {
            "windows-1251", "cp1251", "win-1251" -> "windows-1251"
            "windows-1252", "cp1252" -> "windows-1252"
            "koi8r", "koi8-r" -> "koi8-r"
            "utf8", "utf-8" -> "UTF-8"
            else -> cleaned
        }
        for (c in listOf(alias, cleaned)) {
            try {
                if (Charset.isSupported(c)) return Charset.forName(c)
            } catch (_: Throwable) {
            }
        }
        return null
    }
}
