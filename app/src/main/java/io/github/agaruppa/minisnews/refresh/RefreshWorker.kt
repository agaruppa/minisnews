package io.github.agaruppa.minisnews.refresh

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.agaruppa.minisnews.App
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Фоновое обновление каналов (7): только WorkManager, минимум 15 минут — ограничение Android.
 * Настройка «только по Wi-Fi» добавляет UNMETERED-ограничение.
 */
class RefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? App ?: return Result.failure()
        return try {
            app.refreshManager.refreshAll()
            // «В фоне после обновления» (5.6): запускаем перевод и после фонового WorkManager.
            app.translationEngine.afterRefresh()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val WORK_NAME = "minisnews-refresh"

        /** Ставит периодическое обновление; intervalMinutes < 15 — задача снимается. */
        fun schedule(context: Context, intervalMinutes: Int, wifiOnly: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (intervalMinutes < 15) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(
                intervalMinutes.toLong(), TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        /** Разовое обновление (например, «обновить при открытии»). */
        fun runOnce(context: Context, wifiOnly: Boolean = false) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}
