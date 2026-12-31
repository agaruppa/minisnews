package io.github.agaruppa.minisnews

import android.app.Application
import io.github.agaruppa.minisnews.ai.AiClient
import io.github.agaruppa.minisnews.ai.TranslationEngine
import io.github.agaruppa.minisnews.data.DataTranslationTarget
import io.github.agaruppa.minisnews.data.FeedRepository
import io.github.agaruppa.minisnews.data.FullTextService
import io.github.agaruppa.minisnews.data.MaintenanceRepository
import io.github.agaruppa.minisnews.data.MarkdownExporter
import io.github.agaruppa.minisnews.data.SavedSearchRepository
import io.github.agaruppa.minisnews.data.SettingsRepository
import io.github.agaruppa.minisnews.data.TopicTrackerService
import io.github.agaruppa.minisnews.data.TrackedTopicRepository
import io.github.agaruppa.minisnews.data.TrackingNavTarget
import io.github.agaruppa.minisnews.data.TrackingRunResult
import io.github.agaruppa.minisnews.data.db.AppDatabase
import io.github.agaruppa.minisnews.net.FeedDiscovery
import io.github.agaruppa.minisnews.net.FeedFetcher
import io.github.agaruppa.minisnews.net.HttpClient
import io.github.agaruppa.minisnews.net.PageFetcher
import io.github.agaruppa.minisnews.net.PublicNewsSearch
import io.github.agaruppa.minisnews.parse.FeedParser
import io.github.agaruppa.minisnews.refresh.RefreshManager
import io.github.agaruppa.minisnews.refresh.RefreshWorker
import io.github.agaruppa.minisnews.refresh.TrackingNotifier
import io.github.agaruppa.minisnews.refresh.TrackingWorker
import io.github.agaruppa.minisnews.theme.LauncherThemeReader
import io.github.agaruppa.minisnews.theme.ThemeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Ручной конструктор зависимостей (7): без Koin/Hilt. Граф живёт здесь и только здесь.
 */
class App : Application() {

    lateinit var database: AppDatabase
        private set
    lateinit var http: OkHttpClient
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var feedRepository: FeedRepository
        private set
    lateinit var fetcher: FeedFetcher
        private set
    lateinit var parser: FeedParser
        private set
    lateinit var discovery: FeedDiscovery
        private set
    lateinit var pageFetcher: PageFetcher
        private set
    lateinit var fullTextService: FullTextService
        private set
    lateinit var refreshManager: RefreshManager
        private set
    lateinit var themeRepository: ThemeRepository
        private set
    lateinit var aiClient: AiClient
        private set
    lateinit var translationEngine: TranslationEngine
        private set
    lateinit var maintenance: MaintenanceRepository
        private set
    /** Сохранённые поиски (3.1, этап 6c). */
    lateinit var savedSearches: SavedSearchRepository
        private set
    /** Экспорт статей в Markdown в папку SAF (3.1, этап 6c). */
    lateinit var markdownExporter: MarkdownExporter
        private set
    /** Отслеживаемые новостные сюжеты и живые хроники. */
    lateinit var trackedTopics: TrackedTopicRepository
        private set
    lateinit var publicNewsSearch: PublicNewsSearch
        private set
    lateinit var topicTracker: TopicTrackerService
        private set

    /**
     * Версия приложения для экрана «О приложении» (5.8, этап 6b): `BuildConfig` доступен
     * только корню — пакет `ui` его не импортирует (PackageRulesTest).
     */
    val versionLabel: String
        get() = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"

    /** Долгоживущая область для фоновых работ, не привязанных к экрану. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * Разовые сообщения для общего снэкбара (импорт OPML из внешнего intent, когда
     * экрана подписок на переднем плане нет). AppNav показывает текст и гасит его.
     */
    val uiMessages = MutableStateFlow<String?>(null)

    /** Отложенный переход из пуш-уведомления в папку «Отслеживаемые» или конкретную тему. */
    val pendingTrackingNav = MutableStateFlow<TrackingNavTarget?>(null)

