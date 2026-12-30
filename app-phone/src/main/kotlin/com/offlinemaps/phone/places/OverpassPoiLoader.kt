package com.offlinemaps.phone.places

import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

/**
 * Loads real OpenStreetMap POIs (shops, cafes, restaurants, pharmacies, banks, parks, etc.)
 * via free keyless Overpass mirrors and exposes them as [MapPlace] objects for caching in Room.
 */
@Singleton
class OverpassPoiLoader @Inject constructor() {

    suspend fun fetchPoisInBounds(
        bounds: BoundingBox,
        limit: Int = 120
    ): List<MapPlace> = withContext(Dispatchers.IO) {
        val clamped = clampBounds(bounds)
        val bbox = "${clamped.minLat},${clamped.minLon},${clamped.maxLat},${clamped.maxLon}"
        val query = buildQuery(bbox, limit)
        val body = "data=" + URLEncoder.encode(query, "UTF-8")

        for (endpoint in ENDPOINTS) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 6_000
                    readTimeout = 12_000
                    setRequestProperty("User-Agent", "OfflineMapsAndroid/1.0")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                }
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode !in 200..299) continue
                val responseText = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = parseOverpassJson(responseText)
                if (parsed.isNotEmpty()) return@withContext parsed
            } catch (_: Throwable) {
                // Try next mirror or gracefully return empty when offline.
            } finally {
                connection?.disconnect()
            }
        }
        emptyList()
    }

    @Serializable
    private data class OverpassResponseDto(
        val elements: List<OverpassElementDto> = emptyList()
    )

    @Serializable
    private data class OverpassCenterDto(
        val lat: Double,
        val lon: Double
    )

    @Serializable
    private data class OverpassElementDto(
        val type: String = "",
        val id: Long = 0L,
        val lat: Double? = null,
        val lon: Double? = null,
        val center: OverpassCenterDto? = null,
        val tags: Map<String, String> = emptyMap()
    )

    companion object {
        private const val MAX_LAT_SPAN = 0.06
        private const val MAX_LON_SPAN = 0.09

        private val ENDPOINTS = listOf(
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
        )

        private val json = Json { ignoreUnknownKeys = true }

        internal fun clampBounds(bounds: BoundingBox): BoundingBox {
            val centerLat = (bounds.minLat + bounds.maxLat) / 2.0
            val centerLon = (bounds.minLon + bounds.maxLon) / 2.0
            val halfLat = min((bounds.maxLat - bounds.minLat) / 2.0, MAX_LAT_SPAN / 2.0).coerceAtLeast(0.002)
            val halfLon = min((bounds.maxLon - bounds.minLon) / 2.0, MAX_LON_SPAN / 2.0).coerceAtLeast(0.003)
            return BoundingBox(
                minLat = centerLat - halfLat,
                minLon = centerLon - halfLon,
                maxLat = centerLat + halfLat,
                maxLon = centerLon + halfLon
            )
        }

        internal fun buildQuery(bbox: String, limit: Int): String = buildString {
            append("[out:json][timeout:10];(")
            append("node[\"name\"][\"shop\"]($bbox);")
            append("node[\"name\"][\"amenity\"~\"cafe|restaurant|fast_food|bar|pub|pharmacy|bank|atm|fuel|hospital|clinic|dentist|post_office|cinema|theatre|parking|charging_station\"]($bbox);")
            append("node[\"name\"][\"tourism\"~\"hotel|hostel|museum|attraction\"]($bbox);")
            append("node[\"name\"][\"leisure\"~\"park|garden\"]($bbox);")
            append("way[\"name\"][\"shop\"]($bbox);")
            append("way[\"name\"][\"amenity\"~\"cafe|restaurant|fast_food|bar|pub|pharmacy|bank|fuel|hospital|clinic|post_office|cinema|theatre|parking\"]($bbox);")
            append("way[\"name\"][\"tourism\"~\"hotel|hostel|museum|attraction\"]($bbox);")
            append("way[\"name\"][\"leisure\"~\"park|garden\"]($bbox);")
            append(");out center $limit;")
        }

        fun parseOverpassJson(rawJson: String): List<MapPlace> {
            val dto = runCatching {
                json.decodeFromString<OverpassResponseDto>(rawJson)
            }.getOrNull() ?: return emptyList()

            return dto.elements.mapNotNull { el ->
                val lat = el.lat ?: el.center?.lat ?: return@mapNotNull null
                val lon = el.lon ?: el.center?.lon ?: return@mapNotNull null
                val tags = el.tags
                val name = PlaceCategoryMapper.pickLocalizedName(
                    nameRu = tags["name:ru"],
                    nameDefault = tags["name"],
                    nameEn = tags["name:en"]
                ) ?: return@mapNotNull null

                val rawClass = when {
                    !tags["shop"].isNullOrBlank() -> "shop"
                    !tags["amenity"].isNullOrBlank() -> tags["amenity"]
                    !tags["tourism"].isNullOrBlank() -> tags["tourism"]
                    !tags["leisure"].isNullOrBlank() -> tags["leisure"]
                    else -> "poi"
                }
                val rawSubclass = tags["shop"]?.takeIf { it.isNotBlank() }
                    ?: tags["amenity"]?.takeIf { it.isNotBlank() }
                    ?: tags["tourism"]?.takeIf { it.isNotBlank() }
                    ?: tags["leisure"]?.takeIf { it.isNotBlank() }

                val catKey = (rawSubclass ?: rawClass ?: "poi").lowercase()
                val subtitle = buildSubtitle(tags)

                MapPlace(
                    id = "ovp_${el.type}_${el.id}",
                    name = name,
                    categoryKey = catKey,
                    categoryLabelRu = PlaceCategoryMapper.labelRu(rawClass, rawSubclass),
                    filterGroup = PlaceCategoryMapper.filterGroup(rawClass, rawSubclass, isSaved = false),
                    point = GeoPoint(lat, lon),
                    subtitle = subtitle,
                    isSavedWaypoint = false
                )
            }
        }

        private fun buildSubtitle(tags: Map<String, String>): String? {
            val parts = mutableListOf<String>()
            val street = tags["addr:street"]?.trim().orEmpty()
            val house = tags["addr:housenumber"]?.trim().orEmpty()
            val address = listOf(street, house).filter { it.isNotEmpty() }.joinToString(", ")
            if (address.isNotEmpty()) parts.add(address)

            val hours = tags["opening_hours"]?.trim()?.takeIf { it.isNotEmpty() }
            if (hours != null) parts.add(localizeOpeningHours(hours))

            val phone = (tags["phone"] ?: tags["contact:phone"])?.trim()?.takeIf { it.isNotEmpty() }
            if (phone != null) parts.add(phone)

            return parts.takeIf { it.isNotEmpty() }?.joinToString(" • ")
        }

        internal fun localizeOpeningHours(raw: String): String {
            var s = raw.trim()
            if (s == "24/7") return "Круглосуточно"
            s = s.replace("Mo-Su", "Ежедневно")
                .replace("Mo-Fr", "Пн–Пт")
                .replace("Sa-Su", "Сб–Вс")
                .replace("Mo-Sa", "Пн–Сб")
                .replace("Mo-Th", "Пн–Чт")
                .replace("Fr", "Пт")
                .replace("Sa", "Сб")
                .replace("Su", "Вс")
            return s
        }
    }
}
