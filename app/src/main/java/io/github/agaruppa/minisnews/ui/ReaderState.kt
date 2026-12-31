package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.ai.TranslateOutcome
import io.github.agaruppa.minisnews.ai.TranslateLangs
import io.github.agaruppa.minisnews.ai.TranslateWhen
import io.github.agaruppa.minisnews.ai.TranslationEngine
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.FullTextService
import io.github.agaruppa.minisnews.data.SettingsRepository
import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.ArticleBlocks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Тема чтения (5.3). */
object ReaderTheme {
    const val APP = "app"
    const val LIGHT = "light"
    const val DARK = "dark"
    const val SEPIA = "sepia"
}

/** Начертание текста статьи (5.3): своих шрифтов в проекте нет — системные. */
object ReaderFont {
    const val NORMAL = "normal"
    const val BOLD = "bold"
    const val MONO = "mono"
}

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

    // --- перевод и ИИ-очистка (этап 4) ---
    /** Переведённый заголовок (кэш статьи). */
    val translatedTitle: String? = null,
    /** Язык перевода в кэше. */
    val translatedLang: String? = null,
    /** Переведённые блоки (кэш статьи). */
    val translatedBlocks: List<ArticleBlock> = emptyList(),
    /** Что показывать: false — оригинал, true — перевод. */
    val showTranslation: Boolean = false,
    /** Перевод уже есть (кэш или свежий). */
    val hasTranslation: Boolean = false,
    val translating: Boolean = false,
    /** Ошибка перевода (показывается в читалке). */
    val translateError: String? = null,
    /** Короткое уведомление: «Готово», «Битый JSON — показан оригинал» и т. п. */
    val translateNotice: String? = null,
    /** «Когда переводить» из настроек — от него зависит автозапуск. */
    val translateWhen: String = TranslateWhen.BUTTON.id,
    /** «Очищать статьи» — подпись кнопки перевода. */
    val cleanArticles: Boolean = true,

    // --- вид читалки (5.3, 5.4) ---
    val fontMode: String = ReaderFont.NORMAL,
    val fontSizePercent: Int = 100,
    val lineHeightPercent: Int = 100,
    val marginsDp: Int = 16,
    val readerTheme: String = ReaderTheme.APP,
    val showImages: Boolean = true,
    val horizontalScroll: Boolean = false,
    val reduceMotion: Boolean = false,

    // --- жесты читалки (этап 6a) ---
    /** Значение настройки `reader_swipe_up` (свайп вверх в области текста). */
    val swipeUp: String = SwipeValues.PREVIOUS,
    /** Значение настройки `reader_swipe_down` (свайп вниз в области текста). */
    val swipeDown: String = SwipeValues.NEXT,
    /** Горизонтальные свайпы читалки (влево / вправо). */
    val swipeLeft: String = SwipeValues.NEXT,
    val swipeRight: String = SwipeValues.BACK,
)

/**
 * Читалка: грузит статью и её тело, HTML → блоки (jsoup, без WebView),
 * при открытии автоматически помечает статью прочитанной.
 *
 * Зависимости — явными параметрами (composition root `App` собирает их в `ReaderScreen`).
 */
