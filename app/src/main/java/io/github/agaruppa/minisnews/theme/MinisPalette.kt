package io.github.agaruppa.minisnews.theme

/**
 * Палитра приложения: 11 колонок контракта темы Minis Launcher
 * (`content://io.github.agaruppa.minislauncher.theme/v1/theme`), плюс признак источника.
 *
 * Цвета — `0xAARRGGBB` в Long, как их отдаёт провайдер (`#AARRGGBB` в строке).
 */
data class MinisPalette(
    /** Схема лончера: minis, graphite, midnight, oled, warm, cool, dynamic, custom. */
    val preset: String,
    /** Полярность реально нарисованной палитры (не запрошенной темы). */
    val dark: Boolean,
    val background: Long,
    val surface: Long,
    val surfaceVariant: Long,
    val primary: Long,
    val onPrimary: Long,
    val cardContainer: Long,
    val textColor: Long,
    /** auto | light | dark | custom. */
    val textColorMode: String,
    val updatedAt: Long,
    /** true — палитра пришла от лончера; false — своя (лончера нет / режим system|light|dark). */
    val fromLauncher: Boolean,
) {
    /** Компактная строка для кэша в DataStore. */
    fun encode(): String = listOf(
        preset,
        if (dark) "1" else "0",
        hex(background), hex(surface), hex(surfaceVariant), hex(primary),
        hex(onPrimary), hex(cardContainer), hex(textColor),
        textColorMode, updatedAt.toString(),
    ).joinToString("|")

    companion object {
        const val COLUMNS_COUNT = 11

        fun lightDefault(): MinisPalette = MinisPalette(
            preset = "minis",
            dark = false,
            background = 0xFFF7F7F5,
            surface = 0xFFFFFFFF,
            surfaceVariant = 0xFFECEDE8,
            primary = 0xFF1F6F5C,
            onPrimary = 0xFFFFFFFF,
            cardContainer = 0xFFF1F2ED,
            textColor = 0xFF1B1B18,
            textColorMode = "auto",
            updatedAt = 0L,
            fromLauncher = false,
        )

        fun darkDefault(): MinisPalette = MinisPalette(
            preset = "minis",
            dark = true,
            background = 0xFF101210,
            surface = 0xFF1A1D1A,
            surfaceVariant = 0xFF232723,
            primary = 0xFF7DD3B8,
            onPrimary = 0xFF00251C,
            cardContainer = 0xFF1D211E,
            textColor = 0xFFE6E9E4,
            textColorMode = "auto",
            updatedAt = 0L,
            fromLauncher = false,
        )

        fun decode(value: String?): MinisPalette? {
            if (value.isNullOrBlank()) return null
            val p = value.split('|')
            if (p.size < COLUMNS_COUNT) return null
            val colors = (2..8).map { parseHex(p[it]) }
            if (colors.any { it == null }) return null
            return MinisPalette(
                preset = p[0],
                dark = p[1] == "1",
                background = colors[0]!!,
                surface = colors[1]!!,
                surfaceVariant = colors[2]!!,
                primary = colors[3]!!,
                onPrimary = colors[4]!!,
                cardContainer = colors[5]!!,
                textColor = colors[6]!!,
                textColorMode = p[9],
                updatedAt = p[10].toLongOrNull() ?: 0L,
                fromLauncher = true,
            )
        }

        fun hex(color: Long): String = "#%08X".format(color and 0xFFFFFFFFL)

        /** `#AARRGGBB` (или `#RRGGBB`) → 0xAARRGGBB; null — если не цвет. */
        fun parseHex(raw: String?): Long? {
            val s = raw?.trim()?.removePrefix("#") ?: return null
            return when (s.length) {
                6 -> s.toLongOrNull(16)?.let { 0xFF000000L or it }
                8 -> s.toLongOrNull(16)
                else -> null
            }
        }
    }
}
