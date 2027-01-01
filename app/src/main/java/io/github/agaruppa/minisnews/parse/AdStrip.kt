package io.github.agaruppa.minisnews.parse

import org.jsoup.Jsoup
import org.jsoup.nodes.Comment
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import java.net.URI

/**
 * Настройки очистки (5.5): какие группы правил применять. По умолчанию включены все.
 */
data class AdStripOptions(
    val enabled: Boolean = true,
    val ads: Boolean = true,
    val trackers: Boolean = true,
    val related: Boolean = true,
    val subscriptions: Boolean = true,
    val shares: Boolean = true,
)

/**
 * Своя очистка статьи от рекламы и обвязки (4.3).
 *
 * Идея взята из опыта MyNews (токены класса/id, ссылки на google «preferred source»,
 * пиксели-трекеры, пустые контейнеры, бюджет удаления), код — свой, под модель блоков
 * Minis News: работаем с DOM до [ArticleBlocks], поэтому на выходе те же блоки читалки.
 *
 * Правила по порядку:
 * 1. комментарии HTML, служебные теги (script/style/form/iframe/…), навигация и подвалы;
 * 2. контейнеры рекламы по токенам class/id (ad, ads, advert, sponsor, promo, banner, …);
 * 3. ссылки на `google.com/preferences/source` и рекламные ссылки (rel=sponsored, erid=, ad-хосты);
 * 4. пиксели-трекеры и картинки-счётчики;
 * 5. «Читайте также»/related, подписки, кнопки «поделиться»;
 * 6. пустые контейнеры, оставшиеся после удалений.
 *
 * Предохранитель: если правило снесло больше [MAX_REMOVED_PERCENT]% текста, очистка
 * откатывается целиком — лучше показать статью с рекламой, чем пустой экран.
 */
object AdStrip {

    /** Порог «страница слишком мала, чтобы судить о бюджете удаления», знаков. */
    private const val BUDGET_MIN_CHARS = 400

    /** Сколько процентов текста максимум разрешено снести. */
    private const val MAX_REMOVED_PERCENT = 30

    /** Служебные теги: в читалке они не нужны вовсе (`form` обрабатывается отдельно). */
    private val JUNK_TAGS = setOf(
        "script", "style", "noscript", "iframe", "button", "input", "select", "textarea",
        "svg", "canvas", "template", "link", "meta", "object", "embed", "applet",
    )

    /** Каркас страницы: навигация, шапка, подвал, боковые колонки. */
    private val FRAME_TAGS = setOf("nav", "header", "footer", "aside")

    private val FRAME_ROLES = setOf("navigation", "complementary", "banner", "contentinfo", "search")

    /** Рекламные токены в class/id. */
    private val AD_TOKEN = Regex(
        "(^|[-_ ])(" +
            "ad|ads|adv|advert|adverts|advertising|advertisement|adslot|adunit|adbox|adblock|" +
            "adsense|adsbygoogle|adserver|adriver|adfox|adfoxbanner|adplaceholder|" +
            "sponsor|sponsored|sponsors|promo|promos|promoted|promotion|banner|banners|bannerad|" +
            "dfp|gam|vast|rtb|partner|partners|affiliate|paidpost|" +
            // витрины и кнопки «купить» внутри статьи (магазин издания, подписка на бумагу)
            "shop|shelf|store|cart|basket|cta|productcard|price" +
            ")([-_ ]|$)",
    )

    /** Бейдж «предпочтительный источник» Google — `google-preferred-source-badge` и его родня. */
    private val PREFERRED_SOURCE_TOKEN = Regex(
        "(^|[-_ ])(preferred[-_ ]?source|google[-_ ]?preferred|preferredsource)([-_ ]|$)",
    )

    /** «Читайте также», рекомендации, блоки рециркуляции. */
    private val RELATED_TOKEN = Regex(
        "(^|[-_ ])(" +
            "related|relates|readalso|readmore|morestories|alsoread|seealso|" +
            "recommended|recommendation|recommendations|recirc|recirculation|" +
            "trending|popular|outbrain|taboola|similar|suggested|suggestions|youmaylike|" +
            "newsfeed|digest" +
            ")([-_ ]|$)",
    )

