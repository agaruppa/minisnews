package io.github.agaruppa.minisnews.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import io.github.agaruppa.minisnews.theme.MinisPalette

/** «Размер текста интерфейса» (5.4): 100 % — как есть, 85…130 % — масштаб начертаний Material. */
fun scaledTypography(scalePercent: Int): Typography {
    val base = Typography()
    val k = scalePercent.coerceIn(85, 130) / 100f
    if (k == 1f) return base
    fun TextStyle.scaled(): TextStyle = copy(fontSize = fontSize * k, lineHeight = lineHeight * k)
    return Typography(
        displayLarge = base.displayLarge.scaled(),
        displayMedium = base.displayMedium.scaled(),
        displaySmall = base.displaySmall.scaled(),
        headlineLarge = base.headlineLarge.scaled(),
        headlineMedium = base.headlineMedium.scaled(),
        headlineSmall = base.headlineSmall.scaled(),
        titleLarge = base.titleLarge.scaled(),
        titleMedium = base.titleMedium.scaled(),
        titleSmall = base.titleSmall.scaled(),
        bodyLarge = base.bodyLarge.scaled(),
        bodyMedium = base.bodyMedium.scaled(),
        bodySmall = base.bodySmall.scaled(),
        labelLarge = base.labelLarge.scaled(),
        labelMedium = base.labelMedium.scaled(),
        labelSmall = base.labelSmall.scaled(),
    )
}

/** Тема Compose из палитры (своей или лончера). [textScalePercent] — размер текста интерфейса (5.4). */
@Composable
fun MinisNewsTheme(
    palette: MinisPalette,
    textScalePercent: Int = 100,
    content: @Composable () -> Unit,
) {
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

    val typography = remember(textScalePercent) { scaledTypography(textScalePercent) }

    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
