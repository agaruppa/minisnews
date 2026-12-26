package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import io.github.agaruppa.minisnews.ui.theme.Dimensions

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

/**
 * Нижняя навигация на четыре вкладки (телефон, ширина < 600dp).
 *
 * Своя компактная полоса вместо M3 `NavigationBar` (та занимала 80 dp и рисовала крупные
 * pill-индикаторы, отъедая экран): высота [Dimensions.BottomBarHeight] (56 dp) без учёта
 * системного инсета, фон `surfaceContainerLow`, тонкий разделитель сверху, четыре равных
 * пункта — иконка 24 dp и подпись `labelSmall`. Выбранный пункт — цвет `primary` и короткое
 * подчёркивание под иконкой, остальные — `onSurfaceVariant`. Системный инсет снизу
 * добавляется один раз через `navigationBarsPadding`.
 */
@Composable
fun MinisNavigationBar(current: MinisTab?, onSelect: (MinisTab) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = Dimensions.Divider,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(Dimensions.BottomBarHeight)
                    .selectableGroup(),
            ) {
                for (tab in MinisTab.entries) {
                    BarTab(
                        tab = tab,
                        selected = tab == current,
                        onClick = { onSelect(tab) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** Один пункт нижней полосы: зона нажатия — вся четверть полосы (≥ 48 dp по обеим осям). */
@Composable
private fun BarTab(
    tab: MinisTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    val labelColor = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .fillMaxHeight()
            .heightIn(min = Dimensions.Touch)
            .padding(vertical = Dimensions.GapHalf)
            .selectable(selected = selected, onClick = onClick, role = Role.Tab),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .background(
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    shape = CircleShape,
                )
                .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = tab.icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(Dimensions.BottomBarIcon),
            )
        }
        Spacer(Modifier.height(Dimensions.GapTiny))
        Text(
            text = tab.label,
            style = MaterialTheme.typography.labelSmall,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
