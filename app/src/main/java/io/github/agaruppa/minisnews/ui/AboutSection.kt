package io.github.agaruppa.minisnews.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.ui.theme.Dimensions

/** Раздел «О приложении» в стиле Minis Launcher: версия, лицензия, «Что нового». */
@Composable
internal fun AboutSection(app: App) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimensions.SheetPad, vertical = Dimensions.CardPadding),
    ) {
        Text(
            text = "Minis News ${app.versionLabel}",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Dimensions.GapHalf))
        Text(
            text = "Собственный RSS-ридер: журнальная лента, читалка, офлайн-кэш, ИИ-перевод.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SectionTitle("Лицензия")
    AboutLines(
        lines = listOf(
            "GNU General Public License v3.0 (GPL-3.0)",
            "Код открыт: можно использовать, изучать, менять и распространять на тех же условиях. Гарантий нет — ПО предоставляется «как есть».",
        ),
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Что нового")
    AboutLines(lines = About.WHATS_NEW)
}

@Composable
private fun AboutLines(lines: List<String>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimensions.SheetPad, vertical = Dimensions.GapHalf),
    ) {
        for (line in lines) {
            Text(
                text = line,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = Dimensions.Gap),
            )
        }
    }
}

object About {
    val WHATS_NEW: List<String> = listOf(
        "Журнальная сетка в духе Flipboard: полноширинные hero-обложки, 2 колонки и парящая нижняя капсула фильтров.",
        "Настройки переведены на чистый стиль Minis Launcher и современные нижние шторки Material 3 вместо системных диалогов.",
        "Полноэкранный режим с поддержкой вырезов экрана и быстрым переключением из шторки.",
        "Удобный импорт OPML из файлового менеджера, меню «Поделиться» и буфера обмена.",
        "Раскрываемые категории в боковой шторке с быстрым управлением каналами по долгому нажатию.",
    )
}
