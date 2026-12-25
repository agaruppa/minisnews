package io.github.agaruppa.minisnews.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.agaruppa.minisnews.App

/**
 * Экраны приложения. Навигация — свой стек на sealed-классе (без Navigation-библиотеки):
 * один Activity, системная кнопка «Назад» снимает верхний экран.
 */
sealed interface Screen {
    data object Journal : Screen
    data class Reader(val articleId: Long) : Screen
    data object Search : Screen
    data object Subscriptions : Screen
    data object Settings : Screen
}

@Composable
fun AppNav(app: App) {
    var stack by remember { mutableStateOf(listOf<Screen>(Screen.Journal)) }
    val journalState = remember {
        JournalState(
            repo = app.feedRepository,
            settings = app.settings,
            refreshManager = app.refreshManager,
            translationEngine = app.translationEngine,
            scope = app.appScope,
        )
    }

    val push: (Screen) -> Unit = { stack = stack + it }
    val pop: () -> Unit = { if (stack.size > 1) stack = stack.dropLast(1) }

    BackHandler(enabled = stack.size > 1) { pop() }

    when (val screen = stack.last()) {
        Screen.Journal -> JournalScreen(
            app = app,
            state = journalState,
            onOpenArticle = { push(Screen.Reader(it)) },
            onOpenSearch = { push(Screen.Search) },
            onOpenSubscriptions = { push(Screen.Subscriptions) },
            onOpenSettings = { push(Screen.Settings) },
        )

        is Screen.Reader -> ReaderScreen(
            app = app,
            articleId = screen.articleId,
            onBack = pop,
            // Свайп «предыдущая / следующая статья» (6a): соседняя статья заменяет текущую
            // в стеке — «Назад» возвращает в журнал, а не листает прочитанное.
            onOpenArticle = { id -> stack = stack.dropLast(1) + Screen.Reader(id) },
        )

        Screen.Search -> SearchScreen(
            app = app,
            onOpenArticle = { push(Screen.Reader(it)) },
            onBack = pop,
        )

        Screen.Subscriptions -> SubscriptionsScreen(app = app, onBack = pop)

        Screen.Settings -> SettingsScreen(app = app, onBack = pop)
    }
}
