package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import io.github.agaruppa.minisnews.ui.theme.Dimensions

/**
 * Общие состояния экранов (этап 2): «пусто», «ошибка», «загрузка» и полоса обновления.
 * Один вид на все экраны — Журнал, Поиск, Подписки, Читалка: иконка 48 dp `onSurfaceVariant`,
 * заголовок `titleMedium`, пояснение `bodyMedium`, действие — [FilledTonalButton].
 */

/**
 * Пустое состояние: иконка, заголовок, пояснение и до двух действий.
 * [actionLabel] рисуется тональной кнопкой (главное действие), [secondaryLabel] — текстом.
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(Dimensions.ScreenWide),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Dimensions.IconLarge),
        )
        Spacer(Modifier.height(Dimensions.Screen))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        if (!text.isNullOrBlank()) {
            Spacer(Modifier.height(Dimensions.Gap))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Dimensions.Screen))
            FilledTonalButton(onClick = onAction) { Text(actionLabel) }
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(Dimensions.GapHalf))
            TextButton(onClick = onSecondary) { Text(secondaryLabel) }
        }
    }
}

/**
 * Ошибка: иконка-предупреждение, что не получилось и кнопка «Повторить».
 * [onRetry] = null — повторить нечего, кнопки нет.
 */
@Composable
fun ErrorState(
    message: String,
    modifier: Modifier = Modifier,
    title: String = "Не удалось загрузить",
    retryLabel: String = "Повторить",
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(Dimensions.ScreenWide),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Default.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(Dimensions.IconLarge),
        )
        Spacer(Modifier.height(Dimensions.Screen))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Dimensions.Gap))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(Dimensions.Screen))
            FilledTonalButton(onClick = onRetry) { Text(retryLabel) }
        }
    }
}

/**
 * Загрузка: круговой индикатор и подпись. При «Уменьшить анимацию» (5.4) индикатор
 * не крутится — остаётся только текст.
 */
@Composable
fun LoadingState(
    modifier: Modifier = Modifier,
    text: String = "Загрузка…",
    reduceMotion: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(Dimensions.ScreenWide),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!reduceMotion) {
            CircularProgressIndicator(
                modifier = Modifier.size(Dimensions.Touch),
                strokeWidth = Dimensions.Stroke,
            )
        }
        Spacer(Modifier.height(Dimensions.Gap))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/**
 * Полоса обновления под шапкой: тонкий [LinearProgressIndicator] с долей готовности и
 * счётчик «Обновление: N из M». Ничего не рисует, когда обновление не идёт;
 * при «Уменьшить анимацию» остаётся только счётчик.
 */
@Composable
fun RefreshStrip(
    running: Boolean,
    done: Int,
    total: Int,
    modifier: Modifier = Modifier,
    newArticles: Int = 0,
    reduceMotion: Boolean = false,
) {
    if (!running) return
    Column(modifier = modifier.fillMaxWidth()) {
        if (!reduceMotion) {
            LinearProgressIndicator(
                progress = { if (total > 0) done.toFloat() / total else 0f },
                modifier = Modifier.fillMaxWidth().height(Dimensions.Hairline),
            )
        }
        // Статус обновления — liveRegion: счётчик объявляется TalkBack по мере продвижения.
        Text(
            text = "Обновление: $done из $total" +
                if (newArticles > 0) ", новых $newArticles" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}
