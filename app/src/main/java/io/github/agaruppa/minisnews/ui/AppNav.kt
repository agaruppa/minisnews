package io.github.agaruppa.minisnews.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.settings.SettingSection
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.flow.collectLatest

/**
 * Экраны приложения. Навигация — свой стек на sealed-классе (без Navigation-библиотеки):
 * один Activity, системная кнопка «Назад» снимает верхний экран.
 *
 * Корни вкладок ([topLevel]) показываются с нижней навигацией (на широком экране — с
 * боковым рельсом); вложенные экраны занимают весь экран и уходят по «Назад».
 */
sealed interface Screen {
    /** Вкладка, корнем которой является экран; null — вложенный экран. */
    val tab: MinisTab? get() = null

    /** Признак корня вкладки: такие экраны живут с навигацией, а не поверх неё. */
    val topLevel: Boolean get() = tab != null

    data object Journal : Screen {
        override val tab: MinisTab get() = MinisTab.JOURNAL
    }

    data class Reader(val articleId: Long) : Screen

    data object Search : Screen {
        override val tab: MinisTab get() = MinisTab.SEARCH
    }

    data object Subscriptions : Screen {
        override val tab: MinisTab get() = MinisTab.SUBSCRIPTIONS
    }

    data object Settings : Screen {
        override val tab: MinisTab get() = MinisTab.SETTINGS
    }

    /** Второй уровень настроек: один раздел реестра (`Setting.section`). */
    data class SettingsSectionScreen(val section: SettingSection) : Screen
}

/** Длительности переходов (5.4: при «Уменьшить анимацию» переходы отключены). */
private const val SLIDE_MS = 220
private const val TAB_FADE_MS = 150

@Composable
fun AppNav(app: App) {
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Journal)) }
    val current = stack.last()
    val journalState = remember {
        JournalState(
            repo = app.feedRepository,
            settings = app.settings,
            refreshManager = app.refreshManager,
            translationEngine = app.translationEngine,
            scope = app.appScope,
        )
    }
    // Позиция прокрутки журнала живёт здесь, а не в JournalScreen: переключение вкладок
    // и возврат из статьи не должны сбрасывать список в начало.
    val journalListState: LazyListState = rememberLazyListState()
    val settings by app.settings.settings.collectAsStateWithLifecycle(initialValue = AppSettings())

    // Общий снэкбар поверх любого экрана: сообщения о импорте OPML из внешнего приложения
    // (файл из файлового менеджера, «Поделиться») приходят, когда экран подписок закрыт.
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        app.uiMessages.collectLatest { text ->
            if (text != null) {
                snackbar.showSnackbar(text)
                app.uiMessages.value = null
            }
        }
    }

    val push: (Screen) -> Unit = { stack = stack + it }
    val pop: () -> Unit = { if (stack.size > 1) stack = stack.dropLast(1) }

    // «Назад»: с любого вложенного экрана (Читалка / Поиск / Подписки / Настройки) — на шаг назад;
    // с корня журнала — выход из приложения.
    BackHandler(enabled = stack.size > 1 || current != Screen.Journal) {
        stack = if (stack.size > 1) stack.dropLast(1) else listOf(Screen.Journal)
    }

    // Единственный SnackbarHost приложения живёт в этом Scaffold; на главном экране журнала
    // приподнят над плавающей нижней капсулой, чтобы не перекрывать её.
    CompositionLocalProvider(LocalSnackbarHostState provides snackbar) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbar,
                    modifier = Modifier
                        .navigationBarsPadding()
                        .padding(
                            bottom = if (current == Screen.Journal) Dimensions.FloatingSnackbarBottom
                            else Dimensions.Gap,
                        ),
                )
            },
        ) { padding ->
            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                AnimatedContent(
                    targetState = current,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        when {
                            settings.reduceMotion ->
                                EnterTransition.None togetherWith ExitTransition.None

                            targetState == Screen.Journal ->
                                (slideInHorizontally(tween(SLIDE_MS)) { -it / 4 } +
                                    fadeIn(tween(SLIDE_MS))) togetherWith
                                    (slideOutHorizontally(tween(SLIDE_MS)) { it / 4 } +
                                        fadeOut(tween(SLIDE_MS)))

                            else ->
                                (slideInHorizontally(tween(SLIDE_MS)) { it / 4 } +
                                    fadeIn(tween(SLIDE_MS))) togetherWith
                                    (slideOutHorizontally(tween(SLIDE_MS)) { -it / 4 } +
                                        fadeOut(tween(SLIDE_MS)))
                        }
                    },
                    label = "minis-screen",
                ) { screen ->
                    when (screen) {
                        Screen.Journal -> JournalScreen(
                            app = app,
                            state = journalState,
                            listState = journalListState,
                            onOpenArticle = { push(Screen.Reader(it)) },
                            onOpenSearch = { push(Screen.Search) },
                            onOpenSubscriptions = { push(Screen.Subscriptions) },
                            onOpenSettings = { push(Screen.Settings) },
                        )

                        is Screen.Reader -> ReaderScreen(
                            app = app,
                            articleId = screen.articleId,
                            onBack = pop,
                            onOpenArticle = { id -> stack = stack.dropLast(1) + Screen.Reader(id) },
                        )

                        Screen.Search -> SearchScreen(
                            app = app,
                            onOpenArticle = { push(Screen.Reader(it)) },
                            onBack = pop,
                        )

                        Screen.Subscriptions -> SubscriptionsScreen(
                            app = app,
                            onBack = pop,
                        )

                        Screen.Settings -> SettingsScreen(
                            app = app,
                            onOpenSection = { push(Screen.SettingsSectionScreen(it)) },
                            onBack = pop,
                        )

                        is Screen.SettingsSectionScreen -> SettingsSectionScreen(
                            app = app,
                            section = screen.section,
                            onBack = pop,
                        )
                    }
                }
            }
        }
    }
}
