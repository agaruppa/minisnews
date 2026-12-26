package io.github.agaruppa.minisnews.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes

/**
 * Скругления Material 3 в тональности приложения: 4 / 8 / 12 / 16 / 24 dp.
 * `small` — чипы и поля, `medium` — карточки, `large` — шторки и диалоги.
 * Числа — из [Dimensions]: в `ui/` не осталось литералов `.dp`.
 */
val MinisShapes = Shapes(
    extraSmall = RoundedCornerShape(Dimensions.CornerExtraSmall),
    small = RoundedCornerShape(Dimensions.CornerSmall),
    medium = RoundedCornerShape(Dimensions.CornerMedium),
    large = RoundedCornerShape(Dimensions.CornerLarge),
    extraLarge = RoundedCornerShape(Dimensions.CornerExtraLarge),
)
