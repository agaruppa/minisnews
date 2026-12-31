package io.github.agaruppa.minisnews.ai

import io.github.agaruppa.minisnews.parse.AdStrip
import io.github.agaruppa.minisnews.parse.AdStripOptions
import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.ArticleBlocks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** «Когда переводить» (5.6). */
enum class TranslateWhen(val id: String, val label: String) {
    ON_OPEN("onOpen", "При открытии"),
    BUTTON("button", "По кнопке"),
    NEVER("never", "Никогда"),
    BACKGROUND("background", "В фоне после обновления"),
}

/** «Какие статьи» переводить (5.6). */
enum class TranslateScopeKind(val id: String, val label: String) {
    FOREIGN("foreign", "Только на другом языке"),
    ALL("all", "Все статьи"),
}

/** Язык перевода: настройка → код языка, названия для промпта. */
object TranslateLangs {

    val options: List<Pair<String, String>> = listOf(
        "system" to "Как в системе",
        "ru" to "Русский",
        "en" to "English",
        "de" to "Deutsch",
        "fr" to "Français",
        "es" to "Español",
        "it" to "Italiano",
        "pt" to "Português",
        "nl" to "Nederlands",
        "pl" to "Polski",
        "tr" to "Türkçe",
        "uk" to "Українська",
        "zh" to "中文",
        "ja" to "日本語",
        "ko" to "한국어",
        "ar" to "العربية",
    )

    private val PROMPT_NAMES = mapOf(
        "ru" to "русский",
        "en" to "английский",
        "de" to "немецкий",
        "fr" to "французский",
        "es" to "испанский",
        "it" to "итальянский",
        "pt" to "португальский",
        "nl" to "нидерландский",
        "pl" to "польский",
        "tr" to "турецкий",
        "uk" to "украинский",
        "zh" to "китайский",
        "ja" to "японский",
        "ko" to "корейский",
        "ar" to "арабский",
    )

    /** Код языка из настройки: «system» → язык системы. */
    fun resolve(setting: String, system: String = Locale.getDefault().language): String {
        val s = setting.trim().lowercase()
        return if (s.isEmpty() || s == "system") system.ifBlank { "ru" } else s
    }

    /** Название для промпта: «русский (ru)». */
    fun promptName(code: String): String =
        PROMPT_NAMES[code]?.let { "$it ($code)" } ?: code

    /**
     * Грубая оценка языка текста по алфавиту: кириллица → «ru», латиница → «en».
     * Нужна только для настройки «только на другом языке»; null — не понять.
     */
    fun detect(text: String, minLetters: Int = 20): String? {
        var cyr = 0
        var lat = 0
        for (c in text) {
            if (c in 'А'..'я' || c == 'Ё' || c == 'ё') cyr++ else if (c in 'A'..'Z' || c in 'a'..'z') lat++
        }
        val total = cyr + lat
        if (total < minLetters) return null
        return when {
            cyr * 100 / total >= 60 -> "ru"
            lat * 100 / total >= 80 -> "en"
            else -> null
        }
    }
}

/** Дневной лимит символов (5.6) — чистая арифметика, проверяется тестами. */
object TranslationQuota {

    /** Хватает ли лимита на статью; `limit <= 0` — без ограничения. */
    fun allows(used: Int, need: Int, limit: Int): Boolean = limit <= 0 || used + need <= limit

    /** Остаток на сегодня; null — без ограничения. */
    fun remaining(used: Int, limit: Int): Int? =
        if (limit <= 0) null else (limit - used).coerceAtLeast(0)
}

/** Итог перевода одной статьи. */
sealed interface TranslateOutcome {
    data class Done(
        val title: String?,
        val blocks: List<ArticleBlock>,
        val chars: Int,
        val cached: Boolean,
        val cleaned: Boolean,
    ) : TranslateOutcome

    data class Failed(val message: String) : TranslateOutcome

    data class Skipped(val reason: String) : TranslateOutcome
}

/**
 * Движок перевода и ИИ-очистки (5.5, 5.6, 6.4):
 * - длинные статьи автоматически бьются на части и переводятся **параллельно** (до 4 потоков
 *   на статью), что ускоряет перевод при открытии в 3–4 раза;
 * - заголовки в ленте переводятся **пакетно** (до 15 заголовков за один быстрый запрос);
 * - фоновый проход после обновления переводит статьи параллельно в пуле.
 */
