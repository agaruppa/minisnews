package io.github.agaruppa.minisnews.data

import android.content.Context
import io.github.agaruppa.minisnews.data.db.AppDatabase
import java.io.File

/**
 * Обслуживание (5.5, этап 6b): автоудаление статей, размер хранилища, очистка кэшей.
 *
 * Всё, что касается данных, живёт в [FeedRepository] (одна точка записи в БД);
 * здесь — обвязка над файлами: размер БД и дисковый кэш картинок Coil.
 *
 * Квоты каналов пересчитывать не нужно: суточная квота (`feeds.daily_quota`) — это
 * настройка, а «сколько статей за день» считается запросом на чтении
 * (`countForFeedDay` / `observeJournal`), хранимых счётчиков квоты в схеме нет.
 */
class MaintenanceRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val feedRepository: FeedRepository,
) {

    /** Автоудаление старых статей (5.5): транзакция внутри [FeedRepository.deleteOldArticles]. */
    suspend fun deleteOldArticles(now: Long, days: Int, includeUnread: Boolean = false): Int =
        feedRepository.deleteOldArticles(now = now, days = days, includeUnread = includeUnread)

    /** Размер БД, кэша картинок и число статей/каналов. */
    suspend fun storageStats(): StorageStats = StorageStats(
        dbBytes = dbBytes(),
        imageCacheBytes = imageCacheDirs().sumOf { sizeOf(it) },
        articleCount = db.articleDao().countAll(),
        feedCount = db.feedDao().getAll().size,
    )

    /** Очистка кэша переводов (`translated_title` / `translated_html`). @return сколько статей. */
    suspend fun clearTranslationCache(): Int = feedRepository.clearTranslationCache()

    /**
     * Очистка дискового кэша картинок Coil: содержимое каталога кэша удаляется,
     * сам каталог остаётся (Coil пересоздаст файлы при следующей загрузке).
     * @return сколько байт освобождено.
     */
    suspend fun clearImageCache(): Long {
        var freed = 0L
        for (dir in imageCacheDirs()) {
            freed += sizeOf(dir)
            dir.listFiles()?.forEach { deleteRecursively(it) }
        }
        return freed
    }

    /**
     * Каталоги дискового кэша картинок: по умолчанию Coil 3 кладёт его в
     * `<cacheDir>/coil3_disk_cache`; старый `image_cache` тоже чистим, если он есть.
     */
    private fun imageCacheDirs(): List<File> {
        val cache = context.cacheDir ?: return emptyList()
        return listOf(File(cache, COIL_DISK_CACHE), File(cache, LEGACY_IMAGE_CACHE)).filter { it.isDirectory }
    }

    /** Файл БД вместе с журналом `-wal` и `-shm`. */
    private fun dbBytes(): Long {
        val path = context.getDatabasePath(AppDatabase.NAME) ?: return 0L
        return listOf(path, File(path.path + "-wal"), File(path.path + "-shm"))
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    private fun sizeOf(file: File): Long =
        if (!file.exists()) 0L else file.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    private fun deleteRecursively(file: File) {
        if (file.isDirectory) file.listFiles()?.forEach { deleteRecursively(it) }
        runCatching { file.delete() }
    }

    companion object {
        /** Дисковый кэш картинок Coil 3 (`okio` SYSTEM_TEMPORARY_DIRECTORY = cacheDir приложения). */
        const val COIL_DISK_CACHE = "coil3_disk_cache"

        /** Прежнее имя каталога кэша картинок — на случай старых установок. */
        const val LEGACY_IMAGE_CACHE = "image_cache"
    }
}
