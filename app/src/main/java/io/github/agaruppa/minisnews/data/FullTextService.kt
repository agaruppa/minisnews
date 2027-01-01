package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.net.PageFetcher
import io.github.agaruppa.minisnews.parse.AdStripOptions
import io.github.agaruppa.minisnews.parse.ArticleExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Полный текст статьи (4.3): страница по URL → экстрактор → AdStrip → `article_bodies`.
 *
 * Один вход для читалки и авто-загрузки: [load] скачивает страницу, вытаскивает основное
 * содержимое, чистит рекламу и пишет результат в БД. Повторное открытие статьи читает
 * готовый текст из `article_bodies` — сеть не трогается.
 */
class FullTextService(
    private val repository: FeedRepository,
    private val fetcher: PageFetcher,
) {

    sealed interface Outcome {
        /** Текст загружен и сохранён. */
        data class Ok(val chars: Int, val images: Int) : Outcome

        /** У статьи нет адреса — идти некуда. */
        data object NoUrl : Outcome

        /** Сеть или разбор не удались; [message] показывается в читалке. */
        data class Failure(val message: String) : Outcome
    }

    /**
     * @param force true — перекачать страницу, даже если полный текст уже в БД.
     * По умолчанию уже загруженное тело возвращается из БД, без обращения к сети.
     */
    suspend fun load(
        articleId: Long,
        options: AdStripOptions = AdStripOptions(),
        force: Boolean = false,
    ): Outcome =
        withContext(Dispatchers.IO) {
            val article = repository.article(articleId) ?: return@withContext Outcome.Failure("Статья не найдена")
            if (!force && article.contentLoaded) {
                val cachedBody = repository.body(articleId)
                val cachedText = cachedBody?.contentText?.takeIf { it.isNotBlank() }
                val fromSiteOrFull = article.cleanedAt != null ||
                    FeedRepository.isLikelyFullContent(cachedBody?.contentHtml)
                if (fromSiteOrFull && cachedText != null) {
                    return@withContext Outcome.Ok(cachedText.length, 0)
                }
            }
            val url = article.url?.takeIf { it.isNotBlank() } ?: return@withContext Outcome.NoUrl
            when (val page = fetcher.fetch(url)) {
                is PageFetcher.Result.Failure -> Outcome.Failure(page.message)
                is PageFetcher.Result.Ok -> {
                    var extracted = ArticleExtractor.extract(page.html, page.finalUrl, options)
                    // Если 200-OK страница оказалась пустой SPA, пробуем официальную AMP-версию,
                    // объявленную самим издателем в `<link rel="amphtml">`.
                    if (extracted == null || extracted.contentText.length < MIN_CHARS) {
                        val ampUrl = ArticleExtractor.ampUrlOf(page.html, page.finalUrl)
                        if (ampUrl != null) {
                            val ampPage = fetcher.fetch(ampUrl)
                            if (ampPage is PageFetcher.Result.Ok) {
                                val ampExtracted = ArticleExtractor.extract(ampPage.html, ampPage.finalUrl, options)
                                if (ampExtracted != null &&
                                    ampExtracted.contentText.length > (extracted?.contentText?.length ?: 0)
                                ) {
                                    extracted = ampExtracted
                                }
                            }
                        }
                    }
                    if (extracted == null) {
                        return@withContext Outcome.Failure("Не удалось выделить текст статьи")
                    }
                    if (extracted.contentText.length < MIN_CHARS) {
                        return@withContext Outcome.Failure("На странице не нашлось текста статьи")
                    }
                    val saved = repository.saveFullText(articleId, extracted)
                    if (!saved) Outcome.Failure("Не удалось сохранить текст") else
                        Outcome.Ok(extracted.contentText.length, extracted.images.size)
                }
            }
        }

    companion object {
        /** Меньше этого числа знаков — считаем, что текст не извлёкся. */
        const val MIN_CHARS = 200
    }
}
