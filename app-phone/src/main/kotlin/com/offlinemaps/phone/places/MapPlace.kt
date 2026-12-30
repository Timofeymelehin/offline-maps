package com.offlinemaps.phone.places

import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Waypoint
import org.maplibre.geojson.Feature
import org.maplibre.geojson.MultiPoint
import org.maplibre.geojson.Point
import java.util.Locale

enum class PlaceFilterGroup(val labelRu: String) {
    ALL("Все"),
    SAVED("Сохранённые"),
    FOOD("Еда"),
    SHOP("Магазины"),
    PARK("Парки"),
    TRANSPORT("Транспорт"),
    FUEL("АЗС"),
    HEALTH("Медицина")
}

data class MapPlace(
    val id: String,
    val name: String,
    val categoryKey: String,
    val categoryLabelRu: String,
    val filterGroup: PlaceFilterGroup,
    val point: GeoPoint,
    val subtitle: String? = null,
    val isSavedWaypoint: Boolean = false,
    val waypointId: Long? = null
)

object PlaceCategoryMapper {
    fun labelRu(rawClass: String?, rawSubclass: String? = null): String {
        val key = (rawSubclass?.takeIf { it.isNotBlank() } ?: rawClass.orEmpty()).lowercase()
        return when (key) {
            "restaurant" -> "Ресторан"
            "cafe" -> "Кафе"
            "fast_food" -> "Фастфуд"
            "bar", "pub" -> "Бар"
            "bakery" -> "Пекарня"
            "supermarket" -> "Супермаркет"
            "convenience" -> "Продукты"
            "grocery" -> "Продукты"
            "mall", "department_store" -> "Торговый центр"
            "clothing_store", "clothes" -> "Одежда"
            "alcohol_shop", "beverages", "wine", "beer" -> "Напитки / алкомаркет"
            "beauty", "hairdresser", "cosmetics" -> "Красота / парикмахерская"
            "jewelry" -> "Ювелирный"
            "craft", "art" -> "Творчество / подарки"
            "interior_decoration", "furniture" -> "Мебель и интерьер"
            "florist" -> "Цветы"
            "gift" -> "Подарки"
            "pet" -> "Зоомагазин"
            "shoes" -> "Обувь"
            "toys" -> "Игрушки"
            "chemist" -> "Косметика и бытовая химия"
            "optician" -> "Оптика"
            "shop", "books", "hardware", "electronics", "doityourself", "variety_store" -> "Магазин"
            "pharmacy" -> "Аптека"
            "hospital" -> "Больница"
            "clinic", "doctors" -> "Поликлиника"
            "dentist" -> "Стоматология"
            "fuel" -> "АЗС"
            "charging_station" -> "Зарядка авто"
            "parking" -> "Парковка"
            "park", "garden", "playground" -> "Парк / сквер"
            "forest", "wood" -> "Лес"
            "beach" -> "Пляж"
            "bus", "bus_stop", "bus_station" -> "Остановка"
            "rail", "station", "railway", "halt", "tram_stop", "subway" -> "Станция / вокзал"
            "aerodrome", "airport" -> "Аэропорт"
            "lodging", "hotel", "hostel", "motel", "guest_house" -> "Отель"
            "museum" -> "Музей"
            "attraction", "monument", "memorial", "viewpoint" -> "Достопримечательность"
            "theatre", "cinema", "library", "art_gallery" -> "Культура"
            "bank" -> "Банк"
            "atm" -> "Банкомат"
            "office" -> "Офис"
            "school", "kindergarten" -> "Школа / сад"
            "university", "college" -> "Университет"
            "post", "post_office" -> "Почта"
            "place_of_worship", "church", "mosque" -> "Храм"
            "water", "river", "lake" -> "Водоём"
            "peak" -> "Вершина"
            "city" -> "Город"
            "town" -> "Город / посёлок"
            "village", "hamlet" -> "Село / деревня"
            "suburb", "neighbourhood", "quarter" -> "Район"
            "motorway", "trunk", "primary", "secondary", "tertiary", "street", "residential", "road" -> "Дорога"
            "building" -> "Здание"
            "speed_camera" -> "Камера скорости"
            "home" -> "Дом"
            "work" -> "Работа"
            "traffic_jam" -> "Пробка"
            "traffic_accident" -> "ДТП"
            "traffic_roadwork" -> "Ремонт дороги"
            "poi" -> "Сохранённое место"
            else -> "Место"
        }
    }

