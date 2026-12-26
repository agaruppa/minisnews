package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import io.github.agaruppa.minisnews.ui.theme.Dimensions

/**
 * Кирпичики карточки статьи (этап 2): контейнер-карточка, превью, точка непрочитанного,
 * звезда и строка метаданных. Сама [ArticleRow] живёт в `Common.kt` (её трогать нельзя —
 * она в замороженном списке `PackageRulesTest` для `ui → data.db`), поэтому здесь только
 * презентационные части без типов базы: так файл не тянет `data.db` и границы пакетов целы.
 *
 * Вид по M3: карточка — `shapes.medium` (12 dp), непрочитанная — `surfaceContainerHigh`,
 * прочитанная — `surfaceContainerLow`, превью — `shapes.small` (8 dp).
 */

/**
 * Карточка-контейнер строки статьи: скругление `shapes.medium`, цвет по «прочитано /
 * не прочитано» и зазор 8 dp между карточками (по 4 dp сверху и снизу — [Dimensions.GapHalf]).
 * Тап — открыть, долгий тап — прочитано/непрочитано.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ArticleCardSurface(
    unread: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(Dimensions.CardPadding),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (unread) MaterialTheme.colorScheme.surfaceContainerHigh
        else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Dimensions.Screen, vertical = Dimensions.GapHalf),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(contentPadding),
            content = content,
        )
    }
}

/** Квадратное превью статьи (72 dp в обычной карточке, 56/96 — в мелкой/крупной). */
@Composable
internal fun ArticleThumbnailSquare(model: String, size: Dp, modifier: Modifier = Modifier) {
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(MaterialTheme.shapes.small),
    )
}

/** Превью во всю ширину карточки (раскладка «Карточки»): высота по размеру карточки. */
@Composable
internal fun ArticleThumbnailWide(model: String, height: Dp, modifier: Modifier = Modifier) {
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(MaterialTheme.shapes.medium),
    )
}

/** Точка непрочитанного: 8 dp, цвет `primary`, круглая за счёт `shapes.small`. */
@Composable
internal fun ArticleUnreadDot() {
    Surface(
        color = MaterialTheme.colorScheme.primary,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.size(Dimensions.Gap),
    ) {}
}

/** Заголовок карточки: непрочитанный — SemiBold, прочитанный — Normal. */
@Composable
internal fun ArticleTitle(text: String, style: TextStyle, unread: Boolean, maxLines: Int) {
    Text(
        text = text,
        style = style,
        fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Строка метаданных «канал · время» с точкой непрочитанного слева. */
@Composable
internal fun ArticleMetaLine(text: String, unread: Boolean, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (unread) {
            ArticleUnreadDot()
            Spacer(Modifier.width(Dimensions.GapHalf))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Звезда: в избранном — `primary`, не в избранном — приглушённый `outline`. */
@Composable
internal fun ArticleStarButton(starred: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(Dimensions.Touch)) {
        Icon(
            imageVector = Icons.Default.Star,
            contentDescription = if (starred) "Убрать звезду" else "В звезду",
            tint = if (starred) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline,
        )
    }
}
