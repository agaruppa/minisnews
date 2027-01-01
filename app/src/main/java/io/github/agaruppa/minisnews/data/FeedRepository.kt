package io.github.agaruppa.minisnews.data

import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.data.db.ArticleBodyEntity
import io.github.agaruppa.minisnews.data.db.ArticleCard
import io.github.agaruppa.minisnews.data.db.ArticleEntity
import io.github.agaruppa.minisnews.data.db.ArticleFtsEntity
import io.github.agaruppa.minisnews.data.db.FeedEntity
import io.github.agaruppa.minisnews.data.db.FeedDayCount
import io.github.agaruppa.minisnews.data.db.FeedUnread
import io.github.agaruppa.minisnews.data.db.FolderEntity
import io.github.agaruppa.minisnews.parse.ArticleBlocks
import io.github.agaruppa.minisnews.parse.ExtractedArticle
import io.github.agaruppa.minisnews.parse.Opml
import io.github.agaruppa.minisnews.parse.ParsedFeed
import io.github.agaruppa.minisnews.parse.ParsedItem
import io.github.agaruppa.minisnews.parse.Text
import kotlinx.coroutines.flow.Flow
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId

/**
 * Каналы, папки и статьи: единственная точка записи в БД (4.1, 4.2).
 *
 * Запись ленты — одна транзакция на канал; дубликаты отсекаются уникальным индексом
 * (feed_id, guid). Лента читает лёгкую проекцию статей без `article_bodies`.
 * Полнотекстовый индекс `articles_fts` наполняется здесь же при сохранении статьи.
 */
class FeedRepository(private val db: AppDatabase) {

    private val feedDao = db.feedDao()
    private val articleDao = db.articleDao()
    private val folderDao = db.folderDao()

    val feeds: Flow<List<FeedEntity>> = feedDao.observeAll()

    val folders: Flow<List<FolderEntity>> = folderDao.observeAll()

    val unreadByFeed: Flow<List<FeedUnread>> = articleDao.observeUnreadByFeed()

    val unreadTotal: Flow<Int> = articleDao.observeUnreadTotal()

    val trackedUnreadTotal: Flow<Int> = articleDao.observeTrackedUnreadTotal()

    suspend fun feedList(): List<FeedEntity> = feedDao.getAll()

    suspend fun feed(id: Long): FeedEntity? = feedDao.getById(id)

    suspend fun folderList(): List<FolderEntity> = folderDao.getAll()

    /** Добавляет канал по адресу; если такой уже есть — возвращает его id. */
    suspend fun addFeed(url: String, title: String? = null, siteUrl: String? = null): Long {
        feedDao.idByUrl(url)?.let { return it }
        val id = feedDao.insert(FeedEntity(url = url, title = title, siteUrl = siteUrl))
        return if (id > 0) id else feedDao.idByUrl(url) ?: -1L
    }

    suspend fun updateFeed(feed: FeedEntity) = feedDao.update(feed)

    suspend fun renameFeed(feedId: Long, title: String) = feedDao.setTitle(feedId, title)

    suspend fun moveFeed(feedId: Long, folderId: Long?) = feedDao.setFolder(feedId, folderId)

    private suspend fun deleteBodiesChunked(ids: List<Long>) {
        if (ids.isEmpty()) return
        for (chunk in ids.chunked(SQLITE_BIND_CHUNK)) {
            articleDao.deleteBodies(chunk)
        }
    }

    private suspend fun deleteFtsChunked(ids: List<Long>) {
        if (ids.isEmpty()) return
        for (chunk in ids.chunked(SQLITE_BIND_CHUNK)) {
            articleDao.deleteFts(chunk)
        }
    }

    suspend fun deleteFeed(feedId: Long) {
        db.withTransaction {
            val ids = articleDao.allForFeed(feedId).map { it.id }
            deleteFtsChunked(ids)
            feedDao.deleteById(feedId)
        }
    }

