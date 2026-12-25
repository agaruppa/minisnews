package io.github.agaruppa.minisnews.refresh

/**
 * Область обновления (3.5): всё, одна папка или один канал. Выбор приходит из UI — кнопка
 * в журнале и меню на папке/канале в подписках; [RefreshManager] обновляет только выбранное
 * подмножество каналов, остальные не трогает.
 */
sealed interface RefreshScope {
    /** Все каналы. */
    data object All : RefreshScope

    /** Каналы одной папки. */
    data class Folder(val folderId: Long) : RefreshScope

    /** Один канал. */
    data class Feed(val feedId: Long) : RefreshScope
}
