package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.data.settings.Setting
import io.github.agaruppa.minisnews.data.settings.SettingType

/**
 * Бэкап настроек (5.8, этап 6b): чистая логика без Android и без внешних библиотек.
 *
 * Формат файла:
 * ```json
 * {"app":"minisnews","version":1,"exportedAt":"2026-12-25T12:00:00Z",
 *  "settings":{"list_layout":"journal","reader_font_size":100}}
 * ```
 *
 * Правила:
 * - в экспорт попадают только ключи реестра [Setting] с `backupEligible = true`
 *   (секреты и служебные ключи отсекаются и в реестре, и в [BackupPlan]);
 * - при импорте неизвестные ключи, секреты, служебные ключи, значения неверного типа
 *   и недопустимые значения не роняют разбор, а попадают в [BackupResult.skipped];
 * - числовые значения приводятся к допустимому диапазону так же, как сеттерами
 *   `SettingsRepository` (см. [BackupRules.normalize]), строковые перечисления —
 *   только из фиксированного списка, иначе ключ пропускается.
 */
object BackupPlan {
    /** Метка приложения в файле: чужой файл не импортируется. */
    const val APP = "minisnews"

    /** Версия формата; несовпадение — понятный отказ. */
    const val VERSION = 1

    /** Префикс имени файла экспорта: `minisnews-backup-YYYYMMDD-HHMM.json`. */
    const val FILE_PREFIX = "minisnews-backup"

    /** Ключи, которые пишутся в файл: только `backupEligible`, без секретов и служебных. */
    val keys: List<Setting> = Setting.entries.filter { it.inBackup }

    /** Попадает ли ключ в бэкап. */
    fun includes(setting: Setting): Boolean = setting.inBackup
}

/** Почему ключ из файла не применён. */
enum class BackupSkipReason(val title: String) {
    UNKNOWN_KEY("неизвестный ключ"),
    NOT_IN_BACKUP("секрет или служебный ключ"),
    WRONG_TYPE("неверный тип значения"),
    INVALID_VALUE("недопустимое значение"),
}

/** Пропущенный при импорте ключ. */
data class BackupSkip(val key: String, val reason: BackupSkipReason)

/**
 * Итог разбора файла бэкапа.
 *
 * [error] != null — файл отвергнут целиком (битый JSON, чужое приложение, чужая версия),
 * применять нечего. Иначе — [applied] (id ключа → строковое представление значения)
 * и [skipped] (что и почему не применено).
 */
data class BackupResult(
    val applied: Map<String, String> = emptyMap(),
    val skipped: List<BackupSkip> = emptyList(),
    val error: String? = null,
    /** Метка времени из файла (`exportedAt`), если она там была. */
    val exportedAt: String? = null,
) {
    val ok: Boolean get() = error == null

    /** Итог для человека: «импортировано N настроек, пропущено M». */
    fun summary(): String = "Импортировано настроек: ${applied.size}, пропущено: ${skipped.size}"
}

/** Допустимые значения и диапазоны настроек (те же, что у сеттеров [SettingsRepository]). */
object BackupRules {

    /** Строковые настройки с фиксированным набором значений. */
    private val choices: Map<Setting, Set<String>> = mapOf(
        Setting.LIST_LAYOUT to setOf("journal", "cards", "compact"),
        Setting.LIST_SORT to setOf("newest", "oldest", "feed"),
        Setting.CARD_SIZE to setOf("small", "medium", "large"),
        Setting.READER_FONT to setOf("normal", "bold", "mono"),
        Setting.READER_THEME to setOf("app", "light", "dark", "sepia"),
        Setting.THEME_MODE to setOf("launcher", "dynamic", "system", "light", "dark"),
        Setting.READER_SWIPE_UP to setOf("disabled", "full_text", "previous"),
        Setting.READER_SWIPE_DOWN to setOf("disabled", "open_browser", "next", "full_text"),
        Setting.LIST_SWIPE_START to setOf("disabled", "toggle_read", "toggle_star", "open_browser", "share"),
        Setting.LIST_SWIPE_END to setOf("disabled", "toggle_read", "toggle_star", "open_browser", "share"),
        Setting.LIST_SWIPE_BOTTOM to setOf("disabled", "next_feed", "mark_all_read"),
        Setting.TRANSLATE_WHEN to setOf("onOpen", "button", "never", "background"),
        Setting.TRANSLATE_SCOPE to setOf("foreign", "all"),
    )

    /** Диапазоны числовых настроек (как в сеттерах SettingsRepository). */
    private val ranges: Map<Setting, IntRange> = mapOf(
        Setting.REFRESH_INTERVAL to -1..10_080,
        Setting.FEED_REFRESH_LIMIT to 0..1_000,
        Setting.READER_FONT_SIZE to 80..160,
        Setting.READER_LINE_HEIGHT to 100..200,
        Setting.READER_MARGINS to 0..48,
        Setting.UI_TEXT_SCALE to 85..130,
        Setting.TRANSLATE_LIMIT_CHARS to 0..Int.MAX_VALUE,
        Setting.CLEANUP_DAYS to 0..3_650,
        Setting.AUTO_DELETE_DAYS to 1..3_650,
    )

