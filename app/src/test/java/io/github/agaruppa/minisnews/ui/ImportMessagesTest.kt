package io.github.agaruppa.minisnews.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Тексты и проверки импорта OPML (файл извне, «Поделиться», буфер обмена). */
class ImportMessagesTest {

    @Test
    fun resultCountsAddedAndSkipped() {
        assertEquals("Добавлено каналов: 3, пропущено: 1", ImportMessages.result(3, 1))
        assertEquals("Добавлено каналов: 0, пропущено: 5", ImportMessages.result(0, 5))
    }

    @Test
    fun readFailedKeepsReason() {
        assertEquals("Не удалось прочитать файл: нет прав", ImportMessages.readFailed("нет прав"))
        assertEquals("Не удалось прочитать файл: неизвестная ошибка", ImportMessages.readFailed(null))
        assertEquals("Не удалось прочитать файл: неизвестная ошибка", ImportMessages.readFailed("  "))
    }

    @Test
    fun nonOpmlTextIsRejected() {
        assertEquals("Файл не похож на OPML", ImportMessages.check("просто текст"))
        assertEquals("Файл не похож на OPML", ImportMessages.check(""))
        assertEquals("Файл не похож на OPML", ImportMessages.check(null))
        // Пустой буфер — своё сообщение.
        assertEquals("В буфере нет OPML", ImportMessages.check("   ", empty = ImportMessages.noClipboard()))
        assertNull(ImportMessages.check("<opml version=\"2.0\"><body></body></opml>"))
        assertNull(ImportMessages.check("<outline text=\"Канал\" xmlUrl=\"https://a.example/rss\"/>"))
        assertNull(ImportMessages.check("<?xml version=\"1.0\"?>\n<OPML version=\"1.0\">"))
    }

    @Test
    fun looksLikeOpmlIgnoresCase() {
        assertTrue(io.github.agaruppa.minisnews.parse.Opml.looksLikeOpml("<OPML>"))
        assertFalse(io.github.agaruppa.minisnews.parse.Opml.looksLikeOpml("<rss><channel/></rss>"))
    }
}
