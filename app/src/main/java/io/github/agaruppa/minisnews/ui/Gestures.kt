package io.github.agaruppa.minisnews.ui

/**
 * Настраиваемые жесты (этап 6a, 5.3 и 5.8): чистая логика без Compose и Android —
 * разбор направления свайпа и соответствие «значение настройки → действие».
 * UI-часть (жесты на экране) живёт в [GestureModifiers] и на экранах.
 */

/** Направление свайпа: куда ведёт палец. */
enum class SwipeDirection { UP, DOWN, LEFT, RIGHT }

/** Разобранный жест: вертикальный, горизонтальный или «не жест» (мелкое движение). */
sealed interface SwipeGesture {
    data class Vertical(val direction: SwipeDirection) : SwipeGesture
    data class Horizontal(val direction: SwipeDirection) : SwipeGesture
    data object None : SwipeGesture
}

/** Действия свайпов в читалке (5.3). */
enum class ReaderSwipeAction {
    DISABLED,
    LOAD_FULL_TEXT,
    PREVIOUS_ARTICLE,
    NEXT_ARTICLE,
    OPEN_IN_BROWSER,
}

/** Действия свайпа по строке списка статей (5.2/5.8). */
enum class RowSwipeAction {
    DISABLED,
    TOGGLE_READ,
    TOGGLE_STAR,
    OPEN_IN_BROWSER,
    SHARE,
}

/** Действия свайпа по списку статей у его конца (5.2/5.8). */
enum class ListBottomAction {
    DISABLED,
    NEXT_FEED,
    MARK_ALL_READ,
}

/** Строковые значения настроек жестов — как они лежат в реестре [Setting]. */
object SwipeValues {
    const val DISABLED = "disabled"

    // читалка
    const val FULL_TEXT = "full_text"
    const val PREVIOUS = "previous"
    const val NEXT = "next"
    const val OPEN_BROWSER = "open_browser"

    // строка списка
    const val TOGGLE_READ = "toggle_read"
    const val TOGGLE_STAR = "toggle_star"
    const val SHARE = "share"

    // список целиком
    const val NEXT_FEED = "next_feed"
    const val MARK_ALL_READ = "mark_all_read"
}

object Gestures {
    /** Порог свайпа, dp: короче — жест не считается (как в MyNews). */
    const val THRESHOLD_DP = 72f

    /**
     * Разбор жеста по накопленному смещению пальца.
     *
     * @param vertical смещение по вертикали, px (палец вниз — плюс);
     * @param horizontal смещение по горизонтали, px (палец вправо — плюс);
     * @param thresholdDp порог срабатывания, dp;
     * @param density плотность экрана (dp → px).
     *
     * Жест выбирается, только если он длиннее порога; при равенстве осей (диагональ 45°)
     * выигрывает вертикаль — она основная в читалке.
     */
    fun resolve(
        vertical: Float,
        horizontal: Float,
        thresholdDp: Float = THRESHOLD_DP,
        density: Float = 1f,
    ): SwipeGesture {
        val threshold = thresholdDp * density
        val v = kotlin.math.abs(vertical)
        val h = kotlin.math.abs(horizontal)
        if (v < threshold && h < threshold) return SwipeGesture.None
        return if (v >= h) {
            SwipeGesture.Vertical(if (vertical < 0f) SwipeDirection.UP else SwipeDirection.DOWN)
        } else {
            SwipeGesture.Horizontal(if (horizontal < 0f) SwipeDirection.LEFT else SwipeDirection.RIGHT)
        }
    }

    /**
     * Действие читалки по свайпу: [up] — свайп вверх (палец вверх), [down] — свайп вниз.
     * Неизвестное значение настройки — «выключено», без падения.
     */
    fun readerSwipeAction(value: String): ReaderSwipeAction = when (value.trim().lowercase()) {
        SwipeValues.FULL_TEXT -> ReaderSwipeAction.LOAD_FULL_TEXT
        SwipeValues.PREVIOUS -> ReaderSwipeAction.PREVIOUS_ARTICLE
        SwipeValues.NEXT -> ReaderSwipeAction.NEXT_ARTICLE
        SwipeValues.OPEN_BROWSER -> ReaderSwipeAction.OPEN_IN_BROWSER
        else -> ReaderSwipeAction.DISABLED
    }

    /** Действие свайпа строки списка. Неизвестное значение — «выключено». */
    fun rowSwipeAction(value: String): RowSwipeAction = when (value.trim().lowercase()) {
        SwipeValues.TOGGLE_READ -> RowSwipeAction.TOGGLE_READ
        SwipeValues.TOGGLE_STAR -> RowSwipeAction.TOGGLE_STAR
        SwipeValues.OPEN_BROWSER -> RowSwipeAction.OPEN_IN_BROWSER
        SwipeValues.SHARE -> RowSwipeAction.SHARE
        else -> RowSwipeAction.DISABLED
    }

    /** Действие свайпа по списку у его конца. Неизвестное значение — «выключено». */
    fun listBottomAction(value: String): ListBottomAction = when (value.trim().lowercase()) {
        SwipeValues.NEXT_FEED -> ListBottomAction.NEXT_FEED
        SwipeValues.MARK_ALL_READ -> ListBottomAction.MARK_ALL_READ
        else -> ListBottomAction.DISABLED
    }

    /** Варианты для раздела «Жесты» в настройках: значение настройки → подпись по-русски. */
    val readerUpOptions: List<Pair<String, String>> = listOf(
        SwipeValues.DISABLED to "Выключено",
        SwipeValues.FULL_TEXT to "Загрузить полный текст",
        SwipeValues.PREVIOUS to "Предыдущая статья",
    )

    val readerDownOptions: List<Pair<String, String>> = listOf(
        SwipeValues.DISABLED to "Выключено",
        SwipeValues.OPEN_BROWSER to "Открыть в браузере",
        SwipeValues.NEXT to "Следующая статья",
        SwipeValues.FULL_TEXT to "Загрузить полный текст",
    )

    val rowOptions: List<Pair<String, String>> = listOf(
        SwipeValues.DISABLED to "Выключено",
        SwipeValues.TOGGLE_READ to "Прочитано/непрочитано",
        SwipeValues.TOGGLE_STAR to "В избранное",
        SwipeValues.OPEN_BROWSER to "Открыть в браузере",
        SwipeValues.SHARE to "Поделиться",
    )

    val listBottomOptions: List<Pair<String, String>> = listOf(
        SwipeValues.DISABLED to "Выключено",
        SwipeValues.NEXT_FEED to "Следующий канал",
        SwipeValues.MARK_ALL_READ to "Отметить всё прочитанным",
    )
}
