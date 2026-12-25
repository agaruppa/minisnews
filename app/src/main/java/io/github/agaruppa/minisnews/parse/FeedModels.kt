package io.github.agaruppa.minisnews.parse

/** Формат разобранной ленты. */
enum class FeedFormat { RSS2, ATOM, RDF, UNKNOWN }

/** Разобранная лента: то, что нужно для записи в БД. */
data class ParsedFeed(
    val format: FeedFormat,
    val title: String?,
    val siteUrl: String?,
    val items: List<ParsedItem>,
)

/** Разобранная статья ленты. */
data class ParsedItem(
    /** GUID/ID записи; если в ленте его нет — подставляется ссылка (дедупликация в БД). */
    val guid: String?,
    val url: String?,
    val title: String?,
    val author: String?,
    /** epoch-мс; null, если дата не разобралась. */
    val publishedAt: Long?,
    val summary: String?,
    val contentHtml: String?,
    val imageUrl: String?,
)

/** Лента не разобралась (битый XML, не лента вовсе). Текст уходит в feeds.error. */
class FeedParseException(message: String, cause: Throwable? = null) : Exception(message, cause)
