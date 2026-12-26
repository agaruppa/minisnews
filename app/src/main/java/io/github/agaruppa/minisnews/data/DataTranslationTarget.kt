package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.ai.TranslationArticle
import io.github.agaruppa.minisnews.ai.TranslationBody
import io.github.agaruppa.minisnews.ai.TranslationSettings
import io.github.agaruppa.minisnews.ai.TranslationTarget
import io.github.agaruppa.minisnews.data.db.ArticleEntity
import io.github.agaruppa.minisnews.data.db.ArticleBodyEntity

/**
 * Реализация порта [TranslationTarget] на Room и DataStore (границы пакетов, §6.5):
 * движок перевода в пакете `ai` не знает ни `FeedRepository`, ни `SettingsRepository`.
 */
class DataTranslationTarget(
    private val repo: FeedRepository,
    private val settings: SettingsRepository,
) : TranslationTarget {

    override suspend fun article(articleId: Long): TranslationArticle? =
        repo.article(articleId)?.toRef()

    override suspend fun body(articleId: Long): TranslationBody? =
        repo.body(articleId)?.let { b: ArticleBodyEntity ->
            TranslationBody(
                contentHtml = b.contentHtml,
                contentText = b.contentText,
                translatedHtml = b.translatedHtml,
            )
        }

    override suspend fun saveTranslation(articleId: Long, title: String?, lang: String, html: String) =
        repo.saveTranslation(articleId, title, lang, html)

    override suspend fun saveTitleTranslations(titles: Map<Long, String>, lang: String) =
        repo.saveTranslatedTitles(titles, lang)

    override suspend fun untranslated(limit: Int): List<TranslationArticle> =
        repo.untranslated(limit).map { it.toRef() }

    override suspend fun untranslatedTitles(lang: String, limit: Int): List<TranslationArticle> =
        repo.untranslatedTitles(lang, limit).map { it.toRef() }

    override suspend fun settings(): TranslationSettings = settings.current().toTranslationSettings()

    override suspend fun usage(day: Int): Int = settings.translationUsage(day).chars

    override suspend fun addUsage(chars: Int, requests: Int, day: Int) {
        settings.addTranslationUsage(chars, requests, day)
    }

    override suspend fun setLastReport(text: String?) = settings.setLastTranslationReport(text)

    private fun ArticleEntity.toRef() = TranslationArticle(
        id = id,
        title = title,
        summary = summary,
        url = url,
        translatedTitle = translatedTitle,
        translatedLang = translatedLang,
    )
}

/** Настройки ИИ и перевода: `AppSettings` (data) → `TranslationSettings` (ai). */
fun AppSettings.toTranslationSettings(): TranslationSettings = TranslationSettings(
    aiProvider = aiProvider,
    aiBaseUrl = aiBaseUrl,
    aiModel = aiModel,
    aiApiKey = aiApiKey,
    translateLang = translateLang,
    translateLimitChars = translateLimitChars,
    translateWhen = translateWhen,
    translateScope = translateScope,
    cleanArticles = cleanArticles,
    translateTitles = translateTitles,
)
