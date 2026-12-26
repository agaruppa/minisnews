# Minis News

Собственный RSS-ридер для Android: чтение лент, полный текст, чистка от рекламы, ИИ-перевод и поиск.
Пакет: `io.github.agaruppa.minisnews`, приложение «Minis News».
Лицензия: GPL-3.0-only, см. [LICENSE](LICENSE).
Репозиторий: https://github.com/agaruppa/minisnews

## Где что лежит

| Что | Где |
|---|---|
| Исходники (git, ветка `main`) | Mac mini, `~/dev/minis/minisnews` — рабочая копия для правок и тестов |
| Зеркало на VM (сборка/релизы) | `debian-home:/home/minis/dev/minisnews` |
| Сборка и тесты | Mac mini, `~/dev/minis/minisnews` (`JAVA_HOME=~/tools/jdk-21/Contents/Home`) |
| ТЗ владельца (снимок) | [`docs/PROJECT.md`](docs/PROJECT.md) |

Синхронизация — только через git (`git pull --ff-only` / `git push`); rsync и копирование деревьев
между машинами не используются.

## Как собрать и проверить

Сборка и тесты — **только на Mac mini** (JDK 21 + Android SDK; в песочнице Alpine/PRoot запрещено).

```sh
sh tools/test.sh                 # все тесты проекта, контракт ниже
./gradlew :app:assembleDebug     # APK: app/build/outputs/apk/debug/app-debug.apk
```

`tools/test.sh` — единая точка запуска (из корня, без аргументов):

- на Mac (`uname = Darwin`) гоняет `./gradlew :app:testDebugUnitTest --rerun-tasks` в текущем каталоге;
- на Linux (debian-home / песочница) тесты не запускает: печатает подсказку
  `ssh mac 'cd ~/dev/minis/minisnews && git pull --ff-only && sh tools/test.sh'` и выходит с кодом 2;
- коды возврата: `0` — падений нет, `1` — есть падения, `2` — инфраструктурная ошибка,
  `3` — тестов нет;
- последняя строка — сводка вида
  `TESTS project=minisnews host=mac ok=295 fail=0 xfail=0 skip=0 total=295 rc=0 dur=…s version=0.1.1 apk=sha256:…`.

Контракт с системой тестирования: `tools/test.sh`, `build-kit.conf` (`name`, `host`,
`compile_cmd`, `test_cmd`, `artifact`, `version_source`), `tools/known-failures.txt` (известные
падения — по строке `Класс.тест` или `Класс`; упавший известный тест считается `xfail`, а не `fail`).

### Стек

- Kotlin 2.4.21, AGP 9.5.1, Gradle 9.8.2, Compose BOM 2026.09.00, Material 3
- Room 2.8.5 + KSP, DataStore Preferences, WorkManager
- OkHttp 5.5.0, jsoup 1.24.1, Coil 3.6.3, XmlPullParser из Android SDK (парсер лент без внешних зависимостей)
- Тесты: JUnit 4, Robolectric 4.17
- Один Gradle-модуль `:app`, ручной DI (`App` — composition root, без Koin/Hilt)
- `compileSdk 37` / `targetSdk 36` / `minSdk 30`, `versionName 0.1.3`, `versionCode 4`,
  `allowBackup="false"`, разрешения `INTERNET` и `ACCESS_NETWORK_STATE`

## Текущее состояние

**Сделаны этапы 1–6c, редизайн интерфейса (3 шага) и правки по отзыву владельца**, версия 0.1.3, **299 unit-тестов, 0 падений**,
схема БД **версия 2** (`app/schemas/…/2.json`, миграция `MIGRATION_1_2`), debug-APK собирается.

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

### Интерфейс и тема

Оформление — Material 3 в собственной тональности; всё оформление живёт в `ui/theme/`
(`Color.kt` — схема, `Type.kt` — шкала начертаний, `Shape.kt` — скругления, `Dimensions.kt` — размеры).

