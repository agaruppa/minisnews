package io.github.agaruppa.minisnews.ai

import io.github.agaruppa.minisnews.parse.AdStrip
import io.github.agaruppa.minisnews.parse.ArticleBlock
import io.github.agaruppa.minisnews.parse.TextRun
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup

/** Картинка-кандидат для ИИ-прохода: то, что реально может попасть в статью. */
data class ImageCandidate(
    val id: Int,
    val url: String,
    val alt: String,
    val w: Int?,
    val h: Int?,
    /** Текст перед картинкой — чтобы модель понимала, к чему она относится. */
    val near: String?,
)

/** Порядок блоков во входе ИИ: текст (по индексу в [TranslationInput.texts]) или картинка (по id). */
sealed interface InputEntry {
    data class Text(val index: Int) : InputEntry
    data class Img(val id: Int) : InputEntry
}

/** Вход ИИ-прохода (6.4): что отправляем модели и как это связано с блоками статьи. */
data class TranslationInput(
    val title: String,
    val texts: List<ArticleBlock>,
    val images: List<ImageCandidate>,
    val entries: List<InputEntry>,
    val json: String,
    /** Сколько знаков уходит в модель (заголовок + тексты) — из этого считается дневной лимит. */
    val chars: Int,
)

/** Блок ответа модели. */
sealed interface OutBlock {
    data class Text(val text: String) : OutBlock
    data class Img(val id: Int) : OutBlock
}

/** Разобранный ответ модели (6.4). */
data class TranslationOutput(
    val title: String?,
    val blocks: List<OutBlock>,
    val keepImages: List<Int>,
)

/**
 * ИИ-контракт (6.4): вход `{title, blocks:[{type:"text",text}|{type:"image",id}], images:[…]}`,
 * выход `{title, blocks:[…], keep_images:[id…]}`. Без json_schema и structured output:
 * модель просят вернуть только JSON, парсер терпит обёртки и мусор вокруг.
 */
object AiContract {

    /** Картинка меньше этого по любой стороне — иконка или трекер, в статью не идёт. */
    const val MIN_IMAGE_PX = 100

    private const val NEAR_CHARS = 80

    // --- вход ------------------------------------------------------------------

    /** Текст блока без картинок. */
    fun textOf(block: ArticleBlock): String = when (block) {
        is ArticleBlock.Heading -> block.runs.joinToString("") { it.text }
        is ArticleBlock.Paragraph -> block.runs.joinToString("") { it.text }
        is ArticleBlock.Quote -> block.runs.joinToString("") { it.text }
        is ArticleBlock.ListItem -> block.runs.joinToString("") { it.text }
        is ArticleBlock.Image -> ""
    }

    /** Годится ли картинка в кандидаты: не data:, не мельче [MIN_IMAGE_PX], не реклама/трекер. */
    fun isCandidateImage(url: String, w: Int?, h: Int?): Boolean {
        val u = url.trim()
        if (u.isEmpty()) return false
        if (u.startsWith("data:", ignoreCase = true)) return false
        if (w != null && w < MIN_IMAGE_PX) return false
        if (h != null && h < MIN_IMAGE_PX) return false
        if (AdStrip.isAdUrl(u) || AdStrip.isTrackerUrl(u)) return false
        return true
    }

    /** Размеры картинок из HTML статьи: абсолютный адрес → (ширина, высота). */
    fun imageDims(html: String?, baseUrl: String?): Map<String, Pair<Int, Int>> {
        if (html.isNullOrBlank()) return emptyMap()
        val doc = runCatching { Jsoup.parse(html, baseUrl ?: "") }.getOrNull() ?: return emptyMap()
        val out = HashMap<String, Pair<Int, Int>>()
        for (img in doc.select("img")) {
            val src = (img.attr("src").ifBlank { img.attr("data-src") }).trim()
            if (src.isEmpty()) continue
            val abs = img.absUrl("src").ifBlank { src }
            val w = size(img, "width")
            val h = size(img, "height")
            if (w != null || h != null) {
                out[abs] = (w ?: 0) to (h ?: 0)
                out[src] = (w ?: 0) to (h ?: 0)
            }
        }
        return out
    }

    private fun size(img: org.jsoup.nodes.Element, name: String): Int? {
        val attr = img.attr(name).trim().removeSuffix("px").trim().toIntOrNull()
        if (attr != null) return attr
        val style = img.attr("style")
        if (style.isBlank()) return null
        for (part in style.split(';')) {
            val kv = part.split(':', limit = 2)
            if (kv.size != 2) continue
            if (!kv[0].trim().equals(name, ignoreCase = true)) continue
            return kv[1].trim().removeSuffix("px").trim().toIntOrNull()
        }
        return null
    }

