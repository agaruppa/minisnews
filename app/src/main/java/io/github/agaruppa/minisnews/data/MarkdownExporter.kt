package io.github.agaruppa.minisnews.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import io.github.agaruppa.minisnews.parse.ArticleBlocks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Запись статей в Markdown в папку SAF (3.1, этап 6c). Без `androidx.documentfile`:
 * работаем через [DocumentsContract] напрямую (новых зависимостей проект не тянет).
 *
 * Содержимое и имена файлов считает чистая [MarkdownExport]; здесь — только ввод-вывод:
 * создать документ в дереве, перечислить занятые имена, записать байты.
 */
class MarkdownExporter(
    private val context: Context,
    private val feedRepository: FeedRepository,
) {

    /** Сколько звёздных статей берём за один проход экспорта. */
    private val limit = 200

    /**
     * Экспорт всех звёздных статей в дерево [treeUri].
     * Файл, который не удалось создать или записать, идёт в «пропущено» — проход не рвётся.
     */
    suspend fun exportStarred(treeUri: Uri): ExportReport = withContext(Dispatchers.IO) {
        val cards = runCatching {
            feedRepository.journal(
                unreadOnly = false,
                starredOnly = true,
                feedId = null,
                folderId = null,
                limit = limit,
            ).first()
        }.getOrDefault(emptyList())
        val taken = childrenNames(treeUri).toMutableList()
        var saved = 0
        var skipped = 0
        for (card in cards) {
            val body = runCatching { feedRepository.body(card.id) }.getOrNull()
            val blocks = ArticleBlocks.fromHtml(body?.contentHtml, card.url)
            val article = MarkdownArticle(
                title = card.title,
                feed = card.feedTitle,
                author = card.author,
                publishedAt = card.publishedAt,
                url = card.url,
                starred = card.isStarred,
                blocks = blocks,
                plain = if (blocks.isEmpty()) body?.contentText ?: card.summary else null,
            )
            val name = MarkdownExport.uniqueName(
                MarkdownExport.fileName(card.title, card.publishedAt),
                taken.toSet(),
            )
            val text = MarkdownExport.article(article)
            if (write(treeUri, name, text)) {
                taken += name
                saved++
            } else {
                skipped++
            }
        }
        ExportReport(saved = saved, skipped = skipped)
    }

    /** Записать одну статью в дерево (для читалки). @return имя файла или null при сбое. */
    suspend fun exportArticle(article: MarkdownArticle, treeUri: Uri): String? =
        withContext(Dispatchers.IO) {
            val name = MarkdownExport.uniqueName(
                MarkdownExport.fileName(article.title, article.publishedAt),
                childrenNames(treeUri),
            )
            if (write(treeUri, name, MarkdownExport.article(article))) name else null
        }

    /** Создать документ `text/markdown` в дереве и записать текст. */
    private fun write(treeUri: Uri, name: String, text: String): Boolean = runCatching {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        val doc = DocumentsContract.createDocument(resolver, parent, MIME, name) ?: return false
        resolver.openOutputStream(doc, "wt")?.use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: return false
        true
    }.getOrDefault(false)

    /** Имена документов, уже лежащих в дереве (для уникальных имён). */
    private fun childrenNames(treeUri: Uri): Set<String> {
        val out = HashSet<String>()
        runCatching {
            val resolver = context.contentResolver
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri),
            )
            resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    while (c.moveToNext()) {
                        val n = c.getString(0)
                        if (!n.isNullOrBlank()) out += n
                    }
                }
        }
        return out
    }

    companion object {
        /** MIME-тип файла Markdown. */
        const val MIME = "text/markdown"
    }
}
