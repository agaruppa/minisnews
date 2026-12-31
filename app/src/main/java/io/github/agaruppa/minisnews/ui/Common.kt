package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import io.github.agaruppa.minisnews.data.db.ArticleCard
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** Дата журнала (20261225) → «Сегодня», «Вчера» или «25 декабря 2026». */
fun dayLabel(day: Int, today: Int = todayLocalDay()): String {
    if (day == today) return "Сегодня"
    if (isYesterday(day, today)) return "Вчера"
    val y = day / 10000
    val m = (day / 100) % 100
    val d = day % 100
    val month = MONTHS.getOrNull(m - 1) ?: ""
    return "$d $month $y"
}

private fun isYesterday(day: Int, today: Int): Boolean {
    // 1-е число месяца: «вчера» — последний день прошлого месяца
    val (y, m, d) = Triple(today / 10000, (today / 100) % 100, today % 100)
    if (d != 1) return false
    val prevMonth = if (m == 1) 12 else m - 1
    val prevYear = if (m == 1) y - 1 else y
    val prevDay = when (prevMonth) {
        1, 3, 5, 7, 8, 10, 12 -> 31
        4, 6, 9, 11 -> 30
        else -> if ((prevYear % 4 == 0 && prevYear % 100 != 0) || prevYear % 400 == 0) 29 else 28
    }
    return day == prevYear * 10000 + prevMonth * 100 + prevDay
}

fun todayLocalDay(): Int {
    val d = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
    return d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
}

/** Время статьи: «14:32» для сегодняшних, «25.12 14:32» для остальных. */
fun timeLabel(epochMs: Long, today: Int = todayLocalDay()): String {
    val dt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    val hh = dt.hour.toString().padStart(2, '0')
    val mm = dt.minute.toString().padStart(2, '0')
    val day = dt.year * 10000 + dt.monthValue * 100 + dt.dayOfMonth
    return if (day == today) "$hh:$mm" else "${dt.dayOfMonth.toString().padStart(2, '0')}.${dt.monthValue.toString().padStart(2, '0')} $hh:$mm"
}

/** Полная дата для читалки: «25 декабря 2026, 14:32». */
fun fullDateLabel(epochMs: Long): String {
    val dt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    val month = MONTHS.getOrNull(dt.monthValue - 1) ?: ""
    val hh = dt.hour.toString().padStart(2, '0')
    val mm = dt.minute.toString().padStart(2, '0')
    return "${dt.dayOfMonth} $month ${dt.year}, $hh:$mm"
}

private val MONTHS = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)

/** Макет списка статей (5.2): журнал, карточки, компактный. */
object ListLayouts {
    const val JOURNAL = "journal"
    const val CARDS = "cards"
    const val COMPACT = "compact"
}

/** Размер карточек (5.2). */
object CardSizes {
    const val SMALL = "small"
    const val MEDIUM = "medium"
    const val LARGE = "large"
}

/**
 * Карточка статьи в журнале и поиске: заголовок, канал, время, картинка.
 * Непрочитанная — карточка `surfaceContainerHigh`, заголовок SemiBold и точка 8 dp `primary`;
 * прочитанная — `surfaceContainerLow` и Normal. Тап — читалка, долгий тап — прочитано/непрочитано.
 *
 * Вид задаётся настройками 5.2: [layout] (журнал / карточки / компактный), [cardSize]
 * (мелкие / обычные / крупные), [shortenTitles] (короткие заголовки), [showImage].
 * Геометрия и цвета — из `ui.theme` ([Dimensions], `MaterialTheme.shapes`), детали карточки —
 * в `ArticleCard.kt`.
 */
