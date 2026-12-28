package io.github.agaruppa.minisnews.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Упаковка позиции LazyListState в один Long для проверки «сдвинулся ли список за время жеста». */
internal fun packScrollPosition(index: Int, offset: Int): Long =
    (index.toLong() shl 32) or (offset.toLong() and 0xffffffffL)

/**
 * Свайп по области экрана «от края» (этап 6a): срабатывает, только если:
 * - прокрутка уже стоит неподвижно в нужном краю ([atTop] / [atBottom] и [canTrigger]);
 * - за время касания список не прокрутился ([scrollPosition] не изменилась);
 * - палец прошёл порог [thresholdDp] строго по вертикали (без диагональной прокрутки и мультитача).
 *
 * События читаются в проходе [PointerEventPass.Initial] и не потребляются, поэтому
 * обычная прокрутка и нажатия продолжают работать без конфликтов.
 */
@Composable
internal fun Modifier.edgeVerticalSwipe(
    key: Any?,
    enabled: Boolean = true,
    atTop: () -> Boolean,
    atBottom: () -> Boolean,
    thresholdDp: Float = Gestures.EDGE_VERTICAL_THRESHOLD_DP,
    canTrigger: () -> Boolean = { true },
    scrollPosition: (() -> Long)? = null,
    onSwipe: (SwipeDirection) -> Unit,
): Modifier {
    if (!enabled) return this
    val density = LocalDensity.current
    val thresholdPx = with(density) { thresholdDp.dp.toPx() }
    val densityValue = density.density
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val currentAtTop by rememberUpdatedState(atTop)
    val currentAtBottom by rememberUpdatedState(atBottom)
    val currentCanTrigger by rememberUpdatedState(canTrigger)
    val currentScrollPosition by rememberUpdatedState(scrollPosition)
    return pointerInput(key, thresholdPx, enabled) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!currentCanTrigger()) return@awaitEachGesture
            val startedAtTop = currentAtTop()
            val startedAtBottom = currentAtBottom()
            if (!startedAtTop && !startedAtBottom) return@awaitEachGesture
            val startPos = currentScrollPosition?.invoke()
            val startTime = down.uptimeMillis
            var dx = 0f
            var dy = 0f
            var totalAbsX = 0f
            var totalAbsY = 0f
            var lastTime = startTime
            var multiTouch = false
            var endedCleanly = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.size > 1) multiTouch = true
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val delta = change.positionChange()
                dx += delta.x
                dy += delta.y
                totalAbsX += abs(delta.x)
                totalAbsY += abs(delta.y)
                lastTime = change.uptimeMillis
                if (!change.pressed) {
                    endedCleanly = change.changedToUp()
                    break
                }
            }
            if (!endedCleanly || multiTouch || !currentCanTrigger()) return@awaitEachGesture
            val endPos = currentScrollPosition?.invoke()
            val scrolled = startPos != null && endPos != null && startPos != endPos
            val gesture = Gestures.resolveStrict(
                vertical = dy,
                horizontal = dx,
                totalAbsVertical = totalAbsY,
                totalAbsHorizontal = totalAbsX,
                thresholdDp = thresholdDp,
                density = densityValue,
                durationMs = (lastTime - startTime).coerceAtLeast(0L),
                scrolled = scrolled,
            )
            if (gesture is SwipeGesture.Vertical) {
                when (gesture.direction) {
                    SwipeDirection.DOWN -> if (startedAtTop && currentAtTop()) currentOnSwipe(SwipeDirection.DOWN)
                    SwipeDirection.UP -> if (startedAtBottom && currentAtBottom()) currentOnSwipe(SwipeDirection.UP)
                    else -> Unit
                }
            }
        }
    }
}

/**
 * Горизонтальный свайп по экрану (влево / вправо): читает события в [PointerEventPass.Initial]
 * без блокировки вертикальной прокрутки и кликов. Срабатывает только при явном горизонтальном
 * движении длиннее [thresholdDp] (с жёстким отношением осей) и только если список за время
 * жеста не прокручивался по вертикали.
 */