    fun filterGroup(rawClass: String?, rawSubclass: String? = null, isSaved: Boolean = false): PlaceFilterGroup {
        if (isSaved) return PlaceFilterGroup.SAVED
        val key = (rawSubclass?.takeIf { it.isNotBlank() } ?: rawClass.orEmpty()).lowercase()
        return when (key) {
            "restaurant", "cafe", "fast_food", "bar", "pub", "bakery", "beer" -> PlaceFilterGroup.FOOD
            "supermarket", "convenience", "grocery", "mall", "department_store", "shop",
            "clothing_store", "clothes", "books", "hardware", "electronics", "doityourself",
            "alcohol_shop", "beverages", "wine", "beauty", "hairdresser", "cosmetics",
            "jewelry", "craft", "art", "interior_decoration", "furniture", "florist",
            "gift", "pet", "shoes", "toys", "chemist", "optician", "variety_store" -> PlaceFilterGroup.SHOP
            "park", "garden", "playground", "forest", "wood", "beach", "viewpoint",
            "attraction", "monument", "museum", "art_gallery" -> PlaceFilterGroup.PARK
            "bus", "bus_stop", "bus_station", "rail", "station", "railway", "halt",
            "tram_stop", "subway", "parking", "aerodrome", "airport" -> PlaceFilterGroup.TRANSPORT
            "fuel", "charging_station" -> PlaceFilterGroup.FUEL
            "pharmacy", "hospital", "clinic", "doctors", "dentist" -> PlaceFilterGroup.HEALTH
            else -> PlaceFilterGroup.ALL
        }
    }

    /**
     * Picks the best localized display name from vector tile or OSM properties, preferring Russian.
     */
    fun pickLocalizedName(
        nameRu: String?,
        nameDefault: String?,
        nameEn: String?,
        nameNonLatin: String? = null,
        nameLatin: String? = null
    ): String? {
        return nameRu?.trim()?.takeIf { it.isNotEmpty() }
            ?: nameNonLatin?.trim()?.takeIf { it.isNotEmpty() }
            ?: nameDefault?.trim()?.takeIf { it.isNotEmpty() }
            ?: nameLatin?.trim()?.takeIf { it.isNotEmpty() }
            ?: nameEn?.trim()?.takeIf { it.isNotEmpty() }
    }
}

object PlaceExtractor {

    fun fromFeatures(features: List<Feature>, fallbackPoint: GeoPoint): MapPlace {
        val candidates = features.mapNotNull { feature ->
            toMapPlaceOrNull(feature, fallbackPoint)
        }
        val best = candidates.firstOrNull { it.isSavedWaypoint }
            ?: candidates.firstOrNull { it.filterGroup != PlaceFilterGroup.ALL }
            ?: candidates.firstOrNull()

        if (best != null) return best

        val coords = String.format(Locale.US, "%.5f, %.5f", fallbackPoint.latitude, fallbackPoint.longitude)
        return MapPlace(
            id = "pin_${coords}",
            name = "Точка на карте",
            categoryKey = "pin",
            categoryLabelRu = "Координаты",
            filterGroup = PlaceFilterGroup.ALL,
            point = fallbackPoint,
            subtitle = coords,
            isSavedWaypoint = false
        )
    }

    fun collectNamedPlaces(
        features: List<Feature>,
        savedWaypoints: List<Waypoint>,
        referenceCenter: GeoPoint
    ): List<MapPlace> {
        val byKey = LinkedHashMap<String, MapPlace>()

        for (wpt in savedWaypoints) {
            val cat = PlaceCategoryMapper.labelRu(wpt.category)
            val key = "saved_${wpt.id}"
            byKey[key] = MapPlace(
                id = key,
                name = wpt.name,
                categoryKey = wpt.category,
                categoryLabelRu = cat,
                filterGroup = PlaceFilterGroup.SAVED,
                point = wpt.point,
                subtitle = wpt.description,
                isSavedWaypoint = true,
                waypointId = wpt.id
            )
        }

        for (feature in features) {
            val place = toMapPlaceOrNull(feature, referenceCenter) ?: continue
            // Deduplicate rendered vector tiles that repeat labels across tile boundaries.
            val dedupeKey = "${place.name.lowercase()}|${place.categoryKey}"
            if (!byKey.containsKey(dedupeKey)) {
                byKey[dedupeKey] = place
            }
        }

        return byKey.values.sortedWith(
            compareByDescending<MapPlace> { it.isSavedWaypoint }
                .thenBy { GeoMath.distanceMeters(referenceCenter, it.point) }
        )
    }

    fun filterAndSort(
        places: List<MapPlace>,
        group: PlaceFilterGroup,
        query: String,
        referencePoint: GeoPoint
    ): List<MapPlace> {
        val q = query.trim()
        return places.filter { place ->
            val matchesGroup = when (group) {
                PlaceFilterGroup.ALL -> true
                PlaceFilterGroup.SAVED -> place.isSavedWaypoint
                else -> place.filterGroup == group
            }
            val matchesQuery = q.isEmpty() ||
                place.name.contains(q, ignoreCase = true) ||
                place.categoryLabelRu.contains(q, ignoreCase = true)
            matchesGroup && matchesQuery
        }.sortedWith(
            compareByDescending<MapPlace> { it.isSavedWaypoint && group == PlaceFilterGroup.ALL && q.isEmpty() }
                .thenBy { GeoMath.distanceMeters(referencePoint, it.point) }
        )
    }

