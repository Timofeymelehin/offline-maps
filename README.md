# OfflineMaps (Android Phone + Wear OS)

Автономное приложение с офлайн-картами и GNSS-геолокацией без зависимости от интернета и сетевой триангуляции, с поддержкой Wear OS и автообновлениями из GitHub Releases.

## Модули Gradle
- **`:core`** — чистый Kotlin JVM модуль (модели, контракты, фильтр Калмана, `GeoMath`, `DouglasPeucker`, `TrackDeltaEncoder`, GPX 1.1 кодек, протокол BT-синхронизации и SemVer-обновлений).
- **`:data-offline`** — Android Library (`LocationManager` строго по GNSS + `GnssStatus.Callback`, `ForegroundService` с типом `location`, Room v2, HTTP/URL загрузчик `.mbtiles`/`.pmtiles`, `WearDataLayerSyncTransport`, `GitHubReleaseUpdater`, Hilt DI).
- **`:app-phone`** — Jetpack Compose + MapLibre Native (экран карты с компасом, масштабом, треком и загрузкой видимой области; экран управления офлайн-регионами с импортом SAF и скачиванием по URL; экран автообновлений из Git).
- **`:app-wear`** — Wear Compose (круговой компас, стрелка к ближайшей POI, автоматический failover `COMPANION (BT)` ↔ `AUTONOMOUS (GPS часов)`).

## Возможности загрузки карт
1. **Скачивание видимой области** прямо с экрана карты (`MapLibre OfflineManager` + OpenFreeMap Liberty).
2. **Скачивание по прямой ссылке** (`.mbtiles` / `.pmtiles`) и стартовый каталог на вкладке **«Регионы»**.
3. **Импорт локального файла** (`.mbtiles` / `.pmtiles`) с устройства через системный проводник Android (SAF).

## Автообновления из GitHub Releases
- В приложении на вкладке **«Git»** по умолчанию указан репозиторий `Timofeymelehin/offline-maps`.
- При пуше тега `v*` workflow `.github/workflows/android-release.yml` прогоняет `:core:test`, собирает phone & wear APK и публикует релиз.

## Документация
- [Архитектура и протокол синхронизации](docs/ARCHITECTURE.md)
- [Wear OS и план тестирования в авиарежиме](docs/WEAR_OS_AND_TEST_PLAN.md)
