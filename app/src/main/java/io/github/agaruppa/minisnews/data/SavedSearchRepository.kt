package io.github.agaruppa.minisnews.data

import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.data.db.SavedSearchEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Сохранённый поиск (3.1, этап 6c): имя + запрос + фильтры + позиция в списке.
 * Модель для UI и `data` — без Room-типов, чтобы экран поиска не знал про `data.db`.
 */
data class SavedSearch(
    val id: Long,
    val name: String,
    val query: SearchQuery,
    val position: Int = 0,
)

/** Подсказка имени для нового сохранённого поиска — чистая функция. */
object SavedSearchNaming {

    /** Максимум знаков в имени: длинное имя ломает чипсы в списке. */
    const val MAX_NAME = 60

    /**
     * Имя по умолчанию: текст запроса, а если слов нет — по фильтрам
     * («Звёзды · 7 дней»). Пользователь может переписать его в диалоге.
     */
    fun suggest(query: SearchQuery): String {
        val q = query.normalized
        if (q.text.isNotBlank()) return q.text.take(MAX_NAME)
        val parts = ArrayList<String>()
        if (q.starredOnly) parts += "Звёзды"
        if (q.periodDays != SearchPeriod.ANY) parts += SearchPeriod.label(q.periodDays)
        if (q.feedId != null) parts += "канал"
        if (q.folderId != null) parts += "папка"
        return parts.joinToString(" · ").ifEmpty { "Поиск" }.take(MAX_NAME)
    }

    /** Имя из диалога: обрезаем пробелы и длину; пусто — подсказка. */
    fun clean(name: String, query: SearchQuery): String =
        name.trim().take(MAX_NAME).ifEmpty { suggest(query) }
}

/**
 * Хранилище сохранённых поисков: CRUD и порядок. Единственная точка записи в
 * `saved_searches`; таблица появилась в версии схемы 2 (миграция 1 → 2).
 */
class SavedSearchRepository(db: AppDatabase) {

    private val dao = db.savedSearchDao()

    /** Все сохранённые поиски по порядку (поток для экрана поиска). */
    val saved: Flow<List<SavedSearch>> = dao.observeAll().map { rows -> rows.map { it.toModel() } }

    suspend fun list(): List<SavedSearch> = dao.getAll().map { it.toModel() }

    suspend fun byId(id: Long): SavedSearch? = dao.getById(id)?.toModel()

    /** Новый поиск в конец списка. @return id записи. */
    suspend fun save(name: String, query: SearchQuery): Long {
        val q = query.normalized
        return dao.insert(
            SavedSearchEntity(
                name = SavedSearchNaming.clean(name, q),
                query = q.text,
                feedId = q.feedId,
                folderId = q.folderId,
                starredOnly = q.starredOnly,
                periodDays = q.periodDays,
                position = dao.nextPosition(),
            )
        )
    }

    /** Переименование; позиция и фильтры сохраняются. @return false — записи нет. */
    suspend fun rename(id: Long, name: String): Boolean {
        val row = dao.getById(id) ?: return false
        val cleaned = name.trim().take(SavedSearchNaming.MAX_NAME)
        if (cleaned.isEmpty()) return false
        dao.update(row.copy(name = cleaned))
        return true
    }

    /** Удаление. @return true, если запись была. */
    suspend fun delete(id: Long): Boolean {
        val row = dao.getById(id) ?: return false
        dao.deleteById(row.id)
        return true
    }

    suspend fun count(): Int = dao.count()

    /** Запрос сохранённого поиска — то, что применяет экран поиска. */
    fun apply(saved: SavedSearch): SearchQuery = saved.query
}

/** Строка таблицы → модель. */
internal fun SavedSearchEntity.toModel(): SavedSearch = SavedSearch(
    id = id,
    name = name,
    query = SearchQuery(
        text = query,
        feedId = feedId,
        folderId = folderId,
        starredOnly = starredOnly,
        periodDays = periodDays,
    ),
    position = position,
)
