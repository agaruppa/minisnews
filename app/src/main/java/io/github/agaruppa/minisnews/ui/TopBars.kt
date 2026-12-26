package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import io.github.agaruppa.minisnews.ui.theme.Dimensions

/**
 * Общие шапки экранов: одна геометрия и одна типографика на всё приложение.
 *
 * - [MinisMediumTopAppBar] — корень вкладки (Журнал / Поиск / Подписки / Настройки):
 *   крупный заголовок, который сворачивается в обычный по мере прокрутки;
 * - [MinisTopAppBar] — вложенный экран (читалка, раздел настроек): обычная шапка
 *   со стрелкой «Назад».
 *
 * Прокрутку сворачивания включает сам экран: `Scaffold(modifier = Modifier.nestedScroll(
 * scrollBehavior.nestedScrollConnection))`, поведение создаётся
 * [rememberMinisTopBarScrollBehavior].
 */

/** Поведение сворачивания крупной шапки корня вкладки. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberMinisTopBarScrollBehavior(): TopAppBarScrollBehavior =
    TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

/** Заголовок шапки: текст и, если есть, счётчик непрочитанных [Badge]. */
@Composable
private fun BarTitle(title: String, badgeCount: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (badgeCount > 0) {
            Badge(modifier = Modifier.padding(start = Dimensions.Gap)) {
                Text(if (badgeCount > 99) "99+" else badgeCount.toString())
            }
        }
    }
}

/** Крупная шапка корня вкладки. [badgeCount] — непрочитанные (0 — бейджа нет). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinisMediumTopAppBar(
    title: String,
    badgeCount: Int = 0,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    MediumTopAppBar(
        title = { BarTitle(title, badgeCount) },
        actions = actions,
        scrollBehavior = scrollBehavior,
    )
}

/** Обычная шапка вложенного экрана: стрелка «Назад» слева, если передан [onBack]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinisTopAppBar(
    title: @Composable () -> Unit,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = title,
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                }
            }
        },
        actions = actions,
    )
}

/** То же со строковым заголовком. */
@Composable
fun MinisTopAppBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) = MinisTopAppBar(
    title = { Text(text = title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    onBack = onBack,
    actions = actions,
)
