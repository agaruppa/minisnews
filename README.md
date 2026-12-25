# Minis News

Собственный RSS-ридер для Android — отдельное приложение (не форк My News).
Пакет: `io.github.agaruppa.minisnews`, приложение «Minis News».

## Текущее состояние

**Этап 1 и этап 2 сделаны** (версия 0.1.0, 74 unit-теста зелёные, debug-APK собирается).

Сделано:

- каркас проекта, база данных Room (схема 1, экспорт в `app/schemas/`), ручной DI в `App`;
- толерантный парсер лент RSS 2.0 / Atom 1.0 / RDF-RSS 1.0, кодировки (windows-1251 и др.),
  даты RFC 822 / ISO 8601, склейка относительных ссылок, картинки из enclosure/media;
- сеть на OkHttp: ETag / Last-Modified, ответ 304, параллельное обновление каналов (8 потоков),
  автопоиск ленты по HTML (`<link rel="alternate">`);
- журнал статей: группировка по дням, фильтры «Все / Непрочитанные / Звёзды», выбор папки или
  канала, `LIMIT` с подгрузкой старых при прокрутке, «прочитать всё», отметки «прочитано» и
  «звезда»;
- читалка: полный текст статьи (`article_bodies`), разбор на блоки (абзацы, заголовки, списки,
  картинки, код, цитаты), звёздочка, «прочитано/непрочитано», «поделиться», открытие оригинала
  в браузере;
- полнотекстовый поиск FTS4 (`unicode61`): по заголовку и чистому тексту, запрос
  `слово*` через AND, поиск с задержкой 250 мс, ошибка поиска показывается пользователю;
- подписки: добавление канала по адресу или адресу сайта, папки, переименование, удаление,
  импорт и экспорт OPML;
- настройки (DataStore Preferences): интервал автообновления, «только по Wi-Fi», обновление при
  открытии, режим темы, кэш темы лончера;
- очистка старых статей по возрасту (экран настроек: «Очистить старые статьи…», с опцией
  «не удалять непрочитанные»);
- автообновление через WorkManager (`PeriodicWorkRequest`, минимум 15 минут, перепланирование
  только при смене настроек);
- тема лончера Minis через ContentProvider (11 колонок, кэш 12 часов, `ContentObserver`).

Не сделано (следующие этапы):

- перевод статей на русский (поля `translated_title` / `translated_lang` / `translated_html`
  в схеме зарезервированы, логики нет);
- очистка прочитанного текста от рекламы и мусора (поле `cleaned_at` зарезервировано);
- свайпы в журнале (вправо «прочитано», влево «звезда») — сейчас только кнопки в карточке;
- уведомления о новых статьях;
- release-подпись и релизный канал (собирается только debug, ключ подписи не заведён);
- дедупликация по содержимому (`content_hash` зарезервирован).

## Стек

- Kotlin, Jetpack Compose (BOM), Material 3
- Room + KSP (SQLite), DataStore Preferences
- OkHttp, jsoup, Coil, WorkManager
- XmlPullParser из Android SDK (парсер лент без внешних зависимостей)
- Ручной DI: `App` держит граф (database, http, repositories, settings). Без Koin/Hilt.

`minSdk 30`, `compileSdk 37`, `targetSdk 36`, `versionName 0.1.0`, `versionCode 1`.
`allowBackup="false"`. Разрешения: `INTERNET`, `ACCESS_NETWORK_STATE`.

## Структура

```
app/src/main/java/io/github/agaruppa/minisnews/
  App.kt                    граф зависимостей (ручной DI)
  parse/                    FeedParser, DateParser, FeedCharsets, XmlSanitizer, FeedModels,
                            ArticleBlocks (текст статьи → блоки), FtsQuery (запрос → FTS4 MATCH),
                            Opml (импорт/экспорт подписок)
  net/                      HttpClient, FeedFetcher (ETag/Last-Modified), FeedDiscovery
  data/                     FeedRepository (единственная точка записи), SettingsRepository
  data/db/                  Room: Entities, Daos, AppDatabase (схемы в app/schemas)
  refresh/                  RefreshManager (параллельная загрузка, 8 потоков), RefreshWorker
  theme/                    LauncherTheme (контракт лончера), ThemeRules, ThemeRepository, MinisPalette
  ui/                       MainActivity, AppNav (свой стек экранов),
                            JournalScreen/JournalState, ReaderScreen/ReaderState,
                            SearchScreen, SubscriptionsScreen/SubscriptionsState,
                            SettingsScreen, Common.kt (карточка статьи), theme/
app/src/test/               JVM/Robolectric тесты (образцы реальных лент в resources/feeds)
```

## Сборка и тесты

Требуется JDK 21 и Android SDK (platform 37, build-tools 37.0.0).

```sh
export JAVA_HOME=~/tools/jdk-21/Contents/Home   # на Mac mini JDK лежит внутри бандла
export ANDROID_HOME=~/tools/android-sdk
echo "sdk.dir=$ANDROID_HOME" > local.properties   # файл в git не попадает

./gradlew :app:testDebugUnitTest     # 74 теста: парсер, БД, FTS4, OPML, тема, автопоиск лент
./gradlew :app:assembleDebug         # APK: app/build/outputs/apk/debug/app-debug.apk
```

Сборка проверена на Mac mini (aarch64-песочница Minis для Gradle/Robolectric не подходит).

### Тесты

Все тесты проекта одной командой (из корня репозитория, без аргументов):

```sh
sh tools/test.sh
```