    /**
     * «Удалить все подписки» (5.1): каналы, папки, статьи с телами и FTS — одной транзакцией.
     * @return сколько каналов удалено.
     */
    suspend fun deleteAllFeeds(): Int {
        var removed = 0
        db.withTransaction {
            val feeds = feedDao.getAll()
            removed = feeds.size
            val ids = feeds.map { it.id }
            if (ids.isNotEmpty()) {
                val articleIds = ids.flatMap { feedId -> articleDao.allForFeed(feedId).map { it.id } }
                deleteBodiesChunked(articleIds)
                deleteFtsChunked(articleIds)
                for (feedId in ids) articleDao.deleteForFeed(feedId)
            }
            feedDao.deleteAll()
            folderDao.deleteAll()
            // Страховка: осиротевшие хвосты FTS и тел.
            deleteFtsChunked(articleDao.orphanFtsIds())
            deleteBodiesChunked(articleDao.orphanBodyIds())
        }
        return removed
    }

    suspend fun markError(feedId: Long, message: String, at: Long = System.currentTimeMillis()) =
        feedDao.markError(feedId, message.take(500), at)

    suspend fun markNotModified(feedId: Long, etag: String?, lastModified: String?, now: Long) =
        feedDao.markFetched(feedId, null, null, now, etag, lastModified)

    // --- папки ---

    enum class FolderSort {
        NAME_ASC,
        NAME_DESC,
        UNREAD_DESC,
        FEEDS_DESC,
    }

    suspend fun addFolder(name: String): Long =
        folderDao.insert(FolderEntity(name = name.trim(), position = folderDao.count()))

    suspend fun renameFolder(folder: FolderEntity, name: String) =
        folderDao.update(folder.copy(name = name.trim()))

    suspend fun deleteFolder(folderId: Long) = folderDao.deleteById(folderId)

    /** Сохраняет явный порядок папок (индекс в списке → колонка position). */
    suspend fun reorderFolders(orderedIds: List<Long>) {
        if (orderedIds.isEmpty()) return
        db.withTransaction {
            orderedIds.forEachIndexed { idx, id ->
                folderDao.setPosition(id, idx)
            }
        }
    }

    /** Сдвигает папку на [delta] (-1 выше, +1 ниже) среди отсортированного списка папок. */
    suspend fun moveFolder(folderId: Long, delta: Int): Boolean {
        if (delta == 0) return false
        val list = folderDao.getAll().sortedWith(compareBy<FolderEntity> { it.position }.thenBy { it.name.lowercase() })
        val idx = list.indexOfFirst { it.id == folderId }
        if (idx < 0) return false
        val target = (idx + delta).coerceIn(0, list.lastIndex)
        if (target == idx) return false
        val mutable = list.toMutableList()
        val item = mutable.removeAt(idx)
        mutable.add(target, item)
        reorderFolders(mutable.map { it.id })
        return true
    }

    /** Сортирует все папки по выбранному правилу и закрепляет порядок в БД. */
    suspend fun sortFolders(
        mode: FolderSort,
        feeds: List<FeedEntity>? = null,
        unreadByFeed: Map<Long, Int> = emptyMap(),
    ) {
        val list = folderDao.getAll()
        if (list.size < 2) return
        val feedsByFolder = (feeds ?: feedDao.getAll()).groupBy { it.folderId }
        val sorted = when (mode) {
            FolderSort.NAME_ASC -> list.sortedBy { it.name.lowercase() }
            FolderSort.NAME_DESC -> list.sortedByDescending { it.name.lowercase() }
            FolderSort.UNREAD_DESC -> list.sortedWith(
                compareByDescending<FolderEntity> { f ->
                    feedsByFolder[f.id].orEmpty().sumOf { unreadByFeed[it.id] ?: 0 }
                }.thenBy { it.name.lowercase() }
            )
            FolderSort.FEEDS_DESC -> list.sortedWith(
                compareByDescending<FolderEntity> { f ->
                    feedsByFolder[f.id]?.size ?: 0
                }.thenBy { it.name.lowercase() }
            )
        }
        reorderFolders(sorted.map { it.id })
    }

    // --- OPML ---

