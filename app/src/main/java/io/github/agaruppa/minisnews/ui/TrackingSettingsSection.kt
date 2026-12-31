package io.github.agaruppa.minisnews.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.TopicTrackerService
import io.github.agaruppa.minisnews.refresh.TrackingNotifier
import io.github.agaruppa.minisnews.ui.theme.Dimensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val TRACK_INTERVALS = listOf(
    "24" to "1 раз в день",
    "12" to "2 раза в день",
)

private val TRACK_MAX_ARTICLES_OPTIONS = listOf(
    "1" to "1 лучшая статья",
    "2" to "До 2 статей",
)

private val TRACK_DURATION_OPTIONS = listOf(
    "7" to "7 дней",
    "14" to "14 дней",
    "30" to "30 дней",
    "0" to "Бессрочно",
)

private val TRACK_QUIET_PAUSE_OPTIONS = listOf(
    "0" to "Выкл",
    "5" to "После 5 дней тишины",
    "7" to "После 7 дней тишины",
)

private val TRACK_LANG_OPTIONS = listOf(
    "both" to "Русский и английский",
    "ru" to "Только русский",
    "en" to "Только английский",
)

private val TRACK_CHRONICLE_STYLES = listOf(
    TopicTrackerService.STYLE_BULLETS to "Краткие факты (тезисно)",
    TopicTrackerService.STYLE_DETAILED to "Подробный разбор",
)

private val TRACK_NOTIFY_WINDOWS = listOf(
    TrackingNotifier.WINDOW_DAY to "Днём (09:00–21:00)",
    TrackingNotifier.WINDOW_MORNING to "Утром (08:00–12:00)",
    TrackingNotifier.WINDOW_EVENING to "Вечером (18:00–22:00)",
    TrackingNotifier.WINDOW_ANY to "В любое время",
)

/**
 * Раздел настроек «Отслеживаемые сюжеты» (уровень 2):
 * расписание, публичные источники (Bing News + Google News + локальные RSS),
 * перевод только финальных статей, живая «Хроника сюжета» и суточные пуш-уведомления.
 */