    /** Кандидаты в картинки статьи: фильтр по размеру, data:-URL и рекламным доменам. */
    fun selectImages(blocks: List<ArticleBlock>, html: String?, baseUrl: String?): List<ImageCandidate> {
        val dims = imageDims(html, baseUrl)
        val out = ArrayList<ImageCandidate>()
        var near: String? = null
        var id = 0
        for (block in blocks) {
            if (block is ArticleBlock.Image) {
                val url = block.url.trim()
                val d = dims[url] ?: dims[url.substringBefore('?')]
                if (!isCandidateImage(url, d?.first?.takeIf { it > 0 }, d?.second?.takeIf { it > 0 })) continue
                id++
                out.add(
                    ImageCandidate(
                        id = id,
                        url = url,
                        alt = block.alt?.trim() ?: "",
                        w = d?.first?.takeIf { it > 0 },
                        h = d?.second?.takeIf { it > 0 },
                        near = near?.take(NEAR_CHARS),
                    )
                )
            } else {
                val t = textOf(block).trim()
                if (t.isNotEmpty()) near = t
            }
        }
        return out
    }

    /** Сборка входа для модели из блоков статьи (6.4). */
    fun buildInput(
        title: String?,
        blocks: List<ArticleBlock>,
        html: String? = null,
        baseUrl: String? = null,
    ): TranslationInput {
        val images = selectImages(blocks, html, baseUrl)
        val idByUrl = images.associate { it.url to it.id }
        val texts = ArrayList<ArticleBlock>()
        val entries = ArrayList<InputEntry>()
        val blocksJson = JSONArray()
        var chars = 0
        for (block in blocks) {
            if (block is ArticleBlock.Image) {
                val id = idByUrl[block.url.trim()] ?: continue
                entries.add(InputEntry.Img(id))
                blocksJson.put(JSONObject().put("type", "image").put("id", id))
            } else {
                val text = textOf(block).trim()
                if (text.isEmpty()) continue
                texts.add(block)
                entries.add(InputEntry.Text(texts.size - 1))
                chars += text.length
                blocksJson.put(JSONObject().put("type", "text").put("text", text))
            }
        }
        val imagesJson = JSONArray()
        for (c in images) {
            val o = JSONObject().put("id", c.id).put("alt", c.alt)
            if (c.w != null) o.put("w", c.w)
            if (c.h != null) o.put("h", c.h)
            if (c.near != null) o.put("near", c.near)
            imagesJson.put(o)
        }
        val root = JSONObject()
            .put("title", title?.trim() ?: "")
            .put("blocks", blocksJson)
            .put("images", imagesJson)
        return TranslationInput(
            title = title?.trim() ?: "",
            texts = texts,
            images = images,
            entries = entries,
            json = root.toString(),
            chars = chars + (title?.trim()?.length ?: 0),
        )
    }

    // --- промпт ----------------------------------------------------------------

    /**
     * Системный промпт (6.4): перевести, вычистить обвязку, сохранить факты и ссылки,
     * вернуть только JSON. Никакого json_schema — только пример формата.
     */
    fun systemPrompt(targetLangName: String, clean: Boolean): String = buildString {
        append("Ты — редактор RSS-ридера. Работаешь с JSON-статьёй и отвечаешь ТОЛЬКО JSON, ")
        append("без пояснений и без markdown-обёртки.\n\n")
        append("Задача: перевести статью на язык: ").append(targetLangName).append(".\n")
        if (clean) {
            append("Одновременно вычисти статью: убери рекламу, промо-блоки, навигацию, призывы ")
            append("«подпишитесь», cookie-баннеры, «читайте также», кнопки «поделиться», ")
            append("блоки «партнёрские материалы». Убери пустые и служебные блоки.\n")
        } else {
            append("Текст не сокращай и ничего не выбрасывай, только переведи.\n")
        }
        append("Сохрани все факты, имена, числа, даты, названия и ссылки — не искажай их. ")
        append("Ничего не добавляй от себя, не комментируй и не сокращай смысл.\n\n")
        append("Формат входа: {\"title\":\"…\",\"blocks\":[{\"type\":\"text\",\"text\":\"…\"},")
        append("{\"type\":\"image\",\"id\":1}],\"images\":[{\"id\":1,\"alt\":\"…\",\"w\":800,\"h\":450,")
        append("\"near\":\"…\"}]}\n")
        append("Формат ответа: {\"title\":\"переведённый заголовок\",\"blocks\":[{\"type\":\"text\",")
        append("\"text\":\"переведённый текст\"},{\"type\":\"image\",\"id\":1}],\"keep_images\":[1]}\n")
        append("Правила ответа: блоки идут в том же порядке, что и во входе; в blocks только ")
        append("переведённые тексты и id картинок; в keep_images перечисли id картинок, которые ")
        append("стоит оставить в статье (рекламные и не относящиеся к делу не включай; если ")
        append("картинок нет — пустой массив). Никакого текста вне JSON.")
    }

