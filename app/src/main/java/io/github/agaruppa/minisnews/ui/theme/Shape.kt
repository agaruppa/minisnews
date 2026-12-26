package io.github.agaruppa.minisnews.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Скругления Material 3 в тональности приложения: 4 / 8 / 12 / 16 / 24 dp.
 * `small` — чипы и поля, `medium` — карточки, `large` — шторки и диалоги.
 */
val MinisShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
