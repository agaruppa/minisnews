package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.ai.AiClient
import io.github.agaruppa.minisnews.ai.AiConfig
import io.github.agaruppa.minisnews.ai.AiProviders
import io.github.agaruppa.minisnews.ai.AiResult
import io.github.agaruppa.minisnews.ai.ChronicleEntry
import io.github.agaruppa.minisnews.ai.ChronicleSource
import io.github.agaruppa.minisnews.ai.TopicAiContract
import io.github.agaruppa.minisnews.ai.TopicProposal
import io.github.agaruppa.minisnews.ai.TranslateLangs
import io.github.agaruppa.minisnews.ai.TranslationEngine
import io.github.agaruppa.minisnews.data.db.TrackedTopicEntity
import io.github.agaruppa.minisnews.net.PublicNewsSearch
import io.github.agaruppa.minisnews.parse.ArticleBlocks
import io.github.agaruppa.minisnews.parse.NewsCandidate
import io.github.agaruppa.minisnews.parse.Text
import io.github.agaruppa.minisnews.parse.TopicDedup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.ZoneId

/** Сводка по одному обновлённому сюжету за проход проверки. */
data class UpdatedTopicSummary(
    val topicId: Long,
    val feedId: Long,
    val title: String,
    val addedCount: Int,
    val topHeadline: String?,
)

/** Итог прохода проверки отслеживаемых сюжетов. */
data class TrackingRunResult(
    val checkedTopics: Int = 0,
    val updatedTopics: List<UpdatedTopicSummary> = emptyList(),
    val pausedTopics: Int = 0,
) {
    val totalNewArticles: Int get() = updatedTopics.sumOf { it.addedCount }
}

/**
 * Сервис отслеживания новостных сюжетов:
 * 1) публичный поиск (Bing News RSS + Google News RSS + локальные RSS-подписки через FTS);
 * 2) локальная дедупликация;
 * 3) отбор 0..N самых адекватных и реально новых статей (ИИ или эвристика);
 * 4) загрузка полного текста + перевод ТОЛЬКО финальных 1–2 статей (если включено);
 * 5) инкрементальное ведение живой «Хроники сюжета» и экспорт в Markdown.
 */
