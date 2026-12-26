package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
 *   шапка фиксированной высоты [Dimensions.TopBarHeight] (60 dp), заголовок и действия.
 *   Она не сворачивается и не растёт при прокрутке — крупных «медиум»-шапок в приложении
 *   больше нет, поэтому и `nestedScroll` экранам не нужен;
 * - [MinisTopAppBar] — вложенный экран (читалка, раздел настроек) и шапка поиска:
 *   обычная шапка со стрелкой «Назад».
 */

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

/**
 * Компактная шапка корня вкладки: фиксированная высота 56 dp, заголовок по центру слева,
 * действия справа. [badgeCount] — непрочитанные в журнале (0 — бейджа нет).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MinisRootTopAppBar(
    title: String,
    badgeCount: Int = 0,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { BarTitle(title, badgeCount) },
        actions = actions,
        modifier = Modifier.height(Dimensions.TopBarHeight),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surface,
        ),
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
        modifier = Modifier.height(Dimensions.TopBarHeight),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surface,
        ),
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
