package io.github.agaruppa.minisnews.ui

/**
 * Трекер статей, прокрученных за верхний край экрана (для настройки «Отмечать прочитанным
 * при прокрутке»). Чистая логика без Compose и Android — проверяется JVM-тестами.
 *
 * Инварианты:
 * 1. Отмечает статьи только во время реальной прокрутки пользователя ([isScrolling] == true,
 *    плюс финальный кадр остановки прокрутки на том же списке).
 * 2. Никогда не отмечает статьи при возврате из читалки, смене фильтра/канала/папки,
 *    программном `scrollToItem(0)` или вставке свежих статей сверху при фоновом обновлении.
 * 3. Якорится на ключ верхней видимой строки: если обновление вставило N новых строк выше
 *    экрана и индекс вырос, а ключ остался тем же — новые статьи не отмечаются.
 * 4. При прокрутке вверх якорь опускается вслед за пользователем, поэтому повторная прокрутка
 *    вниз (в том числе по новым статьям после обновления) снова отмечает пройденное.
 */
internal class ScrollReadTracker {

    data class RowSnapshot(
        val key: String,
        val unreadArticleIds: List<Long>,
    )

    private var scopeKey: Any? = null
    private var anchorIndex: Int? = null
    private var anchorRowKey: String? = null
    private var wasScrolling: Boolean = false

    fun reset() {
        scopeKey = null
        anchorIndex = null
        anchorRowKey = null
        wasScrolling = false
    }

    /**
     * Обработать новый кадр состояния списка и вернуть ID непрочитанных статей,
     * которые пользователь только что прокрутил за верхний край экрана.
     */
    fun onFrame(
        scopeKey: Any?,
        rows: List<RowSnapshot>,
        firstVisibleIndex: Int,
        isScrolling: Boolean,
    ): List<Long> {
        if (scopeKey != this.scopeKey) {
            this.scopeKey = scopeKey
            anchorIndex = null
            anchorRowKey = null
            wasScrolling = false
        }

        if (rows.isEmpty()) {
            anchorIndex = null
            anchorRowKey = null
            wasScrolling = isScrolling
            return emptyList()
        }

        val clampedIndex = firstVisibleIndex.coerceIn(0, rows.lastIndex)
        val currentRowKey = rows[clampedIndex].key

        val prevIdx = anchorIndex
        val prevKey = anchorRowKey
        if (prevIdx == null || prevKey == null) {
            anchorIndex = clampedIndex
            anchorRowKey = currentRowKey
            wasScrolling = isScrolling
            return emptyList()
        }

        val activeScroll = isScrolling || wasScrolling
        if (!activeScroll) {
            anchorIndex = clampedIndex
            anchorRowKey = currentRowKey
            wasScrolling = false
            return emptyList()
        }

        val resolvedPrevIdx = when {
            prevIdx in rows.indices && rows[prevIdx].key == prevKey -> prevIdx
            else -> rows.indexOfFirst { it.key == prevKey }
        }

        if (resolvedPrevIdx < 0) {
            anchorIndex = clampedIndex
            anchorRowKey = currentRowKey
            wasScrolling = isScrolling
            return emptyList()
        }

        val passed = if (clampedIndex > resolvedPrevIdx) {
            val out = ArrayList<Long>()
            for (idx in resolvedPrevIdx until clampedIndex) {
                out.addAll(rows[idx].unreadArticleIds)
            }
            out
        } else {
            emptyList()
        }

        anchorIndex = clampedIndex
        anchorRowKey = currentRowKey
        wasScrolling = isScrolling
        return passed
    }
}