    /**
     * Приводит значение к допустимому виду; null — значение недопустимо (ключ пропускается).
     * Числа сужаются в диапазон (как сеттерами), строки из списка — только точное совпадение.
     */
    fun normalize(setting: Setting, value: Any): Any? = when (setting.type) {
        SettingType.BOOL -> value as? Boolean
        SettingType.INT -> (value as? Int)?.let { v -> ranges[setting]?.let { v.coerceIn(it) } ?: v }
        SettingType.LONG -> value as? Long
        SettingType.STRING -> {
            val s = value as? String ?: return null
            val allowed = choices[setting]
            when {
                allowed != null -> if (s in allowed) s else null
                else -> s.take(4096)
            }
        }
    }
}

object BackupCodec {

    /**
     * Сериализует снимок настроек в JSON. В файл попадают только ключи [BackupPlan.keys]:
     * остальные (секреты, служебные) отбрасываются молча — даже если их передали.
     */
    fun encode(values: Map<Setting, Any>, exportedAt: String): String {
        val sb = StringBuilder(512)
        sb.append("{\"app\":").append(quote(BackupPlan.APP))
        sb.append(",\"version\":").append(BackupPlan.VERSION)
        sb.append(",\"exportedAt\":").append(quote(exportedAt))
        sb.append(",\"settings\":{")
        var first = true
        for (setting in BackupPlan.keys) {
            val value = values[setting] ?: continue
            val normalized = BackupRules.normalize(setting, value) ?: continue
            if (!first) sb.append(',')
            first = false
            sb.append(quote(setting.id)).append(':').append(jsonValue(normalized))
        }
        sb.append("}}")
        return sb.toString()
    }

    /**
     * Разбирает JSON-бэкап. Никогда не бросает: битый файл, чужое приложение или чужая
     * версия возвращаются в [BackupResult.error], проблемные ключи — в [BackupResult.skipped].
     */
    fun decode(json: String): BackupResult {
        val root = try {
            Json.parse(json)
        } catch (e: JsonException) {
            return BackupResult(error = "Файл не разобран: ${e.message}")
        }
        val obj = root as? Map<*, *> ?: return BackupResult(error = "Файл не разобран: ожидался объект")
        val app = obj["app"] as? String
        if (app != BackupPlan.APP) {
            return BackupResult(
                error = if (app == null) "Файл не разобран: нет поля \"app\""
                else "Это не бэкап Minis News (app = \"$app\")"
            )
        }
        val version = (obj["version"] as? JsonNumber)?.toLongOrNull()
            ?: return BackupResult(error = "Файл не разобран: нет версии формата")
        if (version != BackupPlan.VERSION.toLong()) {
            return BackupResult(
                error = "Версия бэкапа $version не поддерживается (нужна ${BackupPlan.VERSION})"
            )
        }
        val settings = obj["settings"] as? Map<*, *>
            ?: return BackupResult(error = "Файл не разобран: нет раздела \"settings\"")

        val applied = LinkedHashMap<String, String>()
        val skipped = ArrayList<BackupSkip>()
        for ((rawKey, rawValue) in settings) {
            val key = rawKey as? String ?: continue
            val setting = Setting.byId(key)
            if (setting == null) {
                skipped += BackupSkip(key, BackupSkipReason.UNKNOWN_KEY)
                continue
            }
            if (!BackupPlan.includes(setting)) {
                skipped += BackupSkip(key, BackupSkipReason.NOT_IN_BACKUP)
                continue
            }
            val typed = toTyped(setting, rawValue)
            if (typed == null) {
                skipped += BackupSkip(key, BackupSkipReason.WRONG_TYPE)
                continue
            }
            val normalized = BackupRules.normalize(setting, typed)
            if (normalized == null) {
                skipped += BackupSkip(key, BackupSkipReason.INVALID_VALUE)
                continue
            }
            applied[key] = canonical(normalized)
        }
        return BackupResult(
            applied = applied,
            skipped = skipped,
            exportedAt = obj["exportedAt"] as? String,
        )
    }

    /** Значения [BackupResult.applied], приведённые к типам реестра (готовы к записи). */
    fun typed(result: BackupResult): Map<Setting, Any> {
        if (!result.ok) return emptyMap()
        val out = LinkedHashMap<Setting, Any>()
        for ((key, value) in result.applied) {
            val setting = Setting.byId(key) ?: continue
            if (!BackupPlan.includes(setting)) continue
            val parsed = fromCanonical(setting, value) ?: continue
            out[setting] = parsed
        }
        return out
    }

    /** Имя файла экспорта: `minisnews-backup-YYYYMMDD-HHMM.json`. */
    fun fileName(exportedAt: java.time.OffsetDateTime): String =
        BackupPlan.FILE_PREFIX + "-" + exportedAt.format(FILE_TIMESTAMP) + ".json"

