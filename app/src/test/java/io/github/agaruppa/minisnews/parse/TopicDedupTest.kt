package io.github.agaruppa.minisnews.parse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopicDedupTest {

    @Test
    fun extractBingDirectUrlDecodesTargetParameter() {
        val raw = "http://www.bing.com/news/apiclick.aspx?ref=FexRss&tid=123&url=https%3a%2f%2fwww.example.org%2fnews%2fstory%3fid%3d42&c=9"
        assertEquals("https://www.example.org/news/story?id=42", TopicDedup.extractBingDirectUrl(raw))
    }

    @Test
    fun canonicalUrlStripsTrackingParamsAndWww() {
        val a = TopicDedup.canonicalUrl("https://www.example.org/news/test/?utm_source=bing&id=7&fbclid=abc#top")
        val b = TopicDedup.canonicalUrl("http://example.org/news/test?id=7")
        assertEquals(b, a)
    }

    @Test
    fun deduplicateRemovesExistingAndPrefersDirectUrlOverGoogleWrapper() {
        val candidates = listOf(
            NewsCandidate(
                title = "Apple announces new Mac mini with M5 chip",
                url = "https://news.google.com/rss/articles/CBMi123",
                source = "The Verge",
                publishedAt = 2_000L,
                summary = null,
                origin = NewsCandidate.ORIGIN_GOOGLE,
                hasDirectUrl = false,
            ),
            NewsCandidate(
                title = "Apple announces new Mac mini with M5 chip today",
                url = "https://www.theverge.com/2026/mac-mini-m5?utm_source=bing",
                source = "The Verge",
                publishedAt = 1_900L,
                summary = "Detailed summary about M5 Mac mini launch and specs.",
                origin = NewsCandidate.ORIGIN_BING,
                hasDirectUrl = true,
            ),
            NewsCandidate(
                title = "Already seen story about yesterday event",
                url = "https://example.org/old",
                source = "Old",
                publishedAt = 1_800L,
                hasDirectUrl = true,
            ),
        )

        val unique = TopicDedup.deduplicate(
            candidates = candidates,
            existingUrls = listOf("https://www.example.org/old/?utm_medium=rss"),
            existingTitles = emptyList(),
        )
        assertEquals(1, unique.size)
        assertTrue("при дубле побеждает прямая ссылка", unique.first().hasDirectUrl)
        assertEquals(NewsCandidate.ORIGIN_BING, unique.first().origin)
    }

    @Test
    fun splitGoogleNewsTitleExtractsSourceName() {
        val (title, source) = TopicDedup.splitGoogleNewsTitle("Новый релиз Android 17 вышел для Pixel - Forbes.ru")
        assertEquals("Новый релиз Android 17 вышел для Pixel", title)
        assertEquals("Forbes.ru", source)
    }
}
