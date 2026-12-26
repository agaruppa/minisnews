package io.github.agaruppa.minisnews.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.agaruppa.minisnews.theme.MinisPalette

/**
 * Тема Compose из палитры (своей или лончера): полная схема Material 3 ([minisColorScheme]),
 * своя шкала начертаний ([minisTypography]) и скругления ([MinisShapes]).
 *
 * @param textScalePercent размер текста интерфейса (5.4), 85…130 %.
 * @param dynamicColors режим «Обои» (Material You): на Android 12+ — системная палитра,
 *   на Android 11 и ниже — своя схема из [palette].
 */
@Composable
fun MinisNewsTheme(
    palette: MinisPalette,
    textScalePercent: Int = 100,
    dynamicColors: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scheme = minisColorScheme(palette, dynamicColors)
    val typography = remember(textScalePercent) { scaledTypography(textScalePercent) }
    MaterialTheme(
        colorScheme = scheme,
        typography = typography,
        shapes = MinisShapes,
        content = content,
    )
}
