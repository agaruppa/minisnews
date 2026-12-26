package io.github.agaruppa.minisnews.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.refresh.RefreshManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Импорт OPML из внешнего приложения: «Открыть с помощью» (ACTION_VIEW, файл content|file)
 * и «Поделиться» (ACTION_SEND, файл в EXTRA_STREAM или текст в EXTRA_TEXT).
 * Разбор и запись — тем же путём, что импорт из подписок ([FeedRepository.importOpml]).
 */
object OpmlImport {

    /** Что пришло снаружи: файл (uri) или текст (EXTRA_TEXT). */
    data class Payload(val uri: Uri? = null, val text: String? = null)

    /** Достаёт полезную нагрузку из intent; null — это не импорт OPML. */
    fun payloadOf(intent: Intent?): Payload? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { Payload(uri = it) }
            Intent.ACTION_SEND -> {
                val stream = streamOf(intent)
                val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                when {
                    stream != null -> Payload(uri = stream, text = text)
                    !text.isNullOrBlank() -> Payload(text = text)
                    else -> null
                }
            }
            else -> null
        }
    }

    private fun streamOf(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }

    /** Текст из буфера обмена; null — буфер пуст или в нём не текст. */
    fun readClipboard(context: Context): String? {
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(context)?.toString()
    }

    /** Верхний предел размера OPML-файла (защита от OOM на случайном большом файле). */
    const val MAX_OPML_BYTES = 10 * 1024 * 1024

    /** Читает содержимое файла (блокирующе — вызывать на IO-потоке). */
    fun read(context: Context, payload: Payload): Result<String> {
        val uri = payload.uri
        if (uri != null) {
            return runCatching {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: error("файл недоступен")
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                stream.use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_OPML_BYTES) error("файл слишком большой (> 10 МБ)")
                        out.write(buf, 0, n)
                    }
                }
                out.toByteArray().toString(Charsets.UTF_8).removePrefix("\uFEFF")
            }
        }
        val text = payload.text
        return if (text.isNullOrBlank()) {
            Result.failure(IllegalStateException("пустое содержимое"))
        } else {
            Result.success(text.removePrefix("\uFEFF"))
        }
    }

    /**
     * Импорт текста OPML в подписки: возвращает готовое сообщение для снэкбара.
     * Обновление каналов уходит в фон, чтобы сообщение показалось сразу.
     */
    suspend fun importText(
        repo: FeedRepository,
        refresh: RefreshManager,
        xml: String,
        scope: CoroutineScope,
    ): String {
        val res = repo.importOpml(xml)
        if (res.added > 0) scope.launch { runCatching { refresh.refreshAll() } }
        return ImportMessages.result(res.added, res.skipped)
    }
}
