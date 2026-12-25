package io.github.agaruppa.minisnews.data

/**
 * Обслуживание (5.5, этап 6b): чистые структуры и форматирование без Android —
 * чтобы строка «БД 12,3 МБ · Картинки 4,1 МБ · Статей 1234» проверялась JVM-тестом.
 */
data class StorageStats(
    /** Файл БД вместе с журналом `-wal`/`-shm`. */
    val dbBytes: Long = 0,
    /** Дисковый кэш картинок Coil. */
    val imageCacheBytes: Long = 0,
    val articleCount: Int = 0,
    val feedCount: Int = 0,
)

object StorageFormat {

    /** Размер в человекочитаемом виде: «0 Б», «512 КБ», «12,3 МБ», «1,4 ГБ». */
    fun bytes(value: Long): String {
        if (value < 1024) return "$value Б"
        val kb = value / 1024.0
        if (kb < 1024) return "${oneDecimal(kb)} КБ"
        val mb = kb / 1024.0
        if (mb < 1024) return "${oneDecimal(mb)} МБ"
        return "${oneDecimal(mb / 1024.0)} ГБ"
    }

    /** Строка «Размер хранилища» для раздела «Обслуживание». */
    fun summary(stats: StorageStats): String =
        "БД ${bytes(stats.dbBytes)} · Картинки ${bytes(stats.imageCacheBytes)} · " +
            "Статей ${stats.articleCount} · Каналов ${stats.feedCount}"

    /** Один знак после запятой (русская десятичная запятая), без лишнего «,0». */
    private fun oneDecimal(v: Double): String {
        val tenths = Math.round(v * 10.0)
        val whole = tenths / 10
        val frac = (tenths % 10).toInt()
        return if (frac == 0) whole.toString() else "$whole,$frac"
    }
}