@Composable
fun ArticleRow(
    card: ArticleCard,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleStar: () -> Unit,
    /** Показывать переведённый заголовок вместо оригинала (этап 4, 5.6). */
    showTranslated: Boolean = false,
    layout: String = ListLayouts.JOURNAL,
    cardSize: String = CardSizes.MEDIUM,
    shortenTitles: Boolean = false,
    showImage: Boolean = true,
) {
    val unread = !card.isRead
    val title = (if (showTranslated) card.translatedTitle?.takeIf { it.isNotBlank() } else null)
        ?: card.title?.takeIf { it.isNotBlank() }
        ?: "(без заголовка)"
    val titleLines = when {
        layout == ListLayouts.COMPACT -> 1
        shortenTitles -> 2
        else -> 3
    }
    // Превью: 56 / 72 / 96 dp по размеру карточки.
    val thumbnail = when (cardSize) {
        CardSizes.SMALL -> Dimensions.ThumbnailSmall
        CardSizes.LARGE -> Dimensions.ThumbnailLarge
        else -> Dimensions.Thumbnail
    }
    // Картинка во всю ширину (раскладка «Карточки»): высота 120 / 168 / 224 dp.
    val wideImage = when (cardSize) {
        CardSizes.SMALL -> Dimensions.CardImageSmall
        CardSizes.LARGE -> Dimensions.CardImageLarge
        else -> Dimensions.CardImageMedium
    }
    // Вертикальные поля внутри карточки: компактная — 4 dp, крупная — 12 dp, обычная — 8 dp.
    val padV = when {
        layout == ListLayouts.COMPACT -> Dimensions.GapHalf
        cardSize == CardSizes.LARGE -> Dimensions.CardPadding
        else -> Dimensions.Gap
    }
    // Компактная раскладка — самая плотная, поэтому заголовок на ступень меньше.
    val titleStyle = if (layout == ListLayouts.COMPACT) MaterialTheme.typography.titleSmall
    else MaterialTheme.typography.titleMedium
    val hasImage = showImage && !card.imageUrl.isNullOrBlank()

    ArticleCardSurface(
        unread = unread,
        onClick = onClick,
        onLongClick = onToggleRead,
        // Горизонтальные поля карточки — 12 dp, вертикальные — по раскладке и размеру.
        contentPadding = PaddingValues(
            start = Dimensions.CardPadding,
            end = Dimensions.CardPadding,
            top = padV,
            bottom = padV,
        ),
    ) {
        if (layout == ListLayouts.CARDS && hasImage) {
            ArticleThumbnailWide(model = card.imageUrl, height = wideImage)
            Spacer(Modifier.height(Dimensions.Gap))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                ArticleTitle(text = title, style = titleStyle, unread = unread, maxLines = titleLines)
                Spacer(Modifier.height(Dimensions.GapHalf))
                ArticleMetaLine(
                    text = (card.feedTitle?.takeIf { it.isNotBlank() } ?: card.feedUrl) +
                        " · " + timeLabel(card.publishedAt),
                    unread = unread,
                )
                if (layout != ListLayouts.COMPACT && !card.summary.isNullOrBlank()) {
                    Spacer(Modifier.height(Dimensions.GapHalf))
                    Text(
                        text = card.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (shortenTitles) 1 else if (layout == ListLayouts.CARDS) 3 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (layout != ListLayouts.CARDS && hasImage) {
                Spacer(Modifier.width(Dimensions.Gap))
                ArticleThumbnailSquare(model = card.imageUrl, size = thumbnail)
            }
            ArticleStarButton(starred = card.isStarred, onClick = onToggleStar)
        }
    }
}

/** Короткая подпись источника капсом для журнальной сетки: домен (без www.) или название канала. */
fun sourceHostLabel(feedTitle: String?, feedUrl: String, articleUrl: String? = null): String {
    val isTrackedVirtual = feedUrl.startsWith("minis-topic://")
    val host = if (isTrackedVirtual) {
        articleUrl?.let(::extractHost)
    } else {
        extractHost(feedUrl) ?: articleUrl?.let(::extractHost)
    }
    val raw = host ?: feedTitle?.takeIf { it.isNotBlank() } ?: feedUrl
    return raw.uppercase(Locale.ROOT)
}

private fun extractHost(raw: String): String? = runCatching {
    val h = URI(raw.trim()).host?.takeIf { it.isNotBlank() } ?: return null
    h.removePrefix("www.").removePrefix("m.")
}.getOrNull()

private fun displayTitle(card: ArticleCard, showTranslated: Boolean): String =
    (if (showTranslated) card.translatedTitle?.takeIf { it.isNotBlank() } else null)
        ?: card.title?.takeIf { it.isNotBlank() }
        ?: "(без заголовка)"

/** Главная hero-карточка журнальной сетки с контекстным меню по долгому нажатию. */
@Composable
fun ArticleHero(
    card: ArticleCard,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleStar: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onShare: () -> Unit,
    onTrackTopic: (() -> Unit)? = null,
    showTranslated: Boolean = false,
    cardSize: String = CardSizes.MEDIUM,
    cornerRadiusDp: Int = 16,
    shortenTitles: Boolean = false,
    showImage: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val height = when (cardSize) {
        CardSizes.SMALL -> Dimensions.HeroHeightSmall
        CardSizes.LARGE -> Dimensions.HeroHeightLarge
        else -> Dimensions.HeroHeightMedium
    }
    Box(modifier = modifier) {
        HeroMagazineCard(
            title = displayTitle(card, showTranslated),
            sourceLabel = sourceHostLabel(card.feedTitle, card.feedUrl, card.url),
            timeText = timeLabel(card.publishedAt),
            imageUrl = if (showImage) card.imageUrl else null,
            summary = card.summary,
            unread = !card.isRead,
            starred = card.isStarred,
            height = height,
            maxTitleLines = if (shortenTitles) 2 else 3,
            onClick = onClick,
            onLongClick = { menu = true },
            cornerRadiusDp = cornerRadiusDp,
        )
        ArticleQuickMenu(
            expanded = menu,
            card = card,
            onDismiss = { menu = false },
            onToggleRead = onToggleRead,
            onToggleStar = onToggleStar,
            onOpenInBrowser = onOpenInBrowser,
            onShare = onShare,
            onTrackTopic = onTrackTopic,
        )
    }
}

/** Плитка двухколоночной журнальной сетки с контекстным меню по долгому нажатию. */
@Composable
fun ArticleGridTile(
    card: ArticleCard,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleStar: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onShare: () -> Unit,
    onTrackTopic: (() -> Unit)? = null,
    showTranslated: Boolean = false,
    cornerRadiusDp: Int = 16,
    shortenTitles: Boolean = false,
    showImage: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        GridMagazineTile(
            title = displayTitle(card, showTranslated),
            sourceLabel = sourceHostLabel(card.feedTitle, card.feedUrl, card.url),
            timeText = timeLabel(card.publishedAt),
            imageUrl = if (showImage) card.imageUrl else null,
            summary = card.summary,
            unread = !card.isRead,
            starred = card.isStarred,
            maxTitleLines = if (shortenTitles) 2 else 4,
            onClick = onClick,
            onLongClick = { menu = true },
            cornerRadiusDp = cornerRadiusDp,
        )
        ArticleQuickMenu(
            expanded = menu,
            card = card,
            onDismiss = { menu = false },
            onToggleRead = onToggleRead,
            onToggleStar = onToggleStar,
            onOpenInBrowser = onOpenInBrowser,
            onShare = onShare,
            onTrackTopic = onTrackTopic,
        )
    }
}

@Composable
private fun ArticleQuickMenu(
    expanded: Boolean,
    card: ArticleCard,
    onDismiss: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleStar: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onShare: () -> Unit,
    onTrackTopic: (() -> Unit)? = null,
) {
    if (!expanded) return
    val actions = buildList {
        add(
            SheetAction(
                title = if (card.isRead) "Отметить непрочитанной" else "Отметить прочитанной",
                icon = Icons.Default.CheckCircle,
                onClick = onToggleRead,
            )
        )
        add(
            SheetAction(
                title = if (card.isStarred) "Убрать звезду" else "Добавить звезду",
                icon = Icons.Default.Star,
                onClick = onToggleStar,
            )
        )
        if (onTrackTopic != null && !card.feedUrl.startsWith("minis-topic://")) {
            add(
                SheetAction(
                    title = "Отслеживать сюжет",
                    subtitle = "Ежедневный поиск обновлений и хроника фактов",
                    icon = Icons.Default.Notifications,
                    onClick = onTrackTopic,
                )
            )
        }
        if (!card.url.isNullOrBlank()) {
            add(
                SheetAction(
                    title = "Открыть в браузере",
                    icon = Icons.AutoMirrored.Filled.ArrowForward,
                    onClick = onOpenInBrowser,
                )
            )
        }
        add(
            SheetAction(
                title = "Поделиться",
                icon = Icons.Default.Share,
                onClick = onShare,
            )
        )
    }
    MinisActionSheet(
        title = card.title?.takeIf { it.isNotBlank() } ?: "Статья",
        subtitle = sourceHostLabel(card.feedTitle, card.feedUrl, card.url) + " · " + timeLabel(card.publishedAt),
        actions = actions,
        onDismiss = onDismiss,
    )
}