@Composable
internal fun TrackingSettingsSection(
    app: App,
    settings: AppSettings,
    snackbar: SnackbarHostState,
    scope: CoroutineScope,
) {
    val context = LocalContext.current
    val topics by app.trackedTopics.topics.collectAsStateWithLifecycle(initialValue = emptyList())
    val checking by app.topicTracker.checking.collectAsStateWithLifecycle()
    var lastCheckAt by remember { mutableStateOf(0L) }
    var lastReport by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(checking, topics.size) {
        lastCheckAt = app.settings.trackLastCheckAt()
        lastReport = app.settings.trackLastReport()
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        scope.launch {
            app.settings.setTrackNotifyEnabled(granted)
            if (!granted) {
                snackbar.showSnackbar("Разрешение на уведомления не выдано")
            }
        }
    }

    SectionTitle("Расписание и отбор")
    ChoiceRow(
        title = "Частота проверок",
        subtitle = "Сколько раз в сутки искать обновления по активным сюжетам",
        options = TRACK_INTERVALS,
        selected = settings.trackCheckIntervalHours.toString(),
        onSelect = { v ->
            val hours = v.toIntOrNull() ?: return@ChoiceRow
            scope.launch { app.settings.setTrackCheckIntervalHours(hours) }
        },
    )
    ChoiceRow(
        title = "Статей за проверку",
        subtitle = "Сколько лучших новых публикаций добавлять по теме (если новостей нет — 0)",
        options = TRACK_MAX_ARTICLES_OPTIONS,
        selected = settings.trackMaxArticles.toString(),
        onSelect = { v ->
            val count = v.toIntOrNull() ?: return@ChoiceRow
            scope.launch { app.settings.setTrackMaxArticles(count) }
        },
    )
    ChoiceRow(
        title = "Срок отслеживания по умолчанию",
        subtitle = "После окончания сюжет ставится на паузу, хроника остаётся доступной",
        options = TRACK_DURATION_OPTIONS,
        selected = settings.trackDefaultDays.toString(),
        onSelect = { v ->
            val days = v.toIntOrNull() ?: return@ChoiceRow
            scope.launch { app.settings.setTrackDefaultDays(days) }
        },
    )
    ChoiceRow(
        title = "Авто-пауза при тишине",
        subtitle = "Приостанавливать поиск, если по сюжету долго нет новых событий",
        options = TRACK_QUIET_PAUSE_OPTIONS,
        selected = settings.trackQuietPauseDays.toString(),
        onSelect = { v ->
            val days = v.toIntOrNull() ?: return@ChoiceRow
            scope.launch { app.settings.setTrackQuietPauseDays(days) }
        },
    )
    SwitchRow(
        title = "Проверять только по Wi-Fi",
        subtitle = "Не запускать фоновый поиск сюжетов в мобильной сети",
        checked = settings.trackWifiOnly,
        onChange = { v -> scope.launch { app.settings.setTrackWifiOnly(v) } },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Публичные источники")
    SwitchRow(
        title = "Bing News",
        subtitle = "Прямые ссылки на первоисточники и текстовые сниппеты",
        checked = settings.trackSourceBing,
        onChange = { v -> scope.launch { app.settings.setTrackSourceBing(v) } },
    )
    SwitchRow(
        title = "Google News",
        subtitle = "Максимальный охват свежих новостей по всему миру",
        checked = settings.trackSourceGoogle,
        onChange = { v -> scope.launch { app.settings.setTrackSourceGoogle(v) } },
    )
    SwitchRow(
        title = "Мои RSS-подписки",
        subtitle = "Подключать совпадения из уже загруженных каналов (локально)",
        checked = settings.trackSourceLocalRss,
        onChange = { v -> scope.launch { app.settings.setTrackSourceLocalRss(v) } },
    )
    ChoiceRow(
        title = "Языки поиска",
        subtitle = "В каких языковых лентах искать продолжение сюжета",
        options = TRACK_LANG_OPTIONS,
        selected = settings.trackSearchLang,
        onSelect = { v -> scope.launch { app.settings.setTrackSearchLang(v) } },
    )

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("ИИ, перевод и хроника")
    SwitchRow(
        title = "Переводить финальные статьи сразу",
        subtitle = "Загружает текст и переводит только 1–2 отобранные статьи, не трогая весь пул кандидатов",
        checked = settings.trackTranslateFinal,
        onChange = { v -> scope.launch { app.settings.setTrackTranslateFinal(v) } },
    )
    SwitchRow(
        title = "Вести «Хронику сюжета»",
        subtitle = "Закреплённая сверху статья с последовательными фактами, датами и ссылками (можно сохранить на диск)",
        checked = settings.trackChronicleEnabled,
        onChange = { v -> scope.launch { app.settings.setTrackChronicleEnabled(v) } },
    )
    if (settings.trackChronicleEnabled) {
        ChoiceRow(
            title = "Формат хроники",
            subtitle = "Стиль новых записей, которые ИИ дописывает в досье",
            options = TRACK_CHRONICLE_STYLES,
            selected = settings.trackChronicleStyle,
            onSelect = { v -> scope.launch { app.settings.setTrackChronicleStyle(v) } },
        )
    }

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Уведомления")
    SwitchRow(
        title = "Уведомлять об обновлениях",
        subtitle = "Не чаще одного раза в сутки и только после ИИ-отбора реально новых фактов",
        checked = settings.trackNotifyEnabled,
        onChange = { enabled ->
            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) {
                    notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    return@SwitchRow
                }
            }
            scope.launch { app.settings.setTrackNotifyEnabled(enabled) }
        },
    )
    if (settings.trackNotifyEnabled) {
        ChoiceRow(
            title = "Окно уведомлений",
            subtitle = "Когда разрешено присылать суточный пуш",
            options = TRACK_NOTIFY_WINDOWS,
            selected = settings.trackNotifyWindow,
            onSelect = { v -> scope.launch { app.settings.setTrackNotifyWindow(v) } },
        )
    }

    Spacer(Modifier.height(Dimensions.Gap))
    SectionTitle("Состояние")
    val activeCount = topics.count { it.isActive }
    val pausedCount = topics.size - activeCount
    SettingsHintText(
        buildString {
            append("Активных сюжетов: ").append(activeCount)
            if (pausedCount > 0) append(" · на паузе: ").append(pausedCount)
            if (lastCheckAt > 0L) append("\nПоследняя проверка: ").append(fullDateLabel(lastCheckAt))
            if (!lastReport.isNullOrBlank()) append("\n").append(lastReport)
        }
    )
    SettingsActionRow(
        title = if (checking) "Проверяем сюжеты…" else "Проверить сюжеты сейчас",
        subtitle = if (activeCount == 0) "Нет активных тем — откройте статью и выберите «Отслеживать сюжет»"
        else "Запустить поиск, отбор ИИ и обновление хроник вручную",
        enabled = !checking && activeCount > 0,
        onClick = {
            scope.launch {
                val result = app.runTrackedTopicsCheck(force = true)
                val msg = if (result.totalNewArticles > 0) {
                    "Найдено новых статей: ${result.totalNewArticles} (тем: ${result.updatedTopics.size})"
                } else {
                    "Проверено тем: ${result.checkedTopics}, новых событий нет"
                }
                snackbar.showSnackbar(msg)
            }
        },
    )
}
