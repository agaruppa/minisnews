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
            fun str(name: String): String? {
                val i = c.getColumnIndex(name)
                return if (i >= 0 && !c.isNull(i)) c.getString(i) else null
            }
            val dark = when (val d = str("dark")) {
                null -> null
                "1", "true", "TRUE" -> true
                else -> d.toIntOrNull()?.let { it != 0 }
            }
            val background = MinisPalette.parseHex(str("background")) ?: return null
            MinisPalette(
                preset = str("preset") ?: "minis",
                dark = dark ?: false,
                background = background,
                surface = MinisPalette.parseHex(str("surface")) ?: background,
                surfaceVariant = MinisPalette.parseHex(str("surfaceVariant")) ?: background,
                primary = MinisPalette.parseHex(str("primary")) ?: 0xFF1F6F5C,
                onPrimary = MinisPalette.parseHex(str("onPrimary")) ?: 0xFFFFFFFF,
                cardContainer = MinisPalette.parseHex(str("cardContainer")) ?: background,
                textColor = MinisPalette.parseHex(str("textColor")) ?: 0xFF1B1B18,
                textColorMode = str("textColorMode") ?: "auto",
                updatedAt = str("updatedAt")?.toLongOrNull() ?: System.currentTimeMillis(),
                fromLauncher = true,
            )
        }
    }
}
