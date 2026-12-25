package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.TextRun
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Статья для экспорта в Markdown (3.1, этап 6c). */
data class MarkdownArticle(
    val title: String? = null,
    /** Название канала. */
    val feed: String? = null,
    val author: String? = null,
    /** Время публикации, мс; 0 — неизвестно. */
    val publishedAt: Long = 0,
    val url: String? = null,
    val starred: Boolean = false,
    /** Блоки статьи из читалки (абзацы, заголовки, цитаты, списки, картинки). */
    val blocks: List<ArticleBlock> = emptyList(),
    /** Запасной чистый текст, если блоков нет (лента отдала только краткий текст). */
    val plain: String? = null,
)

/** Итог экспорта в папку: сколько файлов записано и сколько пропущено. */
data class ExportReport(
    val saved: Int = 0,
    val skipped: Int = 0,
) {
    /** Строка отчёта для снекбара: «Сохранено 3, пропущено 0». */
    fun summary(): String = "Сохранено $saved, пропущено $skipped"
}

/**
 * Статья → Markdown (3.1, этап 6c): YAML-front matter (title, feed, author, published,
 * url, starred) + текст статьи. Картинки — ссылками на исходные URL (`![alt](url)`),
 * ничего не скачивается.
 *
 * Чистые функции без Android: проверяются обычным JVM-тестом
 * ([io.github.agaruppa.minisnews.data.MarkdownExportTest]).
 */
object MarkdownExport {

    /** Длина слага в имени файла. */
    const val MAX_SLUG = 60

    private val FORBIDDEN = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")
    private val SPACES = Regex("""[\s\u00A0]+""")
    private val DASHES = Regex("""-{2,}""")
    private val INLINE_SPECIAL = Regex("""([\\`*_\[\]])""")

    /**
     * Markdown статьи целиком. Тело пустое (ни блоков, ни текста) — остаётся только
     * front matter: файл всё равно пригоден (заголовок, ссылка, дата).
     */
    fun article(article: MarkdownArticle, zone: ZoneId = ZoneId.systemDefault()): String {
        val body = body(article)
        val sb = StringBuilder()
        sb.append(frontMatter(article, zone))
        if (body.isNotEmpty()) {
            sb.append('\n').append(body)
            if (!body.endsWith("\n")) sb.append('\n')
        }
        return sb.toString()
    }

    /** YAML-front matter: шесть полей, строки в двойных кавычках. */
    fun frontMatter(article: MarkdownArticle, zone: ZoneId = ZoneId.systemDefault()): String {
        val sb = StringBuilder("---\n")
        sb.append("title: ").append(yaml(article.title)).append('\n')
        sb.append("feed: ").append(yaml(article.feed)).append('\n')
        sb.append("author: ").append(yaml(article.author)).append('\n')
        sb.append("published: ").append(yaml(published(article.publishedAt, zone))).append('\n')
        sb.append("url: ").append(yaml(article.url)).append('\n')
        sb.append("starred: ").append(article.starred).append('\n')
        sb.append("---\n")
        return sb.toString()
    }

    /** Время публикации в ISO-8601 с поясом; пусто — времени нет. */
    fun published(publishedAt: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (publishedAt <= 0L) return ""
        return Instant.ofEpochMilli(publishedAt).atZone(zone).toOffsetDateTime()
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
    }

