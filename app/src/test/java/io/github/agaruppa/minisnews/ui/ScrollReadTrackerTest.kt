package io.github.agaruppa.minisnews.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Тесты трекера «отмечать прочитанным при прокрутке»:
 * реальная прокрутка, быстрый флинг, возврат вверх + свежие статьи,
 * защита от ложных отметок при возврате из читалки, смене фильтра и вставке статей сверху.
 */
class ScrollReadTrackerTest {

    private fun rows(vararg ids: Long): List<ScrollReadTracker.RowSnapshot> =
        ids.map { id -> ScrollReadTracker.RowSnapshot(key = "row-$id", unreadArticleIds = listOf(id)) }

    @Test
    fun marksRowsScrolledPastDuringUserScroll() {
        val tracker = ScrollReadTracker()
        val list = rows(1, 2, 3, 4, 5)

        assertTrue(tracker.onFrame("all", list, firstVisibleIndex = 0, isScrolling = false).isEmpty())
        assertEquals(listOf(1L), tracker.onFrame("all", list, firstVisibleIndex = 1, isScrolling = true))
        assertEquals(listOf(2L, 3L), tracker.onFrame("all", list, firstVisibleIndex = 3, isScrolling = true))
        // Финальный кадр остановки прокрутки на той же позиции ничего лишнего не отмечает.
        assertTrue(tracker.onFrame("all", list, firstVisibleIndex = 3, isScrolling = false).isEmpty())
    }

    @Test
    fun doesNotMarkOnInitialNonZeroIndexAfterReturningFromReader() {
        val tracker = ScrollReadTracker()
        val list = rows(10, 11, 12, 13, 14, 15)

        // Возврат из читалки на индекс 4: прокрутки нет, первые 4 строки не должны отметиться.
        assertTrue(tracker.onFrame("unread", list, firstVisibleIndex = 4, isScrolling = false).isEmpty())
        // Только последующая реальная прокрутка вниз до 5 отмечает строку 4 (id=14).
        assertEquals(listOf(14L), tracker.onFrame("unread", list, firstVisibleIndex = 5, isScrolling = true))
    }

    @Test
    fun doesNotMarkWhenFilterSwitchesBeforeScrollToTop() {
        val tracker = ScrollReadTracker()
        val feedA = rows(1, 2, 3, 4, 5)
        val feedB = rows(101, 102, 103, 104, 105)

        tracker.onFrame("feedA", feedA, firstVisibleIndex = 0, isScrolling = false)
        assertEquals(listOf(1L, 2L, 3L), tracker.onFrame("feedA", feedA, firstVisibleIndex = 3, isScrolling = true))
        tracker.onFrame("feedA", feedA, firstVisibleIndex = 3, isScrolling = false)

        // Переключили канал, а LazyListState ещё 1 кадр стоит на индексе 3 до scrollToItem(0).
        assertTrue(tracker.onFrame("feedB", feedB, firstVisibleIndex = 3, isScrolling = false).isEmpty())
        assertTrue(tracker.onFrame("feedB", feedB, firstVisibleIndex = 0, isScrolling = false).isEmpty())
        assertEquals(listOf(101L), tracker.onFrame("feedB", feedB, firstVisibleIndex = 1, isScrolling = true))
    }

    @Test
    fun doesNotMarkNewlyInsertedArticlesAboveViewportMidScroll() {
        val tracker = ScrollReadTracker()
        val initial = rows(1, 2, 3, 4, 5)
        val afterRefresh = rows(98, 99, 100, 1, 2, 3, 4, 5)

        tracker.onFrame("all", initial, firstVisibleIndex = 0, isScrolling = false)
        assertEquals(listOf(1L), tracker.onFrame("all", initial, firstVisibleIndex = 1, isScrolling = true))

        // Фоновое обновление вставило 3 новые статьи сверху: строка "row-2" сдвинулась с индекса 1 на индекс 4.
        assertTrue(tracker.onFrame("all", afterRefresh, firstVisibleIndex = 4, isScrolling = true).isEmpty())
        // Дальше пользователь прокрутил "row-2" (индекс 4 → 5): отмечается только 2L, не 98..100.
        assertEquals(listOf(2L), tracker.onFrame("all", afterRefresh, firstVisibleIndex = 5, isScrolling = true))
    }

    @Test
    fun scrollingUpAndRefreshingStillMarksNewArticlesOnNextScrollDown() {
        val tracker = ScrollReadTracker()
        val initial = rows(1, 2, 3, 4, 5)
        val afterRefresh = rows(99, 100, 1, 2, 3, 4, 5)

        tracker.onFrame("all", initial, firstVisibleIndex = 0, isScrolling = false)
        assertEquals(listOf(1L, 2L, 3L), tracker.onFrame("all", initial, firstVisibleIndex = 3, isScrolling = true))
        // Прокрутка обратно наверх: якорь возвращается в 0.
        assertTrue(tracker.onFrame("all", initial, firstVisibleIndex = 0, isScrolling = true).isEmpty())
        assertTrue(tracker.onFrame("all", initial, firstVisibleIndex = 0, isScrolling = false).isEmpty())

        // Прилетели свежие статьи 99, 100 сверху на позиции 0.
        assertTrue(tracker.onFrame("all", afterRefresh, firstVisibleIndex = 0, isScrolling = false).isEmpty())
        // Прокрутка вниз снова отмечает 99 и 100.
        assertEquals(listOf(99L, 100L), tracker.onFrame("all", afterRefresh, firstVisibleIndex = 2, isScrolling = true))
    }
}
