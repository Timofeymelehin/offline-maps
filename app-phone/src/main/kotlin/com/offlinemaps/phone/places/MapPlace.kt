package com.offlinemaps.phone.places

import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Waypoint
import org.maplibre.geojson.Feature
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
            "mall", "department_store" -> "Торговый центр"
            "shop", "clothes", "books", "hardware", "electronics" -> "Магазин"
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
            "bus_stop", "bus_station" -> "Остановка"
            "station", "railway", "halt", "tram_stop", "subway" -> "Станция / вокзал"
            "aerodrome", "airport" -> "Аэропорт"
            "hotel", "hostel", "motel", "guest_house" -> "Отель"
            "museum" -> "Музей"
            "attraction", "monument", "memorial", "viewpoint" -> "Достопримечательность"
            "theatre", "cinema", "library" -> "Культура"
            "bank" -> "Банк"
            "atm" -> "Банкомат"
            "school", "kindergarten" -> "Школа / сад"
            "university", "college" -> "Университет"
            "post_office" -> "Почта"
            "place_of_worship", "church", "mosque" -> "Храм"
            "water", "river", "lake" -> "Водоём"
            "peak" -> "Вершина"
            "city" -> "Город"
            "town" -> "Город / посёлок"
            "village", "hamlet" -> "Село / деревня"
            "suburb", "neighbourhood", "quarter" -> "Район"
            "motorway", "trunk", "primary", "secondary", "tertiary", "street", "residential", "road" -> "Дорога"
            "building" -> "Здание"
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
            "restaurant", "cafe", "fast_food", "bar", "pub", "bakery" -> PlaceFilterGroup.FOOD
            "supermarket", "convenience", "mall", "department_store", "shop", "clothes", "books", "hardware", "electronics" -> PlaceFilterGroup.SHOP
            "park", "garden", "playground", "forest", "wood", "beach", "viewpoint", "attraction", "monument" -> PlaceFilterGroup.PARK
            "bus_stop", "bus_station", "station", "railway", "halt", "tram_stop", "subway", "parking", "aerodrome", "airport" -> PlaceFilterGroup.TRANSPORT
            "fuel", "charging_station" -> PlaceFilterGroup.FUEL
            "pharmacy", "hospital", "clinic", "doctors", "dentist" -> PlaceFilterGroup.HEALTH
            else -> PlaceFilterGroup.ALL
        }
    }

    /**
     * Picks the best localized display name from vector tile properties, preferring Russian.
     */
    fun pickLocalizedName(nameRu: String?, nameDefault: String?, nameEn: String?): String? {
        return nameRu?.trim()?.takeIf { it.isNotEmpty() }
            ?: nameDefault?.trim()?.takeIf { it.isNotEmpty() }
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
        val rawSubclass = props.get("subclass")?.takeIf { !it.isJsonNull }?.asString
        val nameRu = props.get("name:ru")?.takeIf { !it.isJsonNull }?.asString
        val nameDefault = props.get("name")?.takeIf { !it.isJsonNull }?.asString
        val nameEn = props.get("name:en")?.takeIf { !it.isJsonNull }?.asString

        val displayName = PlaceCategoryMapper.pickLocalizedName(nameRu, nameDefault, nameEn)
            ?: return null

        val catKey = (rawSubclass?.takeIf { it.isNotBlank() } ?: rawClass.orEmpty()).lowercase()
        // Skip generic unnamed structural polygons when browsing POIs.
        val geomPoint = (feature.geometry() as? Point)?.let {
            GeoPoint(it.latitude(), it.longitude())
        } ?: fallbackPoint

        val isSaved = catKey == "poi" || catKey.startsWith("traffic_")
        return MapPlace(
            id = "${displayName.lowercase()}_${String.format(Locale.US, "%.4f_%.4f", geomPoint.latitude, geomPoint.longitude)}",
            name = displayName,
            categoryKey = catKey.ifEmpty { "place" },
            categoryLabelRu = PlaceCategoryMapper.labelRu(rawClass, rawSubclass),
            filterGroup = PlaceCategoryMapper.filterGroup(rawClass, rawSubclass, isSaved = isSaved),
            point = geomPoint,
            subtitle = null,
            isSavedWaypoint = isSaved
        )
    }
}
