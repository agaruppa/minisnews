package io.github.agaruppa.minisnews.ui

import io.github.agaruppa.minisnews.parse.Opml

/**
 * Тексты импорта OPML (файл из другого приложения, «Поделиться», буфер обмена).
 * Чистые функции без Android — их проверяет `ImportMessagesTest`.
 */
object ImportMessages {

    /** Итог импорта: «Добавлено каналов: N, пропущено: M». */
    fun result(added: Int, skipped: Int): String =
        "Добавлено каналов: $added, пропущено: $skipped"

    /** В буфере обмена пусто или лежит не текст. */
    fun noClipboard(): String = "В буфере нет OPML"

    /** Содержимое не похоже на OPML (нет ни `<opml`, ни `<outline`). */
    fun notOpml(): String = "Файл не похож на OPML"

    /** Файл не открылся/не прочитался: причина — в хвосте сообщения. */
    fun readFailed(reason: String?): String =
        "Не удалось прочитать файл: " + (reason?.takeIf { it.isNotBlank() } ?: "неизвестная ошибка")

    /**
     * Проверка текста перед импортом: null — можно разбирать, иначе готовое сообщение.
     * [empty] — что сказать, если текста нет вовсе (у буфера и у файла оно разное).
     */
    fun check(text: String?, empty: String = notOpml()): String? = when {
        text.isNullOrBlank() -> empty
        !Opml.looksLikeOpml(text) -> notOpml()
        else -> null
    }
}
