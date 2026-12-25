package io.github.agaruppa.minisnews.parse

/**
 * Запрос пользователя → безопасное выражение для FTS4 MATCH (unicode61).
 *
 * Слова соединяются через AND, каждое берётся в кавычки и получает `*` (поиск по началу слова).
 * Символы, которые FTS понимает как операторы (`"`, `*`, `-`, `(`, `)`, `:`, `OR`, `NOT`),
 * не попадают в выражение: остаются только буквы и цифры.
 *
 * null — искать нечего (пустой ввод или одни знаки).
 */
object FtsQuery {

    private val OPERATORS = setOf("OR", "AND", "NOT", "NEAR")

    fun build(input: String?): String? {
        if (input.isNullOrBlank()) return null
        val words = input.split(Regex("""[\s,.;:!?()\[\]{}"'«»]+"""))
            .map { w -> w.lowercase().filter { it.isLetterOrDigit() } }
            .filter { it.isNotEmpty() }
            .distinct()
        if (words.isEmpty()) return null
        // FTS4: префикс — только `слово*` без кавычек; кавычки + `*` в FTS4 не работают.
        // Служебные слова (OR/AND/NOT/NEAR) берём в кавычки как обычное слово.
        return words.joinToString(" AND ") { w ->
            if (w.uppercase() in OPERATORS) "\"$w\"" else "$w*"
        }
    }
}
