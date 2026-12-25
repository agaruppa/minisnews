package io.github.agaruppa.minisnews.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import io.github.agaruppa.minisnews.theme.MinisPalette

/** Тема Compose из палитры (своей или лончера). */
@Composable
fun MinisNewsTheme(palette: MinisPalette, content: @Composable () -> Unit) {
    val background = Color(palette.background)
    val surface = Color(palette.surface)
    val surfaceVariant = Color(palette.surfaceVariant)
    val primary = Color(palette.primary)
    val onPrimary = Color(palette.onPrimary)
    val onSurface = Color(palette.textColor)
    val card = Color(palette.cardContainer)

    val scheme = if (palette.dark) {
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            background = background,
            onBackground = onSurface,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurface,
            surfaceContainer = card,
            surfaceContainerHigh = card,
            error = Color(0xFFFFB4AB),
            onError = Color(0xFF690005),
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            background = background,
            onBackground = onSurface,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurface,
            surfaceContainer = card,
            surfaceContainerHigh = card,
            error = Color(0xFFB3261E),
            onError = Color(0xFFFFFFFF),
        )
    }

    MaterialTheme(colorScheme = scheme, content = content)
}
