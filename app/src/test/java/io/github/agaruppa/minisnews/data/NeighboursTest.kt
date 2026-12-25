package io.github.agaruppa.minisnews.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Переход к соседней статье свайпом в читалке (этап 6a): чистый расчёт, без Room. */
class NeighboursTest {

    private val ids = listOf(10L, 20L, 30L, 40L)

    @Test
    fun middleArticleHasBothNeighbours() {
        assertEquals(Neighbours(previous = 10L, next = 30L), neighboursOf(ids, 20L))
    }

    @Test
    fun firstArticleHasNoPrevious() {
        val n = neighboursOf(ids, 10L)
        assertNull(n.previous)
        assertEquals(30L, n.next)
    }

    @Test
    fun lastArticleHasNoNext() {
        val n = neighboursOf(ids, 40L)
        assertEquals(30L, n.previous)
        assertNull(n.next)
    }

    @Test
    fun singleArticleHasNoNeighbours() {
        assertEquals(Neighbours(null, null), neighboursOf(listOf(7L), 7L))
    }

    @Test
    fun unknownArticleAndEmptyListGiveNothing() {
        assertEquals(Neighbours(null, null), neighboursOf(ids, 99L))
        assertEquals(Neighbours(null, null), neighboursOf(emptyList(), 10L))
    }
}