class TopicTrackerService(
    private val topicRepo: TrackedTopicRepository,
    private val feedRepo: FeedRepository,
    private val settings: SettingsRepository,
    private val fullTextService: FullTextService,
    private val search: PublicNewsSearch,
    private val aiClient: AiClient,
    private val translationEngine: TranslationEngine,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val runMutex = Mutex()
    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    /** Предложить название и RU/EN поисковые запросы на основе статьи (ИИ с фоллбэком). */
    suspend fun proposeFromArticle(articleId: Long): TopicProposal {
        val article = feedRepo.article(articleId)
            ?: return TopicProposal("Новый сюжет", "", null)
        val rawTitle = article.translatedTitle?.takeIf { it.isNotBlank() }
            ?: article.title?.takeIf { it.isNotBlank() }
            ?: "Новый сюжет"
        val body = feedRepo.body(articleId)
        val lead = body?.contentText?.take(500) ?: Text.clean(article.summary).take(500)

        val prefs = settings.current()
        val cfg = aiConfigOf(prefs)
        if (!cfg.configured) return TopicAiContract.fallbackProposal(rawTitle)

        val lang = TranslateLangs.resolve(prefs.translateLang)
        val system = TopicAiContract.proposeTopicSystemPrompt(TranslateLangs.promptName(lang))
        val user = TopicAiContract.buildProposeInput(rawTitle, lead)
        val res = aiClient.chat(cfg, system, user)
        if (res is AiResult.Ok) {
            TopicAiContract.parseTopicProposal(res.value, rawTitle)?.let { return it }
        }
        return TopicAiContract.fallbackProposal(rawTitle)
    }

    /**
     * Создаёт отслеживаемый сюжет (и стартовую «Хронику сюжета», если включена в настройках).
     * Если указан [sourceArticleId], исходная статья становится первой датированной записью хроники.
     */
    suspend fun createTopic(
        title: String,
        query: String,
        queryEn: String?,
        durationDays: Int,
        checkIntervalHours: Int,
        sourceArticleId: Long? = null,
    ): TrackedTopic {
        val now = clock()
        val z = zone()
        val prefs = settings.current()
        val targetLang = TranslateLangs.resolve(prefs.translateLang)
        val expiresAt = if (durationDays > 0) now + durationDays.toLong() * DAY_MS else null

        val sourceArticle = sourceArticleId?.let { feedRepo.article(it) }
        val entries = ArrayList<ChronicleEntry>()
        var summary = ""
        if (sourceArticle != null) {
            val factTitle = sourceArticle.translatedTitle?.takeIf { it.isNotBlank() }
                ?: sourceArticle.title?.takeIf { it.isNotBlank() }
                ?: title
            val lead = Text.clean(sourceArticle.summary).take(220)
            summary = if (lead.isNotBlank() && lead != factTitle) "$factTitle. $lead" else factTitle
            val dateStr = TopicAiContract.formatIsoDate(sourceArticle.publishedAt.takeIf { it > 0 } ?: now, z)
            val sources = sourceArticle.url?.takeIf { it.isNotBlank() }?.let { url ->
                val feedTitle = feedRepo.feed(sourceArticle.feedId)?.title?.takeIf { it.isNotBlank() } ?: "Источник"
                listOf(ChronicleSource(feedTitle, url))
            }.orEmpty()
            entries.add(
                ChronicleEntry(
                    date = dateStr,
                    facts = listOf(factTitle),
                    sources = sources,
                )
            )
        }

        val entriesJson = TopicAiContract.serializeChronicleEntries(entries)
        val html = if (prefs.trackChronicleEnabled) {
            TopicAiContract.renderChronicleHtml(title.trim(), summary, entries)
        } else null
        val plain = if (prefs.trackChronicleEnabled) {
            TopicAiContract.renderChroniclePlain(title.trim(), summary, entries)
        } else null

        return topicRepo.createTopic(
            title = title,
            query = query,
            queryEn = queryEn,
            checkIntervalHours = checkIntervalHours,
            expiresAt = expiresAt,
            chronicleSummary = summary,
            chronicleEntriesJson = entriesJson,
            chronicleHtml = html,
            chroniclePlain = plain,
            targetLang = targetLang,
            now = now,
            zone = z,
        )
    }

    /**
     * Проверяет все активные сюжеты, которым подошёл срок (или все/один при [force] = true).
     */
    suspend fun checkAllDue(
        force: Boolean = false,
        onlyTopicId: Long? = null,
    ): TrackingRunResult = runMutex.withLock {
        _checking.value = true
        try {
            val now = clock()
            val z = zone()
            val prefs = settings.current()
            val targets = if (onlyTopicId != null) {
                listOfNotNull(topicRepo.byId(onlyTopicId))
            } else {
                topicRepo.active()
            }
            if (targets.isEmpty()) return TrackingRunResult()

            var checked = 0
            var paused = 0
            val updated = ArrayList<UpdatedTopicSummary>()

            for (topic in targets) {
                if (onlyTopicId == null && !topic.isActive) continue

                // Авто-пауза по истечении срока отслеживания.
                if (topic.expiresAt != null && now >= topic.expiresAt) {
                    topicRepo.markChecked(
                        topicId = topic.id,
                        checkedAt = now,
                        newFound = false,
                        pauseReason = "Срок отслеживания завершён",
                    )
                    paused++
                    continue
                }

                // Авто-пауза при длительной тишине по сюжету.
                val quietDays = prefs.trackQuietPauseDays
                val refTime = topic.lastNewAt ?: topic.createdAt
                if (!force && quietDays > 0 && now - refTime >= quietDays.toLong() * DAY_MS) {
                    topicRepo.markChecked(
                        topicId = topic.id,
                        checkedAt = now,
                        newFound = false,
                        pauseReason = "Пауза: $quietDays дн. без новостей",
                    )
                    paused++
                    continue
                }

                // Проверка интервала (1 или 2 раза в день).
                val intervalMs = topic.checkIntervalHours.coerceIn(6, 72).toLong() * HOUR_MS
                if (!force && topic.lastCheckedAt != null && now - topic.lastCheckedAt < intervalMs) {
                    continue
                }

                checked++
                val outcome = checkSingleTopic(topic, prefs, now, z)
                if (outcome != null && outcome.addedCount > 0) {
                    updated.add(outcome)
                }
            }

            if (checked > 0 || paused > 0) {
                settings.setTrackLastCheckAt(now)
                val time = Instant.ofEpochMilli(now).atZone(z).toLocalTime().withNano(0).toString().take(5)
                val totalNew = updated.sumOf { it.addedCount }
                val report = buildString {
                    append(time)
                    append(" · проверено ").append(checked)
                    append(", новых статей ").append(totalNew)
                    if (paused > 0) append(", на паузе ").append(paused)
                }
                settings.setTrackLastReport(report)
            }

            TrackingRunResult(
                checkedTopics = checked,
                updatedTopics = updated,
                pausedTopics = paused,
            )
        } finally {
            _checking.value = false
        }
    }

    private suspend fun checkSingleTopic(
        topic: TrackedTopic,
        prefs: AppSettings,
        now: Long,
        z: ZoneId,
    ): UpdatedTopicSummary? {
        val rawCandidates = gatherCandidates(topic, prefs, now)
        val existingArticles = topicRepo.articlesForTopic(topic.feedId)
            .filter { it.guid != TrackedTopicEntity.CHRONICLE_GUID }
        val existingUrls = existingArticles.mapNotNull { it.url }
        val existingTitles = existingArticles.mapNotNull { it.title } +
            TopicAiContract.parseChronicleEntries(topic.chronicleEntriesJson).flatMap { it.facts }

        val unique = TopicDedup.deduplicate(
            candidates = rawCandidates,
            existingUrls = existingUrls,
            existingTitles = existingTitles,
        )
        if (unique.isEmpty()) {
            topicRepo.markChecked(topic.id, now, newFound = false, note = "Новых публикаций нет")
            return null
        }

        val maxPick = prefs.trackMaxArticles.coerceIn(1, 3)
        val cfg = aiConfigOf(prefs)
        val (winners, editorNote) = selectWinners(
            topic = topic,
            knownHeadlines = existingTitles,
            candidates = unique.take(MAX_POOL_FOR_AI),
            maxPick = maxPick,
            cfg = cfg,
            z = z,
        )
        if (winners.isEmpty()) {
            topicRepo.markChecked(
                topicId = topic.id,
                checkedAt = now,
                newFound = false,
                note = editorNote ?: "Существенных обновлений нет",
            )
            return null
        }

        val marketForResolve = if (prefs.trackSearchLang == "en") "en-US" else "ru-RU"
        val savedArticles = ArrayList<Triple<String, String, String>>()
        val savedSources = ArrayList<ChronicleSource>()
        var addedCount = 0
        var topHeadline: String? = null

        for (winner in winners) {
            // Если победитель пришёл из Google News с шифрованной ссылкой — пробуем 1 точечный поиск прямого URL.
            val resolved = if (!winner.hasDirectUrl && prefs.trackSourceBing) {
                search.resolveDirectUrlViaBing(winner, market = marketForResolve, now = now) ?: winner
            } else {
                winner
            }

            val guid = TopicDedup.canonicalUrl(resolved.url).ifBlank { resolved.url }
            val newId = topicRepo.saveWinnerArticle(
                feedId = topic.feedId,
                guid = guid,
                title = resolved.title,
                url = resolved.url,
                sourceName = resolved.source,
                publishedAt = resolved.publishedAt,
                summary = resolved.summary,
                contentHtml = resolved.existingContentHtml,
                imageUrl = resolved.imageUrl,
                now = now,
                zone = z,
            )
            if (newId <= 0L) continue
            addedCount++

            // Подгружаем полный текст для прямой ссылки (если ещё не загружен).
            if (resolved.hasDirectUrl && resolved.existingContentHtml.isNullOrBlank()) {
                runCatching { fullTextService.load(newId) }
            }

            // Переводим ТОЛЬКО финальную отобранную статью (не пул кандидатов!).
            if (prefs.trackTranslateFinal && cfg.configured) {
                runCatching { translationEngine.translate(newId) }
            }

            val savedEntity = feedRepo.article(newId)
            val savedBody = feedRepo.body(newId)
            val displayTitle = savedEntity?.translatedTitle?.takeIf { it.isNotBlank() }
                ?: savedEntity?.title
                ?: resolved.title
            if (topHeadline == null) topHeadline = displayTitle

            val articleText = savedBody?.contentText?.takeIf { it.isNotBlank() }
                ?: savedBody?.contentHtml?.let { ArticleBlocks.plainTextFromHtml(it, resolved.url) }
                ?: resolved.summary.orEmpty()
            savedArticles.add(Triple(displayTitle, resolved.source.ifBlank { "Источник" }, articleText))
            savedSources.add(ChronicleSource(resolved.source.ifBlank { displayTitle.take(40) }, resolved.url))
        }

        if (addedCount == 0) {
            topicRepo.markChecked(topic.id, now, newFound = false, note = "Дубликаты отфильтрованы")
            return null
        }

        // Обновляем живую «Хронику сюжета» последовательно с фактами и ссылками.
        if (prefs.trackChronicleEnabled) {
            updateChronicle(
                topic = topic,
                prefs = prefs,
                cfg = cfg,
                newArticles = savedArticles,
                newSources = savedSources,
                now = now,
                z = z,
            )
        }

        topicRepo.markChecked(
            topicId = topic.id,
            checkedAt = now,
            newFound = true,
            note = editorNote ?: "Добавлено статей: $addedCount",
        )
        return UpdatedTopicSummary(
            topicId = topic.id,
            feedId = topic.feedId,
            title = topic.title,
            addedCount = addedCount,
            topHeadline = topHeadline,
        )
    }

    private suspend fun gatherCandidates(
        topic: TrackedTopic,
        prefs: AppSettings,
        now: Long,
    ): List<NewsCandidate> {
        val out = ArrayList<NewsCandidate>()
        val langMode = prefs.trackSearchLang
        val wantRu = langMode == "both" || langMode == "ru"
        val wantEn = langMode == "both" || langMode == "en"
        val daysBack = if (topic.lastCheckedAt == null) 5 else 3

        if (prefs.trackSourceBing) {
            if (wantRu && topic.query.isNotBlank()) {
                out.addAll(search.searchBing(topic.query, market = "ru-RU", now = now, limit = 12))
            }
            val enQuery = topic.queryEn?.takeIf { it.isNotBlank() } ?: topic.query.takeIf { !wantRu }
            if (wantEn && !enQuery.isNullOrBlank()) {
                out.addAll(search.searchBing(enQuery, market = "en-US", now = now, limit = 12))
            }
        }

        if (prefs.trackSourceGoogle) {
            if (wantRu && topic.query.isNotBlank()) {
                out.addAll(search.searchGoogle(topic.query, lang = "ru", daysBack = daysBack, now = now, limit = 15))
            }
            val enQuery = topic.queryEn?.takeIf { it.isNotBlank() } ?: topic.query.takeIf { !wantRu }
            if (wantEn && !enQuery.isNullOrBlank()) {
                out.addAll(search.searchGoogle(enQuery, lang = "en", daysBack = daysBack, now = now, limit = 15))
            }
        }

        if (prefs.trackSourceLocalRss && topic.query.isNotBlank()) {
            val localCards = runCatching {
                feedRepo.search(SearchQuery(text = topic.query, periodDays = daysBack), limit = 10, now = now)
            }.getOrDefault(emptyList())
            for (card in localCards) {
                if (card.feedUrl.startsWith(TrackedTopicEntity.FEED_URL_PREFIX)) continue
                val title = card.title?.takeIf { it.isNotBlank() } ?: continue
                val url = card.url?.takeIf { it.isNotBlank() } ?: continue
                val body = feedRepo.body(card.id)
                out.add(
                    NewsCandidate(
                        title = title,
                        url = url,
                        source = card.feedTitle?.takeIf { it.isNotBlank() } ?: "Подписка",
                        publishedAt = card.publishedAt,
                        summary = card.summary,
                        origin = NewsCandidate.ORIGIN_LOCAL,
                        hasDirectUrl = true,
                        imageUrl = card.imageUrl,
                        existingContentHtml = body?.contentHtml,
                    )
                )
            }
        }
        return out
    }

    private suspend fun selectWinners(
        topic: TrackedTopic,
        knownHeadlines: List<String>,
        candidates: List<NewsCandidate>,
        maxPick: Int,
        cfg: AiConfig,
        z: ZoneId,
    ): Pair<List<NewsCandidate>, String?> {
        if (!cfg.configured) {
            return TopicDedup.heuristicPick(candidates, topic.query, topic.queryEn, maxPick) to null
        }
        val system = TopicAiContract.selectWinnersSystemPrompt(maxPick)
        val user = TopicAiContract.buildSelectInput(
            topicTitle = topic.title,
            query = topic.query,
            knownHeadlines = knownHeadlines,
            candidates = candidates,
            zone = z,
        )
        val res = aiClient.chat(cfg, system, user)
        if (res is AiResult.Ok) {
            val parsed = TopicAiContract.parseSelectedIndices(res.value, candidates.size, maxPick)
            if (parsed != null) {
                val (indices, note) = parsed
                return indices.map { candidates[it] } to note
            }
        }
        return TopicDedup.heuristicPick(candidates, topic.query, topic.queryEn, maxPick) to null
    }

    private suspend fun updateChronicle(
        topic: TrackedTopic,
        prefs: AppSettings,
        cfg: AiConfig,
        newArticles: List<Triple<String, String, String>>,
        newSources: List<ChronicleSource>,
        now: Long,
        z: ZoneId,
    ) {
        val targetLang = TranslateLangs.resolve(prefs.translateLang)
        val todayIso = TopicAiContract.formatIsoDate(now, z)
        val existingEntries = TopicAiContract.parseChronicleEntries(topic.chronicleEntriesJson)
        var summary = topic.chronicleSummary
        var newEntry: ChronicleEntry? = null

        if (cfg.configured) {
            val detailed = prefs.trackChronicleStyle == STYLE_DETAILED
            val system = TopicAiContract.updateChronicleSystemPrompt(
                langName = TranslateLangs.promptName(targetLang),
                detailed = detailed,
            )
            val user = TopicAiContract.buildChronicleUpdateInput(
                topicTitle = topic.title,
                currentSummary = summary,
                recentEntries = existingEntries,
                newArticles = newArticles,
                todayIso = todayIso,
            )
            val res = aiClient.chat(cfg, system, user)
            if (res is AiResult.Ok) {
                val parsed = TopicAiContract.parseChronicleUpdate(res.value, todayIso)
                if (parsed != null) {
                    if (parsed.summary.isNotBlank()) summary = parsed.summary
                    if (parsed.facts.isNotEmpty()) {
                        newEntry = ChronicleEntry(
                            date = parsed.date,
                            facts = parsed.facts,
                            sources = newSources,
                        )
                    }
                }
            }
        }

        // Фоллбэк без ИИ: добавляем заголовки отобранных статей как факты со ссылками.
        if (newEntry == null) {
            val facts = newArticles.map { (title, source, _) -> "$title ($source)" }
            if (summary.isBlank()) summary = facts.firstOrNull().orEmpty()
            newEntry = ChronicleEntry(date = todayIso, facts = facts, sources = newSources)
        }

        val merged = TopicAiContract.appendChronicleEntry(existingEntries, newEntry)
        val entriesJson = TopicAiContract.serializeChronicleEntries(merged)
        val html = TopicAiContract.renderChronicleHtml(topic.title, summary, merged)
        val plain = TopicAiContract.renderChroniclePlain(topic.title, summary, merged)

        topicRepo.saveChronicle(
            topicId = topic.id,
            summary = summary,
            entriesJson = entriesJson,
            html = html,
            plainText = plain,
            targetLang = targetLang,
            markUnread = true,
            now = now,
            zone = z,
        )
    }

    /** Генерирует `(имя_файла.md, содержимое_Markdown)` для сохранения хроники на диск. */
    suspend fun chronicleMarkdown(topicId: Long): Pair<String, String>? {
        val topic = topicRepo.byId(topicId) ?: return null
        val entries = TopicAiContract.parseChronicleEntries(topic.chronicleEntriesJson)
        val updatedAt = topic.lastNewAt ?: topic.lastCheckedAt ?: topic.createdAt
        val md = TopicAiContract.renderChronicleMarkdown(
            topicTitle = topic.title,
            query = topic.query,
            createdAt = topic.createdAt,
            updatedAt = updatedAt,
            summary = topic.chronicleSummary,
            entries = entries,
            zone = zone(),
        )
        val fileName = MarkdownExport.fileName("Хроника ${topic.title}", updatedAt)
        return fileName to md
    }

    /** Аналогично по ID статьи-хроники (удобно из ReaderScreen). */
    suspend fun chronicleMarkdownForArticle(articleId: Long): Pair<String, String>? {
        val topic = topicRepo.byChronicleArticleId(articleId) ?: return null
        return chronicleMarkdown(topic.id)
    }

    private fun aiConfigOf(s: AppSettings): AiConfig {
        val preset = AiProviders.byId(s.aiProvider)
        return AiConfig(
            kind = preset.kind,
            baseUrl = s.aiBaseUrl.ifBlank { preset.baseUrl },
            model = s.aiModel.ifBlank { preset.defaultModel },
            apiKey = s.aiApiKey,
        )
    }

    companion object {
        const val STYLE_BULLETS = "bullets"
        const val STYLE_DETAILED = "detailed"
        private const val MAX_POOL_FOR_AI = 24
        private const val HOUR_MS = 3_600_000L
        private const val DAY_MS = 24L * HOUR_MS
    }
}
