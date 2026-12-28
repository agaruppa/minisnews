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

/** Действия свайпов в читалке (вертикальных и горизонтальных). */
enum class ReaderSwipeAction {
    DISABLED,
    LOAD_FULL_TEXT,
    PREVIOUS_ARTICLE,
    NEXT_ARTICLE,
    OPEN_IN_BROWSER,
    GO_BACK,
    OPEN_MENU,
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

/** Действия горизонтальных свайпов в журнальной ленте (влево / вправо). */
enum class JournalHorizontalAction {
    DISABLED,
    OPEN_DRAWER,
    TOGGLE_MENU,
    NEXT_FEED,
    PREV_FEED,
    NEXT_FILTER,
    PREV_FILTER,
    MARK_ALL_READ,
    OPEN_SEARCH,
    OPEN_SUBSCRIPTIONS,
}

/** Строковые значения настроек жестов — как они лежат в реестре [Setting]. */
object SwipeValues {
    const val DISABLED = "disabled"

    // читалка
    const val FULL_TEXT = "full_text"
    const val PREVIOUS = "previous"
    const val NEXT = "next"
    const val OPEN_BROWSER = "open_browser"
    const val BACK = "back"
    const val OPEN_MENU = "open_menu"

    // строка списка
    const val TOGGLE_READ = "toggle_read"
    const val TOGGLE_STAR = "toggle_star"
    const val SHARE = "share"

    // список / лента целиком
    const val NEXT_FEED = "next_feed"
    const val PREV_FEED = "prev_feed"
    const val MARK_ALL_READ = "mark_all_read"
    const val OPEN_DRAWER = "open_drawer"
    const val TOGGLE_MENU = "toggle_menu"
    const val NEXT_FILTER = "next_filter"
    const val PREV_FILTER = "prev_filter"
    const val OPEN_SEARCH = "open_search"
    const val OPEN_SUBSCRIPTIONS = "open_subscriptions"
}

object Gestures {
    /** Базовый порог свайпа, dp: короче — жест не считается. */
    const val THRESHOLD_DP = 72f

    /** Порог горизонтального свайпа по экрану (лента / читалка), dp. */
    const val HORIZONTAL_THRESHOLD_DP = 112f

    /** Порог вертикального свайпа «от края» (у начала/конца списка или статьи), dp. */
    const val EDGE_VERTICAL_THRESHOLD_DP = 128f

    /** Порог свайпа строки списка (Карточки / Компактный), dp. */
    const val ROW_SWIPE_THRESHOLD_DP = 104f

    /** Минимальное преобладание горизонтали над суммарным вертикальным путём (~24°). */
    const val HORIZONTAL_AXIS_RATIO = 2.2f

    /** Минимальное преобладание вертикали над суммарным горизонтальным путём (~26°). */
    const val VERTICAL_AXIS_RATIO = 2.0f

    /** Минимальная монотонность движения по главной оси (|net| / totalAbs). */
    const val MIN_MONOTONICITY = 0.8f

    /** Максимальная длительность свайпа, мс: долгий тап с уходом пальца — не свайп. */
    const val MAX_SWIPE_DURATION_MS = 700L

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
     * Строгий разбор свайпа с защитой от ложных срабатываний при обычной прокрутке:
     * - проверяет порог по главной оси ([thresholdDp] * [density]);
     * - сравнивает с суммарным путём по поперечной оси ([totalAbsVertical] / [totalAbsHorizontal]),
     *   чтобы прокрутка вниз-вверх не обнуляла поперечное смещение;
     * - требует явного преобладания главной оси (отсекает диагональную прокрутку пальцем);
     * - требует монотонности движения (отсекает дрожание туда-сюда);
     * - отсекает долгие нажатия длиннее [maxDurationMs] и жесты, во время которых список прокрутился.
     */
    fun resolveStrict(
        vertical: Float,
        horizontal: Float,
        totalAbsVertical: Float,
        totalAbsHorizontal: Float,
        thresholdDp: Float,
        density: Float = 1f,
        horizontalAxisRatio: Float = HORIZONTAL_AXIS_RATIO,
        verticalAxisRatio: Float = VERTICAL_AXIS_RATIO,
        minMonotonicity: Float = MIN_MONOTONICITY,
        durationMs: Long = 0L,
        maxDurationMs: Long = MAX_SWIPE_DURATION_MS,
        scrolled: Boolean = false,
    ): SwipeGesture {
        if (scrolled) return SwipeGesture.None
        if (maxDurationMs > 0L && durationMs > maxDurationMs) return SwipeGesture.None
        val threshold = thresholdDp * density
        val v = kotlin.math.abs(vertical)
        val h = kotlin.math.abs(horizontal)
        if (v < threshold && h < threshold) return SwipeGesture.None
        val isVertical = v >= threshold &&
            v >= totalAbsHorizontal * verticalAxisRatio &&
            totalAbsVertical > 0f &&
            v >= totalAbsVertical * minMonotonicity
        val isHorizontal = h >= threshold &&
            h >= totalAbsVertical * horizontalAxisRatio &&
            totalAbsHorizontal > 0f &&
            h >= totalAbsHorizontal * minMonotonicity
        return when {
            isVertical && !isHorizontal ->
                SwipeGesture.Vertical(if (vertical < 0f) SwipeDirection.UP else SwipeDirection.DOWN)
            isHorizontal && !isVertical ->
                SwipeGesture.Horizontal(if (horizontal < 0f) SwipeDirection.LEFT else SwipeDirection.RIGHT)
            else -> SwipeGesture.None
        }
    }

