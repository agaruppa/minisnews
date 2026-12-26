package io.github.agaruppa.minisnews.theme

/**
 * Чистые правила выбора темы (порт логики Minis Weather ThemeManager на Kotlin).
 * Без Android-зависимостей — проверяются обычными JVM-тестами.
 */
object ThemeRules {

    /** Кэш темы лончера живёт 12 часов; дальше перечитываем провайдер. */
    const val CACHE_TTL_MS: Long = 12 * 60 * 60 * 1000L

    const val MODE_LAUNCHER = "launcher"
    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"

    /** «Обои» (Material You): системная палитра Android 12+, на Android 11 и ниже — своя. */
    const val MODE_DYNAMIC = "dynamic"

    /** Все режимы темы — для настроек и проверок. */
    val MODES: List<String> = listOf(MODE_LAUNCHER, MODE_SYSTEM, MODE_LIGHT, MODE_DARK, MODE_DYNAMIC)

    /** Нужна ли динамическая палитра обоев (режим «Обои»). */
    fun usesDynamicColors(mode: String): Boolean = mode == MODE_DYNAMIC

    fun isCacheFresh(cachedAt: Long, now: Long, ttl: Long = CACHE_TTL_MS): Boolean {
        if (cachedAt <= 0L) return false
        val age = now - cachedAt
        return age >= 0 && age < ttl
    }

    /** Маска ночного режима из `Configuration.uiMode`: 1 — ночь, 0 — день. */
    fun nightMask(uiMode: Int): Int = if ((uiMode and 0x30) == 0x20) 1 else 0

    /**
     * Тёмная ли тема сейчас.
     * light/dark — жёстко; system — по системе; launcher — по палитре лончера,
     * а если лончера нет — по системе (п. 5 задания); dynamic («Обои») — всегда по системе:
     * системная палитра Material You существует только в светлом и тёмном варианте.
     */
    fun effectiveDark(mode: String, launcher: MinisPalette?, systemDark: Boolean): Boolean = when (mode) {
        MODE_LIGHT -> false
        MODE_DARK -> true
        MODE_SYSTEM, MODE_DYNAMIC -> systemDark
        else -> launcher?.dark ?: systemDark
    }

    /**
     * Итоговая палитра: лончер (в режиме launcher), иначе своя светлая/тёмная.
     * В режиме «Обои» ([MODE_DYNAMIC]) это фолбэк для Android 11 и ниже и полярность для
     * системных полос; сама схема Material You берётся из системы в `ui.theme`.
     */
    fun resolve(mode: String, launcher: MinisPalette?, systemDark: Boolean): MinisPalette {
        if (mode == MODE_LAUNCHER || mode.isEmpty()) {
            if (launcher != null) return launcher
            return if (systemDark) MinisPalette.darkDefault() else MinisPalette.lightDefault()
        }
        return if (effectiveDark(mode, launcher, systemDark)) MinisPalette.darkDefault() else MinisPalette.lightDefault()
    }

    /** Нужно ли перечитать провайдер: кэш устарел или полярность системы разошлась с кэшем. */
    fun shouldRefresh(
        cachedAt: Long,
        cachedNightMask: Int,
        currentNightMask: Int,
        now: Long,
        ttl: Long = CACHE_TTL_MS,
    ): Boolean {
        if (cachedAt <= 0L) return true
        if (cachedNightMask != currentNightMask) return true
        return !isCacheFresh(cachedAt, now, ttl)
    }
}
