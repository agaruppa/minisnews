package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import io.github.agaruppa.minisnews.data.db.ArticleCard
import java.time.Instant
import java.time.ZoneId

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
 * Непрочитанная — плотнее по цвету и с точкой; тап — читалка, долгий тап — прочитано/непрочитано.
 *
 * Вид задаётся настройками 5.2: [layout] (журнал / карточки / компактный), [cardSize]
 * (мелкие / обычные / крупные), [shortenTitles] (короткие заголовки), [showImage].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ArticleRow(
    card: ArticleCard,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleStar: () -> Unit,
    showDay: Boolean = false,
    /** Показывать переведённый заголовок вместо оригинала (этап 4, 5.6). */
    showTranslated: Boolean = false,
    layout: String = ListLayouts.JOURNAL,
    cardSize: String = CardSizes.MEDIUM,
    shortenTitles: Boolean = false,
    showImage: Boolean = true,
) {
    val title = (if (showTranslated) card.translatedTitle?.takeIf { it.isNotBlank() } else null)
        ?: card.title?.takeIf { it.isNotBlank() }
        ?: "(без заголовка)"
    val titleLines = when {
        layout == ListLayouts.COMPACT -> 1
        shortenTitles -> 2
        else -> 3
    }
    val imageDp = when (cardSize) {
        CardSizes.SMALL -> 56
        CardSizes.LARGE -> 96
        else -> 72
    }
    val padV = when {
        layout == ListLayouts.COMPACT -> 6
        cardSize == CardSizes.LARGE -> 12
        else -> 10
    }
    val hasImage = showImage && !card.imageUrl.isNullOrBlank()

    Surface(
        color = if (card.isRead) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onToggleRead)
                .padding(start = 12.dp, end = 4.dp, top = padV.dp, bottom = padV.dp),
        ) {
            if (layout == ListLayouts.CARDS && hasImage) {
                AsyncImage(
                    model = card.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(
                            when (cardSize) {
                                CardSizes.SMALL -> 120.dp
                                CardSizes.LARGE -> 220.dp
                                else -> 170.dp
                            }
                        )
                        .clip(RoundedCornerShape(8.dp)),
                )
                Spacer(Modifier.height(8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = if (layout == ListLayouts.CARDS) MaterialTheme.typography.titleMedium
                        else MaterialTheme.typography.titleSmall,
                        fontWeight = if (card.isRead) FontWeight.Normal else FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = titleLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!card.isRead) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.size(8.dp),
                            ) {}
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(
                            text = (card.feedTitle?.takeIf { it.isNotBlank() } ?: card.feedUrl) +
                                " · " + timeLabel(card.publishedAt),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (layout != ListLayouts.COMPACT && !card.summary.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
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
                    Spacer(Modifier.width(8.dp))
                    AsyncImage(
                        model = card.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(imageDp.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                }
                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = if (card.isStarred) "Убрать звезду" else "В звезду",
                        tint = if (card.isStarred) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
