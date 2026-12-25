package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.App
import io.github.agaruppa.minisnews.data.FullTextService
import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.ArticleBlocks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Данные читалки (3.2). */
data class ReaderUi(
    val loading: Boolean = true,
    val found: Boolean = true,
    val title: String? = null,
    val feedTitle: String? = null,
    val author: String? = null,
    val publishedAt: Long = 0,
    val url: String? = null,
    val isStarred: Boolean = false,
    val isRead: Boolean = false,
    val blocks: List<ArticleBlock> = emptyList(),
    val plainFallback: String? = null,
    /** Полный текст уже в article_bodies (из ленты или загружен с сайта). */
    val contentLoaded: Boolean = false,
    /** Идёт загрузка полного текста с сайта. */
    val loadingFullText: Boolean = false,
    /** Ошибка загрузки полного текста (показывается в читалке). */
    val fullTextError: String? = null,
    /** Кнопку «Загрузить полный текст» есть смысл показывать. */
    val canLoadFullText: Boolean = false,
)

/**
 * Читалка: грузит статью и её тело, HTML → блоки (jsoup, без WebView),
 * при открытии автоматически помечает статью прочитанной.
 */
class ReaderState(private val app: App, private val articleId: Long) {

    private val _ui = MutableStateFlow(ReaderUi())
    val ui: StateFlow<ReaderUi> = _ui.asStateFlow()

    private var started = false

    fun load() {
        if (started) return
        started = true
        app.appScope.launch {
            val article = app.feedRepository.article(articleId)
            if (article == null) {
                _ui.value = ReaderUi(loading = false, found = false)
                return@launch
            }
            val feed = app.feedRepository.feed(article.feedId)
            val body = app.feedRepository.body(articleId)
            val html = body?.contentHtml?.takeIf { it.isNotBlank() }
            val source = html ?: article.summary
            val blocks = withContext(Dispatchers.Default) {
                ArticleBlocks.fromHtml(source, article.url)
            }
            _ui.value = ReaderUi(
                loading = false,
                found = true,
                title = article.title,
                feedTitle = feed?.title?.takeIf { it.isNotBlank() } ?: feed?.url,
                author = article.author,
                publishedAt = article.publishedAt,
                url = article.url,
                isStarred = article.isStarred,
                isRead = article.isRead,
                blocks = blocks,
                plainFallback = body?.contentText?.takeIf { blocks.isEmpty() && it.isNotBlank() },
                contentLoaded = article.contentLoaded,
                canLoadFullText = !article.contentLoaded && !article.url.isNullOrBlank(),
            )
            if (!article.isRead) {
                app.feedRepository.setRead(articleId, true)
                _ui.update { it.copy(isRead = true) }
            }
            // Автозагрузка полного текста — только если включена в настройках (по умолчанию выкл).
            if (!article.contentLoaded && !article.url.isNullOrBlank() &&
                app.settings.current().autoloadFullText
            ) {
                loadFullText()
            }
        }
    }

    /**
     * «Загрузить полный текст» (4.3): страница по URL статьи → экстрактор → AdStrip → БД,
     * после чего читалка перечитывает тело из БД. Повторное открытие статьи берёт готовый
     * текст из `article_bodies` и в сеть не идёт.
     */
    fun loadFullText() {
        if (_ui.value.loadingFullText) return
        _ui.update { it.copy(loadingFullText = true, fullTextError = null) }
        app.appScope.launch {
            when (val outcome = app.fullTextService.load(articleId)) {
                is FullTextService.Outcome.Ok -> {
                    reloadBody()
                    _ui.update { it.copy(loadingFullText = false, fullTextError = null) }
                }

                FullTextService.Outcome.NoUrl ->
                    _ui.update { it.copy(loadingFullText = false, fullTextError = "У статьи нет адреса") }

                is FullTextService.Outcome.Failure ->
                    _ui.update { it.copy(loadingFullText = false, fullTextError = outcome.message) }
            }
        }
    }

    /** Перечитывает тело статьи из БД (после загрузки полного текста). */
    private suspend fun reloadBody() {
        val article = app.feedRepository.article(articleId) ?: return
        val body = app.feedRepository.body(articleId)
        val html = body?.contentHtml?.takeIf { it.isNotBlank() }
        val blocks = withContext(Dispatchers.Default) {
            ArticleBlocks.fromHtml(html ?: article.summary, article.url)
        }
        _ui.update {
            it.copy(
                contentLoaded = article.contentLoaded,
                canLoadFullText = !article.contentLoaded && !article.url.isNullOrBlank(),
                blocks = blocks,
                plainFallback = body?.contentText?.takeIf { blocks.isEmpty() && it.isNotBlank() },
            )
        }
    }

    fun toggleStar() {
        val now = !_ui.value.isStarred
        _ui.update { it.copy(isStarred = now) }
        app.appScope.launch { app.feedRepository.setStarred(articleId, now) }
    }

    fun toggleRead() {
        val now = !_ui.value.isRead
        _ui.update { it.copy(isRead = now) }
        app.appScope.launch { app.feedRepository.setRead(articleId, now) }
    }
}
