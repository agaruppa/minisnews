package io.github.agaruppa.minisnews.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Жесты (этап 6a): разбор свайпа по смещению пальца и соответствие
 * «значение настройки → действие». Чистые функции, без Robolectric.
 */
class GesturesTest {

    private val d = 72f

    @Test
    fun verticalUpAboveThreshold() {
        val g = Gestures.resolve(vertical = -d * 1.5f, horizontal = 0f)
        assertEquals(SwipeGesture.Vertical(SwipeDirection.UP), g)
    }

    @Test
    fun verticalDownAboveThreshold() {
        val g = Gestures.resolve(vertical = d * 1.5f, horizontal = 0f)
        assertEquals(SwipeGesture.Vertical(SwipeDirection.DOWN), g)
    }

    @Test
    fun horizontalRightAboveThreshold() {
        val g = Gestures.resolve(vertical = 0f, horizontal = d * 1.5f)
        assertEquals(SwipeGesture.Horizontal(SwipeDirection.RIGHT), g)
    }

    @Test
    fun horizontalLeftAboveThreshold() {
        val g = Gestures.resolve(vertical = 0f, horizontal = -d * 1.5f)
        assertEquals(SwipeGesture.Horizontal(SwipeDirection.LEFT), g)
    }

    @Test
    fun belowThresholdIsNoGesture() {
        assertEquals(SwipeGesture.None, Gestures.resolve(vertical = d * 0.9f, horizontal = 0f))
        assertEquals(SwipeGesture.None, Gestures.resolve(vertical = 0f, horizontal = -d * 0.9f))
        assertEquals(SwipeGesture.None, Gestures.resolve(vertical = 0f, horizontal = 0f))
    }

    @Test
    fun dominantAxisWins() {
        // Вертикаль длиннее горизонтали — жест вертикальный, даже если палец ушёл вбок.
        val down = Gestures.resolve(vertical = d * 2f, horizontal = d * 0.5f)
        assertEquals(SwipeGesture.Vertical(SwipeDirection.DOWN), down)
        // Горизонталь длиннее — жест горизонтальный (в читалке это листание страниц).
        val left = Gestures.resolve(vertical = d * 0.5f, horizontal = -d * 2f)
        assertEquals(SwipeGesture.Horizontal(SwipeDirection.LEFT), left)
    }

    @Test
    fun diagonalTiesGoToVertical() {
        val g = Gestures.resolve(vertical = d, horizontal = d)
        assertTrue(g is SwipeGesture.Vertical)
        assertEquals(SwipeDirection.DOWN, (g as SwipeGesture.Vertical).direction)
    }

    @Test
    fun thresholdScalesWithDensity() {
        // 72dp при плотности 2 — это 144px: 100px ещё не жест, 150px — уже да.
        assertEquals(SwipeGesture.None, Gestures.resolve(vertical = -100f, horizontal = 0f, thresholdDp = d, density = 2f))
        val g = Gestures.resolve(vertical = -150f, horizontal = 0f, thresholdDp = d, density = 2f)
        assertEquals(SwipeGesture.Vertical(SwipeDirection.UP), g)
    }

    @Test
    fun readerSwipeValueMapsToAction() {
        assertEquals(ReaderSwipeAction.DISABLED, Gestures.readerSwipeAction(SwipeValues.DISABLED))
        assertEquals(ReaderSwipeAction.LOAD_FULL_TEXT, Gestures.readerSwipeAction(SwipeValues.FULL_TEXT))
        assertEquals(ReaderSwipeAction.PREVIOUS_ARTICLE, Gestures.readerSwipeAction(SwipeValues.PREVIOUS))
        assertEquals(ReaderSwipeAction.NEXT_ARTICLE, Gestures.readerSwipeAction(SwipeValues.NEXT))
        assertEquals(ReaderSwipeAction.OPEN_IN_BROWSER, Gestures.readerSwipeAction(SwipeValues.OPEN_BROWSER))
    }

