# Minis News

Собственный RSS-ридер для Android — отдельное приложение (не форк My News).
Пакет: `io.github.agaruppa.minisnews`, приложение «Minis News».

Этап 1 (текущее состояние): каркас проекта, база данных Room, толерантный парсер лент
(RSS 2.0 / Atom 1.0 / RDF-RSS 1.0), сеть на OkHttp с ETag/Last-Modified, тема лончера
Minis (ContentProvider), минимальный экран «Подписки». UI для чтения статей — этап 2.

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
  parse/                    FeedParser, DateParser, FeedCharsets, XmlSanitizer, FeedModels
  net/                      HttpClient, FeedFetcher (ETag/Last-Modified), FeedDiscovery
  data/                     FeedRepository, SettingsRepository (DataStore)
  data/db/                  Room: Entities, Daos, AppDatabase (схемы в app/schemas)
  refresh/                  RefreshManager (параллельная загрузка, 8 потоков), RefreshWorker
  theme/                    LauncherTheme (контракт лончера), ThemeRules, ThemeRepository, MinisPalette
  ui/                       MainActivity, SubscriptionsScreen, SubscriptionsState, theme/
app/src/test/               JVM/Robolectric тесты (образцы реальных лент в resources/feeds)
```

## Состояние (этап 1)

- `./gradlew :app:testDebugUnitTest` — 55 тестов, 0 падений (парсер 4 форматов, даты, кодировки, Room, тема лончера, автопоиск ленты).
- `./gradlew :app:assembleDebug` — APK собирается, `io.github.agaruppa.minisnews` 0.1.0 (1), minSdk 30, targetSdk 36.
- Схема Room экспортируется в `app/schemas/` (версия 1) — база для будущих миграций.
- FTS4 (`unicode61`) отложен на этап 2; под него уже заведена колонка `article_bodies.content_text`.

## Сборка и тесты

Требуется JDK 21 и Android SDK (platform 37, build-tools 37.0.0).

```sh
export JAVA_HOME=~/tools/jdk-21
export ANDROID_HOME=~/tools/android-sdk
echo "sdk.dir=$ANDROID_HOME" > local.properties   # файл в git не попадает

./gradlew :app:testDebugUnitTest     # тесты парсера, БД, темы, автопоиска лент
./gradlew :app:assembleDebug         # APK: app/build/outputs/apk/debug/app-debug.apk
```

Сборка проверена на Mac (aarch64-песочница Minis для Gradle/Robolectric не подходит).

## База данных

Версия схемы 1, экспорт схем в `app/schemas/` (нужно для миграций).

- `folders` — папки (id, name, position)
- `feeds` — каналы (url, title, site_url, folder_id, icon_url, daily_quota, position,
  last_fetched_at, etag, last_modified, error, error_at)
- `articles` — статьи (feed_id, guid, url, title, author, published_at, `published_day`
  в локальной TZ вида 20261225, fetched_at, is_read, is_starred, summary, image_url,
  content_loaded + поля под этап 2: translated_title, translated_lang, content_hash, read_at)
  Индексы: `(feed_id, published_day, published_at)`, `(feed_id, guid)` уникальный,
  `(is_read, published_at)`, `(is_starred)`, `(url)`
- `article_bodies` — полный текст (article_id PK, content_html, content_text, translated_html)

Полнотекстовый поиск (FTS4 unicode61) отложен на этап 2; колонка `content_text` в
`article_bodies` зарезервирована под него. Настройки — DataStore Preferences
(`minisnews_settings`): интервал обновления, «только по Wi-Fi», режим темы, кэш темы лончера.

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
