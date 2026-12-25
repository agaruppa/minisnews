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
import androidx.compose.ui.unit.dp

/**
 * Раздел «О приложении» (5.8, этап 6b): версия, лицензия, «Что нового».
 * Текст «Что нового» — константа рядом с кодом (не читаем CHANGELOG с диска).
 */
@Composable
internal fun AboutSection(app: App) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(
            text = "Minis News ${app.versionLabel}",
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = "Собственный RSS-ридер: лента, читалка, офлайн-кэш, ИИ-перевод.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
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
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(text = title, fontWeight = FontWeight.Bold)
        for (line in lines) {
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** Тексты раздела «О приложении» — константы, без чтения файлов с диска. */
object About {

    /** Короткий список изменений текущей версии (6 пунктов, 6c). */
    val WHATS_NEW: List<String> = listOf(
        "Жесты: свайпы по строке списка (прочитано, звезда, открыть в браузере) и " +
            "вертикальные свайпы в читалке (следующая статья, полный текст).",
        "Настройки: раздел «Жесты» с выбором действий и раздел «Бэкап» — экспорт и " +
            "импорт настроек в JSON (без ключа, адреса и модели ИИ).",
        "Обслуживание: автоудаление старых статей (по расписанию обновления или вручную), " +
            "размер хранилища, очистка кэша переводов и картинок.",
        "Поиск: фильтры по каналу, папке, звёздам и периоду — вместе с обычным запросом " +
            "или без слов; активные фильтры видны одной строкой и сбрасываются одной кнопкой.",
        "Сохранённые поиски: кнопка «Сохранить поиск», список на экране поиска, тап " +
            "применяет запрос с фильтрами, долгий тап — переименовать или удалить.",
        "Экспорт в Markdown: «Поделиться в Markdown» в читалке и выгрузка всех звёздных " +
            "статей в выбранную папку (front matter + текст, картинки ссылками).",
    )
}
