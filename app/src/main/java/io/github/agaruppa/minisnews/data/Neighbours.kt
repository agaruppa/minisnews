package io.github.agaruppa.minisnews.data

/**
 * Соседи статьи в порядке журнала (этап 6a): [previous] — выше по списку (свежее),
 * [next] — ниже по списку (старше). Чистая функция, без Room и Android — проверяется JVM-тестом.
 */
data class Neighbours(val previous: Long?, val next: Long?)

/**
 * Найти соседей статьи [currentId] в списке идентификаторов [ids], выданном в порядке
 * показа журнала (новые сверху). Статьи нет в списке — соседей нет.
 */
fun neighboursOf(ids: List<Long>, currentId: Long): Neighbours {
    val index = ids.indexOf(currentId)
    if (index < 0) return Neighbours(null, null)
    return Neighbours(
        previous = ids.getOrNull(index - 1),
        next = ids.getOrNull(index + 1),
    )
}