    /** Подписки, рассылки, пейволл, донат. */
    private val SUBSCRIPTION_TOKEN = Regex(
        "(^|[-_ ])(" +
            "subscribe|subscription|subscriber|newsletter|newsletters|signup|" +
            "paywall|regwall|premium|donate|donation|supportus|patreon|piano|" +
            "offerwall|memberonly|gift" +
            ")([-_ ]|$)",
    )

    /** Кнопки «поделиться». */
    private val SHARE_TOKEN = Regex(
        "(^|[-_ ])(share|shares|sharing|social|socials|sharebar|sharebuttons|sharetools)([-_ ]|$)",
    )

    /** Текстовые маркеры блоков «читайте также», если классы на странице ничего не говорят. */
    private val RELATED_TEXT = Regex(
        "(?iu)^\\s*(читайте также|читайте по теме|читайте дальше|смотрите также|" +
            "похожие (статьи|материалы)|по теме|рекомендуем|вас может заинтересовать|" +
            "related|read more|see also|more from|you may also like)",
    )

    /** Текстовые маркеры подписки. */
    private val SUBSCRIPTION_TEXT = Regex(
        "(?iu)^\\s*(подписывайтесь|подписаться на|подпишитесь|подписка на|рассылка|" +
            "subscribe|sign up for|newsletter)",
    )

