package io.github.agaruppa.minisnews.theme

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Контракт темы Minis Launcher (только чтение). */
object LauncherThemeContract {
    const val AUTHORITY = "io.github.agaruppa.minislauncher.theme"
    val ROOT_URI: Uri = Uri.parse("content://$AUTHORITY")
    val THEME_URI: Uri = Uri.parse("content://$AUTHORITY/v1/theme")

    /** 11 колонок строки темы, в порядке контракта. */
    val COLUMNS: List<String> = listOf(
        "preset", "dark", "background", "surface", "surfaceVariant", "primary",
        "onPrimary", "cardContainer", "textColor", "textColorMode", "updatedAt",
    )
}

/**
 * Чтение строки темы из провайдера лончера.
 *
 * Провайдер необязательный: если лончера нет (или он не отвечает за отведённое время) —
 * возвращается null, и приложение красится своей светлой/тёмной темой по системе.
 */
class LauncherThemeReader(private val context: Context) {

    suspend fun read(timeoutMs: Long = 1500L): MinisPalette? =
        withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) { query() }
        }

    private fun query(): MinisPalette? {
        val cursor = try {
            context.contentResolver.query(LauncherThemeContract.THEME_URI, null, null, null, null)
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        } ?: return null
        return cursor.use { c ->
            if (!c.moveToFirst()) return null
            fun str(vararg names: String): String? {
                for (name in names) {
                    val i = c.getColumnIndex(name)
                    if (i >= 0 && !c.isNull(i)) return c.getString(i)
                }
                return null
            }
            fun color(vararg names: String): Long? {
                for (name in names) {
                    val i = c.getColumnIndex(name)
                    if (i < 0 || c.isNull(i)) continue
                    val asHex = MinisPalette.parseHex(runCatching { c.getString(i) }.getOrNull())
                    if (asHex != null) return asHex
                    val asInt = runCatching { c.getInt(i) }.getOrNull()
                    if (asInt != null) return asInt.toLong() and 0xFFFFFFFFL
                }
                return null
            }
            val dark = when (val d = str("dark")) {
                null -> null
                "1", "true", "TRUE" -> true
                else -> d.toIntOrNull()?.let { it != 0 }
            }
            val background = color("background", "bg") ?: return null
            val surface = color("surface") ?: background
            val isDark = dark ?: (((background shr 16) and 0xFF) * 299 +
                ((background shr 8) and 0xFF) * 587 + (background and 0xFF) * 114 < 128_000)
            MinisPalette(
                preset = str("preset", "theme_id") ?: "minis",
                dark = isDark,
                background = background,
                surface = surface,
                surfaceVariant = color("surfaceVariant") ?: surface,
                primary = color("primary", "accent") ?: 0xFF1F6F5C,
                onPrimary = color("onPrimary") ?: 0xFFFFFFFF,
                cardContainer = color("cardContainer") ?: surface,
                textColor = color("textColor", "text") ?: if (isDark) 0xFFE6E9E4 else 0xFF1B1B18,
                textColorMode = str("textColorMode") ?: "auto",
                updatedAt = str("updatedAt", "updated_at")?.toLongOrNull() ?: System.currentTimeMillis(),
                fromLauncher = true,
            )
        }
    }
}
