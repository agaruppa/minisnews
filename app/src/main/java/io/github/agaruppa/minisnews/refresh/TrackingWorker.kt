package io.github.agaruppa.minisnews.refresh

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.agaruppa.minisnews.App
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/**
 * Фоновый планировщик отслеживаемых сюжетов: работает независимо от автообновления
 * обычных RSS-каналов (каждые 6 часов проверяет, каким темам подошёл срок 12 ч / 24 ч).
 */
class TrackingWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? App ?: return Result.failure()
        return try {
            withTimeoutOrNull(TRACKING_TIMEOUT_MS) {
                app.runTrackedTopicsCheck(force = false)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val WORK_NAME = "minisnews-tracking"
        private const val TRACKING_TIMEOUT_MS = 120_000L

        /** Включает периодическую проверку сюжетов (если есть активные темы) или снимает задачу. */
        fun schedule(context: Context, hasActiveTopics: Boolean, wifiOnly: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!hasActiveTopics) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<TrackingWorker>(6L, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