    /**
     * Импорт OPML: папки создаются по имени (вложенность — по ближайшему родителю),
     * дубликаты каналов (уже в подписках или повтор внутри файла) пропускаются.
     * @return сколько каналов добавлено и сколько пропущено.
     */
    suspend fun importOpml(xml: String): OpmlMapper.ImportResult {
        val outlines = Opml.parse(xml)
        var added = 0
        var skipped = 0
        db.withTransaction {
            val folderIds = folderDao.getAll().associate { it.name.lowercase() to it.id }.toMutableMap()
            val seen = HashSet<String>()
            for (o in outlines) {
                val url = o.xmlUrl.trim()
                if (url.isEmpty() || !seen.add(url)) {
                    skipped++
                    continue
                }
                if (feedDao.idByUrl(url) != null) {
                    skipped++
                    continue
                }
                var folderId: Long? = null
                o.folder?.takeIf { it.isNotBlank() }?.let { name ->
                    val key = name.lowercase()
                    folderId = folderIds[key] ?: addFolder(name).also { folderIds[key] = it }
                }
                val id = feedDao.insert(FeedEntity(url = url, title = o.title, siteUrl = o.htmlUrl, folderId = folderId))
                if (id > 0) added++ else skipped++
            }
        }
        return OpmlMapper.ImportResult(added = added, skipped = skipped)
    }

    suspend fun exportOpml(): String = OpmlMapper.export(folderDao.getAll(), feedDao.getAll())

    // --- лента ---

    /**
     * Журнал статей: лёгкая проекция, фильтры и жёсткий LIMIT (подгрузка старых — ростом limit).
     * [retainedIds] удерживает на месте статьи, отмеченные прочитанными в текущей сессии
     * фильтра «Непрочитанные», чтобы они не исчезали и не сдвигали список после открытия/скролла.
     */
    fun journal(
        unreadOnly: Boolean,
        starredOnly: Boolean,
        feedId: Long?,
        folderId: Long?,
        limit: Int,
        ignoreQuota: Boolean = false,
        /** Сортировка списка (5.2): newest — новые сверху, oldest — старые сверху, feed — по каналу. */
        sort: String = SORT_NEWEST,
        retainedIds: Collection<Long> = emptyList(),
        trackedOnly: Boolean = false,
    ): Flow<List<ArticleCard>> {
        val safeRetained = if (unreadOnly && retainedIds.isNotEmpty()) {
            retainedIds.distinct().takeLast(MAX_RETAINED_BIND)
        } else {
            emptyList()
        }
        return articleDao.observeJournal(
            unreadOnly = unreadOnly,
            starredOnly = starredOnly,
            feedId = feedId,
            folderId = folderId,
            limit = limit,
            ignoreQuota = ignoreQuota,
            sort = sort,
            hasRetained = safeRetained.isNotEmpty(),
            retainedIds = safeRetained.ifEmpty { listOf(-1L) },
            trackedOnly = trackedOnly,
        )
    }

    /** Сколько статей каждого канала приходится на день [day] (счётчик квоты в подписках). */
    fun dayCounts(day: Int): Flow<List<FeedDayCount>> = articleDao.observeDayCounts(day)

    /** Поиск по словам без фильтров (прежний вызов; экран поиска ходит через [search]). */
    suspend fun search(query: String, limit: Int = 100): List<ArticleCard> =
        search(SearchQuery(text = query), limit)

    /**
     * Поиск с фильтрами (3.1, этап 6c): FTS + канал / папка / звёзды / период.
     * SQL собирает чистая [SearchSql]; пустой запрос без фильтров — пустая выдача.
     */
    suspend fun search(
        query: SearchQuery,
        limit: Int = 100,
        now: Long = System.currentTimeMillis(),
    ): List<ArticleCard> {
        val statement = SearchSql.build(query, now, limit) ?: return emptyList()
        return articleDao.rawCards(SimpleSQLiteQuery(statement.sql, statement.args.toTypedArray()))
    }

    suspend fun setRead(articleId: Long, read: Boolean, at: Long = System.currentTimeMillis()) =
        articleDao.setRead(articleId, read, if (read) at else null)

    suspend fun setStarred(articleId: Long, starred: Boolean) =
        articleDao.setStarred(articleId, starred)

    suspend fun markAllRead(
        feedId: Long? = null,
        folderId: Long? = null,
        starredOnly: Boolean = false,
        trackedOnly: Boolean = false,
    ): Int = articleDao.markAllRead(System.currentTimeMillis(), feedId, folderId, starredOnly, trackedOnly)

    /**
     * «Прочитать всё» с возвратом ID реально отмеченных статей одной транзакцией —
     * чтобы снэкбар мог точно отменить действие («Отменить»), не затрагивая уже прочитанные ранее.
     */
    suspend fun markAllReadReturningIds(
        feedId: Long? = null,
        folderId: Long? = null,
        starredOnly: Boolean = false,
        trackedOnly: Boolean = false,
    ): List<Long> {
        var ids: List<Long> = emptyList()
        db.withTransaction {
            ids = articleDao.unreadIdsForScope(feedId, folderId, starredOnly, trackedOnly)
            if (ids.isNotEmpty()) {
                articleDao.markAllRead(System.currentTimeMillis(), feedId, folderId, starredOnly, trackedOnly)
            }
        }
        return ids
    }

