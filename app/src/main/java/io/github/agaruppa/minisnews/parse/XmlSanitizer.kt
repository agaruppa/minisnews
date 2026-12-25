package io.github.agaruppa.minisnews.parse

/**
 * Чистка «дикого» XML перед разбором (риск 7 из ТЗ): невалидные символы, одиночные `&`,
 * HTML-сущности, которых нет в XML (`&nbsp;`, `&mdash;`), DOCTYPE с внутренним подмножеством.
 *
 * Два уровня: мягкий (первый проход) и жёсткий (второй, если мягкий не спас).
 * Текст при этом не переписывается по смыслу — только приводится к валидному XML.
 */
object XmlSanitizer {

    private val XML_DECL = Regex("""^\s*<\?xml[^>]*\?>""")
    private val DOCTYPE = Regex("""<!DOCTYPE[^>\[]*(\[[^\]]*])?\s*>""", RegexOption.IGNORE_CASE)
    private val NAMED = Regex("""&([A-Za-z][A-Za-z0-9]{1,31});""")
    private val BARE_AMP = Regex("""&(?!(#[0-9]+|#x[0-9A-Fa-f]+|[A-Za-z][A-Za-z0-9]*);)""")
    private val XML_SAFE = setOf("amp", "lt", "gt", "quot", "apos")

    fun sanitize(input: String, aggressive: Boolean): String {
        var s = input
        if (s.startsWith("\uFEFF")) s = s.substring(1)
        // 1. Символы, запрещённые в XML 1.0 (кроме \t \n \r), и нули.
        s = stripIllegal(s)
        // 2. XML-декларацию убираем: кодировка уже определена, а объявление с чужой
        //    кодировкой поверх Reader только мешает.
        s = XML_DECL.replace(s, "")
        // 3. DOCTYPE (в т.ч. с внутренним подмножеством сущностей) — в жёстком проходе.
        if (aggressive) s = DOCTYPE.replace(s, "")
        // 4. Именованные сущности: известные HTML → символ, неизвестные → &amp;name;
        s = NAMED.replace(s) { m ->
            val name = m.groupValues[1].lowercase()
            when {
                XML_SAFE.contains(name) -> m.value
                else -> Text.entityOrNull(name) ?: "&amp;" + m.groupValues[1] + ";"
            }
        }
        // 5. Одиночные амперсанды.
        s = BARE_AMP.replace(s, "&amp;")
        if (aggressive) {
            // 6. Совсем тяжёлый случай: `<` внутри текста ломает парсер. Убираем только
            //    заведомо не теги — «< » (с пробелом) и «<цифра».
            s = Regex("""<(?=[\s\d])""").replace(s, "&lt;")
        }
        return s
    }

    private fun stripIllegal(s: String): String {
        var needs = false
        for (ch in s) {
            if (isIllegal(ch)) {
                needs = true
                break
            }
        }
        if (!needs) return s
        val sb = StringBuilder(s.length)
        for (ch in s) if (!isIllegal(ch)) sb.append(ch)
        return sb.toString()
    }

    private fun isIllegal(ch: Char): Boolean {
        val c = ch.code
        if (ch == '\t' || ch == '\n' || ch == '\r') return false
        if (c < 0x20) return true
        if (c == 0xFFFE || c == 0xFFFF) return true
        return false
    }
}
