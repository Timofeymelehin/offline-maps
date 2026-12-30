package com.offlinemaps.core.catalog

import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.RegionStatus
import com.offlinemaps.core.model.TileFormat

/**
 * Curated offline catalog of Russian Federation regions downloaded via MapLibre OfflineManager
 * using OpenFreeMap Liberty vector tiles (free, open-source, no API key required).
 */
object RussianRegionsCatalog {
    const val DEFAULT_OPEN_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

    val regions: List<OfflineRegion> by lazy {
        listOf(
            rf("rf_nizhny_novgorod", "Нижегородская область", 54.47, 41.78, 57.95, 47.73, 45),
            rf("rf_moscow", "Москва и Московская область", 54.25, 35.14, 56.96, 40.21, 85),
            rf("rf_spb_leningrad", "Санкт-Петербург и ЛО", 58.41, 27.79, 61.34, 35.75, 75),
            rf("rf_tatarstan", "Республика Татарстан (Казань)", 53.97, 47.25, 56.68, 54.30, 50),
            rf("rf_krasnodar", "Краснодарский край", 43.38, 36.61, 46.88, 41.73, 60),
            rf("rf_sochi_adygea", "Сочи и Республика Адыгея", 43.38, 38.55, 45.22, 41.20, 35),
            rf("rf_crimea", "Республика Крым и Севастополь", 44.38, 32.48, 46.23, 36.65, 38),
            rf("rf_stavropol_kmv", "Ставропольский край и КМВ", 43.65, 40.82, 46.25, 45.75, 42),
            rf("rf_sverdlovsk", "Свердловская область (Екатеринбург)", 56.05, 57.22, 61.95, 66.15, 65),
            rf("rf_novosibirsk", "Новосибирская область", 53.30, 75.05, 57.22, 85.10, 55),
            rf("rf_samara", "Самарская область", 51.78, 47.92, 54.68, 52.56, 38),
            rf("rf_rostov", "Ростовская область", 45.95, 38.22, 50.24, 44.34, 52),
            rf("rf_voronezh", "Воронежская область", 49.55, 38.10, 52.10, 42.95, 38),
            rf("rf_perm", "Пермский край", 56.11, 51.75, 61.65, 59.45, 48),
            rf("rf_bashkortostan", "Республика Башкортостан (Уфа)", 51.56, 53.15, 56.48, 60.02, 58),
            rf("rf_chelyabinsk", "Челябинская область", 52.00, 57.10, 56.37, 63.30, 46),
            rf("rf_krasnoyarsk_south", "Красноярский край (юг)", 51.80, 88.20, 58.60, 98.50, 62),
            rf("rf_irkutsk_baikal", "Иркутская область и Байкал", 51.25, 100.00, 57.80, 110.50, 58),
            rf("rf_altai", "Алтайский край и Республика Алтай", 49.10, 77.80, 54.45, 89.80, 54),
            rf("rf_kaliningrad", "Калининградская область", 54.30, 19.60, 55.30, 22.90, 24),
            rf("rf_karelia", "Республика Карелия", 60.68, 29.32, 66.66, 37.98, 45),
            rf("rf_murmansk", "Мурманская область (Кольский)", 66.05, 28.40, 69.98, 41.55, 36),
            rf("rf_arkhangelsk", "Архангельская область", 60.85, 36.25, 66.85, 49.85, 44),
            rf("rf_volgograd", "Волгоградская область", 47.43, 41.15, 51.24, 47.45, 40),
            rf("rf_saratov", "Саратовская область", 49.80, 42.45, 52.85, 50.82, 36),
            rf("rf_tyumen", "Тюменская область (юг)", 55.15, 64.80, 59.95, 75.50, 44),
            rf("rf_omsk", "Омская область", 53.40, 70.35, 58.55, 76.25, 35),
            rf("rf_yaroslavl", "Ярославская область", 56.51, 37.35, 58.93, 41.22, 28),
            rf("rf_vladimir", "Владимирская область", 55.08, 38.30, 56.82, 43.00, 28),
            rf("rf_tula", "Тульская область", 52.95, 35.85, 54.92, 38.92, 26),
            rf("rf_ryazan", "Рязанская область", 53.30, 38.45, 55.38, 42.62, 26),
            rf("rf_tver", "Тверская область (Селигер)", 55.70, 30.80, 58.85, 38.30, 38),
            rf("rf_kaluga", "Калужская область", 53.30, 33.48, 55.32, 37.28, 25),
            rf("rf_ivanovo", "Ивановская область", 56.35, 39.40, 57.75, 43.20, 22),
            rf("rf_kostroma", "Костромская область", 57.20, 40.35, 59.65, 47.65, 28),
            rf("rf_kirov", "Кировская область", 56.05, 46.20, 61.05, 53.95, 34),
            rf("rf_udmurtia", "Удмуртская Республика (Ижевск)", 55.85, 51.15, 58.55, 54.45, 26),
            rf("rf_chuvashia", "Чувашская Республика (Чебоксары)", 54.62, 45.95, 56.38, 48.42, 22),
            rf("rf_mari_el", "Республика Марий Эл (Йошкар-Ола)", 55.85, 45.65, 57.32, 50.20, 22),
            rf("rf_mordovia", "Республика Мордовия (Саранск)", 53.65, 42.18, 55.22, 46.72, 22),
            rf("rf_penza", "Пензенская область", 52.32, 42.10, 54.02, 47.02, 24),
            rf("rf_ulyanovsk", "Ульяновская область", 52.52, 45.78, 54.90, 50.28, 24),
            rf("rf_orenburg", "Оренбургская область", 50.48, 50.78, 54.45, 61.68, 40),
            rf("rf_primorsky", "Приморский край (Владивосток)", 42.25, 130.40, 48.50, 139.05, 46),
            rf("rf_khabarovsk_south", "Хабаровский край (юг)", 46.60, 130.80, 53.50, 141.30, 42),
            rf("rf_kamchatka", "Камчатский край", 50.80, 155.50, 59.50, 165.00, 38),
            rf("rf_sakhalin", "Сахалинская область", 45.90, 141.50, 54.40, 144.60, 30)
        )
    }

    private fun rf(
        id: String,
        name: String,
        minLat: Double,
        minLon: Double,
        maxLat: Double,
        maxLon: Double,
        approxMb: Long
    ) = OfflineRegion(
        id = id,
        name = name,
        bounds = BoundingBox(minLat, minLon, maxLat, maxLon),
        sizeBytes = approxMb * 1024L * 1024L,
        downloadedBytes = 0L,
        minZoom = 6,
        maxZoom = 12,
        format = TileFormat.MAPLIBRE_OFFLINE,
        status = RegionStatus.AVAILABLE,
        styleUrl = DEFAULT_OPEN_STYLE_URL,
        updatedAtMs = 0L
    )
}