    /** Рекламные и трекерные хосты: ссылки и картинки с них в статье не нужны. */
    private val AD_HOSTS = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "googletagservices.com",
        "adservice.google.", "an.yandex.ru", "adfox.ru", "adriver.ru", "marketgid.com",
        "taboola.com", "outbrain.com", "criteo.com", "criteo.net", "adnxs.com",
        "adsrvr.org", "pubmatic.com", "rubiconproject.com", "mgid.com", "smi2.ru",
        "relsun.com", "lentainform.com", "buzzoola.com", "otm-r.com", "yieldmo.com",
    )

    /** Счётчики и аналитика. */
    private val TRACKER_HOSTS = listOf(
        "google-analytics.com", "googletagmanager.com", "mc.yandex.ru", "metrika.yandex",
        "top-fwz1.mail.ru", "counter.yadro.ru", "hit.gemius.pl", "tns-counter.ru",
        "pixel.wp.com", "stats.wordpress.com", "statcounter.com", "quantserve.com",
        "scorecardresearch.com", "imrworldwide.com", "hotjar.com", "facebook.com/tr",
        "adservice.google.", "amazon-adsystem.com",
    )

    /** Имена файлов-заглушек: пиксели, спейсеры, счётчики. */
    private val TRACKER_FILES = listOf(
        "pixel.gif", "pixel.png", "1x1.gif", "1x1.png", "spacer.gif", "blank.gif",
        "clear.gif", "counter.gif", "counter.php", "stat.gif", "tracker.gif",
    )

    /** HTML-фрагмент → очищенный HTML-фрагмент. */
    fun strip(html: String?, options: AdStripOptions = AdStripOptions()): String {
        if (html.isNullOrBlank()) return ""
        if (!options.enabled) return html
        val doc = runCatching { Jsoup.parseBodyFragment(html) }.getOrNull() ?: return html
        val cleaned = stripElement(doc.body(), options)
        return cleaned.html()
    }

    /**
     * Чистит элемент на месте и возвращает его (или исходный, если сработал бюджет удаления).
     * Исходный элемент не портится: правила применяются к копии.
     */
    fun stripElement(root: Element, options: AdStripOptions = AdStripOptions()): Element {
        if (!options.enabled) return root
        val originalChars = root.text().length
        val work = root.clone()
        val ctx = Context(leadingParagraph(work))
        // Признак «настоящий рекламный контейнер» снимаем ДО чистки: служебные теги
        // (form/button/iframe) и каркас (aside) к моменту решения уже вырезаны.
        ctx.markAdContainers(work)

        dropComments(work)
        dropTags(work, JUNK_TAGS)
        dropSmallForms(work)
        dropFrame(work)

        if (options.ads) {
            dropByToken(work, AD_TOKEN, ctx)
            dropByToken(work, PREFERRED_SOURCE_TOKEN, ctx)
            dropPreferredSourceLinks(work)
            dropAdLinks(work)
        }
        if (options.trackers) dropTrackers(work)
        if (options.related) {
            dropByToken(work, RELATED_TOKEN, ctx)
            dropByText(work, RELATED_TEXT, ctx)
        }
        if (options.subscriptions) {
            dropByToken(work, SUBSCRIPTION_TOKEN, ctx)
            dropByText(work, SUBSCRIPTION_TEXT, ctx)
        }
        if (options.shares) dropByToken(work, SHARE_TOKEN, ctx)

        dropEmpty(work)

        val kept = work.text().length
        if (originalChars >= BUDGET_MIN_CHARS && kept < originalChars * (100 - MAX_REMOVED_PERCENT) / 100) {
            return root
        }
        return work
    }

    /**
     * Чистка уже готовых блоков читалки: пустые абзацы, картинки-счётчики и рекламные
     * картинки по URL. HTML-правила до этого уже отработали, здесь — последний фильтр.
     */
    fun stripBlocks(blocks: List<ArticleBlock>, options: AdStripOptions = AdStripOptions()): List<ArticleBlock> {
        if (!options.enabled) return blocks
        val out = ArrayList<ArticleBlock>(blocks.size)
        for (block in blocks) {
            when (block) {
                is ArticleBlock.Image -> {
                    if (options.trackers && isTrackerUrl(block.url)) continue
                    if (options.ads && isAdUrl(block.url)) continue
                    out.add(block)
                }
                is ArticleBlock.Paragraph -> if (hasText(block.runs)) out.add(block)
                is ArticleBlock.Heading -> if (hasText(block.runs)) out.add(block)
                is ArticleBlock.Quote -> if (hasText(block.runs)) out.add(block)
                is ArticleBlock.ListItem -> if (hasText(block.runs)) out.add(block)
            }
        }
        return out
    }

    /** В блоке есть хоть один непустой кусок текста (иначе блок — пустышка). */
    private fun hasText(runs: List<TextRun>): Boolean = runs.any { it.text.isNotBlank() }

    /** Является ли адрес рекламным (по хосту или по имени файла). */
    fun isAdUrl(url: String): Boolean {
        val host = hostOf(url) ?: return false
        if (AD_HOSTS.any { host.contains(it, ignoreCase = true) }) return true
        return host.let { TRACKER_HOSTS.any { t -> it.contains(t, ignoreCase = true) } }
    }

    /** Является ли адрес трекером/счётчиком. */
    fun isTrackerUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (TRACKER_FILES.any { lower.contains(it) }) return true
        val host = hostOf(url) ?: return false
        return TRACKER_HOSTS.any { host.contains(it, ignoreCase = true) }
    }

    // --- правила ---------------------------------------------------------------

    private fun dropComments(root: Element) {
        val comments = ArrayList<Node>()
        for (node in root.childNodes()) collectComments(node, comments)
        for (c in comments) c.remove()
    }

    private fun collectComments(node: Node, out: MutableList<Node>) {
        if (node is Comment) {
            out.add(node)
            return
        }
        if (node is Element) {
            for (child in node.childNodes()) collectComments(child, out)
        }
    }

    private fun dropTags(root: Element, tags: Set<String>) {
        val found = ArrayList<Element>()
        for (el in root.allElements) {
            if (el === root) continue
            if (el.tagName().lowercase() in tags) found.add(el)
        }
        for (el in found) el.remove()
    }

    /** Удаляет мелкие формы (подписка/поиск), но не трогает `<form>`, оборачивающие текст статьи. */
    private fun dropSmallForms(root: Element) {
        val found = ArrayList<Element>()
        for (el in root.allElements) {
            if (el === root || el.tagName().lowercase() != "form") continue
            if (hasContentParagraph(el) || el.text().length >= 300) continue
            found.add(el)
        }
        for (el in found) if (inside(el, root)) el.remove()
    }

    private fun dropFrame(root: Element) {
        val found = ArrayList<Element>()
        for (el in root.allElements) {
            if (el === root) continue
            val role = el.attr("role").trim().lowercase()
            if (el.tagName().lowercase() in FRAME_TAGS || role in FRAME_ROLES) found.add(el)
        }
        for (el in found) el.remove()
    }

    /**
     * Внутри элемента есть настоящий абзац статьи — значит это обёртка, а не рекламный
     * контейнер. Предохранитель от «класс ad на обёртке всего текста».
     */
    private fun hasContentParagraph(el: Element): Boolean =
        el.select("p").any { it.text().length >= CONTENT_PARAGRAPH }

    /** Удаляет элементы, у которых токен class/id попадает под правило. */
    private fun dropByToken(root: Element, regex: Regex, ctx: Context) {
        val found = ArrayList<Element>()
        for (el in root.allElements) {
            if (el === root) continue
            if (!tokens(el.attr("class")).any { tokenMatches(it, regex) } &&
                !tokens(el.attr("id")).any { tokenMatches(it, regex) }
            ) {
                continue
            }
            if (hasContentParagraph(el)) continue
            if (isProtected(el, ctx)) continue
            found.add(el)
        }
        for (el in found) if (inside(el, root)) el.remove()
    }

    /** Удаляет контейнеры, чей текст начинается с маркера («Читайте также», «Подписывайтесь»). */
    private fun dropByText(root: Element, regex: Regex, ctx: Context) {
        val found = ArrayList<Element>()
        for (el in root.allElements) {
            if (el === root) continue
            val text = el.text().trim()
            if (text.isEmpty() || text.length > 400) continue
            if (!regex.containsMatchIn(text)) continue
            // несколько абзацев — это уже блок статьи, а не плашка «Читайте также»:
            // иначе фраза в начале обёртки утащит за собой весь текст
            if (el.select("p").size > 1) continue
            // и обёртку с полноценным абзацем тоже не трогаем
            if (hasContentParagraph(el)) continue
            if (isProtected(el, ctx)) continue
            found.add(el)
        }
        // сносим самые внешние: если родитель уже помечен, ребёнок не нужен
        for (el in found) if (inside(el, root)) el.remove()
    }

    /** Ссылка на страницу «предпочтительный источник» Google (бейдж 9to5Mac и подобные). */
    private fun dropPreferredSourceLinks(root: Element) {
        val found = ArrayList<Element>()
        for (a in root.select("a[href]")) {
            if (!isGooglePreferredSource(a.attr("href"))) continue
            found.add(a)
        }
        for (a in found) {
            val parent = a.parent()
            a.remove()
            dropEmptiedAncestors(parent, root)
        }
    }

    private fun isGooglePreferredSource(href: String): Boolean {
        val raw = href.trim()
        if (raw.isEmpty()) return false
        val absolute = when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http://", ignoreCase = true) -> raw
            raw.startsWith("https://", ignoreCase = true) -> raw
            raw.contains(':') && !raw.startsWith("google", ignoreCase = true) -> return false
            else -> "https://$raw"
        }
        val uri = runCatching { URI(absolute) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (host != "google.com" && !host.endsWith(".google.com")) return false
        val path = uri.path?.lowercase() ?: return false
        return path.startsWith("/preferences/source")
    }

    /** Рекламные ссылки: rel=sponsored, метка erid, рекламные хосты. */
    private fun dropAdLinks(root: Element) {
        val found = ArrayList<Element>()
        for (a in root.select("a[href]")) {
            val rel = a.attr("rel")
            val href = a.attr("href")
            val sponsored = rel.isNotBlank() && tokens(rel).any { it.equals("sponsored", true) }
            val erid = href.contains("erid=", ignoreCase = true)
            val host = hostOf(href)
            val adHost = host != null && AD_HOSTS.any { host.contains(it, ignoreCase = true) }
            if (sponsored || erid || adHost) found.add(a)
        }
        for (a in found) {
            if (!inside(a, root)) continue
            // партнёрская ссылка внутри живого абзаца — снимаем только саму ссылку,
            // текст («…now available on Amazon») остаётся читателю
            val para = a.parents().firstOrNull { it.tagName().lowercase() in INLINE_LINK_PARENTS }
            val inline = para != null && para.text().length - a.text().length >= INLINE_TEXT_MIN
            if (inline) a.unwrap() else a.remove()
        }
    }

    /** Пиксели-трекеры: картинка с обоими размерами не больше 2 px, либо с трекерного адреса. */
    private fun dropTrackers(root: Element) {
        val found = ArrayList<Element>()
        for (img in root.select("img")) {
            val w = dimension(img, "width")
            val h = dimension(img, "height")
            val pixel = w != null && h != null && w <= PIXEL_LIMIT && h <= PIXEL_LIMIT
            // рекламный баннер: широкий и низкий (728x90, 970x90, 320x50 и т.п.)
            val banner = w != null && h != null &&
                w >= BANNER_MIN_WIDTH && h <= BANNER_MAX_HEIGHT && w >= h * 4
            val src = img.attr("src").ifBlank { img.attr("data-src") }
            val named = src.isNotBlank() && AD_IMAGE_NAME.containsMatchIn(src)
            if (pixel || banner || named || (src.isNotBlank() && isTrackerUrl(src))) found.add(img)
        }
        for (img in found) if (inside(img, root)) img.remove()
    }

    /** Пустые контейнеры, оставшиеся после удалений: снизу вверх. */
    private fun dropEmpty(root: Element) {
        val all = root.allElements.toList().sortedByDescending { depth(it) }
        for (el in all) {
            if (el === root) continue
            if (!inside(el, root)) continue
            if (el.text().isNotBlank()) continue
            if (el.selectFirst("img, picture, video, audio, source, table, hr, pre, code") != null) continue
            el.remove()
        }
    }

    private fun dropEmptiedAncestors(start: Element?, root: Element) {
        var el = start
        var steps = 0
        while (el != null && el !== root && steps < 3) {
            if (el.text().isNotBlank()) return
            if (el.selectFirst("img, picture, video, audio, table") != null) return
            val parent = el.parent()
            el.remove()
            el = parent
            steps++
        }
    }

    // --- вспомогательное -------------------------------------------------------

    private fun tokens(value: String): List<String> =
        value.split(' ', '\t', '\n', '\r', '\u000C').filter { it.isNotBlank() }

    /**
     * `AdBanner` читается как `Ad-Banner`: вставляем дефис на границе верблюжьего регистра,
     * чтобы правило границ слова увидело оба слова.
     */
    private fun tokenMatches(token: String, regex: Regex): Boolean {
        if (token.isEmpty()) return false
        val out = StringBuilder(token.length + 4)
        token.forEachIndexed { i, c ->
            if (i > 0 && c.isUpperCase() && !token[i - 1].isUpperCase()) out.append('-')
            out.append(c)
        }
        return regex.containsMatchIn(out.toString())
    }

    private const val PIXEL_LIMIT = 2

    /** Размеры рекламного баннера: широкий и низкий. */
    private const val BANNER_MIN_WIDTH = 400
    private const val BANNER_MAX_HEIGHT = 120

    /** Имя файла картинки, по которому видно баннер или трекер. */
    private val AD_IMAGE_NAME = Regex(
        "(?iu)(banner|baner|pixel|spacer|tracker|beacon|/ads?/|advert|promo|/adv/|count\\.gif)"
    )

    /** Абзац такой длины считается настоящим текстом статьи. */
    private const val CONTENT_PARAGRAPH = 150

    /** Внутри этих элементов ссылка считается частью фразы, а не отдельным блоком. */
    private val INLINE_LINK_PARENTS = setOf("p", "li", "h1", "h2", "h3")

    /** Сколько символов окружающего текста нужно, чтобы счесть ссылку частью фразы. */
    private const val INLINE_TEXT_MIN = 60

    private fun dimension(el: Element, name: String): Int? {
        sizeOf(el.attr(name))?.let { return it }
        val style = el.attr("style")
        if (style.isBlank()) return null
        for (part in style.split(';')) {
            val kv = part.split(':', limit = 2)
            if (kv.size != 2) continue
            if (!kv[0].trim().equals(name, ignoreCase = true)) continue
            sizeOf(kv[1])?.let { return it }
        }
        return null
    }

    private fun sizeOf(raw: String): Int? = raw.trim().lowercase().removeSuffix("px").trim().toIntOrNull()

    private fun hostOf(href: String): String? {
        val raw = href.trim()
        if (raw.isEmpty()) return null
        val absolute = when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("http://", ignoreCase = true) -> raw
            raw.startsWith("https://", ignoreCase = true) -> raw
            else -> return null
        }
        return runCatching { URI(absolute).host }.getOrNull()?.lowercase()
    }

    private fun inside(el: Element, root: Element): Boolean =
        el === root || el.parents().any { it === root }

    private fun depth(el: Element): Int = el.parents().size

    /** Первый настоящий абзац статьи: его нельзя снести вместе с рекламным контейнером. */
    private fun leadingParagraph(root: Element): Element? =
        root.select("p").firstOrNull { it.text().trim().length >= 40 }

    /**
     * Что нужно знать правилам об исходном дереве: вводный абзац статьи и элементы,
     * которые ДО чистки были настоящими рекламными контейнерами (внутри форма, кнопка,
     * фрейм или aside). Служебные теги к моменту решения уже вырезаны, поэтому признак
     * снимается заранее, по нетронутой копии.
     */
    private class Context(val lead: Element?) {

        private val adContainers = java.util.IdentityHashMap<Element, Boolean>()

        fun markAdContainers(root: Element) {
            for (el in root.allElements) {
                if (el.selectFirst("form, button, iframe, aside, input, select, textarea") != null) {
                    adContainers[el] = true
                }
            }
        }

        fun wasAdContainer(el: Element): Boolean = adContainers.containsKey(el)
    }

    /**
     * Внутри обёртки нет другого текста, кроме лид-абзаца: значит это обёртка лида,
     * а не рекламный блок, как бы ни назывался её class/id (`promo-block` и подобные).
     */
    private fun onlyLeadInside(el: Element, lead: Element): Boolean {
        val leadText = lead.text().trim()
        if (leadText.isEmpty()) return false
        return el.text().trim() == leadText
    }

    private fun isProtected(el: Element, ctx: Context): Boolean {
        val lead = ctx.lead ?: return false
        if (el === lead) return true
        if (lead.parent() === el) {
            // Ближайший предок лида — его обёртка. Рекламный токен в class/id сам по себе
            // не повод сносить её вместе с лидом: если внутри нет ничего, кроме лида
            // (служебная обвязка уже вырезана), обёртка защищена независимо от длины текста.
            // Настоящий рекламный контейнер (форма, кнопка, фрейм, aside внутри) сносим.
            if (ctx.wasAdContainer(el)) return false
            if (onlyLeadInside(el, lead)) return true
            // В обёртке есть и другой текст: это контейнер статьи, а не рекламная плашка.
            return el.text().length > 200
        }
        if (el.select("p").any { it === lead }) {
            // более дальний предок, в котором лежит вводный абзац: сносим только если
            // это явно мелкая обвязка (в ней кроме лида почти ничего нет)
            return el.text().length > 200
        }
        return false
    }
}
