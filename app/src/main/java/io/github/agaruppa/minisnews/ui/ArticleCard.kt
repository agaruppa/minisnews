package io.github.agaruppa.minisnews.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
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

/** Заголовок карточки: непрочитанный — SemiBold + onSurface, прочитанный — Normal + onSurfaceVariant. */
@Composable
internal fun ArticleTitle(text: String, style: TextStyle, unread: Boolean, maxLines: Int) {
    Text(
        text = text,
        style = style,
        fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
        color = if (unread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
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

/**
 * Главная журнальная карточка (hero): во всю ширину с 16 dp скруглением, фото edge-to-edge,
 * мягкий нижний градиент, мета-строка капсом с точкой непрочитанного и крупный белый заголовок.
 * При отсутствии картинки — аккуратная тональная карточка с выдержкой.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HeroMagazineCard(
    title: String,
    sourceLabel: String,
    timeText: String,
    imageUrl: String?,
    summary: String?,
    unread: Boolean,
    starred: Boolean,
    height: Dp,
    maxTitleLines: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadiusDp: Int = 16,
) {
    val hasPhoto = !imageUrl.isNullOrBlank()
    val scheme = MaterialTheme.colorScheme
    val cardShape = RoundedCornerShape(Dimensions.cardCorner(cornerRadiusDp))
    Surface(
        shape = cardShape,
        color = if (unread) scheme.surfaceContainerHigh else scheme.surfaceContainerLow,
        border = if (!hasPhoto) BorderStroke(Dimensions.Divider, scheme.outlineVariant.copy(alpha = 0.35f)) else null,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(cardShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (hasPhoto) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to if (unread) Color.Transparent else Color.Black.copy(alpha = 0.28f),
                                0.32f to Color.Black.copy(alpha = if (unread) 0.18f else 0.44f),
                                0.68f to Color.Black.copy(alpha = if (unread) 0.72f else 0.80f),
                                1f to Color.Black.copy(alpha = 0.92f),
                            )
                        ),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to if (unread) scheme.surfaceContainerHigh else scheme.surfaceContainerLow,
                                1f to scheme.surfaceContainerLow,
                            )
                        ),
                )
            }

            if (starred) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(Dimensions.CardPadding),
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "В звёздах",
                        tint = scheme.primary,
                        modifier = Modifier
                            .padding(Dimensions.BadgePad)
                            .size(Dimensions.IconSmall),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(Dimensions.Screen),
            ) {
                val metaColor = when {
                    hasPhoto && unread -> Color.White.copy(alpha = 0.86f)
                    hasPhoto -> Color.White.copy(alpha = 0.56f)
                    else -> scheme.onSurfaceVariant
                }
                val dotColor = if (hasPhoto) Color.White else scheme.onSurface
                val titleColor = when {
                    hasPhoto && unread -> Color.White
                    hasPhoto -> Color.White.copy(alpha = 0.65f)
                    unread -> scheme.onSurface
                    else -> scheme.onSurfaceVariant
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "$sourceLabel  $timeText",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            letterSpacing = 0.45.sp,
                        ),
                        color = metaColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (unread) {
                        Spacer(Modifier.width(Dimensions.BadgePad))
                        Box(
                            modifier = Modifier
                                .size(Dimensions.UnreadDotSmall)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                    }
                }
                Spacer(Modifier.height(Dimensions.GapHalf))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 20.sp,
                        lineHeight = 25.sp,
                        fontWeight = if (unread) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = titleColor,
                    maxLines = maxTitleLines,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!hasPhoto && !summary.isNullOrBlank()) {
                    Spacer(Modifier.height(Dimensions.GapHalf))
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Плитка журнальной двухколоночной сетки: безрамная карточка прямо на тёмном фоне —
 * сверху скруглённое фото 16 dp (или аккуратный тональный текстовый блок), под ним
 * мелкий источник + время + точка непрочитанного и чёткий заголовок.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun GridMagazineTile(
    title: String,
    sourceLabel: String,
    timeText: String,
    imageUrl: String?,
    summary: String?,
    unread: Boolean,
    starred: Boolean,
    maxTitleLines: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadiusDp: Int = 16,
) {
    val scheme = MaterialTheme.colorScheme
    val hasPhoto = !imageUrl.isNullOrBlank()
    val tileShape = RoundedCornerShape(Dimensions.cardCorner(cornerRadiusDp))
    Column(
        modifier = modifier
            .clip(tileShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.02f)
                .clip(tileShape)
                .background(if (unread) scheme.surfaceContainerHigh else scheme.surfaceContainerLow)
                .alpha(if (unread) 1f else 0.68f),
        ) {
            if (hasPhoto) {
                AsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Surface(
                    shape = tileShape,
                    color = scheme.surfaceContainerHigh,
                    border = BorderStroke(Dimensions.Divider, scheme.outlineVariant.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(Dimensions.CardPadding),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = sourceLabel,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                letterSpacing = 0.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!summary.isNullOrBlank()) {
                            Text(
                                text = summary,
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 17.sp),
                                color = scheme.onSurfaceVariant,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Text(
                                text = sourceLabel.firstOrNull()?.toString() ?: "N",
                                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                                color = scheme.onSurfaceVariant.copy(alpha = 0.35f),
                            )
                        }
                    }
                }
            }

            if (starred) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(Dimensions.Gap),
                ) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "В звёздах",
                        tint = scheme.primary,
                        modifier = Modifier
                            .padding(Dimensions.GapHalf)
                            .size(Dimensions.IconSmall),
                    )
                }
            }
        }

        Spacer(Modifier.height(Dimensions.Gap))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$sourceLabel  $timeText",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    letterSpacing = 0.35.sp,
                ),
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (unread) {
                Spacer(Modifier.width(Dimensions.BadgePad))
                Box(
                    modifier = Modifier
                        .size(Dimensions.UnreadDotSmall)
                        .clip(CircleShape)
                        .background(scheme.onSurface),
                )
            }
        }

        Spacer(Modifier.height(Dimensions.GapHalf))

        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal,
            ),
            color = if (unread) scheme.onSurface else scheme.onSurfaceVariant,
            maxLines = maxTitleLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Плавающая нижняя капсула журнала: переключение фильтра (Звёзды / Непрочитанные / Все)
 * с раскрывающейся подписью активного пункта и кнопка подписок справа.
 */
@Composable
internal fun FloatingJournalPill(
    activeFilter: JournalFilter,
    onSelectFilter: (JournalFilter) -> Unit,
    onOpenSubscriptions: () -> Unit,
    modifier: Modifier = Modifier,
    onCollapse: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = scheme.surfaceContainerHighest,
        border = BorderStroke(Dimensions.Divider, scheme.outlineVariant.copy(alpha = 0.4f)),
        shadowElevation = Dimensions.FloatingBarElevation,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = Dimensions.Gap, vertical = Dimensions.GapHalf)
                .animateContentSize(),
            horizontalArrangement = Arrangement.spacedBy(Dimensions.GapHalf),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onCollapse != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onCollapse)
                        .heightIn(min = Dimensions.Touch)
                        .padding(horizontal = Dimensions.Gap, vertical = Dimensions.FloatingBarItemPadV),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Свернуть меню",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(Dimensions.FloatingBarIcon),
                    )
                }
            }
            PillFilterItem(
                selected = activeFilter == JournalFilter.STARRED,
                label = "ЗВЁЗДЫ",
                contentDescription = "Звёзды",
                onClick = { onSelectFilter(JournalFilter.STARRED) },
                icon = { tint ->
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(Dimensions.FloatingBarIcon),
                    )
                },
            )
            PillFilterItem(
                selected = activeFilter == JournalFilter.UNREAD,
                label = "НЕПРОЧИТАННЫЕ",
                contentDescription = "Непрочитанные",
                onClick = { onSelectFilter(JournalFilter.UNREAD) },
                icon = { tint ->
                    Box(
                        modifier = Modifier.size(Dimensions.FloatingBarIcon),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(Dimensions.UnreadDotPill)
                                .clip(CircleShape)
                                .background(tint),
                        )
                    }
                },
            )
            PillFilterItem(
                selected = activeFilter == JournalFilter.ALL,
                label = "ВСЕ",
                contentDescription = "Все статьи",
                onClick = { onSelectFilter(JournalFilter.ALL) },
                icon = { tint ->
                    Icon(
                        imageVector = AllArticlesIconVector,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(Dimensions.FloatingBarIcon),
                    )
                },
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onOpenSubscriptions)
                    .heightIn(min = Dimensions.Touch)
                    .padding(horizontal = Dimensions.CardPadding, vertical = Dimensions.FloatingBarItemPadV),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = BookmarkIconVector,
                    contentDescription = "Подписки",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(Dimensions.FloatingBarIcon),
                )
            }
        }
    }
}

