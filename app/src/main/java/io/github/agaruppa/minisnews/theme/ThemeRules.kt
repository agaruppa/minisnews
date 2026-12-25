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
     * а если лончера нет — по системе (п. 5 задания).
     */
    fun effectiveDark(mode: String, launcher: MinisPalette?, systemDark: Boolean): Boolean = when (mode) {
        MODE_LIGHT -> false
        MODE_DARK -> true
        MODE_SYSTEM -> systemDark
        else -> launcher?.dark ?: systemDark
    }

    /** Итоговая палитра: лончер (в режиме launcher), иначе своя светлая/тёмная. */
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