    // --- разбор ответа ---------------------------------------------------------

    /**
     * Вытаскивает JSON-объект из ответа модели: срезает ```json-обёртку и берёт от крайнего
     * `{` до крайнего `}`. Возвращает null, если объекта нет.
     */
    fun extractJson(raw: String): String? {
        var s = raw.trim()
        if (s.startsWith("```")) {
            val nl = s.indexOf('\n')
            s = if (nl >= 0) s.substring(nl + 1) else s.removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            val fence = s.lastIndexOf("```")
            if (fence >= 0) s = s.substring(0, fence)
        }
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return s.substring(start, end + 1)
    }

    /** Толерантный разбор ответа: битый JSON или нет текстовых блоков → null (повод на повтор). */
    fun parse(raw: String): TranslationOutput? {
        val json = extractJson(raw) ?: return null
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return null
        }
        val arr = root.optJSONArray("blocks") ?: return null
        val blocks = ArrayList<OutBlock>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            when (o.optString("type").lowercase()) {
                "text" -> {
                    val t = o.optString("text").trim()
                    if (t.isNotEmpty()) blocks.add(OutBlock.Text(t))
                }

                "image" -> {
                    val id = o.optInt("id", -1)
                    if (id > 0) blocks.add(OutBlock.Img(id))
                }
            }
        }
        if (blocks.none { it is OutBlock.Text }) return null
        val keep = ArrayList<Int>()
        root.optJSONArray("keep_images")?.let { a ->
            for (i in 0 until a.length()) {
                val v = a.optInt(i, -1)
                if (v > 0) keep.add(v)
            }
        }
        val title = root.optString("title").trim().takeIf { it.isNotEmpty() }
        return TranslationOutput(title, blocks, keep)
    }

    /**
     * Ответ модели → блоки читалки. Тексты берут вид исходных блоков (заголовок/цитата/пункт
     * списка) по порядку; картинки — только из keep_images и только существующие.
     */
    fun render(input: TranslationInput, output: TranslationOutput): List<ArticleBlock> {
        val byId = input.images.associateBy { it.id }
        val keep = output.keepImages.toSet()
        val out = ArrayList<ArticleBlock>()
        var textIndex = 0
        for (block in output.blocks) {
            when (block) {
                is OutBlock.Text -> {
                    val source = input.texts.getOrNull(textIndex)
                    textIndex++
                    out.add(rebuild(source, block.text))
                }

                is OutBlock.Img -> {
                    if (block.id !in keep) continue
                    val img = byId[block.id] ?: continue
                    out.add(ArticleBlock.Image(img.url, img.alt.takeIf { it.isNotBlank() }))
                }
            }
        }
        return out
    }

    private fun rebuild(source: ArticleBlock?, text: String): ArticleBlock {
        val runs = listOf(TextRun(text))
        return when (source) {
            is ArticleBlock.Heading -> ArticleBlock.Heading(source.level, runs)
            is ArticleBlock.Quote -> ArticleBlock.Quote(runs)
            is ArticleBlock.ListItem -> ArticleBlock.ListItem(runs, source.ordered, source.number)
            else -> ArticleBlock.Paragraph(runs)
        }
    }

    // --- пакетный перевод заголовков ленты ------------------------------------

    /** Промпт для быстрого пакетного перевода списка заголовков одним запросом. */
    fun titlesSystemPrompt(targetLangName: String): String =
        "Ты — переводчик заголовков новостей. Переведи все заголовки из JSON-объекта на язык: " +
            "$targetLangName. Сохрани ключи (id) без изменений, переводи естественно и кратко, " +
            "сохраняй имена и числа. Верни ТОЛЬКО JSON-объект вида {\"123\":\"перевод\",…} " +
            "без пояснений и markdown."

    /** Сборка JSON-входа `{"id":"заголовок",…}` и подсчёт символов. */
    fun buildTitlesBatch(items: List<Pair<Long, String>>): Pair<String, Int> {
        val obj = JSONObject()
        var chars = 0
        for ((id, title) in items) {
            val clean = title.trim()
            if (clean.isEmpty()) continue
            obj.put(id.toString(), clean)
            chars += clean.length
        }
        return obj.toString() to chars
    }

    /** Разбор ответа пакетного перевода заголовков: `{"123":"…"}` → `Map<Long, String>`. */
    fun parseTitlesBatch(raw: String): Map<Long, String> {
        val json = extractJson(raw) ?: return emptyMap()
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyMap()
        val mapObj = root.optJSONObject("titles") ?: root
        val out = LinkedHashMap<Long, String>()
        val keys = mapObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val id = k.toLongOrNull() ?: continue
            val v = mapObj.optString(k).trim()
            if (v.isNotEmpty()) out[id] = v
        }
        return out
    }
}