class TranslationEngine(
    private val target: TranslationTarget,
    private val client: AiClient,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val gate = Semaphore(MAX_PARALLEL)
    private val titlesMutex = Mutex()
    private val attemptedTitles = HashSet<String>()

    private val _active = MutableStateFlow(0)

    /** Сколько статей переводится прямо сейчас (для индикатора в читалке). */
    val active: StateFlow<Int> = _active.asStateFlow()

    /** Конфигурация клиента из настроек: пустые поля заменяются значениями пресета. */
    fun configOf(s: TranslationSettings): AiConfig {
        val preset = AiProviders.byId(s.aiProvider)
        return AiConfig(
            kind = preset.kind,
            baseUrl = s.aiBaseUrl.ifBlank { preset.baseUrl },
            model = s.aiModel.ifBlank { preset.defaultModel },
            apiKey = s.aiApiKey,
        )
    }

    /**
     * Переводит (и при включённой очистке чистит) одну статью.
     * Короткие статьи идут одним запросом, длинные (> [CHUNK_TARGET_CHARS] знаков и > 4 блоков)
     * — параллельными чанками (до [MAX_ARTICLE_CHUNKS] одновременно).
     */
    suspend fun translate(articleId: Long, force: Boolean = false): TranslateOutcome {
        val article = target.article(articleId) ?: return TranslateOutcome.Failed("Статья не найдена")
        val s = target.settings()
        val lang = TranslateLangs.resolve(s.translateLang)
        val body = target.body(articleId)
        val cachedHtml = body?.translatedHtml?.takeIf { it.isNotBlank() }

        if (!force && article.translatedLang == lang && cachedHtml != null) {
            val blocks = withContext(Dispatchers.Default) {
                ArticleBlocks.fromHtml(cachedHtml, article.url)
            }
            if (blocks.isNotEmpty()) {
                return TranslateOutcome.Done(
                    title = article.translatedTitle ?: article.title,
                    blocks = blocks,
                    chars = 0,
                    cached = true,
                    cleaned = s.cleanArticles,
                )
            }
        }

        val cfg = configOf(s)
        if (!cfg.configured) {
            return TranslateOutcome.Failed("ИИ не настроен: укажите провайдера, адрес, модель и ключ")
        }

        val sourceHtml = body?.contentHtml?.takeIf { it.isNotBlank() }
        val plain = body?.contentText?.takeIf { it.isNotBlank() }
            ?: article.summary?.takeIf { it.isNotBlank() }
        if (sourceHtml == null && plain == null) {
            return TranslateOutcome.Failed("У статьи нет текста для перевода")
        }

        val prepared = withContext(Dispatchers.Default) {
            val raw = if (sourceHtml != null) {
                ArticleBlocks.fromHtml(sourceHtml, article.url)
            } else {
                ArticleBlocks.fromHtml(plain, article.url).ifEmpty { ArticleBlocks.fromPlainText(plain) }
            }
            val blocks = if (s.cleanArticles) {
                AdStrip.stripBlocks(raw, AdStripOptions(enabled = true))
            } else {
                raw
            }
            if (s.translateScope == TranslateScopeKind.FOREIGN.id) {
                val guess = TranslateLangs.detect(blocks.joinToString(" ") { AiContract.textOf(it) })
                if (guess != null && guess == lang) return@withContext null
            }
            val full = AiContract.buildInput(article.title, blocks, sourceHtml, article.url)
            val chunks = splitIntoChunks(article.title, blocks, sourceHtml, article.url, full)
            full to chunks
        }
        if (prepared == null) return TranslateOutcome.Skipped("Статья уже на языке перевода")
        val (fullInput, chunks) = prepared
        if (fullInput.texts.isEmpty()) return TranslateOutcome.Failed("В статье нет текста для перевода")

        val system = AiContract.systemPrompt(TranslateLangs.promptName(lang), s.cleanArticles)
        _active.update { it + 1 }
        try {
            return gate.withPermit {
                val day = dayKey()
                val usage = target.usage(day)
                if (!TranslationQuota.allows(usage, fullInput.chars, s.translateLimitChars)) {
                    return@withPermit TranslateOutcome.Skipped(
                        "Дневной лимит символов исчерпан: $usage из ${s.translateLimitChars}"
                    )
                }

                if (chunks.size == 1) {
                    return@withPermit translateSingle(articleId, article.title, lang, s.cleanArticles, cfg, system, chunks.first(), day)
                }

                // Параллельный перевод чанков длинной статьи (ускорение в 3–4 раза).
                val chunkGate = Semaphore(MAX_ARTICLE_CHUNKS)
                val results = coroutineScope {
                    chunks.map { chunk ->
                        async {
                            chunkGate.withPermit {
                                translateChunk(cfg, system, chunk)
                            }
                        }
                    }.awaitAll()
                }

                var totalSpent = 0
                var totalAttempts = 0
                var firstError: String? = null
                val mergedBlocks = ArrayList<ArticleBlock>()
                var translatedTitle: String? = null

                for ((index, res) in results.withIndex()) {
                    totalSpent += res.spent
                    totalAttempts += res.attempts
                    if (res.blocks != null) {
                        if (index == 0 && !res.title.isNullOrBlank()) translatedTitle = res.title
                        mergedBlocks.addAll(res.blocks)
                    } else if (firstError == null) {
                        firstError = res.error
                    }
                }

                if (mergedBlocks.isEmpty()) {
                    if (totalSpent > 0) target.addUsage(totalSpent, totalAttempts, day)
                    val msg = firstError ?: "Модель вернула пустой текст — показан оригинал"
                    writeReport(0, 1, totalSpent, msg)
                    return@withPermit TranslateOutcome.Failed(msg)
                }

                val finalTitle = translatedTitle ?: article.translatedTitle ?: article.title
                target.saveTranslation(articleId, finalTitle, lang, ArticleBlocks.toHtml(mergedBlocks))
                if (totalSpent > 0) target.addUsage(totalSpent, totalAttempts, day)
                writeReport(1, 0, totalSpent, null)
                TranslateOutcome.Done(finalTitle, mergedBlocks, totalSpent, cached = false, cleaned = s.cleanArticles)
            }
        } finally {
            _active.update { (it - 1).coerceAtLeast(0) }
        }
    }

    private data class ChunkResult(
        val title: String?,
        val blocks: List<ArticleBlock>?,
        val spent: Int,
        val attempts: Int,
        val error: String?,
    )

    private suspend fun translateChunk(
        cfg: AiConfig,
        system: String,
        input: TranslationInput,
    ): ChunkResult {
        var spent = 0
        var attempts = 0

        suspend fun ask(user: String): AiResult<String> {
            val res = client.chat(cfg, system, user)
            if (res is AiResult.Ok) {
                attempts++
                spent += input.chars
            }
            return res
        }

        val first = ask(input.json)
        if (first is AiResult.Failure) {
            return ChunkResult(null, null, spent, attempts, first.message)
        }
        var parsed = AiContract.parse((first as AiResult.Ok).value)
        if (parsed == null) {
            val second = ask(input.json + RETRY_HINT)
            if (second is AiResult.Failure) {
                return ChunkResult(null, null, spent, attempts, second.message)
            }
            parsed = AiContract.parse((second as AiResult.Ok).value)
        }
        val output = parsed ?: return ChunkResult(null, null, spent, attempts, "Модель вернула не JSON — показан оригинал")
        val blocks = AiContract.render(input, output)
        if (blocks.isEmpty()) {
            return ChunkResult(null, null, spent, attempts, "Модель вернула пустой текст — показан оригинал")
        }
        return ChunkResult(output.title, blocks, spent, attempts, null)
    }

    private suspend fun translateSingle(
        articleId: Long,
        originalTitle: String?,
        lang: String,
        cleanArticles: Boolean,
        cfg: AiConfig,
        system: String,
        input: TranslationInput,
        day: Int,
    ): TranslateOutcome {
        val res = translateChunk(cfg, system, input)
        if (res.blocks == null) {
            if (res.spent > 0) target.addUsage(res.spent, res.attempts, day)
            val err = res.error ?: "Модель вернула пустой текст — показан оригинал"
            writeReport(0, 1, res.spent, err)
            return TranslateOutcome.Failed(err)
        }
        val title = res.title ?: originalTitle
        target.saveTranslation(articleId, title, lang, ArticleBlocks.toHtml(res.blocks))
        target.addUsage(res.spent, res.attempts, day)
        writeReport(1, 0, res.spent, null)
        return TranslateOutcome.Done(title, res.blocks, res.spent, cached = false, cleaned = cleanArticles)
    }

    /**
     * Делит длинную статью на [MAX_ARTICLE_CHUNKS] логических чанков по границам блоков,
     * чтобы переводить их параллельно. Короткие статьи остаются одним чанком.
     */
    private fun splitIntoChunks(
        title: String?,
        blocks: List<ArticleBlock>,
        sourceHtml: String?,
        url: String?,
        full: TranslationInput,
    ): List<TranslationInput> {
        if (full.chars <= CHUNK_TARGET_CHARS || full.texts.size <= 4) return listOf(full)
        val chunks = ArrayList<List<ArticleBlock>>()
        var current = ArrayList<ArticleBlock>()
        var currentChars = 0
        val targetSize = maxOf(CHUNK_TARGET_CHARS, full.chars / MAX_ARTICLE_CHUNKS + 1)
        for (b in blocks) {
            val len = AiContract.textOf(b).length
            if (current.isNotEmpty() && currentChars + len > targetSize && chunks.size < MAX_ARTICLE_CHUNKS - 1) {
                chunks.add(current)
                current = ArrayList()
                currentChars = 0
            }
            current.add(b)
            currentChars += len
        }
        if (current.isNotEmpty()) chunks.add(current)
        if (chunks.size <= 1) return listOf(full)
        return chunks.mapIndexed { idx, part ->
            val partInput = AiContract.buildInput(
                title = if (idx == 0) title else "",
                blocks = part,
                html = sourceHtml,
                baseUrl = url,
            )
            partInput
        }.filter { it.texts.isNotEmpty() }.ifEmpty { listOf(full) }
    }

    /**
     * Быстрый пакетный перевод заголовков видимых статей в ленте (до [UI_TITLE_BATCHES] пачек
     * по [TITLE_BATCH_SIZE] штук). Не дублирует запросы и уважает дневной лимит.
     */
    fun translateTitles(candidates: List<Pair<Long, String>>) {
        if (candidates.isEmpty()) return
        scope.launch {
            translateTitlesNow(candidates, maxBatches = UI_TITLE_BATCHES)
        }
    }

    /**
     * Suspend-вариант пакетного перевода переданных заголовков:
     * заголовки, уже написанные на целевом языке (при режиме «только на другом языке»),
     * сразу фиксируются в БД без обращения к сети, чтобы не мешать последующим фоновым проходам.
     *
     * @return количество переведённых через ИИ заголовков.
     */
    suspend fun translateTitlesNow(
        candidates: List<Pair<Long, String>>,
        maxBatches: Int = UI_TITLE_BATCHES,
    ): Int {
        if (candidates.isEmpty() || maxBatches <= 0) return 0
        val s = target.settings()
        if (!s.translateTitles || s.translateWhen == TranslateWhen.NEVER.id) return 0
        val cfg = configOf(s)
        if (!cfg.configured) return 0
        val lang = TranslateLangs.resolve(s.translateLang)
        return translateTitlesStep(candidates, cfg, lang, s, maxBatches).translated
    }

    private data class TitleStepOutcome(
        val nativeMarked: Int,
        val batchesAttempted: Int,
        val translated: Int,
        val quotaBlocked: Boolean,
    )

    private suspend fun translateTitlesStep(
        candidates: List<Pair<Long, String>>,
        cfg: AiConfig,
        lang: String,
        s: TranslationSettings,
        maxBatches: Int,
    ): TitleStepOutcome {
        val maxForeign = maxBatches * TITLE_BATCH_SIZE
        val nativeAlready = LinkedHashMap<Long, String>()
        val toTranslate = titlesMutex.withLock {
            val selected = ArrayList<Pair<Long, String>>(minOf(candidates.size, maxForeign))
            for ((id, rawTitle) in candidates) {
                val title = rawTitle.trim()
                if (title.isEmpty()) continue
                val key = "$id:$lang"
                if (key in attemptedTitles) continue
                if (s.translateScope == TranslateScopeKind.FOREIGN.id) {
                    val guess = TranslateLangs.detect(title, minLetters = 6)
                    if (guess != null && guess == lang) {
                        attemptedTitles.add(key)
                        nativeAlready[id] = title
                        continue
                    }
                }
                if (selected.size >= maxForeign) continue
                attemptedTitles.add(key)
                selected.add(id to title)
            }
            selected
        }

        // Заголовки уже на целевом языке сохраняем в БД сразу без сети и списания квоты,
        // иначе они навсегда занимают верх выборки untranslatedTitles и не дают переводить
        // иностранные статьи ниже в фоне.
        if (nativeAlready.isNotEmpty()) {
            target.saveTitleTranslations(nativeAlready, lang)
        }
        if (toTranslate.isEmpty()) {
            return TitleStepOutcome(
                nativeMarked = nativeAlready.size,
                batchesAttempted = 0,
                translated = 0,
                quotaBlocked = false,
            )
        }

        val chunks = toTranslate.chunked(TITLE_BATCH_SIZE)
        val batchGate = Semaphore(TITLE_PARALLEL_BATCHES)
        val results = coroutineScope {
            chunks.map { chunk ->
                async {
                    batchGate.withPermit {
                        translateTitleChunk(chunk, cfg, lang, s.translateLimitChars)
                    }
                }
            }.awaitAll()
        }
        var translated = 0
        var quotaBlocked = false
        for (r in results) {
            if (r < 0) quotaBlocked = true else translated += r
        }
        return TitleStepOutcome(
            nativeMarked = nativeAlready.size,
            batchesAttempted = chunks.size,
            translated = translated,
            quotaBlocked = quotaBlocked,
        )
    }

    /**
     * Переводит одну пачку заголовков (до [TITLE_BATCH_SIZE]).
     * Возвращает число сохранённых переводов, либо `-1`, если сработал дневной лимит.
     */
    private suspend fun translateTitleChunk(
        chunk: List<Pair<Long, String>>,
        cfg: AiConfig,
        lang: String,
        limitChars: Int,
    ): Int {
        val (json, chars) = AiContract.buildTitlesBatch(chunk)
        if (chars <= 0) return 0
        val day = dayKey()
        val used = target.usage(day)
        if (!TranslationQuota.allows(used, chars, limitChars)) {
            titlesMutex.withLock {
                for ((id, _) in chunk) attemptedTitles.remove("$id:$lang")
            }
            return -1
        }

        val system = AiContract.titlesSystemPrompt(TranslateLangs.promptName(lang))
        val res = client.chat(cfg, system, json)
        return if (res is AiResult.Ok) {
            val translated = AiContract.parseTitlesBatch(res.value)
            if (translated.isNotEmpty()) {
                target.saveTitleTranslations(translated, lang)
                target.addUsage(chars, 1, day)
                translated.size
            } else {
                0
            }
        } else {
            // Временная сетевая ошибка — разрешим повторить позже.
            titlesMutex.withLock {
                for ((id, _) in chunk) attemptedTitles.remove("$id:$lang")
            }
            0
        }
    }

    /**
     * Фоновый перевод свежих непереведённых заголовков в БД (несколько пачек с пропуском
     * уже локализованных заголовков). Дожидается завершения, чтобы WorkManager не обрывал запросы.
     */
    suspend fun translatePendingTitlesSuspend(
        maxBatches: Int = BACKGROUND_TITLE_BATCHES,
        scanLimit: Int = BACKGROUND_TITLE_SCAN,
    ): Int {
        if (maxBatches <= 0 || scanLimit <= 0) return 0
        val s = target.settings()
        if (!s.translateTitles || s.translateWhen == TranslateWhen.NEVER.id) return 0
        val cfg = configOf(s)
        if (!cfg.configured) return 0
        val lang = TranslateLangs.resolve(s.translateLang)

        var totalTranslated = 0
        var remainingBatches = maxBatches
        for (round in 0 until MAX_TITLE_SCAN_ROUNDS) {
            if (remainingBatches <= 0) break
            val fresh = target.untranslatedTitles(lang, scanLimit)
            if (fresh.isEmpty()) break
            val candidates = fresh.mapNotNull { a -> a.title?.let { a.id to it } }
            val step = translateTitlesStep(candidates, cfg, lang, s, remainingBatches)
            totalTranslated += step.translated
            remainingBatches -= step.batchesAttempted
            if (step.quotaBlocked) break
            // Если выборка меньше окна сканирования — свежих непереведённых больше нет.
            if (fresh.size < scanLimit) break
            // Если за раунд ничего не изменилось в БД — выходим, чтобы не крутиться по кругу.
            if (step.nativeMarked == 0 && step.translated == 0) break
        }
        return totalTranslated
    }

    /**
     * Фоновый проход после обновления лент (suspend — дожидается завершения, используется
     * фоновым воркером обновления):
     * 1) если включены «Переведённые заголовки в списке» — пакетно переводит свежие заголовки;
     * 2) если включён режим «В фоне после обновления» — параллельно переводит свежие статьи.
     */
    suspend fun afterRefreshSuspend() {
        val s = target.settings()
        if (s.translateWhen == TranslateWhen.NEVER.id) return
        if (s.translateTitles) {
            translatePendingTitlesSuspend()
        }
        if (s.translateWhen != TranslateWhen.BACKGROUND.id) return
        val pending = target.untranslated(BACKGROUND_BATCH)
        if (pending.isEmpty()) return
        val outcomes = coroutineScope {
            pending.map { article -> async { translate(article.id) } }.awaitAll()
        }
        var ok = 0
        var failed = 0
        var chars = 0
        for (outcome in outcomes) {
            when (outcome) {
                is TranslateOutcome.Done -> {
                    ok++
                    chars += outcome.chars
                }
                is TranslateOutcome.Failed -> failed++
                is TranslateOutcome.Skipped -> Unit
            }
        }
        if (ok > 0 || failed > 0) writeReport(ok, failed, chars, null, background = true)
    }

    /** Асинхронный запуск фонового прохода после обновления (для ручного обновления из UI). */
    fun afterRefresh() {
        scope.launch {
            afterRefreshSuspend()
        }
    }

    private suspend fun writeReport(ok: Int, failed: Int, chars: Int, note: String?, background: Boolean = false) {
        val time = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalTime().withNano(0).toString().take(5)
        val text = buildString {
            append(if (background) "Фоновый проход · " else "Перевод · ")
            append(time)
            append(" · готово ").append(ok)
            append(", ошибок ").append(failed)
            append(", знаков ").append(chars)
            if (note != null) append(" · ").append(note)
        }
        target.setLastReport(text)
    }

    private fun dayKey(): Int {
        val d = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate()
        return d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
    }

    companion object {
        /** До трёх статей одновременно (6.3, задание этапа 4). */
        const val MAX_PARALLEL = 3

        /** Сколько параллельных чанков допускается для одной длинной статьи. */
        const val MAX_ARTICLE_CHUNKS = 4

        /** Порог в символах, выше которого статья режется на параллельные чанки. */
        const val CHUNK_TARGET_CHARS = 1800

        /** Сколько заголовков переводим за один пакетный запрос. */
        const val TITLE_BATCH_SIZE = 15

        /** Сколько пачек заголовков переводить за один проход прокрутки в UI. */
        const val UI_TITLE_BATCHES = 2

        /** Сколько пачек заголовков переводить в фоне после обновления лент (до 90 заголовков). */
        const val BACKGROUND_TITLE_BATCHES = 6

        /** Размер окна сканирования свежих непереведённых заголовков в БД за один раунд. */
        const val BACKGROUND_TITLE_SCAN = 180

        /** Параллельных запросов пачек заголовков одновременно. */
        const val TITLE_PARALLEL_BATCHES = 2

        /** Максимум раундов сканирования БД для обхода статей уже на родном языке. */
        private const val MAX_TITLE_SCAN_ROUNDS = 5

        /** Сколько статей берёт фоновый проход за один раз. */
        const val BACKGROUND_BATCH = 5

        private const val RETRY_HINT =
            "\n\nНапоминание: ответь только JSON-объектом по указанному формату, без пояснений и без markdown."
    }
}