    /** Тело статьи: блоки читалки → Markdown; без блоков — запасной текст абзацами. */
    fun body(article: MarkdownArticle): String {
        if (article.blocks.isNotEmpty()) return blocks(article.blocks)
        val plain = article.plain?.trim().orEmpty()
        if (plain.isEmpty()) return ""
        return plain.split(Regex("""\n\s*\n"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n") { escapeInline(SPACES.replace(it, " ")) } + "\n"
    }

    /** Блоки статьи → Markdown-текст. */
    fun blocks(blocks: List<ArticleBlock>): String {
        val out = StringBuilder()
        for (block in blocks) {
            val text = when (block) {
                is ArticleBlock.Heading -> {
                    val level = block.level.coerceIn(1, 6)
                    "#".repeat(level) + " " + inline(block.runs).trim()
                }

                is ArticleBlock.Paragraph -> inline(block.runs).trim()

                is ArticleBlock.Quote -> inline(block.runs).trim().lines()
                    .joinToString("\n") { if (it.isBlank()) ">" else "> $it" }

                is ArticleBlock.ListItem -> {
                    val marker = if (block.ordered) "${block.number ?: 1}. " else "- "
                    marker + inline(block.runs).trim()
                }

                is ArticleBlock.Image -> "![${escapeInline(block.alt.orEmpty())}](${block.url})"
            }
            if (text.isBlank()) continue
            if (out.isNotEmpty()) out.append('\n')
            out.append(text).append('\n')
        }
        return out.toString()
    }

    /**
     * Имя файла из заголовка и даты: `20261225-kak-delat-rss.md`.
     * Заголовок чистится от запрещённых в именах знаков, пробелы — в дефисы;
     * пустой заголовок — `article`. Без даты — только слаг.
     */
    fun fileName(
        title: String?,
        publishedAt: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val slug = slug(title)
        val date = if (publishedAt > 0L) {
            Instant.ofEpochMilli(publishedAt).atZone(zone)
                .format(DateTimeFormatter.ofPattern("yyyyMMdd"))
        } else {
            ""
        }
        val base = listOf(date, slug.ifEmpty { "article" }).filter { it.isNotEmpty() }.joinToString("-")
        return base + ".md"
    }

    /** Слаг из заголовка: нижний регистр, дефисы вместо пробелов, не длиннее [MAX_SLUG]. */
    fun slug(title: String?): String {
        val raw = title.orEmpty().trim().lowercase()
        if (raw.isEmpty()) return ""
        val cleaned = FORBIDDEN.replace(raw, " ")
        val dashes = SPACES.replace(cleaned, "-")
            .replace(DASHES, "-")
            .trim('-', '.', ' ')
        return dashes.take(MAX_SLUG).trim('-', '.', ' ')
    }

    /**
     * Свободное имя в папке: если такое уже есть — `-2`, `-3`, … перед `.md`.
     * [taken] — имена, уже лежащие в папке (сравнение без учёта регистра).
     */
    fun uniqueName(name: String, taken: Set<String>): String {
        val lower = taken.map { it.lowercase() }.toSet()
        if (name.lowercase() !in lower) return name
        val stem = name.removeSuffix(".md")
        var n = 2
        while ("$stem-$n.md".lowercase() in lower) n++
        return "$stem-$n.md"
    }

    /**
     * Подпись выбранной папки SAF по строке URI дерева:
     * `content://…/tree/primary%3ADocuments%2FNews` → `Documents/News`.
     * Пусто — папка не выбрана. Только строковые операции, без Android.
     */
    fun folderLabel(treeUri: String?): String {
        val raw = treeUri?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val id = raw.substringAfter("/tree/").substringBefore("/document/").substringBefore('?')
        if (id.isBlank()) return raw.take(120)
        val decoded = runCatching { java.net.URLDecoder.decode(id, "UTF-8") }.getOrDefault(id)
        return decoded.substringAfter(':', decoded).ifBlank { decoded }.take(120)
    }

    /** Строка для YAML в двойных кавычках: переводы строк и кавычки не ломают front matter. */
    private fun yaml(value: String?): String {
        val v = SPACES.replace(value.orEmpty().trim(), " ")
        return "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }

    /** Текст из оформленных кусков: жирный, курсив, ссылки. */
    private fun inline(runs: List<TextRun>): String = runs.joinToString("") { run ->
        val text = escapeInline(run.text)
        val styled = when {
            run.bold && run.italic -> "***$text***"
            run.bold -> "**$text**"
            run.italic -> "*$text*"
            else -> text
        }
        val url = run.linkUrl
        if (url.isNullOrBlank()) styled else "[$styled]($url)"
    }

    /**
     * Экранирование спецсимволов Markdown в обычном тексте (без фанатизма).
     * Пробелы внутри куска сохраняются: куски склеиваются в одну строку абзаца.
     */
    private fun escapeInline(text: String): String =
        INLINE_SPECIAL.replace(SPACES.replace(text, " "), "\\\\$1")
}
