# Архитектура OfflineMaps (Android Phone + Wear OS)

Полностью автономное навигационное приложение без зависимости от интернет-соединения, проприетарных ключей карт и сетевой триангуляции.

## 1. Граф модулей Gradle

```mermaid
flowchart TD
    Core[":core\nPure Kotlin JVM\n(модели, контракты, Калман,\nGPX, GeoMath, SyncProtocol)"]
    Data[":data-offline\nAndroid Library\n(Room, LocationManager GNSS,\nForegroundService, MBTiles/PMTiles,\nWearable Data Layer)"]
    Phone[":app-phone\nJetpack Compose + MapLibre Native\n(экран карты, управление регионами)"]
    Wear[":app-wear\nWear Compose\n(компас, стрелка к точке, failover)"]

    Data --> Core
    Phone --> Core
    Phone --> Data
    Wear --> Core
    Wear --> Data
```

- **`:core`** не содержит ни одного импорта `android.*` или UI — полностью покрывается быстрыми JVM-тестами.
- **`:data-offline`** реализует контракты `:core` и подключается через Hilt DI в оба приложения.
- **`:app-phone`** и **`:app-wear`** используют общий `applicationId = "com.offlinemaps.phone"`, что необходимо для локального сопряжения Wearable Data Layer API по Bluetooth без интернета.

## 2. Протокол синхронизации смартфон ↔ часы (Bluetooth)

```mermaid
sequenceDiagram
    participant Phone as Phone (:app-phone)
    participant BT as Wearable Data Layer (BT)
    participant Watch as Watch (:app-wear)

    Watch->>BT: ControlCommandPacket(REQUEST_SYNC_SNAPSHOT)
    BT->>Phone: onMessageReceived
    Phone->>BT: LocationDeltaPacket (координаты E6, высота, точность, дистанция)
    BT->>Watch: switchToMode(COMPANION) + выкл. GPS часов
    Phone->>BT: NearbyPoisPacket (до 20 ближайших точек)
    Note over Phone,Watch: При завершении трека
    Phone->>BT: CompressedTrackChunkPacket (Douglas-Peucker + дельты ≤ 80 КБ)
    Note over Watch: Если пакеты не приходят > 15 с
    Watch->>Watch: Автоматический failover → AUTONOMOUS (включает GPS часов)
```

## 3. Профили энергопотребления GNSS

| Профиль | `minTimeMs` | `minDistanceM` | Порог точности | Когда применяется |
|---|---|---|---|---|
| `HIGH_ACCURACY` | 1 000 мс | 2 м | 25 м | Технический спуск / активная навигация |
| `BALANCED` | 5 000 мс | 10 м | 40 м | Поход / стандартная запись трека |
| `POWER_SAVER` | 15 000 мс | 25 м | 60 м | Автоматически при Battery Saver / <20% |
| `STATIONARY` | 60 000 мс | 50 м | 80 м | Привал / экономия батареи |
