package com.offlinemaps.phone.places

import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Waypoint
import org.maplibre.geojson.Feature
import org.maplibre.geojson.MultiPoint
import org.maplibre.geojson.Point
import java.net.URLEncoder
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

data class PlaceDetails(
    val address: String? = null,
    val openingHours: String? = null,
    val phone: String? = null,
    val website: String? = null,
    val photoUrl: String? = null,
    val extra: String? = null
)

/**
 * Encodes and decodes rich POI metadata (address, hours, phone, website, photo, extra) into the existing
 * Room `CachedPlaceEntity.subtitle` column without altering the v3 database schema.
 */
object PlaceDetailsCodec {
    private const val PREFIX_ADDRESS = "Адрес: "
    private const val PREFIX_HOURS = "Часы: "
    private const val PREFIX_PHONE = "Тел: "
    private const val PREFIX_WEBSITE = "Сайт: "
    private const val PREFIX_PHOTO = "Фото: "
    private const val PREFIX_EXTRA = "Инфо: "
    private const val SEP = " • "

    fun encodeToSubtitle(details: PlaceDetails): String? {
        val parts = mutableListOf<String>()
        details.address?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add("$PREFIX_ADDRESS$it") }
        details.openingHours?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add("$PREFIX_HOURS$it") }
        details.phone?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add("$PREFIX_PHONE$it") }
        details.website?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add("$PREFIX_WEBSITE$it") }
        details.photoUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add("$PREFIX_PHOTO$it") }
        details.extra?.trim()?.takeIf { it.isNotEmpty() }?.let { parts.add("$PREFIX_EXTRA$it") }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(SEP)
    }

    fun decodeFromSubtitle(subtitle: String?): PlaceDetails {
        if (subtitle.isNullOrBlank()) return PlaceDetails()
        var address: String? = null
        var hours: String? = null
        var phone: String? = null
        var website: String? = null
        var photoUrl: String? = null
        val extras = mutableListOf<String>()

        for (rawPart in subtitle.split(SEP)) {
            val part = rawPart.trim()
            if (part.isEmpty()) continue
            when {
                part.startsWith(PREFIX_ADDRESS) -> address = part.removePrefix(PREFIX_ADDRESS).trim()
                part.startsWith(PREFIX_HOURS) -> hours = part.removePrefix(PREFIX_HOURS).trim()
                part.startsWith(PREFIX_PHONE) -> phone = part.removePrefix(PREFIX_PHONE).trim()
                part.startsWith(PREFIX_WEBSITE) -> website = part.removePrefix(PREFIX_WEBSITE).trim()
                part.startsWith(PREFIX_PHOTO) -> photoUrl = part.removePrefix(PREFIX_PHOTO).trim()
                part.startsWith(PREFIX_EXTRA) -> extras.add(part.removePrefix(PREFIX_EXTRA).trim())
                part.startsWith("http://", ignoreCase = true) || part.startsWith("https://", ignoreCase = true) -> {
                    if (website == null) website = part else extras.add(part)
                }
                looksLikePhone(part) -> {
                    if (phone == null) phone = part else extras.add(part)
                }
                looksLikeHours(part) -> {
                    if (hours == null) hours = part else extras.add(part)
                }
                else -> {
                    if (address == null) address = part else extras.add(part)
                }
            }
        }
        return PlaceDetails(
            address = address,
            openingHours = hours,
            phone = phone,
            website = website,
            photoUrl = photoUrl,
            extra = extras.takeIf { it.isNotEmpty() }?.joinToString(SEP)
        )
    }

    fun normalizeWebsiteUrl(
        raw: String?,
        vkTag: String? = null,
        telegramTag: String? = null
    ): String? {
        val candidate = raw?.trim()?.takeIf { it.isNotEmpty() }
            ?: vkTag?.trim()?.takeIf { it.isNotEmpty() }?.let { vk ->
                when {
                    vk.startsWith("http://", ignoreCase = true) || vk.startsWith("https://", ignoreCase = true) -> vk
                    vk.contains("vk.com", ignoreCase = true) -> "https://$vk"
                    else -> "https://vk.com/${vk.removePrefix("@").removePrefix("/")}"
                }
            }
            ?: telegramTag?.trim()?.takeIf { it.isNotEmpty() }?.let { tg ->
                when {
                    tg.startsWith("http://", ignoreCase = true) || tg.startsWith("https://", ignoreCase = true) -> tg
                    tg.contains("t.me/", ignoreCase = true) -> "https://$tg"
                    else -> "https://t.me/${tg.removePrefix("@").removePrefix("/")}"
                }
            }
            ?: return null

        val cleaned = candidate.replace(" ", "")
        return when {
            cleaned.startsWith("http://", ignoreCase = true) ||
                cleaned.startsWith("https://", ignoreCase = true) -> cleaned
            else -> "https://$cleaned"
        }
    }

    fun formatWebsiteDisplay(url: String): String = url.trim()
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")
        .trimEnd('/')

    fun resolveOsmImageUrl(imageTag: String?, commonsTag: String?): String? {
        val direct = imageTag?.trim()?.takeIf { it.isNotEmpty() }
        if (direct != null) {
            if (direct.startsWith("http://", ignoreCase = true) || direct.startsWith("https://", ignoreCase = true)) {
                return direct
            }
            if (direct.startsWith("File:", ignoreCase = true)) {
                return commonsFilePathUrl(direct.substringAfter(':').trim())
            }
        }
        val commons = commonsTag?.trim()?.takeIf { it.isNotEmpty() }
        if (commons != null) {
            if (commons.startsWith("File:", ignoreCase = true)) {
                return commonsFilePathUrl(commons.substringAfter(':').trim())
            }
        }
        return null
    }

    private fun commonsFilePathUrl(fileName: String): String? {
        val clean = fileName.trim().replace(' ', '_')
        if (clean.isEmpty()) return null
        val encoded = URLEncoder.encode(clean, "UTF-8").replace("+", "%20")
        return "https://commons.wikimedia.org/wiki/Special:FilePath/$encoded?width=500"
    }

    private fun looksLikePhone(value: String): Boolean {
        if (value.startsWith("+") || value.startsWith("8 ") || value.startsWith("8(") || value.startsWith("8-")) {
            val digits = value.count { it.isDigit() }
            return digits >= 7
        }
        return false
    }

    private fun looksLikeHours(value: String): Boolean {
        val lower = value.lowercase()
        if (lower.contains("круглосуточно") || lower.contains("ежедневно") || lower.contains("24/7")) return true
        if (lower.contains("пн") || lower.contains("вт") || lower.contains("ср") || lower.contains("сб") || lower.contains("вс")) {
            return lower.contains(":")
        }
        return Regex("""\b\d{1,2}:\d{2}\s*[-–]\s*\d{1,2}:\d{2}\b""").containsMatchIn(value)
    }
}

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

    fun iconId(rawClass: String?, rawSubclass: String? = null, isSaved: Boolean = false): String {
        if (isSaved) return "poi_pin_saved"
        val key = (rawSubclass?.takeIf { it.isNotBlank() } ?: rawClass.orEmpty()).lowercase()
        return when (key) {
            "restaurant", "cafe", "fast_food", "bar", "pub", "bakery", "beer" -> "poi_pin_food"
            "supermarket", "convenience", "grocery", "mall", "department_store", "shop",
            "clothing_store", "clothes", "books", "hardware", "electronics", "doityourself",
            "alcohol_shop", "beverages", "wine", "beauty", "hairdresser", "cosmetics",
            "jewelry", "craft", "art", "interior_decoration", "furniture", "florist",
            "gift", "pet", "shoes", "toys", "chemist", "optician", "variety_store" -> "poi_pin_shop"
            "pharmacy", "hospital", "clinic", "doctors", "dentist", "healthcare" -> "poi_pin_health"
            "fuel", "charging_station" -> "poi_pin_fuel"
            "park", "garden", "playground", "forest", "wood", "beach", "viewpoint",
            "attraction", "monument", "memorial", "museum", "art_gallery", "theatre", "cinema" -> "poi_pin_park"
            "bus", "bus_stop", "bus_station", "rail", "station", "railway", "halt",
            "tram_stop", "subway", "parking", "aerodrome", "airport" -> "poi_pin_transport"
            "bank", "atm" -> "poi_pin_bank"
            "hotel", "hostel", "motel", "guest_house", "lodging" -> "poi_pin_hotel"
            "poi", "home", "work" -> "poi_pin_saved"
            else -> "poi_pin_other"
        }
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
        val tokens = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return places.filter { place ->
            val matchesGroup = when (group) {
                PlaceFilterGroup.ALL -> true
                PlaceFilterGroup.SAVED -> place.isSavedWaypoint
                else -> place.filterGroup == group
            }
            val matchesQuery = tokens.isEmpty() || run {
                val haystack = "${place.name} ${place.subtitle.orEmpty()} ${place.categoryLabelRu}".lowercase()
                tokens.all { haystack.contains(it) }
            }
            matchesGroup && matchesQuery
        }.sortedWith(
            compareByDescending<MapPlace> { it.isSavedWaypoint && group == PlaceFilterGroup.ALL && tokens.isEmpty() }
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
