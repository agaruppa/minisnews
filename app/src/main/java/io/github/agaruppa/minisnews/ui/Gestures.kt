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
    /** Порог свайпа, dp: короче — жест не считается (как в MyNews). */
    const val THRESHOLD_DP = 72f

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