    private val FILE_TIMESTAMP: java.time.format.DateTimeFormatter =
        java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")

    // --- значение JSON ↔ строка канонического вида ---

    private fun jsonValue(value: Any): String = when (value) {
        is Boolean -> value.toString()
        is Int, is Long -> value.toString()
        is String -> quote(value)
        else -> "null"
    }

    private fun canonical(value: Any): String = when (value) {
        is Boolean -> value.toString()
        is Int, is Long -> value.toString()
        else -> value.toString()
    }

    /** Значение из JSON → типизированное значение реестра; null — тип не подходит. */
    private fun toTyped(setting: Setting, raw: Any?): Any? = when (setting.type) {
        SettingType.BOOL -> raw as? Boolean
        SettingType.INT -> (raw as? JsonNumber)?.let { n ->
            val v = n.toLongOrNull() ?: return null
            if (v < Int.MIN_VALUE || v > Int.MAX_VALUE) return null
            v.toInt()
        }
        SettingType.LONG -> (raw as? JsonNumber)?.toLongOrNull()
        SettingType.STRING -> raw as? String
    }

    /** Строковое представление → значение нужного типа (для записи в DataStore). */
    private fun fromCanonical(setting: Setting, text: String): Any? = when (setting.type) {
        SettingType.BOOL -> text.toBooleanStrictOrNull()
        SettingType.INT -> text.toIntOrNull()
        SettingType.LONG -> text.toLongOrNull()
        SettingType.STRING -> text
    }

    /** Строка в кавычках с экранированием по RFC 8259. */
    private fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2)
        sb.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch < ' ') sb.append("\\u%04x".format(ch.code)) else sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}

/** Число JSON: хранит исходный текст, чтобы не терять точность и различать 1 и 1.5. */
class JsonNumber(val raw: String) {
    fun toLongOrNull(): Long? =
        if (raw.contains('.') || raw.contains('e') || raw.contains('E')) null else raw.toLongOrNull()

    override fun toString(): String = raw
}

/** Ошибка разбора JSON. */
class JsonException(message: String) : Exception(message)

/**
 * Минимальный разборщик JSON (объект, массив, строка, число, true/false/null) — без
 * внешних зависимостей: в проекте нет kotlinx.serialization, а тащить библиотеку ради
 * одного файла настроек не нужно.
 */
internal object Json {

    fun parse(text: String): Any? {
        val p = Parser(text)
        val value = p.value()
        p.skipWs()
        if (!p.atEnd()) throw JsonException("лишние символы в позиции ${p.pos}")
        return value
    }

    private class Parser(private val s: String) {
        var pos = 0
            private set

        fun atEnd(): Boolean = pos >= s.length

        fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun value(): Any? {
            skipWs()
            if (atEnd()) throw JsonException("неожиданный конец файла")
            return when (val c = s[pos]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> literal("true", true)
                'f' -> literal("false", false)
                'n' -> literal("null", null)
                else -> if (c == '-' || c.isDigit()) number() else throw JsonException("неожиданный символ '$c' в позиции $pos")
            }
        }

        private fun literal(word: String, result: Any?): Any? {
            if (!s.startsWith(word, pos)) throw JsonException("ожидалось $word в позиции $pos")
            pos += word.length
            return result
        }

        private fun obj(): Map<String, Any?> {
            pos++ // {
            val out = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return out
            }
            while (true) {
                skipWs()
                if (atEnd() || s[pos] != '"') throw JsonException("ожидался ключ в позиции $pos")
                val key = string()
                skipWs()
                if (atEnd() || s[pos] != ':') throw JsonException("ожидалось ':' в позиции $pos")
                pos++
                out[key] = value()
                skipWs()
                if (atEnd()) throw JsonException("объект не закрыт")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return out
                    }
                    else -> throw JsonException("ожидалась ',' или '}' в позиции $pos")
                }
            }
        }

        private fun array(): List<Any?> {
            pos++ // [
            val out = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return out
            }
            while (true) {
                out += value()
                skipWs()
                if (atEnd()) throw JsonException("массив не закрыт")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return out
                    }
                    else -> throw JsonException("ожидалась ',' или ']' в позиции $pos")
                }
            }
        }

        private fun string(): String {
            pos++ // открывающая кавычка
            val sb = StringBuilder()
            while (true) {
                if (atEnd()) throw JsonException("строка не закрыта")
                val c = s[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (atEnd()) throw JsonException("обрыв escape-последовательности")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                if (pos + 4 > s.length) throw JsonException("обрыв \\u")
                                val hex = s.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: throw JsonException("плохой \\u$hex")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw JsonException("неизвестная escape-последовательность \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun number(): JsonNumber {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E' || s[pos] == '+' || s[pos] == '-')) pos++
            val raw = s.substring(start, pos)
            if (raw.isEmpty() || raw == "-") throw JsonException("плохое число в позиции $start")
            return JsonNumber(raw)
        }
    }
}