@Composable
private fun PillFilterItem(
    selected: Boolean,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    icon: @Composable (tint: Color) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val container = if (selected) scheme.onSurface.copy(alpha = 0.14f) else Color.Transparent
    val tint = if (selected) scheme.onSurface else scheme.onSurface.copy(alpha = 0.85f)
    Surface(
        shape = CircleShape,
        color = container,
        modifier = Modifier
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Tab, onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = Dimensions.Touch)
                .padding(
                    horizontal = if (selected) Dimensions.FloatingBarItemPadH else Dimensions.CardPadding,
                    vertical = Dimensions.FloatingBarItemPadV,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            icon(tint)
            if (selected) {
                Spacer(Modifier.width(Dimensions.Gap))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.7.sp,
                    ),
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Свёрнутая кнопка у левого края в полноэкранном режиме: 1 тап раскрывает оба меню. */
@Composable
internal fun CollapsedEdgeButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = scheme.surfaceContainerHighest.copy(alpha = 0.88f),
        border = BorderStroke(Dimensions.Divider, scheme.outlineVariant.copy(alpha = 0.4f)),
        shadowElevation = Dimensions.FloatingBarElevation,
        modifier = modifier
            .size(Dimensions.Touch)
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            icon()
        }
    }
}

/** Иконка закладки (подписки) для плавающей капсулы — без зависимости от material-icons-extended. */
internal val BookmarkIconVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "Bookmark",
        defaultWidth = Dimensions.BottomBarIcon,
        defaultHeight = Dimensions.BottomBarIcon,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(17f, 3f)
            horizontalLineTo(7f)
            curveTo(5.9f, 3f, 5f, 3.9f, 5f, 5f)
            verticalLineTo(21f)
            lineTo(12f, 18f)
            lineTo(19f, 21f)
            verticalLineTo(5f)
            curveTo(19f, 3.9f, 18.1f, 3f, 17f, 3f)
            close()
        }
    }.build()
}

/** Иконка «Все статьи» (три ступенчатые строки) для плавающей капсулы. */
internal val AllArticlesIconVector: ImageVector by lazy {
    ImageVector.Builder(
        name = "AllArticles",
        defaultWidth = Dimensions.BottomBarIcon,
        defaultHeight = Dimensions.BottomBarIcon,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(4f, 6f)
            horizontalLineTo(20f)
            verticalLineTo(8f)
            horizontalLineTo(4f)
            close()
            moveTo(4f, 11f)
            horizontalLineTo(16f)
            verticalLineTo(13f)
            horizontalLineTo(4f)
            close()
            moveTo(4f, 16f)
            horizontalLineTo(12f)
            verticalLineTo(18f)
            horizontalLineTo(4f)
            close()
        }
    }.build()
}