    /** Пакетный возврат статей в «непрочитанные» (отмена «Прочитать всё»). */
    suspend fun markUnreadBatch(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        for (chunk in ids.distinct().chunked(SQLITE_BIND_CHUNK)) {
            articleDao.markUnreadByIds(chunk)
        }
    }

    /**
     * Соседи статьи в журнале для свайпа «предыдущая / следующая статья» (этап 6a).
     * Порядок — как в списке статей (новые сверху), ограничение — последние [limit] статей.
     */
    suspend fun neighbourArticleIds(articleId: Long, limit: Int = NEIGHBOUR_SCAN): Neighbours =
        neighboursOf(articleDao.idsByDateDesc(limit), articleId)

    suspend fun article(articleId: Long): ArticleEntity? = articleDao.getById(articleId)

    suspend fun body(articleId: Long): ArticleBodyEntity? = articleDao.body(articleId)

    /**
     * Очистка кэша: удаляет статьи старше [days] дней (звёзды не трогает) вместе с их
     * записями FTS и телами (`article_bodies`). Порядок — тела, FTS, затем сами статьи,
     * одной транзакцией: недоделанной очистки не остаётся. @return сколько статей удалено.
     */
    suspend fun pruneOlderThan(days: Int, keepUnread: Boolean = true, now: Long = System.currentTimeMillis()): Int =
        deleteOldArticles(now = now, days = days, includeUnread = !keepUnread)

    /**
     * Автоудаление старых статей (5.5, этап 6b): статьи старше [days] дней вместе с телами,
     * кэшем перевода (`translated_html` в `article_bodies`, `translated_title` в `articles`)
     * и записями FTS — одной транзакцией, плюс подчистка осиротевших хвостов.
     * Звёзды не трогаются. [includeUnread] = false — старые непрочитанные остаются.
     * @return сколько статей удалено.
     */
    suspend fun deleteOldArticles(now: Long, days: Int, includeUnread: Boolean = false): Int {
        if (days <= 0) return 0
        val keepUnread = !includeUnread
        val cutoff = now - days.toLong() * 24L * 60L * 60L * 1000L
        var deleted = 0
        db.withTransaction {
            val ids = articleDao.idsOlderThan(cutoff, keepUnread)
            deleteBodiesChunked(ids)
            deleteFtsChunked(ids)
            deleted = articleDao.deleteOlderThan(cutoff, keepUnread)
            // Страховка: осиротевшие хвосты после ручных правок или старых версий.
            deleteFtsChunked(articleDao.orphanFtsIds())
            deleteBodiesChunked(articleDao.orphanBodyIds())
        }
        return deleted
    }

    /** Сколько статей канала за день (квота, 4.2). */
    suspend fun countForFeedDay(feedId: Long, day: Int): Int = articleDao.countForFeedDay(feedId, day)

    suspend fun countOverQuota(feedId: Long, day: Int, quota: Int): Int =
        if (quota <= 0) 0 else articleDao.countOverQuota(feedId, day, quota)

    // --- перевод и очистка ИИ (этап 4, 5.6) ---

    /** Кэш перевода: переведённый заголовок и язык — в articles, HTML — в article_bodies. */
    suspend fun saveTranslation(articleId: Long, title: String?, lang: String, html: String) {
        db.withTransaction {
            articleDao.setTranslatedTitle(articleId, title?.takeIf { it.isNotBlank() }, lang)
            // У статьи может не быть строки article_bodies (текст пришёл только из ленты):
            // UPDATE по ней ничего не меняет, и кэш перевода терялся бы — заводим строку.
            if (articleDao.body(articleId) == null) {
                articleDao.upsertBody(ArticleBodyEntity(articleId = articleId, translatedHtml = html))
            } else {
                articleDao.setTranslatedHtml(articleId, html)
            }
        }
    }

    /** Размер кэша переводов: (сколько статей, сколько знаков). */
    suspend fun translationCacheSize(): Pair<Int, Long> =
        articleDao.translatedCount() to articleDao.translatedChars()

