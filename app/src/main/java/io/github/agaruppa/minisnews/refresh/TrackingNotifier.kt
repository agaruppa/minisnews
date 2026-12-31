package io.github.agaruppa.minisnews.refresh

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.TrackingRunResult
import java.time.Instant
import java.time.ZoneId

/**
 * Уведомления об обновлениях отслеживаемых сюжетов:
 * - не чаще одного раза в сутки ([MIN_PUSH_INTERVAL_MS]);
 * - только в разрешённое окно дня (`day`, `morning`, `evening`, `any`);
 * - одно сводное уведомление с переходом прямо в обновлённую тему или папку «Отслеживаемые».
 */
object TrackingNotifier {

    const val CHANNEL_ID = "minisnews_tracked_topics"
    const val NOTIFICATION_ID = 4201

    const val EXTRA_OPEN_TRACKED_FOLDER = "io.github.agaruppa.minisnews.OPEN_TRACKED_FOLDER"
    const val EXTRA_OPEN_TRACKED_FEED_ID = "io.github.agaruppa.minisnews.OPEN_TRACKED_FEED_ID"

    const val WINDOW_ANY = "any"
    const val WINDOW_DAY = "day"
    const val WINDOW_MORNING = "morning"
    const val WINDOW_EVENING = "evening"

    /** Минимум 20 часов между пушами, чтобы ежедневное уведомление не пропускалось из-за дрейфа WorkManager. */
    const val MIN_PUSH_INTERVAL_MS = 20L * 3_600_000L

    /** Чистая проверка: можно ли сейчас отправить пуш с учётом лимита «раз в день» и окна времени. */
    fun canNotifyNow(
        lastPushAt: Long,
        now: Long,
        window: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (lastPushAt > 0L && now - lastPushAt < MIN_PUSH_INTERVAL_MS) return false
        val hour = Instant.ofEpochMilli(now).atZone(zone).hour
        return when (window) {
            WINDOW_ANY -> true
            WINDOW_MORNING -> hour in 8..11
            WINDOW_EVENING -> hour in 18..21
            else -> hour in 9..20 // WINDOW_DAY
        }
    }

    /** Отправляет одно сводное уведомление, если включено, есть новые факты и соблюдён суточный лимит. */
    suspend fun maybeNotify(
        app: App,
        result: TrackingRunResult,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        if (result.updatedTopics.isEmpty()) return false
        val prefs = app.settings.current()
        if (!prefs.trackNotifyEnabled) return false

        val lastPush = app.settings.trackLastPushAt()
        if (!canNotifyNow(lastPush, now, prefs.trackNotifyWindow, zone)) return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }

        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        ensureChannel(nm)

        val single = result.updatedTopics.singleOrNull()
        val title = if (single != null) {
            single.title
        } else {
            "Новое по сюжетам (${result.updatedTopics.size})"
        }
        val text = if (single != null) {
            single.topHeadline?.takeIf { it.isNotBlank() }
                ?: "Новых статей: ${single.addedCount} · хроника обновлена"
        } else {
            result.updatedTopics.joinToString(" · ") { it.title }
        }

        val launchIntent = Intent().apply {
            component = ComponentName(app.packageName, "io.github.agaruppa.minisnews.ui.MainActivity")
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (single != null) {
                putExtra(EXTRA_OPEN_TRACKED_FEED_ID, single.feedId)
            } else {
                putExtra(EXTRA_OPEN_TRACKED_FOLDER, true)
            }
        }
        val pending = PendingIntent.getActivity(
            app,
            NOTIFICATION_ID,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        runCatching { nm.notify(NOTIFICATION_ID, notification) }.onFailure { return false }
        app.settings.setTrackLastPushAt(now)
        return true
    }

    private fun ensureChannel(nm: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Отслеживаемые сюжеты",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Ежедневные сводки по отслеживаемым новостным темам"
            }
            nm.createNotificationChannel(channel)
        }
    }
}