    override fun onCreate() {
        super.onCreate()
        database = AppDatabase.build(this)
        http = HttpClient.create()
        settings = SettingsRepository(this)
        // Разовая миграция 0.1.2: старый дефолт темы «launcher» (палитра лончера) → «dynamic».
        appScope.launch { settings.migrateThemeModeDefault() }
        feedRepository = FeedRepository(database)
        fetcher = FeedFetcher(http)
        parser = FeedParser()
        discovery = FeedDiscovery(http)
        pageFetcher = PageFetcher(http)
        fullTextService = FullTextService(feedRepository, pageFetcher)
        maintenance = MaintenanceRepository(this, database, feedRepository)
        savedSearches = SavedSearchRepository(database)
        markdownExporter = MarkdownExporter(this, feedRepository)
        refreshManager = RefreshManager(
            repository = feedRepository,
            fetcher = fetcher,
            parser = parser,
            feedLimit = { settings.current().feedRefreshLimit },
            // Автоудаление старых статей в конце прохода обновления (5.5, этап 6b).
            afterRefresh = {
                val s = settings.current()
                if (s.autoDeleteEnabled && s.autoDeleteOnRefresh) {
                    maintenance.deleteOldArticles(
                        now = System.currentTimeMillis(),
                        days = s.autoDeleteDays,
                        includeUnread = s.autoDeleteUnread,
                    )
                }
            },
        )
        // ИИ-перевод и очистка (этап 4): свой клиент с длинным таймаутом чтения —
        // перевод большой статьи идёт десятки секунд.
        aiClient = AiClient(http)
        translationEngine = TranslationEngine(DataTranslationTarget(feedRepository, settings), aiClient, appScope)
        trackedTopics = TrackedTopicRepository(database)
        publicNewsSearch = PublicNewsSearch(http, parser)
        topicTracker = TopicTrackerService(
            topicRepo = trackedTopics,
            feedRepo = feedRepository,
            settings = settings,
            fullTextService = fullTextService,
            search = publicNewsSearch,
            aiClient = aiClient,
            translationEngine = translationEngine,
        )
        themeRepository = ThemeRepository(this, settings, LauncherThemeReader(this), appScope)
        themeRepository.start()

        // Перепланирование только при реальной смене интервала или флага Wi-Fi.
        appScope.launch {
            settings.settings
                .map { it.refreshIntervalMinutes to it.wifiOnly }
                .distinctUntilChanged()
                .collect { (intervalMinutes, wifiOnly) ->
                    // WorkManager может быть недоступен (например, в unit-тестах) —
                    // сбой планирования не должен ронять сборщик настроек.
                    runCatching { RefreshWorker.schedule(this@App, intervalMinutes, wifiOnly) }
                }
        }

        // Независимый планировщик отслеживаемых сюжетов: работает, пока есть хотя бы 1 активная тема.
        appScope.launch {
            combine(
                trackedTopics.topics.map { list -> list.any { it.isActive } }.distinctUntilChanged(),
                settings.settings.map { it.trackWifiOnly }.distinctUntilChanged(),
            ) { hasActive, wifiOnly -> hasActive to wifiOnly }
                .distinctUntilChanged()
                .collect { (hasActive, wifiOnly) ->
                    runCatching { TrackingWorker.schedule(this@App, hasActive, wifiOnly) }
                }
        }
    }

    /**
     * Запуск проверки отслеживаемых сюжетов с опциональной отправкой ежедневного пуш-уведомления.
     * При ручном запуске (`force = true`) пуш не дублируется — пользователь и так в приложении.
     */
    suspend fun runTrackedTopicsCheck(
        force: Boolean = false,
        onlyTopicId: Long? = null,
    ): TrackingRunResult {
        val result = topicTracker.checkAllDue(force = force, onlyTopicId = onlyTopicId)
        if (!force && result.updatedTopics.isNotEmpty()) {
            runCatching { TrackingNotifier.maybeNotify(this, result) }
        }
        return result
    }
}