    /** Очистка кэша переводов; возвращает число очищенных статей. */
    suspend fun clearTranslationCache(): Int {
        val count = articleDao.translatedCount()
        db.withTransaction {
            articleDao.clearTranslatedHtml()
            articleDao.clearTranslatedTitles()
        }
        return count
    }

    /** Пакетное сохранение переведённых заголовков ленты без изменения тела статьи. */
    suspend fun saveTranslatedTitles(titles: Map<Long, String>, lang: String) {
        if (titles.isEmpty()) return
        db.withTransaction {
            for ((id, title) in titles) {
                val clean = title.trim()
                if (clean.isNotEmpty()) articleDao.setTranslatedTitle(id, clean, lang)
            }
        }
    }

    /** Пакетная отметка статей прочитанными (при прокрутке). */
    suspend fun markReadBatch(ids: Collection<Long>, now: Long = System.currentTimeMillis()) {
        if (ids.isEmpty()) return
        for (chunk in ids.distinct().chunked(SQLITE_BIND_CHUNK)) {
            articleDao.markReadByIds(chunk, now)
        }
    }

    /** Статьи без перевода — для фонового прохода после обновления (5.6). */
    suspend fun untranslated(limit: Int): List<ArticleEntity> = articleDao.untranslated(limit)

    /** Свежие статьи без перевода заголовка на нужный язык. */
    suspend fun untranslatedTitles(lang: String, limit: Int): List<ArticleEntity> =
        articleDao.untranslatedTitles(lang, limit)

    /** Суточная квота канала (0 — без ограничения). */
    suspend fun setDailyQuota(feedId: Long, quota: Int) = feedDao.setDailyQuota(feedId, quota.coerceAtLeast(0))

    /**
     * Сохраняет полный текст, загруженный с сайта (4.3): тело статьи, отметки
     * `content_loaded` / `cleaned_at` / `content_hash` и запись FTS — одной транзакцией.
     * Переведённый HTML (этап 4) сохраняется, если он был.
     * @return true, если текст записан.
     */
    suspend fun saveFullText(
        articleId: Long,
        extracted: ExtractedArticle,
        now: Long = System.currentTimeMillis(),
    ): Boolean {
        if (extracted.contentText.isBlank() && extracted.contentHtml.isBlank()) return false
        val article = articleDao.getById(articleId) ?: return false
        val hash = sha256(extracted.contentText)
        // Заголовок из ленты не перетираем; если его не было — берём со страницы.
        val title = article.title?.takeIf { it.isNotBlank() }
            ?: extracted.title?.takeIf { it.isNotBlank() }
        db.withTransaction {
            if (article.title.isNullOrBlank() && title != null) articleDao.setTitle(articleId, title)
            if (article.imageUrl.isNullOrBlank()) {
                extracted.images.firstOrNull { it.isNotBlank() }?.let { img ->
                    articleDao.setImageIfMissing(articleId, img)
                }
            }
            val previous = articleDao.body(articleId)
            articleDao.upsertBody(
                ArticleBodyEntity(
                    articleId = articleId,
                    contentHtml = extracted.contentHtml,
                    contentText = extracted.contentText.takeIf { it.isNotBlank() },
                    translatedHtml = previous?.translatedHtml,
                )
            )
            articleDao.markContentLoaded(articleId, now, hash)
            articleDao.upsertFts(
                ArticleFtsEntity(
                    rowId = articleId,
                    title = title.orEmpty(),
                    contentText = extracted.contentText,
                )
            )
        }
        return true
    }

