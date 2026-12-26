package io.github.agaruppa.minisnews.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow

/**
 * Вкладки приложения. Раньше Поиск, Подписки и Настройки были иконками в шапке журнала —
 * теперь это равноправные вкладки нижней навигации (на широком экране — бокового рельса).
 */
enum class MinisTab(val label: String, val icon: ImageVector) {
    JOURNAL("Журнал", Icons.Default.Home),
    SEARCH("Поиск", Icons.Default.Search),
    SUBSCRIPTIONS("Подписки", Icons.AutoMirrored.Filled.List),
    SETTINGS("Настройки", Icons.Default.Settings),
}

/** Экран-корень вкладки: на него встаёт стек при выборе вкладки. */
val MinisTab.screen: Screen
    get() = when (this) {
        MinisTab.JOURNAL -> Screen.Journal
        MinisTab.SEARCH -> Screen.Search
        MinisTab.SUBSCRIPTIONS -> Screen.Subscriptions
        MinisTab.SETTINGS -> Screen.Settings
    }

/** Нижняя навигация на четыре вкладки (телефон, ширина < 600dp). */
@Composable
fun MinisNavigationBar(current: MinisTab?, onSelect: (MinisTab) -> Unit) {
    NavigationBar {
        for (tab in MinisTab.entries) {
            NavigationBarItem(
                selected = tab == current,
                onClick = { onSelect(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

/** Боковой рельс тех же вкладок (планшет/широкое окно, ширина >= 600dp). */
@Composable
fun MinisNavigationRail(current: MinisTab?, onSelect: (MinisTab) -> Unit) {
    NavigationRail {
        for (tab in MinisTab.entries) {
            NavigationRailItem(
                selected = tab == current,
                onClick = { onSelect(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}
