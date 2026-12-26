package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import io.github.agaruppa.minisnews.ui.theme.Dimensions

/**
 * Общие шапки экранов: одна геометрия и одна типографика на всё приложение.
 *
 * - [MinisRootTopAppBar] — корень вкладки (Журнал / Подписки / Настройки): компактная
 *   шапка контентной высотой [Dimensions.TopBarHeight] (60 dp), заголовок и действия.
 *   Она не сворачивается и не растёт при прокрутке — крупных «медиум»-шапок в приложении
 *   больше нет, поэтому и `nestedScroll` экранам не нужен;
 * - [MinisTopAppBar] — вложенный экран (читалка, раздел настроек) и шапка поиска:
 *   обычная шапка со стрелкой «Назад».
 *
 * Высота шапки — это высота её контента: статус-бар добавляется сверху отдельно
 * ([TopBarContainer]), поэтому 60 dp достаются заголовку, `IconButton` (48 dp) и полю
 * поиска `OutlinedTextField` (минимум 56 dp) целиком.
 */

/**
 * Контейнер шапки: сверху отступ системной полосы статуса, под ним — ровно
 * [Dimensions.TopBarHeight] контента.
 *
 * Раньше `Modifier.height(Dimensions.TopBarHeight)` вешался на сам `TopAppBar`, а он внутри
 * применяет `windowInsetsPadding(TopAppBarDefaults.windowInsets)`: 60 dp включали статус-бар,
 * и контенту оставалось ~26–36 dp — поле поиска (56 dp) обрезалось, `IconButton` (48 dp) не
 * влезал. Теперь инсет живёт снаружи, а `TopAppBar` получает `WindowInsets(0, 0, 0, 0)` —
 * инсет не съедается дважды. Фон контейнера — цвет шапки, чтобы полоса статус-бара
 * (приложение рисует edge-to-edge) была того же цвета.
 */
@Composable
private fun TopBarContainer(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout))
            .height(Dimensions.TopBarHeight),
    ) {
        content()
    }
}

/** Заголовок шапки: текст и, если есть, счётчик непрочитанных [Badge]. */
@Composable
private fun BarTitle(title: String, badgeCount: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(
                fontSize = MaterialTheme.typography.titleMedium.fontSize * 1.15f,
                lineHeight = MaterialTheme.typography.titleMedium.lineHeight * 1.15f,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (badgeCount > 0) {
            Badge(modifier = Modifier.padding(start = Dimensions.Gap)) {
                Text(if (badgeCount > 99) "99+" else badgeCount.toString())
            }
        }
    }
}

/** Сама шапка: фиксированная высота контейнера, нулевые инсеты, общие цвета. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MinisTopBar(
    title: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopBarContainer {
        TopAppBar(
            title = title,
            navigationIcon = navigationIcon,
            actions = actions,
            expandedHeight = Dimensions.TopBarHeight,
            windowInsets = WindowInsets(0, 0, 0, 0),
            modifier = Modifier.fillMaxWidth(),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background,
                scrolledContainerColor = MaterialTheme.colorScheme.background,
            ),
        )
    }
}

/**
 * Компактная шапка корня вкладки: контентная высота [Dimensions.TopBarHeight] (60 dp) под
 * статус-баром, заголовок по центру слева, действия справа. [badgeCount] — непрочитанные
 * в журнале (0 — бейджа нет).
 */
@Composable
fun MinisRootTopAppBar(
    title: String,
    badgeCount: Int = 0,
    actions: @Composable RowScope.() -> Unit = {},
) {
    MinisTopBar(title = { BarTitle(title, badgeCount) }, actions = actions)
}

/** Обычная шапка вложенного экрана: стрелка «Назад» слева, если передан [onBack]. */
@Composable
fun MinisTopAppBar(
    title: @Composable () -> Unit,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    MinisTopBar(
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
