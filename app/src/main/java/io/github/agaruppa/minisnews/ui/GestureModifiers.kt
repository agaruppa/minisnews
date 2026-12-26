package io.github.agaruppa.minisnews.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Свайп по области экрана «от края» (этап 6a): срабатывает, только если жест начался,
 * когда прокрутка стоит в нужном краю, и палец прошёл порог [Gestures.THRESHOLD_DP] по
 * вертикали с доминирующей вертикальной осью. Горизонтальные жесты не перехватываются
 * (в читалке с горизонтальной прокруткой они листают страницы, в списке — не наши).
 *
 * События читаются в проходе [PointerEventPass.Initial] и не потребляются, поэтому
 * обычная прокрутка и нажатия продолжают работать.
 *
 * @param key перезапуск слежения при смене экрана/статьи;
 * @param atTop можно ли начинать свайп вниз (список прокручен к началу);
 * @param atBottom можно ли начинать свайп вверх (список прокручен к концу);
 * @param onSwipe действие при сработавшем свайпе (только UP/DOWN).
 */
@Composable
internal fun Modifier.edgeVerticalSwipe(
    key: Any?,
    atTop: () -> Boolean,
    atBottom: () -> Boolean,
    thresholdDp: Float = Gestures.THRESHOLD_DP,
    onSwipe: (SwipeDirection) -> Unit,
): Modifier {
    val density = LocalDensity.current
    val thresholdPx = with(density) { thresholdDp.dp.toPx() }
    val densityValue = density.density
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val currentAtTop by rememberUpdatedState(atTop)
    val currentAtBottom by rememberUpdatedState(atBottom)
    return pointerInput(key, thresholdPx) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val startedAtTop = currentAtTop()
            val startedAtBottom = currentAtBottom()
            var dx = 0f
            var dy = 0f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                dx += change.positionChange().x
                dy += change.positionChange().y
                if (!change.pressed) break
            }
            val gesture = Gestures.resolve(dy, dx, thresholdDp, densityValue)
            if (gesture is SwipeGesture.Vertical) {
                when (gesture.direction) {
                    SwipeDirection.DOWN -> if (startedAtTop) currentOnSwipe(SwipeDirection.DOWN)
                    SwipeDirection.UP -> if (startedAtBottom) currentOnSwipe(SwipeDirection.UP)
                    else -> Unit
                }
            }
        }
    }
}

/**
 * Горизонтальный свайп по экрану (влево / вправо): читает события в [PointerEventPass.Initial]
 * без блокировки вертикальной прокрутки и кликов, срабатывает при доминирующем
 * горизонтальном смещении длиннее [thresholdDp].
 */
@Composable
internal fun Modifier.horizontalSwipe(
    key: Any?,
    enabled: Boolean = true,
    thresholdDp: Float = Gestures.THRESHOLD_DP,
    onSwipe: (SwipeDirection) -> Unit,
): Modifier {
    if (!enabled) return this
    val density = LocalDensity.current
    val thresholdPx = with(density) { thresholdDp.dp.toPx() }
    val densityValue = density.density
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    return pointerInput(key, thresholdPx, enabled) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var dx = 0f
            var dy = 0f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                dx += change.positionChange().x
                dy += change.positionChange().y
                if (!change.pressed) break
            }
            val gesture = Gestures.resolve(dy, dx, thresholdDp, densityValue)
            if (gesture is SwipeGesture.Horizontal) {
                currentOnSwipe(gesture.direction)
            }
        }
    }
}

/**
 * Строка списка со свайпом вправо ([startAction]) и влево ([endAction]) (этап 6a).
 * Строка едет за пальцем, после отпускания возвращается на место; удаления строки нет —
 * срабатывает выбранное действие (прочитано, звезда, браузер, поделиться).
 */
@Composable
internal fun SwipeableRow(
    startAction: RowSwipeAction,
    endAction: RowSwipeAction,
    onAction: (RowSwipeAction) -> Unit,
    content: @Composable () -> Unit,
) {
    if (startAction == RowSwipeAction.DISABLED && endAction == RowSwipeAction.DISABLED) {
        content()
        return
    }
    val density = LocalDensity.current
    val threshold = with(density) { Gestures.THRESHOLD_DP.dp.toPx() }
    val maxDrag = threshold * 1.4f
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val currentOnAction by rememberUpdatedState(onAction)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .offset { IntOffset(offset.value.roundToInt(), 0) }
            .draggable(
                state = rememberDraggableState { delta ->
                    scope.launch {
                        offset.snapTo((offset.value + delta).coerceIn(-maxDrag, maxDrag))
                    }
                },
                orientation = Orientation.Horizontal,
                onDragStopped = {
                    val dx = offset.value
                    val action = when {
                        dx >= threshold -> startAction
                        dx <= -threshold -> endAction
                        else -> null
                    }
                    if (action != null && action != RowSwipeAction.DISABLED) currentOnAction(action)
                    offset.animateTo(0f)
                },
            ),
    ) {
        content()
    }
}
