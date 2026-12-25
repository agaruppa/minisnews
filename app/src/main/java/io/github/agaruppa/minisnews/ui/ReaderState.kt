package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.App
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
            )
            if (!article.isRead) {
                app.feedRepository.setRead(articleId, true)
                _ui.update { it.copy(isRead = true) }
            }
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
