package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.FolderEntity
import io.github.agaruppa.minisnews.parse.Opml

/**
 * Связка OPML и Room-сущностей: `parse` о сущностях не знает (границы пакетов, §6.5),
 * поэтому маппинг живёт здесь.
 */
object OpmlMapper {

    /**
     * Итог импорта OPML: сколько каналов добавлено и сколько пропущено
     * (уже были в подписках, повтор внутри файла или пустой xmlUrl).
     */
    data class ImportResult(val added: Int, val skipped: Int)


    /** Каналы и папки → outline'ы с именами папок (для `Opml.export`). */
    fun toOutlines(folders: List<FolderEntity>, feeds: List<FeedEntity>): List<Opml.Outline> {
        val folderNames = folders.associate { it.id to it.name }
        return feeds.map { feed ->
            Opml.Outline(
                title = feed.title,
                xmlUrl = feed.url,
                htmlUrl = feed.siteUrl,
                folder = feed.folderId?.let { folderNames[it] },
            )
        }
    }

    /** Экспорт подписок в OPML: папки → вложенные outline, каналы без папки — сверху. */
    fun export(folders: List<FolderEntity>, feeds: List<FeedEntity>, title: String = "Minis News"): String =
        Opml.export(folders.map { it.name }, toOutlines(folders, feeds), title)
}
