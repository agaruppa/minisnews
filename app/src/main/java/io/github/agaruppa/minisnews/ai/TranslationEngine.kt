package io.github.agaruppa.minisnews.ai

import io.github.agaruppa.minisnews.data.AppSettings
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.SettingsRepository
import io.github.agaruppa.minisnews.parse.AdStrip
import io.github.agaruppa.minisnews.parse.AdStripOptions
import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.ArticleBlocks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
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
    fun detect(text: String): String? {
        var cyr = 0
        var lat = 0
        for (c in text) {
            if (c in 'А'..'я' || c == 'Ё' || c == 'ё') cyr++ else if (c in 'A'..'Z' || c in 'a'..'z') lat++
        }
        val total = cyr + lat
        if (total < 20) return null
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
 * Движок перевода и ИИ-очистки (5.5, 5.6, 6.4).
 *
 * Очередь: не больше [MAX_PARALLEL] статей одновременно (семафор). Дневной лимит символов
 * считается по фактически отправленному тексту; при исчерпании статья пропускается, а не
 * режется. Результат ложится в кэш статьи (`articles.translated_title`,
 * `article_bodies.translated_html`) — повторный запрос токенов не тратит. Битый JSON —
 * один повтор, потом отказ с показом оригинала.
 */
class TranslationEngine(
    private val repo: FeedRepository,
    private val settings: SettingsRepository,
    private val client: AiClient,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val gate = Semaphore(MAX_PARALLEL)

    private val _active = MutableStateFlow(0)

    /** Сколько статей переводится прямо сейчас (для индикатора в читалке). */
    val active: StateFlow<Int> = _active.asStateFlow()

    /** Конфигурация клиента из настроек: пустые поля заменяются значениями пресета. */
    fun configOf(s: AppSettings): AiConfig {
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
     * [force] — перевести заново, даже если в кэше уже есть перевод на этот язык.
     */
    suspend fun translate(articleId: Long, force: Boolean = false): TranslateOutcome {
        val article = repo.article(articleId) ?: return TranslateOutcome.Failed("Статья не найдена")
        val s = settings.current()
        val lang = TranslateLangs.resolve(s.translateLang)
        val body = repo.body(articleId)
        val cachedHtml = body?.translatedHtml?.takeIf { it.isNotBlank() }

        // Кэш: язык совпадает и перевод уже есть — в сеть не идём.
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
        // Тела нет — берём текстовый контент из ленты: тот же, что читалка показывает
        // через plainFallback (сначала content_text, потом summary статьи).
        val plain = body?.contentText?.takeIf { it.isNotBlank() }
            ?: article.summary?.takeIf { it.isNotBlank() }
        if (sourceHtml == null && plain == null) {
            return TranslateOutcome.Failed("У статьи нет текста для перевода")
        }

        // Разбор и чистка — Dispatchers.Default, сеть — внутри AiClient (IO).
        val input = withContext(Dispatchers.Default) {
            // HTML тела разбираем как HTML; если тела нет (или из него не вышло блоков),
            // собираем блоки из plain-text: иначе статья без article_bodies не переводится.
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
            AiContract.buildInput(article.title, blocks, sourceHtml, article.url)
        }
        if (input == null) return TranslateOutcome.Skipped("Статья уже на языке перевода")
        if (input.texts.isEmpty()) return TranslateOutcome.Failed("В статье нет текста для перевода")

        val day = dayKey()
        val usage = settings.translationUsage(day)
        if (!TranslationQuota.allows(usage.chars, input.chars, s.translateLimitChars)) {
            return TranslateOutcome.Skipped(
                "Дневной лимит символов исчерпан: ${usage.chars} из ${s.translateLimitChars}"
            )
        }

        val system = AiContract.systemPrompt(TranslateLangs.promptName(lang), s.cleanArticles)
        _active.value += 1
        try {
            return gate.withPermit {
                var spent = 0
                var attempts = 0

                suspend fun ask(user: String): AiResult<String> {
                    attempts++
                    spent += input.chars
                    return client.chat(cfg, system, user)
                }

                val first = ask(input.json)
                if (first is AiResult.Failure) {
                    settings.addTranslationUsage(spent, attempts, day)
                    writeReport(0, 1, spent, first.message)
                    return@withPermit TranslateOutcome.Failed(first.message)
                }
                var parsed = AiContract.parse((first as AiResult.Ok).value)
                if (parsed == null) {
                    // Битый JSON — один повтор, потом откат на оригинал.
                    val second = ask(input.json + RETRY_HINT)
                    if (second is AiResult.Failure) {
                        settings.addTranslationUsage(spent, attempts, day)
                        writeReport(0, 1, spent, second.message)
                        return@withPermit TranslateOutcome.Failed(second.message)
                    }
                    parsed = AiContract.parse((second as AiResult.Ok).value)
                }
                val output = parsed
                if (output == null) {
                    settings.addTranslationUsage(spent, attempts, day)
                    writeReport(0, 1, spent, "битый JSON")
                    return@withPermit TranslateOutcome.Failed("Модель вернула не JSON — показан оригинал")
                }

                val blocks = AiContract.render(input, output)
                if (blocks.isEmpty()) {
                    settings.addTranslationUsage(spent, attempts, day)
                    writeReport(0, 1, spent, "пустой ответ")
                    return@withPermit TranslateOutcome.Failed("Модель вернула пустой текст — показан оригинал")
                }
                val title = output.title ?: article.title
                repo.saveTranslation(articleId, title, lang, ArticleBlocks.toHtml(blocks))
                settings.addTranslationUsage(spent, attempts, day)
                writeReport(1, 0, spent, null)
                TranslateOutcome.Done(title, blocks, spent, cached = false, cleaned = s.cleanArticles)
            }
        } finally {
            _active.value -= 1
        }
    }

    /**
     * Фоновый проход после обновления лент (настройка «в фоне после обновления»):
     * переводит несколько свежих статей без перевода, не блокируя экран.
     */
    fun afterRefresh() {
        scope.launch {
            val s = settings.current()
            if (s.translateWhen != TranslateWhen.BACKGROUND.id) return@launch
            val pending = repo.untranslated(BACKGROUND_BATCH)
            if (pending.isEmpty()) return@launch
            var ok = 0
            var failed = 0
            var chars = 0
            for (article in pending) {
                when (val outcome = translate(article.id)) {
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
        settings.setLastTranslationReport(text)
    }

    private fun dayKey(): Int {
        val d = Instant.ofEpochMilli(clock()).atZone(zone()).toLocalDate()
        return d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
    }

    companion object {
        /** До трёх статей одновременно (6.3, задание этапа 4). */
        const val MAX_PARALLEL = 3

        /** Сколько статей берёт фоновый проход за один раз. */
        const val BACKGROUND_BATCH = 5

        private const val RETRY_HINT =
            "\n\nНапоминание: ответь только JSON-объектом по указанному формату, без пояснений и без markdown."
    }
}
