package io.github.agaruppa.minisnews.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Своя шкала начертаний (вместо дефолтной M3): заголовок статьи `headlineMedium 28/36`,
 * шапка `titleLarge 22/28`, карточка `titleMedium 16/24`, тело `bodyLarge 16/24`,
 * вторичное `bodyMedium 14/20`, метаданные `labelMedium 12/16`.
 */
fun minisTypography(): Typography {
    val family = FontFamily.Default
    return Typography(
        displayLarge = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 48.sp, lineHeight = 56.sp, letterSpacing = (-0.25).sp,
        ),
        displayMedium = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 40.sp, lineHeight = 48.sp,
        ),
        displaySmall = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 36.sp, lineHeight = 44.sp,
        ),
        headlineLarge = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 32.sp, lineHeight = 40.sp,
        ),
        headlineMedium = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 28.sp, lineHeight = 36.sp,
        ),
        headlineSmall = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 24.sp, lineHeight = 32.sp,
        ),
        titleLarge = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 22.sp, lineHeight = 28.sp,
        ),
        titleMedium = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Medium,
            fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp,
        ),
        titleSmall = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Medium,
            fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp,
        ),
        bodyLarge = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.15.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.25.sp,
        ),
        bodySmall = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Normal,
            fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.4.sp,
        ),
        labelLarge = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Medium,
            fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp,
        ),
        labelMedium = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Medium,
            fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp,
        ),
        labelSmall = TextStyle(
            fontFamily = family, fontWeight = FontWeight.Medium,
            fontSize = 11.sp, lineHeight = 16.sp, letterSpacing = 0.5.sp,
        ),
    )
}

/** «Размер текста интерфейса» (5.4): 100 % — как есть, 85…130 % — масштаб начертаний. */
fun scaledTypography(scalePercent: Int): Typography {
    val base = minisTypography()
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