    private fun toMapPlaceOrNull(feature: Feature, fallbackPoint: GeoPoint): MapPlace? {
        val props = feature.properties() ?: return null
        val rawClass = props.get("class")?.takeIf { !it.isJsonNull }?.asString
            ?: props.get("category")?.takeIf { !it.isJsonNull }?.asString
        val rawSubclass = props.get("subclass")?.takeIf { !it.isJsonNull }?.asString
        val nameRu = props.get("name:ru")?.takeIf { !it.isJsonNull }?.asString
        val nameNonLatin = props.get("name:nonlatin")?.takeIf { !it.isJsonNull }?.asString
        val nameDefault = props.get("name")?.takeIf { !it.isJsonNull }?.asString
        val nameLatin = props.get("name:latin")?.takeIf { !it.isJsonNull }?.asString
        val nameEn = props.get("name_en")?.takeIf { !it.isJsonNull }?.asString
            ?: props.get("name:en")?.takeIf { !it.isJsonNull }?.asString
        val houseNumber = props.get("housenumber")?.takeIf { !it.isJsonNull }?.asString
        val subtitleProp = props.get("subtitle")?.takeIf { !it.isJsonNull }?.asString
        val idProp = props.get("id")?.takeIf { !it.isJsonNull }?.asString
        val waypointIdProp = props.get("waypointId")?.takeIf { !it.isJsonNull }?.asLong
        val isSavedProp = props.get("isSaved")?.takeIf { !it.isJsonNull }?.asBoolean ?: false

        var displayName = PlaceCategoryMapper.pickLocalizedName(
            nameRu = nameRu,
            nameDefault = nameDefault,
            nameEn = nameEn,
            nameNonLatin = nameNonLatin,
            nameLatin = nameLatin
        )
        var effectiveClass = rawClass
        if (displayName == null) {
            if (!houseNumber.isNullOrBlank()) {
                displayName = "Дом $houseNumber"
                effectiveClass = "building"
            } else {
                return null
            }
        }

        val catKey = (rawSubclass?.takeIf { it.isNotBlank() } ?: effectiveClass.orEmpty()).lowercase()
        val geomPoint = when (val geom = feature.geometry()) {
            is Point -> GeoPoint(geom.latitude(), geom.longitude())
            is MultiPoint -> geom.coordinates().firstOrNull()?.let { GeoPoint(it.latitude(), it.longitude()) } ?: fallbackPoint
            else -> fallbackPoint
        }

        val isSaved = isSavedProp || waypointIdProp != null || catKey == "poi" || catKey.startsWith("traffic_") || catKey == "speed_camera"
        return MapPlace(
            id = idProp ?: "${displayName.lowercase()}_${String.format(Locale.US, "%.4f_%.4f", geomPoint.latitude, geomPoint.longitude)}",
            name = displayName,
            categoryKey = catKey.ifEmpty { "place" },
            categoryLabelRu = PlaceCategoryMapper.labelRu(effectiveClass, rawSubclass),
            filterGroup = PlaceCategoryMapper.filterGroup(effectiveClass, rawSubclass, isSaved = isSaved),
            point = geomPoint,
            subtitle = subtitleProp,
            isSavedWaypoint = isSaved,
            waypointId = waypointIdProp
        )
    }
}

object TapPlaceResolver {
    /**
     * Resolves a user map tap using proximity search over saved waypoints and cached OSM POIs
     * before falling back to vector tile features or raw coordinates.
     */
    fun resolveTap(
        tapPoint: GeoPoint,
        currentZoom: Double,
        density: Float,
        cachedMapPois: List<MapPlace>,
        waypoints: List<Waypoint>,
        renderedFeatures: List<Feature>
    ): MapPlace {
        val hitRadiusMeters = (GeoMath.metersPerPixel(tapPoint.latitude, currentZoom) * 34.0 * density)
            .coerceIn(20.0, 220.0)

        val nearestWaypoint = waypoints
            .map { it to GeoMath.distanceMeters(tapPoint, it.point) }
            .filter { (_, dist) -> dist <= hitRadiusMeters }
            .minByOrNull { (_, dist) -> dist }
            ?.first

        if (nearestWaypoint != null) {
            return MapPlace(
                id = "saved_${nearestWaypoint.id}",
                name = nearestWaypoint.name,
                categoryKey = nearestWaypoint.category,
                categoryLabelRu = PlaceCategoryMapper.labelRu(nearestWaypoint.category),
                filterGroup = PlaceFilterGroup.SAVED,
                point = nearestWaypoint.point,
                subtitle = nearestWaypoint.description,
                isSavedWaypoint = true,
                waypointId = nearestWaypoint.id
            )
        }

        val nearestPoi = cachedMapPois
            .map { it to GeoMath.distanceMeters(tapPoint, it.point) }
            .filter { (_, dist) -> dist <= hitRadiusMeters }
            .minByOrNull { (_, dist) -> dist }
            ?.first

        if (nearestPoi != null) {
            return nearestPoi
        }

        return PlaceExtractor.fromFeatures(renderedFeatures, tapPoint)
    }
}