@Composable
internal fun Modifier.horizontalSwipe(
    key: Any?,
    enabled: Boolean = true,
    thresholdDp: Float = Gestures.HORIZONTAL_THRESHOLD_DP,
    canTrigger: () -> Boolean = { true },
    scrollPosition: (() -> Long)? = null,
    onSwipe: (SwipeDirection) -> Unit,
): Modifier {
    if (!enabled) return this
    val density = LocalDensity.current
    val thresholdPx = with(density) { thresholdDp.dp.toPx() }
    val densityValue = density.density
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val currentCanTrigger by rememberUpdatedState(canTrigger)
    val currentScrollPosition by rememberUpdatedState(scrollPosition)
    return pointerInput(key, thresholdPx, enabled) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!currentCanTrigger()) return@awaitEachGesture
            val startPos = currentScrollPosition?.invoke()
            val startTime = down.uptimeMillis
            var dx = 0f
            var dy = 0f
            var totalAbsX = 0f
            var totalAbsY = 0f
            var lastTime = startTime
            var multiTouch = false
            var endedCleanly = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.size > 1) multiTouch = true
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val delta = change.positionChange()
                dx += delta.x
                dy += delta.y
                totalAbsX += abs(delta.x)
                totalAbsY += abs(delta.y)
                lastTime = change.uptimeMillis
                if (!change.pressed) {
                    endedCleanly = change.changedToUp()
                    break
                }
            }
            if (!endedCleanly || multiTouch || !currentCanTrigger()) return@awaitEachGesture
            val endPos = currentScrollPosition?.invoke()
            val scrolled = startPos != null && endPos != null && startPos != endPos
            val gesture = Gestures.resolveStrict(
                vertical = dy,
                horizontal = dx,
                totalAbsVertical = totalAbsY,
                totalAbsHorizontal = totalAbsX,
                thresholdDp = thresholdDp,
                density = densityValue,
                durationMs = (lastTime - startTime).coerceAtLeast(0L),
                scrolled = scrolled,
            )
            if (gesture is SwipeGesture.Horizontal) {
                currentOnSwipe(gesture.direction)
            }
        }
    }
}

/**
 * Строка списка со свайпом вправо ([startAction]) и влево ([endAction]) (этап 6a).
 * Захватывает жест только при явном горизонтальном сдвиге (> 2× touchSlop и |dx| ≥ 2×|dy|),
 * сразу уступая вертикальную прокрутку родительскому LazyColumn.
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
    val threshold = with(density) { Gestures.ROW_SWIPE_THRESHOLD_DP.dp.toPx() }
    val maxDrag = threshold * 1.35f
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val currentOnAction by rememberUpdatedState(onAction)
    val currentStart by rememberUpdatedState(startAction)
    val currentEnd by rememberUpdatedState(endAction)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .offset { IntOffset(offset.value.roundToInt(), 0) }
            .pointerInput(startAction, endAction, threshold) {
                val touchSlop = viewConfiguration.touchSlop
                val horizontalLockSlop = touchSlop * 2f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var totalX = 0f
                    var totalY = 0f
                    var lockedHorizontal = false
                    var cancelled = false
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1) {
                            cancelled = true
                            break
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            if (!change.changedToUp()) cancelled = true
                            break
                        }
                        if (change.isConsumed) {
                            cancelled = true
                            break
                        }
                        val delta = change.positionChange()
                        if (!lockedHorizontal) {
                            totalX += delta.x
                            totalY += delta.y
                            val absX = abs(totalX)
                            val absY = abs(totalY)
                            // Любое ощутимое вертикальное смещение сразу отдаём LazyColumn.
                            if (absY > touchSlop && absY >= absX * 0.6f) {
                                cancelled = true
                                break
                            }
                            if (absX > horizontalLockSlop && absX >= absY * 2.0f) {
                                val allowDir = (totalX > 0f && currentStart != RowSwipeAction.DISABLED) ||
                                    (totalX < 0f && currentEnd != RowSwipeAction.DISABLED)
                                if (!allowDir) {
                                    cancelled = true
                                    break
                                }
                                lockedHorizontal = true
                                change.consume()
                                val clamped = totalX.coerceIn(
                                    if (currentEnd != RowSwipeAction.DISABLED) -maxDrag else 0f,
                                    if (currentStart != RowSwipeAction.DISABLED) maxDrag else 0f,
                                )
                                scope.launch { offset.snapTo(clamped) }
                            }
                        } else {
                            change.consume()
                            val next = (offset.value + delta.x).coerceIn(
                                if (currentEnd != RowSwipeAction.DISABLED) -maxDrag else 0f,
                                if (currentStart != RowSwipeAction.DISABLED) maxDrag else 0f,
                            )
                            scope.launch { offset.snapTo(next) }
                        }
                    }
                    if (lockedHorizontal) {
                        val dx = offset.value
                        if (!cancelled) {
                            val action = when {
                                dx >= threshold -> currentStart
                                dx <= -threshold -> currentEnd
                                else -> null
                            }
                            if (action != null && action != RowSwipeAction.DISABLED) {
                                currentOnAction(action)
                            }
                        }
                        scope.launch { offset.animateTo(0f) }
                    }
                }
            },
    ) {
        content()
    }
}