    /** Действие читалки по свайпу. Неизвестное значение — «выключено», без падения. */
    fun readerSwipeAction(value: String): ReaderSwipeAction = when (value.trim().lowercase()) {
        SwipeValues.FULL_TEXT -> ReaderSwipeAction.LOAD_FULL_TEXT
        SwipeValues.PREVIOUS -> ReaderSwipeAction.PREVIOUS_ARTICLE
        SwipeValues.NEXT -> ReaderSwipeAction.NEXT_ARTICLE
        SwipeValues.OPEN_BROWSER -> ReaderSwipeAction.OPEN_IN_BROWSER
        SwipeValues.BACK -> ReaderSwipeAction.GO_BACK
        SwipeValues.OPEN_MENU -> ReaderSwipeAction.OPEN_MENU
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

    /** Действие горизонтального свайпа по ленте (влево / вправо). */
    fun journalHorizontalAction(value: String): JournalHorizontalAction = when (value.trim().lowercase()) {
        SwipeValues.OPEN_DRAWER -> JournalHorizontalAction.OPEN_DRAWER
        SwipeValues.TOGGLE_MENU -> JournalHorizontalAction.TOGGLE_MENU
        SwipeValues.NEXT_FEED -> JournalHorizontalAction.NEXT_FEED
        SwipeValues.PREV_FEED -> JournalHorizontalAction.PREV_FEED
        SwipeValues.NEXT_FILTER -> JournalHorizontalAction.NEXT_FILTER
        SwipeValues.PREV_FILTER -> JournalHorizontalAction.PREV_FILTER
        SwipeValues.MARK_ALL_READ -> JournalHorizontalAction.MARK_ALL_READ
        SwipeValues.OPEN_SEARCH -> JournalHorizontalAction.OPEN_SEARCH
        SwipeValues.OPEN_SUBSCRIPTIONS -> JournalHorizontalAction.OPEN_SUBSCRIPTIONS
        else -> JournalHorizontalAction.DISABLED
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

    val readerHorizontalOptions: List<Pair<String, String>> = listOf(
        SwipeValues.DISABLED to "Выключено",
        SwipeValues.NEXT to "Следующая статья (вперёд)",
        SwipeValues.PREVIOUS to "Предыдущая статья (назад)",
        SwipeValues.BACK to "Назад (возврат в ленту)",
        SwipeValues.OPEN_MENU to "Показать/скрыть меню",
        SwipeValues.FULL_TEXT to "Загрузить полный текст",
        SwipeValues.OPEN_BROWSER to "Открыть в браузере",
    )

    val journalHorizontalOptions: List<Pair<String, String>> = listOf(
        SwipeValues.DISABLED to "Выключено",
        SwipeValues.OPEN_DRAWER to "Вызвать боковую шторку",
        SwipeValues.TOGGLE_MENU to "Показать/скрыть меню",
        SwipeValues.NEXT_FEED to "Следующий канал (вперёд)",
        SwipeValues.PREV_FEED to "Предыдущий канал (назад)",
        SwipeValues.NEXT_FILTER to "Следующая вкладка (вперёд)",
        SwipeValues.PREV_FILTER to "Предыдущая вкладка (назад)",
        SwipeValues.MARK_ALL_READ to "Отметить всё прочитанным",
        SwipeValues.OPEN_SEARCH to "Открыть поиск",
        SwipeValues.OPEN_SUBSCRIPTIONS to "Открыть подписки",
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