    /**
     * Сохраняет разобранную ленту: статьи + их тела + записи FTS + мета канала — одной транзакцией.
     * @return число новых статей.
     */
    suspend fun saveParsedFeed(
        feedId: Long,
        parsed: ParsedFeed,
        etag: String?,
        lastModified: String?,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        /** «Не больше статей из одного канала за обновление» (5.2); 0 — без ограничения. */
        maxItems: Int = 0,
    ): Int {
        var added = 0
        val items = if (maxItems > 0) parsed.items.take(maxItems) else parsed.items
        db.withTransaction {
            val pairs = items.mapNotNull { item ->
                toArticle(feedId, item, now, zone)?.let { article -> article to item }
            }
            val articles = pairs.map { it.first }
            if (articles.isNotEmpty()) {
                val ids = articleDao.insertAll(articles)
                for (i in articles.indices) {
                    val newId = ids.getOrNull(i) ?: -1L
                    if (newId == -1L) {
                        val img = articles[i].imageUrl
                        if (!img.isNullOrBlank()) {
                            articleDao.fillImageIfMissing(feedId, articles[i].guid, img)
                        }
                        continue
                    }
                    added++
                    val html = pairs[i].second.contentHtml
                    val plain = if (!html.isNullOrBlank()) {
                        ArticleBlocks.plainTextFromHtml(html, null).ifBlank { Text.clean(pairs[i].second.summary) }
                    } else {
                        Text.clean(pairs[i].second.summary)
                    }
                    if (!html.isNullOrBlank()) {
                        articleDao.upsertBody(
                            ArticleBodyEntity(
                                articleId = newId,
                                contentHtml = html,
                                contentText = plain.takeIf { it.isNotBlank() },
                            )
                        )
                    }
                    articleDao.upsertFts(
                        ArticleFtsEntity(
                            rowId = newId,
                            title = articles[i].title.orEmpty(),
                            contentText = plain,
                        )
                    )
                }
            }
            feedDao.markFetched(
                id = feedId,
                title = parsed.title?.takeIf { it.isNotBlank() },
                siteUrl = parsed.siteUrl?.takeIf { it.isNotBlank() },
                fetchedAt = now,
                etag = etag,
                lastModified = lastModified,
            )
        }
        return added
    }

    private fun toArticle(feedId: Long, item: ParsedItem, now: Long, zone: ZoneId): ArticleEntity? {
        val guid = item.guid?.takeIf { it.isNotBlank() }
            ?: item.url?.takeIf { it.isNotBlank() }
            ?: item.title?.takeIf { it.isNotBlank() }
            ?: return null
        val publishedAt = item.publishedAt ?: now
        return ArticleEntity(
            feedId = feedId,
            guid = guid,
            url = item.url,
            title = item.title,
            author = item.author,
            publishedAt = publishedAt,
            publishedDay = localDay(publishedAt, zone),
            fetchedAt = now,
            summary = item.summary,
            imageUrl = item.imageUrl,
            contentLoaded = isLikelyFullContent(item.contentHtml),
        )
    }

    companion object {
        /**
         * Минимальная длина плоского текста в `<content:encoded>` / `<content>`,
         * чтобы считать его полной статьёй из RSS, а не одноабзацным тизером
         * (как у Android Police, XDA и многих WordPress-лент).
         */
        const val MIN_FULL_CONTENT_CHARS = 600

        /**
         * Считается ли HTML из RSS-ленты полным текстом статьи (а не тизером с катом
         * вроде Habr `#habracut`, WordPress `#more-`, Ars Technica «Read full article»,
         * The Verge «Read the full story»).
         */
        fun isLikelyFullContent(html: String?): Boolean {
            if (html.isNullOrBlank()) return false
            if (Text.isTruncatedTeaserHtml(html)) return false
            val plain = ArticleBlocks.plainTextFromHtml(html, null).trim()
            return plain.length >= MIN_FULL_CONTENT_CHARS
        }

        /** Сортировки журнала (5.2). */
        const val SORT_NEWEST = "newest"
        const val SORT_OLDEST = "oldest"
        const val SORT_FEED = "feed"

        /** Сколько последних статей просматривается при поиске соседей для свайпа (6a). */
        const val NEIGHBOUR_SCAN = 600

        /** Размер батча для SQLite `IN (:ids)` (безопасно ниже лимита 999 на Android 11 / API 30). */
        const val SQLITE_BIND_CHUNK = 500

        /** Верхний предел удержанных в сессии «Непрочитанные» ID (с запасом под лимит SQLite 999). */
        const val MAX_RETAINED_BIND = 900

        /** Короткий хеш текста статьи: по нему видно, что тело уже обновлялось (content_hash). */
        fun sha256(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            return digest.take(16).joinToString("") { "%02x".format(it) }
        }

        /** Дата вида 20261225 в локальной зоне (под квоту и журнал). */
        fun localDay(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
            val d = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
            return d.year * 10000 + d.monthValue * 100 + d.dayOfMonth
        }

        /** Сегодняшний ключ дня (20261225) — для счётчика суточной квоты. */
        fun todayKey(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Int =
            localDay(now, zone)
    }
}
