package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.App

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import io.github.agaruppa.minisnews.ui.theme.Dimensions

/**
 * Раздел «О приложении» (5.8, этап 6b): версия, лицензия, «Что нового».
 * Текст «Что нового» — константа рядом с кодом (не читаем CHANGELOG с диска).
 */
@Composable
internal fun AboutSection(app: App) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap)) {
        Text(
            text = "Minis News ${app.versionLabel}",
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Собственный RSS-ридер: лента, читалка, офлайн-кэш, ИИ-перевод.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Dimensions.GapHalf),
        )
    }

    AboutBlock(
        title = "Лицензия",
        lines = listOf(
            "GNU General Public License v3.0 (GPL-3.0)",
            "Код открыт: можно использовать, изучать, менять и распространять на тех же " +
                "условиях. Гарантий нет — ПО предоставляется «как есть».",
        ),
    )

    AboutBlock(title = "Что нового", lines = About.WHATS_NEW)
}

@Composable
private fun AboutBlock(title: String, lines: List<String>) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = Dimensions.Screen, vertical = Dimensions.Gap)) {
        Text(text = title, fontWeight = FontWeight.Bold)
        for (line in lines) {
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Dimensions.GapHalf),
            )
        }
    }
}

/** Тексты раздела «О приложении» — константы, без чтения файлов с диска. */
object About {

    /** Короткий список изменений текущей версии (6 пунктов, 0.1.1 — редизайн интерфейса). */
    val WHATS_NEW: List<String> = listOf(
        "Новый облик: полная схема Material 3 — светлая, тёмная, системная и «Обои» " +
            "(Material You), своя шкала начертаний и скругления.",
        "Четыре вкладки внизу: Журнал, Поиск, Подписки, Настройки; на широком экране — " +
            "боковой рельс вместо нижней панели.",
        "Карточки статей и каналов: непрочитанное выделено контейнером, разделителей-линий " +
            "нет, зазор между карточками 8 dp.",
        "Один снэкбар на всё приложение: сообщения всегда в одном месте, а ошибки " +
            "обновления показываются с кнопкой «Повторить».",
        "Доступность: подписи у иконочных кнопок, зоны касания не меньше 48 dp, заголовок " +
            "статьи читается как заголовок, статусы объявляются TalkBack.",
        "Размеры интерфейса собраны в один набор (Dimensions) — отступы и поля одинаковые " +
            "на всех экранах.",
    )
}
