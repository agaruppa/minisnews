# Minis News

Собственный RSS-ридер для Android: чтение лент, полный текст, чистка от рекламы, ИИ-перевод и поиск.
Пакет: `io.github.agaruppa.minisnews`, приложение «Minis News».
Лицензия: GPL-3.0-only, см. [LICENSE](LICENSE).
Репозиторий: https://github.com/agaruppa/minisnews

## Где что лежит

| Что | Где |
|---|---|
| Исходники (git, ветка `main`) | `debian-home:/home/minis/dev/minisnews` |
| Сборка и тесты | Mac mini, `~/projects/minisnews` (`JAVA_HOME=~/tools/jdk-21/Contents/Home`) |
| ТЗ владельца (снимок) | [`docs/PROJECT.md`](docs/PROJECT.md) |

Коммиты — только в `debian-home:/home/minis/dev/minisnews`, рабочее дерево там же. На Mac дерево
раскладывает `tools/test.sh` (rsync) — это копия, а не место для правок.

## Как собрать и проверить

Сборка и тесты — **только на Mac mini** (JDK 21 + Android SDK; в песочнице Alpine/PRoot запрещено).

```sh
sh tools/test.sh                 # все тесты проекта, контракт ниже
./gradlew :app:assembleDebug     # APK: app/build/outputs/apk/debug/app-debug.apk
```

`tools/test.sh` — единая точка запуска (из корня, без аргументов):

- на Mac (`uname = Darwin`) гоняет `./gradlew :app:testDebugUnitTest --rerun-tasks` в текущем каталоге;
- с другой машины синхронизирует дерево в `~/projects/minisnews` на Mac и запускает тесты там по ssh;
  нужен ssh-алиас `mac` или переменная `MINISNEWS_REMOTE=minis@100.118.8.101`;
- коды возврата: `0` — падений нет, `1` — есть падения, `2` — инфраструктурная ошибка,
  `3` — тестов нет;
- последняя строка — сводка вида
  `TESTS project=minisnews host=mac ok=279 fail=0 xfail=0 skip=0 total=279 rc=0 dur=…s version=0.1.0 apk=sha256:…`.

Контракт с системой тестирования: `tools/test.sh`, `build-kit.conf` (`name`, `host`, `workdir`,
`compile_cmd`, `test_cmd`, `artifact`, `version_source`), `tools/known-failures.txt` (известные
падения — по строке `Класс.тест` или `Класс`; упавший известный тест считается `xfail`, а не `fail`).

### Стек

- Kotlin 2.4.21, AGP 9.5.1, Gradle 9.8.2, Compose BOM 2026.09.00, Material 3
- Room 2.8.5 + KSP, DataStore Preferences, WorkManager
- OkHttp 5.5.0, jsoup 1.24.1, Coil 3.6.3, XmlPullParser из Android SDK (парсер лент без внешних зависимостей)
- Тесты: JUnit 4, Robolectric 4.17
- Один Gradle-модуль `:app`, ручной DI (`App` — composition root, без Koin/Hilt)
- `compileSdk 37` / `targetSdk 36` / `minSdk 30`, `versionName 0.1.0`, `versionCode 1`,
  `allowBackup="false"`, разрешения `INTERNET` и `ACCESS_NETWORK_STATE`

## Текущее состояние

**Сделаны этапы 1–6c**, версия 0.1.0, **279 unit-тестов, 0 падений**, схема БД **версия 2**
(`app/schemas/…/2.json`, миграция `MIGRATION_1_2`), debug-APK собирается.

**На реальном устройстве приложение ещё не запускалось** — живой проверки на телефоне не было.

### Что уже есть

- **Ленты**: толерантный парсер RSS 2.0 / Atom 1.0 / RDF-RSS 1.0, кодировки (windows-1251 и др.),
  даты RFC 822 / ISO 8601, склейка относительных ссылок, картинки из enclosure/media.
- **Сеть** на OkHttp: ETag / Last-Modified и ответ 304, параллельное обновление (8 потоков), gzip,
  редиректы, автопоиск ленты по HTML (`<link rel="alternate">`).
- **Журнал**: группировка по дням, фильтры «Все / Непрочитанные / Звёзды», выбор папки или канала,
  подгрузка старых при прокрутке, «прочитать всё», отметки «прочитано» и «звезда», квота канала
  (`daily_quota`).
- **Читалка**: полный текст (`article_bodies`), разбор на блоки (абзацы, заголовки, списки, картинки,
  код, цитаты), звёздочка, «прочитано/непрочитано», «поделиться», открытие оригинала в браузере.
- **Свой экстрактор полного текста** (`parse/ArticleExtractor.kt`, jsoup) и **своя чистка от рекламы**
  (`parse/AdStrip.kt`) — без внешних библиотек-экстракторов.
- **ИИ-перевод и ИИ-очистка одним проходом** (`ai/`): провайдеры, свой OpenAI-совместимый адрес и
  модель, ключ; перевод заголовка и блоков статьи, отмена перевода.
- **Поиск**: FTS4 (`unicode61`) с фильтрами (канал, папка, звёзды, период) и **сохранёнными поисками**
  (таблица `saved_searches`).
- **Подписки**: добавление канала по адресу или адресу сайта, папки, переименование, удаление,
  импорт и экспорт OPML.
