package io.github.agaruppa.minisnews.parse

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/**
 * OPML (3.3): импорт (папки и каналы) и экспорт.
 *
 * Разбор — jsoup в режиме XML (терпим к регистру атрибутов и битым кавычкам).
 * Пакет `parse` не знает Room-сущностей: связь с `FeedEntity`/`FolderEntity` —
 * в `data/OpmlMapper.kt`.
 */
object Opml {

    data class Outline(
        val title: String?,
        val xmlUrl: String,
        val htmlUrl: String?,
        val folder: String?,
    )

    /**
     * Похож ли текст на OPML: есть тег `<opml` или `<outline` (регистр и пробелы после `<`
     * не важны). Нужен до разбора, чтобы отличить «не тот файл» от «пустой OPML»:
     * `parse` на мусоре молча вернёт пустой список.
     */
    fun looksLikeOpml(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val head = text.take(64 * 1024).lowercase()
        return head.contains("<opml") || head.contains("<outline")
    }

    /** Все каналы из OPML; папка — имя родительского outline. */
    fun parse(xml: String): List<Outline> {
        if (xml.isBlank()) return emptyList()
        val doc = runCatching { Jsoup.parse(xml, "", Parser.xmlParser()) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Outline>()
        walk(doc, null, out)
        return out
    }

    private fun walk(el: Element, folder: String?, out: MutableList<Outline>) {
        for (child in el.children()) {
            val xmlUrl = attr(child, "xmlUrl")
            val title = attr(child, "title") ?: attr(child, "text")
            if (!xmlUrl.isNullOrBlank()) {
                out.add(
                    Outline(
                        title = title?.takeIf { it.isNotBlank() },
                        xmlUrl = xmlUrl.trim(),
                        htmlUrl = attr(child, "htmlUrl")?.takeIf { it.isNotBlank() },
                        folder = folder,
                    )
                )
            } else {
                walk(child, title?.takeIf { it.isNotBlank() } ?: folder, out)
            }
        }
    }

    private fun attr(el: Element, name: String): String? {
        for (a in el.attributes()) {
            if (a.key.equals(name, ignoreCase = true)) return a.value.trim()
        }
        return null
    }

    /**
     * Экспорт: [folders] — имена папок в нужном порядке, [feeds] — каналы (поле `folder` —
     * имя папки). Папки → вложенные outline, каналы без папки — на верхнем уровне.
     */
    fun export(folders: List<String>, feeds: List<Outline>, title: String = "Minis News"): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<opml version=\"2.0\">\n")
        sb.append("  <head>\n    <title>").append(esc(title)).append("</title>\n  </head>\n")
        sb.append("  <body>\n")
        for (feed in feeds.filter { it.folder == null }) {
            sb.append("    ").append(outline(feed)).append("\n")
        }
        for (folder in folders) {
            val inFolder = feeds.filter { it.folder == folder }
            if (inFolder.isEmpty()) continue
            sb.append("    <outline text=\"").append(esc(folder))
                .append("\" title=\"").append(esc(folder)).append("\">\n")
            for (feed in inFolder) {
                sb.append("      ").append(outline(feed)).append("\n")
            }
            sb.append("    </outline>\n")
        }
        sb.append("  </body>\n</opml>\n")
        return sb.toString()
    }

    private fun outline(feed: Outline): String {
        val text = esc(feed.title?.takeIf { it.isNotBlank() } ?: feed.xmlUrl)
        val sb = StringBuilder("<outline type=\"rss\" text=\"$text\" title=\"$text\" xmlUrl=\"${esc(feed.xmlUrl)}\"")
        feed.htmlUrl?.takeIf { it.isNotBlank() }?.let { sb.append(" htmlUrl=\"${esc(it)}\"") }
        sb.append("/>")
        return sb.toString()
    }

    private fun esc(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