class ReaderState(
    private val repo: FeedRepository,
    private val settings: SettingsRepository,
    private val fullTextService: FullTextService,
    private val translationEngine: TranslationEngine,
    private val scope: CoroutineScope,
    private val articleId: Long,
) {

    private val _ui = MutableStateFlow(ReaderUi())
    val ui: StateFlow<ReaderUi> = _ui.asStateFlow()

    private var started = false

    /** Задача перевода: её отменяет закрытие читалки (ТЗ §4.4). */
    private var translateJob: Job? = null

    fun load() {
        if (started) return
        started = true
        scope.launch {
            val article = repo.article(articleId)
            if (article == null) {
                _ui.value = ReaderUi(loading = false, found = false)
                return@launch
            }
            val feed = repo.feed(article.feedId)
            val body = repo.body(articleId)
            val html = body?.contentHtml?.takeIf { it.isNotBlank() }
            val blocks = withContext(Dispatchers.Default) {
                if (html != null) {
                    ArticleBlocks.fromHtml(html, article.url)
                } else {
                    ArticleBlocks.fromPlainText(article.summary)
                }
            }
            val prefs = settings.current()
            val bodyTextLen = body?.contentText?.length ?: 0
            val effectivelyLoaded = article.contentLoaded &&
                (article.cleanedAt != null || bodyTextLen >= FeedRepository.MIN_FULL_CONTENT_CHARS)
            val plainFallback = if (blocks.isEmpty()) {
                body?.contentText?.takeIf { it.isNotBlank() }
                    ?: article.summary?.takeIf { it.isNotBlank() }
            } else {
                null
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
                plainFallback = plainFallback,
                contentLoaded = effectivelyLoaded,
                canLoadFullText = !effectivelyLoaded && !article.url.isNullOrBlank(),
                fontMode = prefs.readerFont,
                fontSizePercent = prefs.readerFontSize,
                lineHeightPercent = prefs.readerLineHeight,
                marginsDp = prefs.readerMargins,
                readerTheme = prefs.readerTheme,
                showImages = prefs.readerImages,
                horizontalScroll = prefs.readerHorizontalScroll,
                reduceMotion = prefs.reduceMotion,
                swipeUp = prefs.readerSwipeUp,
                swipeDown = prefs.readerSwipeDown,
                swipeLeft = prefs.readerSwipeLeft,
                swipeRight = prefs.readerSwipeRight,
            )
            val targetLang = TranslateLangs.resolve(prefs.translateLang)
            // Кэш показываем только если он на нужном языке: после смены языка
            // перевода старая версия не подсовывается.
            val cachedHtml = body?.translatedHtml
                ?.takeIf { it.isNotBlank() && article.translatedLang == targetLang }
            val translatedBlocks = if (cachedHtml != null) {
                withContext(Dispatchers.Default) { ArticleBlocks.fromHtml(cachedHtml, article.url) }
            } else {
                emptyList()
            }
            val hasTranslation = translatedBlocks.isNotEmpty()
            _ui.update {
                it.copy(
                    translatedTitle = article.translatedTitle,
                    translatedLang = article.translatedLang,
                    translatedBlocks = translatedBlocks,
                    hasTranslation = hasTranslation,
                    showTranslation = hasTranslation,
                    translateWhen = prefs.translateWhen,
                    cleanArticles = prefs.cleanArticles,
                )
            }
            if (!article.isRead) {
                repo.setRead(articleId, true)
                _ui.update { it.copy(isRead = true) }
            }
            // Автозагрузка полного текста идёт ДО автоперевода «при открытии»:
            // иначе ИИ переведёт короткий сниппет из ленты, пока грузится полная статья.
            val needFullText = !effectivelyLoaded && !article.url.isNullOrBlank() && prefs.autoloadFullText
            if (needFullText) {
                loadFullTextSync()
            }
            // «При открытии» — переводим сразу, если перевода ещё нет (5.6).
            if (!hasTranslation && prefs.translateWhen == TranslateWhen.ON_OPEN.id) {
                translate()
            }
        }
    }

    /** Синхронный (suspend) шаг загрузки полного текста — для последовательного вызова в load(). */
    private suspend fun loadFullTextSync() {
        if (_ui.value.loadingFullText) return
        _ui.update { it.copy(loadingFullText = true, fullTextError = null) }
        when (val outcome = fullTextService.load(articleId)) {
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

    /**
     * «Загрузить полный текст» (4.3): страница по URL статьи → экстрактор → AdStrip → БД,
     * после чего читалка перечитывает тело из БД. Повторное открытие статьи берёт готовый
     * текст из `article_bodies` и в сеть не идёт.
     */
    fun loadFullText(force: Boolean = false) {
        if (_ui.value.loadingFullText) return
        _ui.update { it.copy(loadingFullText = true, fullTextError = null) }
        scope.launch {
            when (val outcome = fullTextService.load(articleId, force = force)) {
                is FullTextService.Outcome.Ok -> {
                    reloadBody(switchToOriginal = true)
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
    private suspend fun reloadBody(switchToOriginal: Boolean = false) {
        val article = repo.article(articleId) ?: return
        val body = repo.body(articleId)
        val html = body?.contentHtml?.takeIf { it.isNotBlank() }
        val blocks = withContext(Dispatchers.Default) {
            if (html != null) {
                ArticleBlocks.fromHtml(html, article.url)
            } else {
                ArticleBlocks.fromPlainText(article.summary)
            }
        }
        val plainFallback = if (blocks.isEmpty()) {
            body?.contentText?.takeIf { it.isNotBlank() }
                ?: article.summary?.takeIf { it.isNotBlank() }
        } else {
            null
        }
        _ui.update {
            it.copy(
                contentLoaded = article.contentLoaded,
                canLoadFullText = !article.contentLoaded && !article.url.isNullOrBlank(),
                blocks = blocks,
                plainFallback = plainFallback,
                showTranslation = if (switchToOriginal) false else it.showTranslation,
            )
        }
    }

    /**
     * «Перевести» / «Перевести и очистить» (этап 4). Результат ложится в кэш статьи,
     * повторный вызов токенов не тратит. Битый JSON — один повтор, потом оригинал
     * с коротким уведомлением, без падения.
     */
    fun translate(force: Boolean = false) {
        if (_ui.value.translating) return
        _ui.update { it.copy(translating = true, translateError = null, translateNotice = null) }
        translateJob = scope.launch {
            try {
                when (val outcome = translationEngine.translate(articleId, force)) {
                    is TranslateOutcome.Done -> _ui.update {
                        it.copy(
                            translating = false,
                            translatedTitle = outcome.title,
                            translatedBlocks = outcome.blocks,
                            hasTranslation = true,
                            showTranslation = true,
                            translateError = null,
                            translateNotice = when {
                                outcome.cached -> "Перевод взят из кэша"
                                outcome.cleaned -> "Готово: перевод и очистка, ${outcome.chars} знаков"
                                else -> "Готово: перевод, ${outcome.chars} знаков"
                            },
                        )
                    }

                    is TranslateOutcome.Failed -> _ui.update {
                        it.copy(
                            translating = false,
                            translateError = outcome.message,
                            translateNotice = outcome.message,
                        )
                    }

                    is TranslateOutcome.Skipped -> _ui.update {
                        it.copy(translating = false, translateError = null, translateNotice = outcome.reason)
                    }
                }
            } catch (e: CancellationException) {
                // Читалку закрыли: запрос оборван, лимит не списан, экрана уже нет.
                _ui.update { it.copy(translating = false) }
                throw e
            }
        }
    }

    /**
     * Закрытие читалки (ТЗ §4.4): незавершённый перевод отменяется, чтобы запрос к модели
     * не висел в фоне и не списывал дневной лимит символов.
     */
    fun cancelTranslate() {
        translateJob?.cancel()
        translateJob = null
        if (_ui.value.translating) _ui.update { it.copy(translating = false) }
    }

    /** Переключатель «оригинал ↔ перевод» — доступен всегда, когда перевод есть. */
    fun toggleTranslation() {
        if (!_ui.value.hasTranslation) return
        _ui.update { it.copy(showTranslation = !it.showTranslation) }
    }

    fun toggleStar() {
        val now = !_ui.value.isStarred
        _ui.update { it.copy(isStarred = now) }
        scope.launch { repo.setStarred(articleId, now) }
    }

    fun toggleRead(onChanged: (Boolean) -> Unit = {}) {
        val now = !_ui.value.isRead
        _ui.update { it.copy(isRead = now) }
        onChanged(now)
        scope.launch { repo.setRead(articleId, now) }
    }
}