- на Mac (`uname = Darwin`) — гоняет `./gradlew :app:testDebugUnitTest --rerun-tasks` в текущем
  каталоге, ssh не нужен;
- на другой машине — синхронизирует дерево в `~/projects/minisnews` на Mac (rsync) и запускает
  тесты там по ssh; на вызывающей машине нужен ssh-алиас `mac` (или переменная
  `MINISNEWS_REMOTE=<user>@<host>`), см. `host=` в `build-kit.conf`;
- коды возврата: `0` — падений нет, `1` — есть падения, `2` — инфраструктурная ошибка,
  `3` — тестов нет;
- последняя строка вывода — сводка вида
  `TESTS project=minisnews host=mac ok=74 fail=0 xfail=0 skip=0 total=74 rc=0 dur=41s version=0.1.0 apk=sha256:…`.

Контракт с системой тестирования: `tools/test.sh`, `build-kit.conf` (name, host, workdir,
compile_cmd, test_cmd, artifact, version_source), `tools/known-failures.txt` (известные падения —
по строке `Класс.тест` или `Класс`; упавший известный тест считается `xfail`, а не `fail`).

## База данных

Версия схемы 1, экспорт схем в `app/schemas/` (нужно для миграций).

- `folders` — папки (id, name, position)
- `feeds` — каналы (url, title, site_url, folder_id, icon_url, daily_quota, position,
  last_fetched_at, etag, last_modified, error, error_at)
  Индексы: `idx_feeds_folder` (`folder_id`), `idx_feeds_url` (`url`, уникальный)
- `articles` — статьи (feed_id, guid, url, title, author, published_at, `published_day`
  в локальной TZ вида 20261225, fetched_at, is_read, is_starred, summary, image_url,
  content_loaded + поля под этап 2: translated_title, translated_lang, content_hash, read_at)
  Индексы: `idx_articles_feed_day` `(feed_id, published_day, published_at)`,
  `idx_articles_feed_guid` `(feed_id, guid)` уникальный, `idx_articles_read`
  `(is_read, published_at)`, `idx_articles_starred` `(is_starred)`, `idx_articles_url` `(url)`,
  `idx_articles_day` `(published_day)`
- `article_bodies` — полный текст (article_id PK, content_html, content_text, translated_html)
- `articles_fts` — виртуальная таблица FTS4 (`title`, `content_text`, `tokenize=unicode61`),
  `rowid` = `articles.id`; наполняется в `FeedRepository` при сохранении статьи и чистится
  вместе с удалением статей

Настройки — DataStore Preferences (`minisnews_settings`): интервал обновления, «только по Wi-Fi»,
обновление при открытии, режим темы, кэш темы лончера.

## Поиск

`FtsQuery.build(input)` превращает строку пользователя в безопасное выражение FTS4: слова
режутся по разделителям, из них остаются буквы и цифры, результат — `слово1* AND слово2*`.
Операторы FTS (`OR`, `AND`, `NOT`, `NEAR`) берутся в кавычки как обычные слова, `null` —
искать нечего. `unicode61` корректно работает с кириллицей, префиксный поиск — по началу слова.

## Парсер лент

`FeedParser.parse(bytes, charsetHint, baseUrl)`:

- RSS 2.0, Atom 1.0, RDF/RSS 1.0 (`rss`, `feed`, `rdf:RDF`);
- кодировка: BOM → XML-декларация → charset из Content-Type → UTF-8 (windows-1251 и т.п.);
- терпимость к битому XML: удаление запрещённых символов и DOCTYPE, замена HTML-сущностей
  (`&nbsp;`, `&mdash;`, …) на символы, экранирование одиночных `&`, повторная попытка с
  более агрессивной чисткой; если и это не помогло — `FeedParseException` (уходит в `feeds.error`);
- даты: RFC 822/1123 (в т.ч. двухзначный год, именованные зоны, комментарии в скобках),
  ISO 8601 (`Z`, смещения, доли секунды), `dc:date`, `published`, `updated`, `issued`;
- ссылки: относительные достраиваются от адреса ленты (или `xml:base`);
- guid: `guid`/`id`/`rdf:about`, при отсутствии — ссылка;
- картинки: `enclosure` с `type="image/*"`, `media:content`, `media:thumbnail`,
  `atom:link rel="enclosure"`, первое `<img src>` из описания/контента.

## Сеть

OkHttp: `Dispatcher` на 8 запросов (4 на хост), connect 10 с, read 20 с, callTimeout 30 с,
gzip и редиректы включены. Условные запросы: `If-None-Match` / `If-Modified-Since`,
ответ 304 → запись не перезаписывается. Каналы обновляются параллельно
(`Semaphore(8)`), запись в БД — одна транзакция на канал, статьи сохраняются по мере прихода.
Автопоиск ленты: если адрес похож на ленту — берётся он, иначе HTML разбирается jsoup
и ищется `<link rel="alternate" type="application/rss+xml|application/atom+xml">`.

## Тема лончера

`content://io.github.agaruppa.minislauncher.theme/v1/theme`, 11 колонок: `preset`, `dark`,
`background`, `surface`, `surfaceVariant`, `primary`, `onPrimary`, `cardContainer`,
`textColor`, `textColorMode`, `updatedAt`. Кэш — 12 часов, обновление по `ContentObserver`
(`notifyChange`) и при смене системной ночной темы. Если лончера нет — светлая/тёмная по системе.

## Лицензия

GPL-3.0-only, см. [LICENSE](LICENSE).