- **Схема M3** (`MinisNewsTheme`): по умолчанию **«Обои» — Material You**: динамическая палитра
  обоев Android 12+ (`dynamicLightColorScheme`/`dynamicDarkColorScheme`), на Android 11 и ниже —
  своя палитра-фолбэк. Ещё есть светлая, тёмная, системная и «Тема лончера Minis» (палитра из
  ContentProvider); режим — настройка `theme_mode` (раздел «Отображение и Облик» → «Тема»).
  В 0.1.2 сохранённое значение «launcher» (старый дефолт) один раз мигрирует в «dynamic».
  Недостающие роли схемы выводятся из палитры нейтрально: `secondary` — primary с насыщенностью
  ×0.35, `tertiary` — primary с насыщенностью ×0.5 и сдвигом оттенка ≤ 15°, их контейнеры —
  `lerp(surface, primary, 0.12–0.14)`, без дефолтных фиолетовых ролей.
- **Типографика** (`Type.kt`): `headlineMedium 28/36` — заголовок статьи, `titleLarge 22/28` — шапка,
  `titleMedium 16/24` — карточка, `bodyLarge 16/24` — тело, `bodyMedium 14/20` — вторичное,
  `labelMedium 12/16` — метаданные. Масштаб «Размер текста интерфейса» 85…130 % (`scaledTypography`).
- **Навигация**: четыре равноправные вкладки — Журнал, Поиск, Подписки, Настройки. На телефоне —
  своя компактная нижняя полоса 56 dp (`BottomBar.kt`): иконка 24 dp + подпись `labelSmall`,
  выбранный пункт — `primary` с коротким подчёркиванием, без крупных pill-плашек; системный инсет
  снизу добавляется один раз. На ширине ≥ 600 dp — боковой рельс M3.
- **Шапки** (`TopBars.kt`): у корней вкладок и у вложенных экранов — одна компактная шапка
  фиксированной высоты 60 dp (`Dimensions.TopBarHeight`), без «медиум»-заголовка и без
  сворачивания по прокрутке (`nestedScroll` экранам не нужен); счётчик непрочитанных в журнале
  остаётся бейджем у заголовка.
- **Импорт подписок**: строка «Импорт подписок из OPML» — первой строкой списка «Подписки»
  (и кнопка в пустом состоянии); открывает диалог «файл или буфер обмена».
- **Карточки**: статьи (`ArticleCard.kt`) и каналы (`SubscriptionsScreen.kt`) — карточки
  `shapes.medium`, непрочитанное на `surfaceContainerHigh`, прочитанное на `surfaceContainerLow`,
  зазор 8 dp, без разделителей-линий.
- **Размеры — только из `Dimensions`**: в `ui/` нет литералов `.dp` (кроме конвертации настроек
  в `GestureModifiers.kt`); поля экрана, зазоры, зоны касания ≥ 48 dp и превью берутся оттуда.
- **Один `SnackbarHost` на приложение** (`AppNav.kt` + `LocalSnackbar.kt`): экраны берут состояние
  через `LocalSnackbarHostState`, поэтому позиция и отступы сообщений одинаковые на всех вкладках.
  Ошибки обновления показываются снекбаром с кнопкой «Повторить».
- **Доступность**: `contentDescription` у всех иконочных кнопок, зоны касания ≥ 48 dp,
  семантика заголовка (`heading()`) у заголовка статьи, `liveRegion` у статусов обновления,
  перевода, загрузки полного текста и поиска.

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
                         MaintenanceSection, AboutSection, Gestures, GestureModifiers, Common,
                         TopBars, BottomBar, ArticleCard, StateViews, LocalSnackbar
  ui/theme/              MinisNewsTheme, Color (+ ReaderPalette), Type, Shape, Dimensions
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
| Редизайн UI, этап 1/3 | Полная схема M3, типографика, нижняя навигация и боковой рельс (`2909da1`) | 2026-12-25 |
| Редизайн UI, этап 2/3 | Карточки статей, общие состояния экранов, отступы из `Dimensions` (`4b51a5d`) | 2026-12-25 |
| Редизайн UI, этап 3/3 | Каналы карточками, один `SnackbarHost`, доступность, версия 0.1.1 | 2026-12-25 |
| Правки по отзыву, 0.1.2 | Тема по умолчанию «Обои», нейтральные secondary/tertiary, компактные шапка 60 dp и нижняя полоса 56 dp, заметный «Импорт подписок из OPML» | 2026-12-25 |
| 0.1.3 | Шапка: 60 dp контента под статус-баром (инсет снаружи, `TopAppBar` с нулевыми инсетами), тест миграции темы | 2026-12-26 |
