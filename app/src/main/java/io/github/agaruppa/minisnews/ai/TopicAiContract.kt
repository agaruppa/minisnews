package io.github.agaruppa.minisnews.ai

import io.github.agaruppa.minisnews.parse.NewsCandidate
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Предложение параметров отслеживаемой темы (название + RU/EN запросы). */
data class TopicProposal(
    val title: String,
    val query: String,
    val queryEn: String?,
)

/** Источник, подтверждающий запись хроники. */
data class ChronicleSource(
    val title: String,
    val url: String,
)

/** Один датированный блок живой «Хроники сюжета». */
data class ChronicleEntry(
    val date: String,
    val facts: List<String>,
    val sources: List<ChronicleSource>,
)

/** Результат инкрементального обновления хроники от ИИ. */
data class ChronicleUpdate(
    val summary: String,
    val date: String,
    val facts: List<String>,
)

/**
 * Контракт ИИ и рендер «Хроники сюжета» для отслеживаемых новостей (пакет `ai`):
 * 1) автоподбор названия и RU/EN поисковых запросов по исходной статье;
 * 2) отбор 0..N реально новых статей без дублей (пустой ответ при тишине);
 * 3) инкрементальное дописывание фактов в хронику без переписывания старых дат;
 * 4) рендер хроники в HTML (для ReaderScreen) и в чистый Markdown (для сохранения на диск).
 */
object TopicAiContract {

