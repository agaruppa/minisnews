package io.github.agaruppa.minisnews.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Шаг сетки 4/8 dp: поля экрана, зазоры, размеры касания и картинок.
 * Экраны берут числа отсюда, а не из россыпи литералов `16.dp` / `12.dp`.
 */
object Dimensions {
    /** Поле экрана по горизонтали (кратно 8). */
    val Screen = 16.dp

    /** Базовый зазор между блоками (8). */
    val Gap = 8.dp

    /** Полузазор: между иконкой и подписью, между строками метаданных (4). */
    val GapHalf = 4.dp

    /** Внутренние поля карточки статьи (12). */
    val CardPadding = 12.dp

    /** Минимальная высота строки списка (56). */
    val RowMin = 56.dp

    /** Минимальная сторона зоны касания (48). */
    val Touch = 48.dp

    /**
     * Высота компактной шапки экрана (60): заголовок и иконки действий. Меньше прежней
     * «медиум»-шапки (112–152 dp) и не мешает полю поиска в шапке вкладки «Поиск».
     */
    val TopBarHeight = 60.dp

    /** Высота нижней полосы вкладок (64, без системного инсета снизу). */
    val BottomBarHeight = 64.dp

    /** Иконка пункта нижней полосы (24). */
    val BottomBarIcon = 24.dp

    /** Ширина подчёркивания выбранного пункта нижней полосы (16). */
    val BottomBarIndicator = 16.dp

    /** Самый мелкий зазор — между иконкой и подписью пункта полосы (2). */
    val GapTiny = 2.dp

    /** Тонкая линия-разделитель (1). */
    val Divider = 1.dp

    /** Превью статьи в списке (72). */
    val Thumbnail = 72.dp

    /** Отступ заголовка раздела от содержимого (12). */
    val SectionTop = 12.dp

    /** Толщина разделителя и акцентной полосы (4 — самый мелкий шаг сетки). */
    val Hairline = 4.dp

    /** Ширина окна, с которой нижняя навигация заменяется боковым рельсом (600). */
    val RailBreakpoint = 600.dp

    /** Поля пустых состояний и широких блоков (24). */
    val ScreenWide = 24.dp

    /** Скругления Material 3: 4 / 8 / 12 / 16 / 24 dp — их берёт `Shape.kt`. */
    val CornerExtraSmall = 4.dp
    val CornerSmall = 8.dp
    val CornerMedium = 12.dp
    val CornerLarge = 16.dp
    val CornerExtraLarge = 24.dp

    /** Нижний отступ прокручиваемого содержимого (32). */
    val PageBottom = 32.dp

    /** Толщина штриха индикаторов (2). */
    val Stroke = 2.dp

    /** Мелкая иконка и индикатор в строке (16). */
    val IconSmall = 16.dp

    /** Крупная иконка пустого состояния и ошибки (48). */
    val IconLarge = 48.dp

    /** Превью статьи в списке: мелкая (56) и крупная (96) карточки; [Thumbnail] — обычная (72). */
    val ThumbnailSmall = 56.dp
    val ThumbnailLarge = 96.dp

    /** Картинка карточки во всю ширину: высота по размеру карточки (120 / 168 / 224). */
    val CardImageSmall = 120.dp
    val CardImageMedium = 168.dp
    val CardImageLarge = 224.dp

    /** Журнальная сетка: поля экрана (12), зазор между колонками (12) и между рядами (18). */
    val GridEdge = 12.dp
    val GridGap = 12.dp
    val GridRowGap = 18.dp

    /** Главная hero-карточка журнала по размеру карточек (200 / 236 / 272). */
    val HeroHeightSmall = 200.dp
    val HeroHeightMedium = 236.dp
    val HeroHeightLarge = 272.dp

    /** Точка непрочитанного в журнальной сетке (5) и в плавающей капсуле (8). */
    val UnreadDotSmall = 5.dp
    val UnreadDotPill = 8.dp

    /** Плавающая нижняя капсула журнала: отступ снизу (14), тень (12), иконка (20) и поля. */
    val FloatingBarBottom = 14.dp
    val FloatingBarElevation = 12.dp
    val FloatingBarIcon = 20.dp
    val FloatingBarItemPadH = 14.dp
    val FloatingBarItemPadV = 10.dp
    val FloatingListBottom = 112.dp
    val FloatingSnackbarBottom = 76.dp
    val BadgePad = 6.dp
    val DrawerWidth = 300.dp

    /** Круглая плашка иконки в современном меню настроек (40) и поля шторки (20). */
    val IconBadge = 40.dp
    val SheetPad = 20.dp

    /**
     * Доля высоты экрана под страницу горизонтальной прокрутки читалки (0.72).
     * Высота экрана приходит из конфигурации в dp, поэтому литерал `.dp` живёт здесь.
     */
    fun screenFraction(screenHeightDp: Int, fraction: Float = 0.72f): Dp = (screenHeightDp * fraction).dp

    /** Поля читалки из настроек 5.3: значение настройки уже в dp (0…48). */
    fun readerMargin(dp: Int): Dp = dp.dp

    /** Скругление углов карточек в журнальном режиме из настроек (0…32 dp). */
    fun cardCorner(dp: Int): Dp = dp.coerceIn(0, 32).dp
}
