package io.github.agaruppa.minisnews.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

/** Кодировки и чистка XML — чистый JVM, без Android. */
class FeedCharsetsTest {

    @Test
    fun bomWins() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "<rss/>".toByteArray()
        assertEquals(StandardCharsets.UTF_8, FeedCharsets.detect(bytes, "windows-1251"))
    }

    @Test
    fun utf16Bom() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x3C, 0x00)
        assertEquals(StandardCharsets.UTF_16LE, FeedCharsets.detect(bytes))
        assertEquals(StandardCharsets.UTF_16BE, FeedCharsets.detect(byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0x00, 0x3C)))
    }

    @Test
    fun contentTypeBeatsXmlDeclaration() {
        val bytes = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><rss/>".toByteArray(StandardCharsets.ISO_8859_1)
        val cs = FeedCharsets.detect(bytes, "utf-8")
        assertEquals("utf-8", cs.name().lowercase())
    }

    @Test
    fun xmlDeclarationUsedWhenNoContentTypeCharset() {
        val bytes = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><rss/>".toByteArray(StandardCharsets.ISO_8859_1)
        val cs = FeedCharsets.detect(bytes, "text/xml")
        assertEquals("windows-1251", cs.name().lowercase())
    }

    @Test
    fun contentTypeUsedWhenNoDeclaration() {
        val bytes = "<rss><channel><title>Привет</title></channel></rss>".toByteArray(Charsets("windows-1251"))
        val cs = FeedCharsets.detect(bytes, "text/xml; charset=windows-1251")
        assertEquals("Привет", String(bytes, cs).substringAfter("<title>").substringBefore("</title>"))
    }

    @Test
    fun unknownCharsetFallsBackToUtf8() {
        val bytes = "<rss/>".toByteArray()
        assertEquals(StandardCharsets.UTF_8, FeedCharsets.detect(bytes, "charset=x-unknown-thing"))
        assertNull(FeedCharsets.forNameOrNull("x-unknown-thing"))
    }

    @Test
    fun charsetFromContentType() {
        assertEquals("windows-1251", FeedCharsets.charsetFromContentType("text/xml; charset=windows-1251"))
        assertEquals("UTF-8", FeedCharsets.charsetFromContentType("application/rss+xml; charset=\"UTF-8\""))
        assertNull(FeedCharsets.charsetFromContentType("application/rss+xml"))
        assertNull(FeedCharsets.charsetFromContentType(null))
    }

    @Test
    fun cp1251SampleDecodes() {
        val bytes = resource("feeds/vz-cp1251.xml")
        val cs = FeedCharsets.detect(bytes, null)
        assertEquals("windows-1251", cs.name().lowercase())
        val text = String(bytes, cs)
        assertTrue(text.contains("Взгляд"))
    }

    @Test
    fun sanitizerFixesBareAmpersandAndHtmlEntities() {
        val dirty = "<?xml version=\"1.0\"?><rss><channel><title>A & B &nbsp;&mdash; &foo;</title></channel></rss>"
        val clean = XmlSanitizer.sanitize(dirty, aggressive = false)
        assertTrue(clean.contains("A &amp; B"))
        assertTrue(clean.contains("—"))
        assertTrue(clean.contains("&amp;foo;"))
        assertTrue(!clean.startsWith("<?xml"))
        assertNotNull(clean)
    }

    @Test
    fun sanitizerStripsIllegalCharsAndDoctype() {
        val dirty = "<!DOCTYPE rss [<!ENTITY x \"y\">]><rss><title>a\u0001b\u0000c</title></rss>"
        val clean = XmlSanitizer.sanitize(dirty, aggressive = true)
        assertTrue(!clean.contains("DOCTYPE"))
        assertTrue(clean.contains("abc"))
    }

    private fun Charsets(name: String) = java.nio.charset.Charset.forName(name)

    private fun resource(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream(name)!!.use { it.readBytes() }
}