    private val ISO_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    fun formatIsoDate(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().format(ISO_DATE)

    // --- 1. Предложение темы по статье ---

    fun proposeTopicSystemPrompt(langName: String): String =
        "Ты — редактор новостного ридера. По заголовку и началу статьи сформулируй тему " +
            "для ежедневного отслеживания развития этого сюжета. Отвечай ТОЛЬКО JSON без пояснений и markdown:\n" +
            "{\"title\":\"короткое название сюжета 3-6 слов на языке $langName\"," +
            "\"query\":\"точный поисковый запрос 2-5 слов на языке $langName\"," +
            "\"query_en\":\"тот же поисковый запрос 2-5 слов на английском (или пустая строка, если тема сугубо локальная)\"}\n" +
            "Запрос должен быть чистым (ключевые имена/события без кавычек и мусора), чтобы находить продолжения сюжета в новостях."

    fun buildProposeInput(title: String, lead: String?): String = JSONObject()
        .put("title", title.trim().take(240))
        .put("lead", lead?.trim()?.take(600).orEmpty())
        .toString()

    fun parseTopicProposal(raw: String, fallbackTitle: String): TopicProposal? {
        val json = AiContract.extractJson(raw) ?: return null
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val title = obj.optString("title").trim().ifBlank { fallbackTitle.trim().take(60) }
        val query = obj.optString("query").trim().ifBlank { title }
        val queryEn = obj.optString("query_en").trim().takeIf { it.isNotBlank() }
        if (title.isBlank() || query.isBlank()) return null
        return TopicProposal(title = title, query = query, queryEn = queryEn)
    }

    /** Локальный фоллбэк предложения темы (когда ИИ не настроен или недоступен). */
    fun fallbackProposal(articleTitle: String): TopicProposal {
        val clean = articleTitle.trim()
        val shortTitle = clean.take(64).trimEnd(',', '.', ':', ';', '-', ' ')
        val keywords = clean
            .replace(Regex("[^\\p{L}\\p{N}\\s-]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 }
            .take(5)
            .joinToString(" ")
            .ifBlank { shortTitle }
        return TopicProposal(
            title = shortTitle.ifBlank { "Новый сюжет" },
            query = keywords.ifBlank { shortTitle },
            queryEn = null,
        )
    }

    // --- 2. Отбор 0..maxCount самых адекватных и реально новых статей ---

    fun selectWinnersSystemPrompt(maxCount: Int): String =
        "Ты — строгий новостной редактор. Пользователь отслеживает конкретный сюжет и уже знает " +
            "ранее опубликованные заголовки (known_headlines). Из списка свежих кандидатов (candidates) " +
            "выбери НЕ БОЛЕЕ $maxCount самых содержательных и достоверных статей с РЕАЛЬНО НОВЫМ " +
            "развитием сюжета.\n" +
            "Правила:\n" +
            "1. Отбрасывай кликбейт, пересказы уже известных событий и дубли с других сайтов.\n" +
            "2. При равном качестве предпочитай кандидатов с direct_url=true и более подробным сниппетом.\n" +
            "3. Если по сути ничего нового не произошло или кандидаты не по теме — верни пустой массив [].\n" +
            "Ответь ТОЛЬКО JSON без пояснений и markdown: {\"selected\":[1],\"note\":\"кратко почему (1 фраза)\"}"

    fun buildSelectInput(
        topicTitle: String,
        query: String,
        knownHeadlines: List<String>,
        candidates: List<NewsCandidate>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val knownArr = JSONArray()
        for (h in knownHeadlines.take(12)) knownArr.put(h.take(160))

        val candArr = JSONArray()
        candidates.forEachIndexed { idx, c ->
            candArr.put(
                JSONObject()
                    .put("id", idx + 1)
                    .put("title", c.title.take(180))
                    .put("source", c.source.take(60))
                    .put("date", formatIsoDate(c.publishedAt, zone))
                    .put("direct_url", c.hasDirectUrl)
                    .put("snippet", c.summary?.take(260).orEmpty())
            )
        }
        return JSONObject()
            .put("topic", topicTitle)
            .put("query", query)
            .put("known_headlines", knownArr)
            .put("candidates", candArr)
            .toString()
    }

    /** Возвращает 0-based индексы выбранных кандидатов и опциональную заметку редактора. */
    fun parseSelectedIndices(raw: String, candidateCount: Int, maxCount: Int): Pair<List<Int>, String?>? {
        val json = AiContract.extractJson(raw) ?: return null
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val arr = obj.optJSONArray("selected") ?: return null
        val indices = LinkedHashSet<Int>()
        for (i in 0 until arr.length()) {
            val oneBased = arr.optInt(i, -1)
            if (oneBased in 1..candidateCount) {
                indices.add(oneBased - 1)
                if (indices.size >= maxCount) break
            }
        }
        val note = obj.optString("note").trim().takeIf { it.isNotBlank() }
        return indices.toList() to note
    }

    // --- 3. Инкрементальное обновление «Хроники сюжета» ---

    fun updateChronicleSystemPrompt(langName: String, detailed: Boolean): String = buildString {
        append("Ты — фактологический хроникёр новостей. Пользователь отслеживает сюжет. ")
        append("Пиши строго на языке: ").append(langName).append(".\n")
        append("Задача: на основе новых статей (new_articles) и предыдущего контекста обновить краткий статус ")
        append("и добавить ТОЛЬКО НОВЫЕ факты за текущую дату (не повторяй уже записанные в recent_entries факты, ")
        append("не выдумывай ничего от себя, сохраняй имена, числа, даты).\n")
        if (detailed) {
            append("Формат фактов: 3–5 развёрнутых содержательных абзацев/пунктов с контекстом и деталями.\n")
        } else {
            append("Формат фактов: 2–4 коротких чётких факта-тезиса без воды.\n")
        }
        append("Ответь ТОЛЬКО JSON без пояснений и markdown:\n")
        append("{\"summary\":\"обновлённая суть сюжета на данный момент (2-3 предложения)\",")
        append("\"date\":\"YYYY-MM-DD\",\"facts\":[\"факт 1\",\"факт 2\"]}")
    }

    fun buildChronicleUpdateInput(
        topicTitle: String,
        currentSummary: String,
        recentEntries: List<ChronicleEntry>,
        newArticles: List<Triple<String, String, String>>, // (title, source, text)
        todayIso: String,
    ): String {
        val recentArr = JSONArray()
        for (e in recentEntries.takeLast(4)) {
            val factsArr = JSONArray()
            e.facts.forEach { factsArr.put(it) }
            recentArr.put(JSONObject().put("date", e.date).put("facts", factsArr))
        }
        val artArr = JSONArray()
        for ((title, source, text) in newArticles) {
            artArr.put(
                JSONObject()
                    .put("title", title.take(200))
                    .put("source", source.take(80))
                    .put("text", text.take(3000))
            )
        }
        return JSONObject()
            .put("topic", topicTitle)
            .put("today", todayIso)
            .put("current_summary", currentSummary.take(600))
            .put("recent_entries", recentArr)
            .put("new_articles", artArr)
            .toString()
    }

    fun parseChronicleUpdate(raw: String, fallbackDate: String): ChronicleUpdate? {
        val json = AiContract.extractJson(raw) ?: return null
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val summary = obj.optString("summary").trim()
        val date = obj.optString("date").trim().takeIf { Regex("\\d{4}-\\d{2}-\\d{2}").matches(it) } ?: fallbackDate
        val factsArr = obj.optJSONArray("facts")
        val facts = ArrayList<String>()
        if (factsArr != null) {
            for (i in 0 until factsArr.length()) {
                val f = factsArr.optString(i).trim()
                if (f.isNotEmpty()) facts.add(f)
            }
        }
        if (summary.isBlank() && facts.isEmpty()) return null
        return ChronicleUpdate(summary = summary, date = date, facts = facts)
    }

    // --- 4. Сериализация и слияние записей хроники ---

    fun parseChronicleEntries(json: String?): List<ChronicleEntry> {
        if (json.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<ChronicleEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val date = o.optString("date").trim()
            if (date.isEmpty()) continue
            val facts = ArrayList<String>()
            o.optJSONArray("facts")?.let { fa ->
                for (j in 0 until fa.length()) {
                    val f = fa.optString(j).trim()
                    if (f.isNotEmpty()) facts.add(f)
                }
            }
            val sources = ArrayList<ChronicleSource>()
            o.optJSONArray("sources")?.let { sa ->
                for (j in 0 until sa.length()) {
                    val so = sa.optJSONObject(j) ?: continue
                    val u = so.optString("url").trim()
                    val t = so.optString("title").trim().ifBlank { u }
                    if (u.isNotEmpty()) sources.add(ChronicleSource(t, u))
                }
            }
            out.add(ChronicleEntry(date = date, facts = facts, sources = sources))
        }
        return out
    }

    fun serializeChronicleEntries(entries: List<ChronicleEntry>): String {
        val arr = JSONArray()
        for (e in entries) {
            val fa = JSONArray()
            e.facts.forEach { fa.put(it) }
            val sa = JSONArray()
            e.sources.forEach { s ->
                sa.put(JSONObject().put("title", s.title).put("url", s.url))
            }
            arr.put(
                JSONObject()
                    .put("date", e.date)
                    .put("facts", fa)
                    .put("sources", sa)
            )
        }
        return arr.toString()
    }

    /** Дописывает новую датированную запись в хронику (или объединяет с тем же днём без дублей). */
    fun appendChronicleEntry(
        existing: List<ChronicleEntry>,
        incoming: ChronicleEntry,
    ): List<ChronicleEntry> {
        if (incoming.facts.isEmpty() && incoming.sources.isEmpty()) return existing
        val mutable = existing.toMutableList()
        val sameDayIdx = mutable.indexOfLast { it.date == incoming.date }
        if (sameDayIdx >= 0) {
            val prev = mutable[sameDayIdx]
            val mergedFacts = (prev.facts + incoming.facts).distinct()
            val mergedSources = (prev.sources + incoming.sources).distinctBy { it.url }
            mutable[sameDayIdx] = prev.copy(facts = mergedFacts, sources = mergedSources)
        } else {
            mutable.add(incoming)
        }
        return mutable
    }

    // --- 5. Рендер хроники: HTML (для ReaderScreen) и Markdown (для сохранения на диск) ---

    fun renderChronicleHtml(
        topicTitle: String,
        summary: String,
        entries: List<ChronicleEntry>,
    ): String = buildString {
        if (summary.isNotBlank()) {
            append("<h2>Текущая картина</h2>")
            append("<p>").append(escHtml(summary)).append("</p>")
        }
        append("<h2>Хронология событий</h2>")
        if (entries.isEmpty()) {
            append("<p>Отслеживание запущено. Новые факты по теме «")
            append(escHtml(topicTitle))
            append("» будут добавляться сюда автоматически по мере появления новостей.</p>")
        } else {
            for (entry in entries) {
                append("<h3>").append(escHtml(entry.date)).append("</h3>")
                if (entry.facts.isNotEmpty()) {
                    append("<ul>")
                    for (fact in entry.facts) {
                        append("<li>").append(escHtml(fact)).append("</li>")
                    }
                    append("</ul>")
                }
                if (entry.sources.isNotEmpty()) {
                    append("<p>Источники: ")
                    entry.sources.forEachIndexed { idx, src ->
                        if (idx > 0) append(" · ")
                        append("<a href=\"").append(escHtml(src.url)).append("\">")
                        append(escHtml(src.title))
                        append("</a>")
                    }
                    append("</p>")
                }
            }
        }
    }

    fun renderChroniclePlain(
        topicTitle: String,
        summary: String,
        entries: List<ChronicleEntry>,
    ): String = buildString {
        append(topicTitle).append('\n')
        if (summary.isNotBlank()) append(summary).append("\n\n")
        for (e in entries) {
            append(e.date).append('\n')
            for (f in e.facts) append("- ").append(f).append('\n')
        }
    }.trim()

    fun renderChronicleMarkdown(
        topicTitle: String,
        query: String,
        createdAt: Long,
        updatedAt: Long,
        summary: String,
        entries: List<ChronicleEntry>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = buildString {
        val allSources = entries.flatMap { it.sources }.distinctBy { it.url }
        append("---\n")
        append("title: \"").append(escYaml(topicTitle)).append("\"\n")
        append("type: chronicle\n")
        append("query: \"").append(escYaml(query)).append("\"\n")
        append("started: ").append(formatIsoDate(createdAt, zone)).append('\n')
        append("updated: ").append(formatIsoDate(updatedAt, zone)).append('\n')
        append("sources_count: ").append(allSources.size).append('\n')
        append("---\n\n")
        append("# Хроника: ").append(topicTitle).append("\n\n")
        if (summary.isNotBlank()) {
            append("## Текущая картина\n\n")
            append(summary.trim()).append("\n\n")
        }
        append("## Хронология\n\n")
        if (entries.isEmpty()) {
            append("_Записей пока нет._\n")
        } else {
            for (e in entries) {
                append("### ").append(e.date).append("\n\n")
                for (f in e.facts) {
                    append("- ").append(f).append('\n')
                }
                if (e.sources.isNotEmpty()) {
                    append("\nИсточники: ")
                    append(e.sources.joinToString(" · ") { "[${it.title}](${it.url})" })
                    append("\n\n")
                } else {
                    append('\n')
                }
            }
        }
    }

    private fun escHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun escYaml(s: String): String = s
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", " ")
}
