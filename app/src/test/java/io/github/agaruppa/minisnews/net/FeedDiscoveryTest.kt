package io.github.agaruppa.minisnews.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Автопоиск ленты по адресу сайта — чистый JVM (OkHttp + jsoup, без Android). */
class FeedDiscoveryTest {

    private val discovery = FeedDiscovery(HttpClient.create())

    @Test
    fun normalizeAddsScheme() {
        assertEquals("https://example.org/", FeedDiscovery.normalize("example.org"))
        assertEquals("https://example.org/rss/news", FeedDiscovery.normalize("https://example.org/rss/news"))
        assertEquals("http://example.org/rss", FeedDiscovery.normalize("http://example.org/rss"))
        assertEquals("https://example.org/rss", FeedDiscovery.normalize("//example.org/rss"))
        assertNull(FeedDiscovery.normalize(""))
        assertNull(FeedDiscovery.normalize("   "))
        assertNull(FeedDiscovery.normalize("ftp://example.org/feed"))
    }

    @Test
    fun looksLikeFeedDetectsDirectUrls() {
        assertTrue(FeedDiscovery.looksLikeFeed("https://example.org/rss.xml"))
        assertTrue(FeedDiscovery.looksLikeFeed("https://example.org/feed/"))
        assertTrue(FeedDiscovery.looksLikeFeed("https://example.org/rss"))
        assertTrue(FeedDiscovery.looksLikeFeed("https://example.org/?feed=rss2"))
        assertFalse(FeedDiscovery.looksLikeFeed("https://example.org/news/2026/12/25"))
    }

    @Test
    fun feedContentType() {
        assertTrue(FeedDiscovery.isFeedContentType("application/rss+xml; charset=utf-8"))
        assertTrue(FeedDiscovery.isFeedContentType("application/atom+xml"))
        assertTrue(FeedDiscovery.isFeedContentType("text/xml"))
        assertFalse(FeedDiscovery.isFeedContentType("text/html; charset=utf-8"))
    }

    @Test
    fun findsAlternateRssLink() {
        val html = """
            <html><head>
              <title>Example</title>
              <link rel="alternate" type="application/rss+xml" title="RSS" href="/rss/news.xml">
            </head><body></body></html>
        """.trimIndent()
        assertEquals("https://example.org/rss/news.xml", discovery.findAlternateLink(html, "https://example.org/"))
    }

    @Test
    fun findsAtomLinkWithAbsoluteHref() {
        val html = """
            <html><head>
              <link rel="stylesheet" href="/style.css">
              <link rel="alternate" type="application/atom+xml" href="https://blog.example.org/feed/">
            </head></html>
        """.trimIndent()
        assertEquals("https://blog.example.org/feed/", discovery.findAlternateLink(html, "https://example.org/"))
    }

    @Test
    fun returnsNullWhenNoFeedLink() {
        val html = "<html><head><link rel=\"stylesheet\" href=\"/style.css\"></head><body>нет лент</body></html>"
        assertNull(discovery.findAlternateLink(html, "https://example.org/"))
        assertNull(discovery.findAlternateLink("не html вообще", "https://example.org/"))
    }
}