    @Test
    fun rowSwipeValueMapsToAction() {
        assertEquals(RowSwipeAction.DISABLED, Gestures.rowSwipeAction(SwipeValues.DISABLED))
        assertEquals(RowSwipeAction.TOGGLE_READ, Gestures.rowSwipeAction(SwipeValues.TOGGLE_READ))
        assertEquals(RowSwipeAction.TOGGLE_STAR, Gestures.rowSwipeAction(SwipeValues.TOGGLE_STAR))
        assertEquals(RowSwipeAction.OPEN_IN_BROWSER, Gestures.rowSwipeAction(SwipeValues.OPEN_BROWSER))
        assertEquals(RowSwipeAction.SHARE, Gestures.rowSwipeAction(SwipeValues.SHARE))
    }

    @Test
    fun listBottomValueMapsToAction() {
        assertEquals(ListBottomAction.DISABLED, Gestures.listBottomAction(SwipeValues.DISABLED))
        assertEquals(ListBottomAction.NEXT_FEED, Gestures.listBottomAction(SwipeValues.NEXT_FEED))
        assertEquals(ListBottomAction.MARK_ALL_READ, Gestures.listBottomAction(SwipeValues.MARK_ALL_READ))
    }

    @Test
    fun unknownValueIsDisabledNotCrash() {
        assertEquals(ReaderSwipeAction.DISABLED, Gestures.readerSwipeAction("что-то новое"))
        assertEquals(ReaderSwipeAction.DISABLED, Gestures.readerSwipeAction(""))
        assertEquals(RowSwipeAction.DISABLED, Gestures.rowSwipeAction("next_article"))
        assertEquals(RowSwipeAction.DISABLED, Gestures.rowSwipeAction("  "))
        assertEquals(ListBottomAction.DISABLED, Gestures.listBottomAction("share"))
        assertEquals(ListBottomAction.DISABLED, Gestures.listBottomAction("PREVIOUS"))
    }

    @Test
    fun valuesAreParsedTrimmedAndCaseInsensitive() {
        assertEquals(ReaderSwipeAction.PREVIOUS_ARTICLE, Gestures.readerSwipeAction(" Previous "))
        assertEquals(RowSwipeAction.SHARE, Gestures.rowSwipeAction("SHARE"))
        assertEquals(ListBottomAction.NEXT_FEED, Gestures.listBottomAction("\tNext_Feed\n"))
    }

    @Test
    fun optionListsCoverTheirValues() {
        // Каждый вариант из настроек разбирается в действие, отличное от «выключено»
        // (кроме самого «Выключено»).
        for ((value, label) in Gestures.readerUpOptions + Gestures.readerDownOptions) {
            assertTrue("пустая подпись у варианта $value", label.isNotBlank())
            val expected = if (value == SwipeValues.DISABLED) ReaderSwipeAction.DISABLED else null
            if (expected != null) assertEquals(expected, Gestures.readerSwipeAction(value))
            else assertTrue("вариант $value не разобран", Gestures.readerSwipeAction(value) != ReaderSwipeAction.DISABLED)
        }
        for ((value, _) in Gestures.rowOptions) {
            val action = Gestures.rowSwipeAction(value)
            assertEquals(value == SwipeValues.DISABLED, action == RowSwipeAction.DISABLED)
        }
        for ((value, _) in Gestures.listBottomOptions) {
            val action = Gestures.listBottomAction(value)
            assertEquals(value == SwipeValues.DISABLED, action == ListBottomAction.DISABLED)
        }
        for ((value, label) in Gestures.readerHorizontalOptions) {
            assertTrue("пустая подпись у варианта $value", label.isNotBlank())
            val action = Gestures.readerSwipeAction(value)
            assertEquals(value == SwipeValues.DISABLED, action == ReaderSwipeAction.DISABLED)
        }
        for ((value, label) in Gestures.journalHorizontalOptions) {
            assertTrue("пустая подпись у варианта $value", label.isNotBlank())
            val action = Gestures.journalHorizontalAction(value)
            assertEquals(value == SwipeValues.DISABLED, action == JournalHorizontalAction.DISABLED)
        }
    }
}
