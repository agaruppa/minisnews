package io.github.agaruppa.minisnews.ui.theme

import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import io.github.agaruppa.minisnews.theme.MinisPalette

/**
 * Полная схема Material 3 из палитры приложения (своей или лончера).
 *
 * Палитра контракта лончера содержит 11 колонок (фон, surface, surfaceVariant, primary,
 * onPrimary, cardContainer, textColor) — остальные роли M3 раньше оставались дефолтными
 * фиолетовыми (их рисуют `FilterChip`, `OutlinedTextField`, `Switch`). Здесь они
 * выводятся тональным смешением из семи известных цветов: ни одной роли «из коробки».
 */
fun minisColorScheme(palette: MinisPalette): ColorScheme {
    val dark = palette.dark
    val background = Color(palette.background)
    val surface = Color(palette.surface)
    val surfaceVariant = Color(palette.surfaceVariant)
    val primary = Color(palette.primary)
    val onPrimary = Color(palette.onPrimary)
    val card = Color(palette.cardContainer)
    val onSurface = Color(palette.textColor)

    // Иерархия текста цветом, а не раскраской: вторичный текст — приглушённый основной.
    val onSurfaceVariant = lerp(onSurface, surface, 0.30f)
    val outline = lerp(surface, onSurface, 0.45f)
    val outlineVariant = lerp(surface, onSurface, 0.20f)

    // Ступени контейнеров: от фона (самый низкий) к surfaceVariant (самый высокий).
    val surfaceContainerLowest = lerp(surface, background, if (dark) 0.60f else 0.15f)
    val surfaceContainerLow = lerp(surface, card, 0.50f)
    val surfaceContainer = card
    val surfaceContainerHigh = lerp(card, surfaceVariant, 0.60f)
    val surfaceContainerHighest = surfaceVariant
    val surfaceBright = if (dark) lerp(surface, onSurface, 0.08f) else surface
    val surfaceDim = background

    val primaryContainer = lerp(surface, primary, 0.22f)
    val onPrimaryContainer = onSurface

    // secondary / tertiary — нейтральные производные primary, без «соседних» оттенков:
    // secondary = primary с насыщенностью ×0.35, tertiary = primary с насыщенностью ×0.5 и
    // сдвигом оттенка не больше 15°. Контейнеры — слабая примесь primary к поверхности
    // (10–16 %), чтобы плашки не спорили с акцентом.
    val secondary = desaturate(primary, 0.35f)
    val onSecondary = onPrimary
    val secondaryContainer = lerp(surface, primary, 0.12f)
    val onSecondaryContainer = onSurface

    val tertiary = desaturate(shiftHue(primary, if (dark) -12f else 12f), 0.5f)
    val onTertiary = onPrimary
    val tertiaryContainer = lerp(surface, tertiary, 0.14f)
    val onTertiaryContainer = onSurface

    val error = if (dark) Color(0xFFFFB4AB) else Color(0xFFB3261E)
    val onError = if (dark) Color(0xFF690005) else Color(0xFFFFFFFF)
    val errorContainer = lerp(surface, error, if (dark) 0.30f else 0.14f)
    val onErrorContainer = if (dark) lerp(onSurface, error, 0.20f) else lerp(onSurface, error, 0.25f)

    val inverseSurface = onSurface
    val inverseOnSurface = surface
    val inversePrimary = lerp(primary, surface, 0.45f)

    return if (dark) {
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            inversePrimary = inversePrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = onTertiary,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            background = background,
            onBackground = onSurface,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            surfaceTint = primary,
            inverseSurface = inverseSurface,
            inverseOnSurface = inverseOnSurface,
            error = error,
            onError = onError,
            errorContainer = errorContainer,
            onErrorContainer = onErrorContainer,
            outline = outline,
            outlineVariant = outlineVariant,
            scrim = Color(0xFF000000),
            surfaceBright = surfaceBright,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            surfaceContainerLow = surfaceContainerLow,
            surfaceContainerLowest = surfaceContainerLowest,
            surfaceDim = surfaceDim,
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            inversePrimary = inversePrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = onTertiary,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            background = background,
            onBackground = onSurface,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            surfaceTint = primary,
            inverseSurface = inverseSurface,
            inverseOnSurface = inverseOnSurface,
            error = error,
            onError = onError,
            errorContainer = errorContainer,
            onErrorContainer = onErrorContainer,
            outline = outline,
            outlineVariant = outlineVariant,
            scrim = Color(0xFF000000),
            surfaceBright = surfaceBright,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            surfaceContainerLow = surfaceContainerLow,
            surfaceContainerLowest = surfaceContainerLowest,
            surfaceDim = surfaceDim,
        )
    }
}

/**
 * Схема для темы приложения: при [dynamic] (режим «Обои», Material You) на Android 12+
 * берём системную палитру обоев, на Android 11 и ниже — свою (фолбэк по [MinisPalette]).
 */
@Composable
fun minisColorScheme(palette: MinisPalette, dynamic: Boolean): ColorScheme {
    val context = LocalContext.current
    return remember(palette, dynamic, context) {
        if (dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (palette.dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else {
            minisColorScheme(palette)
        }
    }
}

/** Оттенок/насыщенность/яркость цвета в HSV (h — градусы 0…360, s и v — 0…1). */
private fun hsvOf(color: Color): FloatArray {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    val h = when {
        d == 0f -> 0f
        max == r -> ((g - b) / d) % 6f
        max == g -> ((b - r) / d) + 2f
        else -> ((r - g) / d) + 4f
    } * 60f
    val s = if (max == 0f) 0f else d / max
    return floatArrayOf(((h % 360f) + 360f) % 360f, s, max)
}

/** Цвет из HSV (h — градусы, s и v — 0…1). */
private fun fromHsv(hue: Float, saturation: Float, value: Float, alpha: Float): Color {
    val h = ((hue % 360f) + 360f) % 360f
    val c = value * saturation
    val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
    val m = value - c
    val rgb = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(rgb.first + m, rgb.second + m, rgb.third + m, alpha)
}

/** Сдвиг оттенка цвета по кругу HSV (для `tertiary` — не больше ±15°). */
private fun shiftHue(color: Color, degrees: Float): Color {
    val hsv = hsvOf(color)
    return fromHsv(hsv[0] + degrees, hsv[1], hsv[2], color.alpha)
}

/** Приглушение цвета: насыщенность HSV умножается на [factor] (0 — серый, 1 — как было). */
private fun desaturate(color: Color, factor: Float): Color {
    val hsv = hsvOf(color)
    return fromHsv(hsv[0], (hsv[1] * factor).coerceIn(0f, 1f), hsv[2], color.alpha)
}

/**
 * Подсветка читалки (5.3, «Тема чтения»): три фиксированные пары «фон / текст / вторичный»
 * для светлой, тёмной и сепии. Раньше hex-числа жили прямо в `ReaderScreen.kt` — теперь
 * это токены темы, рядом с остальными цветами приложения.
 */
object ReaderPalette {
    val LightBackground = Color(0xFFFFFFFF)
    val LightText = Color(0xFF1A1A1A)
    val LightSecondary = Color(0xFF5A5A5A)

    val DarkBackground = Color(0xFF121212)
    val DarkText = Color(0xFFE6E6E6)
    val DarkSecondary = Color(0xFFA8A8A8)

    val SepiaBackground = Color(0xFFF4ECD8)
    val SepiaText = Color(0xFF3B3226)
    val SepiaSecondary = Color(0xFF6B5B45)
}
