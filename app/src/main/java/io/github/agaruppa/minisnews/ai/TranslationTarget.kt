package io.github.agaruppa.minisnews.ai

/**
 * Порт между движком перевода и хранилищем (границы пакетов, §6.5 проектного документа):
 * пакет `ai` не импортирует `data` (`FeedRepository`, `SettingsRepository`, `AppSettings`).
 * Реализация — `data/DataTranslationTarget.kt`; в тестах это может быть заглушка.
 */

/** Статья в том объёме, который нужен движку. */
data class TranslationArticle(
    val id: Long,
    val title: String?,
    val summary: String?,
    val url: String?,
    val translatedTitle: String?,
    val translatedLang: String?,
)

/** Тело статьи: HTML, текст из ленты и кэш перевода. */
data class TranslationBody(
    val contentHtml: String?,
    val contentText: String?,
    val translatedHtml: String?,
)

/** Настройки ИИ и перевода — ровно те поля, что читает движок. */
data class TranslationSettings(
    val aiProvider: String,
    val aiBaseUrl: String,
    val aiModel: String,
    val aiApiKey: String,
    val translateLang: String,
    val translateLimitChars: Int,
    val translateWhen: String,
    val translateScope: String,
    val cleanArticles: Boolean,
    val translateTitles: Boolean = true,
)

interface TranslationTarget {

    suspend fun article(articleId: Long): TranslationArticle?

    suspend fun body(articleId: Long): TranslationBody?

    /** Записать перевод в кэш статьи (заголовок, язык, HTML тела). */
    suspend fun saveTranslation(articleId: Long, title: String?, lang: String, html: String)

    /** Записать пакет переведённых заголовков для списка статей (без HTML тела). */
    suspend fun saveTitleTranslations(titles: Map<Long, String>, lang: String) {}

    /** Свежие статьи без перевода — для фонового прохода. */
    suspend fun untranslated(limit: Int): List<TranslationArticle>

    /** Свежие статьи без перевода заголовка на [lang]. */
    suspend fun untranslatedTitles(lang: String, limit: Int): List<TranslationArticle> = emptyList()

    suspend fun settings(): TranslationSettings

    /** Израсходовано символов за день `day` (YYYYMMDD). */
    suspend fun usage(day: Int): Int

    suspend fun addUsage(chars: Int, requests: Int, day: Int)

    /** Короткий отчёт о последнем проходе (показывается в настройках). */
    suspend fun setLastReport(text: String?)
}