- **Настройки**: реестр `data/settings/Setting.kt` (секции, типы, ключи) поверх DataStore Preferences.
- **Тема лончера Minis** через ContentProvider (11 колонок, кэш 12 часов, `ContentObserver`).
- **Автообновление** через WorkManager (`PeriodicWorkRequest`, минимум 15 минут).
- **Очистка старых статей** по возрасту (с опцией «не удалять непрочитанные»).
- **Бэкап/восстановление настроек** в JSON (`data/BackupCodec.kt`).
- **Экран «Обслуживание»**: размер хранилища, удаление тел статей / статей, экспорт в Markdown.
- **Экран «О приложении»**.
- **Жесты читалки и списка** (реестр настроек жестов: `reader_swipe_up/down`, `list_swipe_start/end/bottom`,
  раздел «Жесты» в настройках).

### Структура кода

```
app/src/main/java/io/github/agaruppa/minisnews/
  App.kt                 composition root, ручной DI
  ai/                    ИИ-перевод и очистка: AiContract, AiClient, AiProviders,
                         TranslationEngine, TranslationTarget (порт)
  data/                  FeedRepository, SettingsRepository, FullTextService,
                         SavedSearchRepository, Maintenance, MaintenanceRepository,
                         MarkdownExport(er), BackupCodec, Neighbours, OpmlMapper, Search,
                         DataTranslationTarget
  data/settings/         Setting.kt (реестр настроек), SettingsStore.kt
  data/db/               Room: Entities, Daos, AppDatabase (схемы в app/schemas)
  net/                   HttpClient, FeedFetcher, FeedDiscovery, PageFetcher
  parse/                 FeedParser, DateParser, FeedCharsets, XmlSanitizer, FeedModels,
                         ArticleBlocks, ArticleExtractor, AdStrip, FtsQuery, Opml
  refresh/               RefreshManager (8 потоков), RefreshWorker
  theme/                 LauncherTheme, ThemeRules, ThemeRepository, MinisPalette
  ui/                    MainActivity, AppNav, JournalScreen/State, ReaderScreen/State,
                         SearchScreen, SubscriptionsScreen/State, SettingsScreen,
                         SettingsSections, AiSettingsSection, BackupSection,
                         MaintenanceSection, AboutSection, Gestures, GestureModifiers, Common
app/src/test/java/io/github/agaruppa/minisnews/
  ai/ data/ net/ parse/ refresh/ theme/ ui/ arch/   JVM/Robolectric тесты
                         (образцы реальных лент — в app/src/test/resources/feeds)
```

**Правило границ пакетов** — `app/src/test/java/io/github/agaruppa/minisnews/arch/PackageRulesTest.kt`:
задаёт allow-list зависимостей между пакетами и запрещает циклы (`ai` не знает `data`, `parse` не знает
Room и т.д.). Новая зависимость между пакетами — сначала правка правила, потом код.

### База данных (версия 2)

`app/schemas/io.github.agaruppa.minisnews.data.db.AppDatabase/` — `1.json` и `2.json`,
`AppDatabase.MIGRATION_1_2` (миграция 1 → 2 добавлена на этапе 6c).

- `folders` — папки (id, name, position)
- `feeds` — каналы (url, title, site_url, folder_id, icon_url, daily_quota, position,
  last_fetched_at, etag, last_modified, error, error_at)
- `articles` — статьи (feed_id, guid, url, title, author, published_at, `published_day` в локальной TZ
  вида 20261225, fetched_at, is_read, is_starred, summary, image_url, content_loaded, translated_title,
  translated_lang, content_hash, read_at, cleaned_at)
- `article_bodies` — полный текст (article_id PK, content_html, content_text, translated_html)
- `articles_fts` — виртуальная таблица FTS4 (`title`, `content_text`, `tokenize=unicode61`),
  `rowid` = `articles.id`
- `saved_searches` — сохранённые поиски (запрос + фильтры)

## Что не сделано / дальше

- **v0.3 «Доводка»** — правки после обкатки на реальном устройстве. Из известного:
  горизонтальные свайпы читалки, перевод настроек «Язык», запоминание последнего периода поиска.
- **v1.1** — уведомления о новых статьях, виджет.
- **Живая проверка на телефоне** — приложение ещё не запускалось на устройстве.
- **Release** — собирается только debug; release-подпись и релизный канал не заведены.

Откат любого этапа — `git revert <commit>` (история линейная, по одному коммиту на этап).

## История этапов

| Этап | Что сделано | Дата |
|---|---|---|
| 1 | Каркас проекта, Room, ручной DI, парсер лент, сеть | 2026-12-25 |
| 2 | UI v0.1: журнал, читалка, поиск, подписки, настройки; контракт тестирования `tools/test.sh` | 2026-12-25 |
| 3 | Экстрактор полного текста, AdStrip, квота канала, область обновления | 2026-12-25 |
| 4 | ИИ-перевод и ИИ-очистка: провайдеры, ключ, настройки перевода | 2026-12-25 |
| Модульность A+ | Границы пакетов (`PackageRulesTest`), порт `TranslationTarget`, разрез цикла `data`↔`parse` | 2026-12-25 |
| 5 | Реестр настроек (`Setting`/`SettingsStore`), настройки списка/читалки/облика | 2026-12-25 |
| 6a | Жесты читалки и списка, переход к соседней статье | 2026-12-25 |
| 6b | Бэкап настроек (JSON), «Обслуживание», «О приложении» (`1d44d50`) | 2026-12-25 |
| 6c | Фильтры поиска, сохранённые поиски, миграция 1→2, экспорт в Markdown (`f2b36ce`) | 2026-12-25 |
