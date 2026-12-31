package com.offlinemaps.phone.places

import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.geo.RouteCorridorMatcher
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.data.repository.LocalRoadGraphStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

data class OsmExactMatch(
    val place: MapPlace,
    val wikidataId: String? = null,
    val brandWikidataId: String? = null
)

enum class AlongRouteCategory(
    val labelRu: String,
    val filterGroup: PlaceFilterGroup,
    val osmTagRegex: String
) {
    FUEL("АЗС", PlaceFilterGroup.FUEL, """["amenity"="fuel"]"""),
    FOOD("Кафе", PlaceFilterGroup.FOOD, """["amenity"~"cafe|restaurant|fast_food"]"""),
    PHARMACY("Аптека", PlaceFilterGroup.HEALTH, """["amenity"="pharmacy"]"""),
    PARKING("Парковка", PlaceFilterGroup.TRANSPORT, """["amenity"="parking"]""")
}

data class RoadGraphDownloadProgress(
    val completedTiles: Int,
    val totalTiles: Int,
    val addedEdges: Int,
    val label: String
)

/**
 * Multi-source OpenStreetMap POI loader.
 *
 * Primary source: official OSM 0.6 Map API (`api.openstreetmap.org/api/0.6/map.json`),
 * which reliably serves rich Russian POIs (address, opening hours, phone, website)
 * for compact city viewports without Overpass 406/504 throttling.
 * Fallback: lightweight Overpass node queries on public mirrors.
 */
@Singleton
class OverpassPoiLoader @Inject constructor(
    private val roadGraphStore: LocalRoadGraphStore,
    private val speedCameraLoader: RouteSpeedCameraLoader
) {

    suspend fun fetchPoisInBounds(
        bounds: BoundingBox,
        limit: Int = 150
    ): List<MapPlace> = withContext(Dispatchers.IO) {
        // 1. Primary: Official OSM 0.6 Map API (compact ~950m x 850m window around viewport center).
        val osmResults = fetchFromOsmMapApi(bounds, limit)
        if (osmResults.isNotEmpty()) return@withContext osmResults

        // 2. Fallback: Lightweight node-only Overpass query on available mirrors.
        fetchFromOverpassFallback(bounds, limit)
    }

    /**
     * Finds POIs of [category] strictly along [route] (within [maxDetourMeters]), merging live
     * Overpass results with locally cached offline places, sorted by distance along the route.
     */
    suspend fun fetchAlongRoutePois(
        route: OfflineRoute,
        category: AlongRouteCategory,
        offlinePool: List<MapPlace>,
        maxDetourMeters: Double = 500.0
    ): List<Pair<MapPlace, Double>> = withContext(Dispatchers.IO) {
        if (route.geometry.size < 2) return@withContext emptyList()
        val bounds = computeCorridorBounds(route.geometry, padDegrees = 0.006, maxSpan = 0.45)
        val bbox = "${bounds.minLat},${bounds.minLon},${bounds.maxLat},${bounds.maxLon}"
        val query = buildAlongRouteQuery(bbox, category)
        val online = fetchOverpassRaw(query, timeoutMs = 8_000)?.let { parseOverpassJson(it) }.orEmpty()

        val combined = online + offlinePool.filter { matchesAlongCategory(it, category) }
        val deduped = LinkedHashMap<String, Pair<MapPlace, Double>>()
        for (place in combined) {
            val match = RouteCorridorMatcher.matchPointToRoute(place.point, route.geometry) ?: continue
            if (match.distanceFromRouteMeters > maxDetourMeters) continue
            val key = "${place.name.lowercase()}_${(place.point.latitude * 2_000).toInt()}_${(place.point.longitude * 2_000).toInt()}"
            val existing = deduped[key]
            if (existing == null || match.distanceAlongRouteMeters < existing.second) {
                deduped[key] = place to match.distanceAlongRouteMeters
            }
        }
        deduped.values.sortedBy { it.second }.take(30)
    }

    /**
     * Downloads a ~8x7 km city road graph via a single fast Overpass highway query,
     * falling back to a 3x3 OSM 0.6 Map API grid if Overpass mirrors are unavailable.
     */
    suspend fun downloadCityRoadGraph(
        center: GeoPoint,
        onProgress: (RoadGraphDownloadProgress) -> Unit = {}
    ): Int = withContext(Dispatchers.IO) {
        val cityBounds = BoundingBox(
            minLat = center.latitude - 0.036,
            minLon = center.longitude - 0.055,
            maxLat = center.latitude + 0.036,
            maxLon = center.longitude + 0.055
        )
        onProgress(RoadGraphDownloadProgress(0, 1, 0, "Дороги города"))
        val overpassBody = fetchOverpassRaw(buildCityRoadsOverpassQuery(cityBounds), timeoutMs = 14_000)
        if (!overpassBody.isNullOrBlank()) {
            val cameras = RouteSpeedCameraLoader.parseSpeedCamerasJson(overpassBody)
            if (cameras.isNotEmpty()) speedCameraLoader.recordHarvestedCameras(cameras)
            val added = roadGraphStore.ingestOsmMapJson(overpassBody)
            if (added > 0) {
                onProgress(RoadGraphDownloadProgress(1, 1, added, "Дороги города"))
                return@withContext added
            }
        }

        // Fallback: 3x3 grid from official OSM 0.6 Map API
        val latStep = 0.008
        val lonStep = 0.012
        val bodies = mutableListOf<String>()
        var done = 0
        val total = 9
        for (row in -1..1) {
            for (col in -1..1) {
                val cLat = center.latitude + row * latStep
                val cLon = center.longitude + col * lonStep
                val tileBounds = BoundingBox(
                    minLat = cLat - latStep / 2.0,
                    minLon = cLon - lonStep / 2.0,
                    maxLat = cLat + latStep / 2.0,
                    maxLon = cLon + lonStep / 2.0
                )
                fetchOsmMapRaw(tileBounds)?.let { body ->
                    bodies.add(body)
                    val cameras = RouteSpeedCameraLoader.parseSpeedCamerasJson(body)
                    if (cameras.isNotEmpty()) speedCameraLoader.recordHarvestedCameras(cameras)
                }
                done++
                onProgress(RoadGraphDownloadProgress(done, total, 0, "Дороги города"))
            }
        }
        val added = roadGraphStore.ingestBatchOsmMapJsons(bodies)
        onProgress(RoadGraphDownloadProgress(total, total, added, "Дороги города"))
        added
    }

    /**
     * Downloads road graph chunks along an active route corridor for reliable offline A* routing
     * and speed-limit display along the entire trip.
     */
    suspend fun downloadCorridorRoadGraph(
        route: OfflineRoute,
        onProgress: (RoadGraphDownloadProgress) -> Unit = {}
    ): Int = withContext(Dispatchers.IO) {
        val waypoints = RouteCorridorMatcher.sampleRouteWaypoints(
            routeGeometry = route.geometry,
            stepMeters = 2_200.0,
            maxSamples = 12
        )
        if (waypoints.isEmpty()) return@withContext 0

        val bodies = mutableListOf<String>()
        var done = 0
        for (pt in waypoints) {
            val chunkBounds = BoundingBox(
                minLat = pt.latitude - 0.006,
                minLon = pt.longitude - 0.009,
                maxLat = pt.latitude + 0.006,
                maxLon = pt.longitude + 0.009
            )
            val body = fetchOverpassRaw(buildCityRoadsOverpassQuery(chunkBounds), timeoutMs = 8_000)
                ?: fetchOsmMapRaw(chunkBounds)
            if (!body.isNullOrBlank()) {
                bodies.add(body)
                val cameras = RouteSpeedCameraLoader.parseSpeedCamerasJson(body)
                if (cameras.isNotEmpty()) speedCameraLoader.recordHarvestedCameras(cameras)
            }
            done++
            onProgress(RoadGraphDownloadProgress(done, waypoints.size, 0, "Коридор маршрута"))
        }
        val added = roadGraphStore.ingestBatchOsmMapJsons(bodies)
        onProgress(RoadGraphDownloadProgress(waypoints.size, waypoints.size, added, "Коридор маршрута"))
        added
    }

    private fun fetchOsmMapRaw(bounds: BoundingBox): String? {
        val compact = clampBounds(bounds, MAX_OSM_LAT_SPAN, MAX_OSM_LON_SPAN)
        val url = "https://api.openstreetmap.org/api/0.6/map.json?" +
            "bbox=${compact.minLon},${compact.minLat},${compact.maxLon},${compact.maxLat}"
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 9_000
                setRequestProperty("User-Agent", OSM_USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun fetchOverpassRaw(query: String, timeoutMs: Int = 6_000): String? {
        val body = "data=" + URLEncoder.encode(query, "UTF-8")
        for (endpoint in OVERPASS_ENDPOINTS) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 3_500
                    readTimeout = timeoutMs
                    setRequestProperty("User-Agent", OSM_USER_AGENT)
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                }
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode !in 200..299) continue
                val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (text.isNotBlank()) return text
            } catch (_: Throwable) {
                // Continue to next mirror.
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun matchesAlongCategory(place: MapPlace, category: AlongRouteCategory): Boolean =
        when (category) {
            AlongRouteCategory.FUEL -> place.categoryKey == "fuel" || place.filterGroup == PlaceFilterGroup.FUEL
            AlongRouteCategory.FOOD -> place.categoryKey in setOf("cafe", "restaurant", "fast_food") || place.filterGroup == PlaceFilterGroup.FOOD
            AlongRouteCategory.PHARMACY -> place.categoryKey == "pharmacy"
            AlongRouteCategory.PARKING -> place.categoryKey == "parking"
        }

    private fun computeCorridorBounds(
        points: List<GeoPoint>,
        padDegrees: Double,
        maxSpan: Double
    ): BoundingBox {
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        for (p in points) {
            if (p.latitude < minLat) minLat = p.latitude
            if (p.latitude > maxLat) maxLat = p.latitude
            if (p.longitude < minLon) minLon = p.longitude
            if (p.longitude > maxLon) maxLon = p.longitude
        }
        return clampBounds(
            BoundingBox(
                minLat = minLat - padDegrees,
                minLon = minLon - padDegrees,
                maxLat = maxLat + padDegrees,
                maxLon = maxLon + padDegrees
            ),
            maxLatSpan = maxSpan,
            maxLonSpan = maxSpan
        )
    }

    /**
     * Looks up the exact OSM node/way near [point] using a tiny bbox on OSM 0.6 Map API
     * so tapped vector-tile POIs immediately recover website, VK/Telegram, hours, phone,
     * image, and wikidata/brand:wikidata tags.
     */
    suspend fun findExactPlaceNear(
        point: GeoPoint,
        nameHint: String?
    ): OsmExactMatch? = withContext(Dispatchers.IO) {
        val minLat = point.latitude - EXACT_LOOKUP_LAT_HALF_SPAN
        val maxLat = point.latitude + EXACT_LOOKUP_LAT_HALF_SPAN
        val minLon = point.longitude - EXACT_LOOKUP_LON_HALF_SPAN
        val maxLon = point.longitude + EXACT_LOOKUP_LON_HALF_SPAN
        val url = "https://api.openstreetmap.org/api/0.6/map.json?" +
            "bbox=$minLon,$minLat,$maxLon,$maxLat"
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 4_000
                readTimeout = 6_000
                setRequestProperty("User-Agent", OSM_USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return@withContext null
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            findBestMatchInOsmJson(body, point, nameHint)
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Explicitly downloads roads from OSM 0.6 around [bounds] into the persistent offline
     * A* routing graph. Returns the number of newly added road segments.
     */
    suspend fun downloadRoadGraphArea(bounds: BoundingBox): Int = withContext(Dispatchers.IO) {
        val compact = clampBounds(bounds, MAX_OSM_LAT_SPAN, MAX_OSM_LON_SPAN)
        val url = "https://api.openstreetmap.org/api/0.6/map.json?" +
            "bbox=${compact.minLon},${compact.minLat},${compact.maxLon},${compact.maxLat}"
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_500
                readTimeout = 10_000
                setRequestProperty("User-Agent", OSM_USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return@withContext 0
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val cameras = RouteSpeedCameraLoader.parseSpeedCamerasJson(body)
            if (cameras.isNotEmpty()) speedCameraLoader.recordHarvestedCameras(cameras)
            roadGraphStore.ingestOsmMapJson(body)
        } catch (_: Throwable) {
            0
        } finally {
            connection?.disconnect()
        }
    }

    private suspend fun fetchFromOsmMapApi(bounds: BoundingBox, limit: Int): List<MapPlace> {
        val compact = clampBounds(bounds, MAX_OSM_LAT_SPAN, MAX_OSM_LON_SPAN)
        val url = "https://api.openstreetmap.org/api/0.6/map.json?" +
            "bbox=${compact.minLon},${compact.minLat},${compact.maxLon},${compact.maxLat}"
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 9_000
                setRequestProperty("User-Agent", OSM_USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode !in 200..299) return emptyList()
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            // Passively harvest road segments & speed cameras for 100% offline routing later!
            runCatching { roadGraphStore.ingestOsmMapJson(body) }
            val cameras = RouteSpeedCameraLoader.parseSpeedCamerasJson(body)
            if (cameras.isNotEmpty()) speedCameraLoader.recordHarvestedCameras(cameras)
            parseOsmMapJson(body, limit)
        } catch (_: Throwable) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    private fun fetchFromOverpassFallback(bounds: BoundingBox, limit: Int): List<MapPlace> {
        val clamped = clampBounds(bounds, MAX_OVERPASS_LAT_SPAN, MAX_OVERPASS_LON_SPAN)
        val bbox = "${clamped.minLat},${clamped.minLon},${clamped.maxLat},${clamped.maxLon}"
        val query = buildNodeOnlyQuery(bbox, limit)
        val body = "data=" + URLEncoder.encode(query, "UTF-8")

        for (endpoint in OVERPASS_ENDPOINTS) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 3_500
                    readTimeout = 6_000
                    setRequestProperty("User-Agent", "OfflineMapsAndroid/1.0")
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                }
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode !in 200..299) continue
                val responseText = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = parseOverpassJson(responseText)
                if (parsed.isNotEmpty()) return parsed
            } catch (_: Throwable) {
                // Continue to next mirror or return empty offline.
            } finally {
                connection?.disconnect()
            }
        }
        return emptyList()
    }

    @Serializable
    private data class OsmResponseDto(
        val elements: List<OsmElementDto> = emptyList()
    )

    @Serializable
    private data class OsmCenterDto(
        val lat: Double,
        val lon: Double
    )

    @Serializable
    private data class OsmElementDto(
        val type: String = "",
        val id: Long = 0L,
        val lat: Double? = null,
        val lon: Double? = null,
        val center: OsmCenterDto? = null,
        val nodes: List<Long> = emptyList(),
        val tags: Map<String, String> = emptyMap()
    )

    companion object {
        private const val OSM_USER_AGENT = "OfflineMapsAndroid/1.0 (https://github.com/Timofeymelehin/offline-maps)"
        private const val EXACT_LOOKUP_LAT_HALF_SPAN = 0.0007
        private const val EXACT_LOOKUP_LON_HALF_SPAN = 0.0011
        private const val MAX_OSM_LAT_SPAN = 0.0085
        private const val MAX_OSM_LON_SPAN = 0.013
        private const val MAX_OVERPASS_LAT_SPAN = 0.03
        private const val MAX_OVERPASS_LON_SPAN = 0.045

        private val OVERPASS_ENDPOINTS = listOf(
            "https://overpass.private.coffee/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
        )

        private val json = Json { ignoreUnknownKeys = true }

        internal fun clampBounds(
            bounds: BoundingBox,
            maxLatSpan: Double = MAX_OSM_LAT_SPAN,
            maxLonSpan: Double = MAX_OSM_LON_SPAN
        ): BoundingBox {
            val centerLat = (bounds.minLat + bounds.maxLat) / 2.0
            val centerLon = (bounds.minLon + bounds.maxLon) / 2.0
            val halfLat = min((bounds.maxLat - bounds.minLat) / 2.0, maxLatSpan / 2.0).coerceAtLeast(0.002)
            val halfLon = min((bounds.maxLon - bounds.minLon) / 2.0, maxLonSpan / 2.0).coerceAtLeast(0.003)
            return BoundingBox(
                minLat = centerLat - halfLat,
                minLon = centerLon - halfLon,
                maxLat = centerLat + halfLat,
                maxLon = centerLon + halfLon
            )
        }

        internal fun buildNodeOnlyQuery(bbox: String, limit: Int): String = buildString {
            append("[out:json][timeout:6];(")
            append("node[\"name\"][\"shop\"]($bbox);")
            append("node[\"name\"][\"amenity\"]($bbox);")
            append("node[\"name\"][\"tourism\"]($bbox);")
            append(");out $limit;")
        }

        fun buildAlongRouteQuery(bbox: String, category: AlongRouteCategory): String = buildString {
            append("[out:json][timeout:8];(")
            append("node${category.osmTagRegex}($bbox);")
            append("way${category.osmTagRegex}($bbox);")
            append(");out center 80;")
        }

        fun buildCityRoadsOverpassQuery(bounds: BoundingBox): String {
            val bbox = "${bounds.minLat},${bounds.minLon},${bounds.maxLat},${bounds.maxLon}"
            return "[out:json][timeout:12];(" +
                "way[\"highway\"~\"motorway|motorway_link|trunk|trunk_link|primary|primary_link|secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|living_street|service\"]($bbox);" +
                ");out body;>;out skel qt;"
        }

        /**
         * Finds the best matching OSM node/way near [point] (prioritizing [nameHint] match within
         * 65 m, else nearest named POI within 45 m) and extracts its `wikidata` or `brand:wikidata`.
         */
        fun findBestMatchInOsmJson(
            rawJson: String,
            point: GeoPoint,
            nameHint: String?
        ): OsmExactMatch? {
            val dto = runCatching {
                json.decodeFromString<OsmResponseDto>(rawJson)
            }.getOrNull() ?: return null

            val nodeCoords = HashMap<Long, GeoPoint>(dto.elements.size)
            for (el in dto.elements) {
                if (el.type == "node" && el.lat != null && el.lon != null) {
                    nodeCoords[el.id] = GeoPoint(el.lat, el.lon)
                }
            }

            val hintLower = nameHint?.trim()?.lowercase()?.takeIf {
                it.length >= 2 && it != "точка на карте" && !it.startsWith("дом ")
            }

            data class Candidate(
                val place: MapPlace,
                val wikidataId: String?,
                val brandWikidataId: String?,
                val distance: Double,
                val nameScore: Int
            )

            val candidates = mutableListOf<Candidate>()
            for (el in dto.elements) {
                if (el.type != "node" && el.type != "way") continue
                val tags = el.tags
                if (tags.isEmpty()) continue
                if (tags["highway"] == "speed_camera") continue

                val hasPoiTag = !tags["shop"].isNullOrBlank() ||
                    !tags["amenity"].isNullOrBlank() ||
                    !tags["tourism"].isNullOrBlank() ||
                    !tags["leisure"].isNullOrBlank() ||
                    !tags["healthcare"].isNullOrBlank() ||
                    !tags["craft"].isNullOrBlank() ||
                    !tags["office"].isNullOrBlank() ||
                    !tags["historic"].isNullOrBlank()
                if (!hasPoiTag) continue

                val elPoint = when (el.type) {
                    "node" -> if (el.lat != null && el.lon != null) GeoPoint(el.lat, el.lon) else null
                    else -> computeWayCentroid(el.nodes, nodeCoords)
                } ?: continue

                val dist = GeoMath.distanceMeters(point, elPoint)
                if (dist > 65.0) continue

                val place = elementTagsToMapPlace(el.type, el.id, elPoint, tags) ?: continue
                if (place.categoryKey == "speed_camera") continue
                val placeNameLower = place.name.lowercase()
                val nameScore = when {
                    hintLower != null && placeNameLower == hintLower -> 0
                    hintLower != null && (placeNameLower.contains(hintLower) || hintLower.contains(placeNameLower)) -> 1
                    dist <= 45.0 -> 2
                    else -> continue
                }
                val wikidataId = tags["wikidata"]?.trim()?.takeIf { it.isNotEmpty() }
                val brandWikidataId = tags["brand:wikidata"]?.trim()?.takeIf { it.isNotEmpty() }
                candidates.add(Candidate(place, wikidataId, brandWikidataId, dist, nameScore))
            }

            val best = candidates
                .sortedWith(compareBy<Candidate> { it.nameScore }.thenBy { it.distance })
                .firstOrNull() ?: return null
            return OsmExactMatch(
                place = best.place,
                wikidataId = best.wikidataId,
                brandWikidataId = best.brandWikidataId
            )
        }

        /**
         * Parses official OSM 0.6 `/api/0.6/map.json` response, indexing nodes to compute
         * centroids for named `way` POIs and prioritizing shops, cafes, pharmacies, and banks.
         */
        fun parseOsmMapJson(rawJson: String, limit: Int = 150): List<MapPlace> {
            val dto = runCatching {
                json.decodeFromString<OsmResponseDto>(rawJson)
            }.getOrNull() ?: return emptyList()

            val nodeCoords = HashMap<Long, GeoPoint>(dto.elements.size)
            for (el in dto.elements) {
                if (el.type == "node" && el.lat != null && el.lon != null) {
                    nodeCoords[el.id] = GeoPoint(el.lat, el.lon)
                }
            }

            val results = mutableListOf<Pair<Int, MapPlace>>()
            for (el in dto.elements) {
                if (el.type != "node" && el.type != "way") continue
                val tags = el.tags
                if (tags.isEmpty()) continue
                if (tags["highway"] == "speed_camera") continue

                val hasPoiTag = !tags["shop"].isNullOrBlank() ||
                    !tags["amenity"].isNullOrBlank() ||
                    !tags["tourism"].isNullOrBlank() ||
                    !tags["leisure"].isNullOrBlank() ||
                    !tags["healthcare"].isNullOrBlank() ||
                    !tags["craft"].isNullOrBlank() ||
                    !tags["office"].isNullOrBlank()
                if (!hasPoiTag) continue

                val point = when (el.type) {
                    "node" -> if (el.lat != null && el.lon != null) GeoPoint(el.lat, el.lon) else null
                    else -> computeWayCentroid(el.nodes, nodeCoords)
                } ?: continue

                val place = elementTagsToMapPlace(el.type, el.id, point, tags) ?: continue
                if (place.categoryKey == "speed_camera") continue
                results.add(priorityScore(place) to place)
            }

            return results
                .sortedBy { it.first }
                .take(limit)
                .map { it.second }
        }

        fun parseOverpassJson(rawJson: String): List<MapPlace> {
            val dto = runCatching {
                json.decodeFromString<OsmResponseDto>(rawJson)
            }.getOrNull() ?: return emptyList()

            return dto.elements.mapNotNull { el ->
                val lat = el.lat ?: el.center?.lat ?: return@mapNotNull null
                val lon = el.lon ?: el.center?.lon ?: return@mapNotNull null
                elementTagsToMapPlace(el.type, el.id, GeoPoint(lat, lon), el.tags)
            }
        }

        private fun computeWayCentroid(nodeIds: List<Long>, nodeCoords: Map<Long, GeoPoint>): GeoPoint? {
            if (nodeIds.isEmpty()) return null
            var sumLat = 0.0
            var sumLon = 0.0
            var count = 0
            for (id in nodeIds) {
                val pt = nodeCoords[id] ?: continue
                sumLat += pt.latitude
                sumLon += pt.longitude
                count++
            }
            if (count == 0) return null
            return GeoPoint(sumLat / count, sumLon / count)
        }

        private fun elementTagsToMapPlace(
            type: String,
            id: Long,
            point: GeoPoint,
            tags: Map<String, String>
        ): MapPlace? {
            val name = PlaceCategoryMapper.pickLocalizedName(
                nameRu = tags["name:ru"],
                nameDefault = tags["name"],
                nameEn = tags["name:en"]
            ) ?: return null

            val rawClass = when {
                !tags["shop"].isNullOrBlank() -> "shop"
                !tags["amenity"].isNullOrBlank() -> tags["amenity"]
                !tags["healthcare"].isNullOrBlank() -> "pharmacy"
                !tags["tourism"].isNullOrBlank() -> tags["tourism"]
                !tags["leisure"].isNullOrBlank() -> tags["leisure"]
                !tags["craft"].isNullOrBlank() -> "craft"
                !tags["office"].isNullOrBlank() -> "office"
                else -> "poi"
            }
            val rawSubclass = tags["shop"]?.takeIf { it.isNotBlank() }
                ?: tags["amenity"]?.takeIf { it.isNotBlank() }
                ?: tags["healthcare"]?.takeIf { it.isNotBlank() }
                ?: tags["tourism"]?.takeIf { it.isNotBlank() }
                ?: tags["leisure"]?.takeIf { it.isNotBlank() }
                ?: tags["craft"]?.takeIf { it.isNotBlank() }
                ?: tags["office"]?.takeIf { it.isNotBlank() }

            val catKey = (rawSubclass ?: rawClass ?: "poi").lowercase()
            val details = buildPlaceDetails(tags)
            val subtitle = PlaceDetailsCodec.encodeToSubtitle(details)

            return MapPlace(
                id = "ovp_${type}_${id}",
                name = name,
                categoryKey = catKey,
                categoryLabelRu = PlaceCategoryMapper.labelRu(rawClass, rawSubclass),
                filterGroup = PlaceCategoryMapper.filterGroup(rawClass, rawSubclass, isSaved = false),
                point = point,
                subtitle = subtitle,
                isSavedWaypoint = false
            )
        }

        private fun priorityScore(place: MapPlace): Int = when {
            place.filterGroup == PlaceFilterGroup.FOOD -> 0
            place.filterGroup == PlaceFilterGroup.SHOP -> 1
            place.filterGroup == PlaceFilterGroup.HEALTH -> 2
            place.filterGroup == PlaceFilterGroup.FUEL -> 3
            place.categoryKey in setOf("bank", "atm") -> 4
            place.filterGroup == PlaceFilterGroup.PARK -> 5
            place.filterGroup == PlaceFilterGroup.TRANSPORT -> 6
            else -> 7
        }

        private fun buildPlaceDetails(tags: Map<String, String>): PlaceDetails {
            val street = tags["addr:street"]?.trim().orEmpty()
            val house = tags["addr:housenumber"]?.trim().orEmpty()
            val address = listOf(street, house).filter { it.isNotEmpty() }.joinToString(", ").takeIf { it.isNotEmpty() }
            val hours = tags["opening_hours"]?.trim()?.takeIf { it.isNotEmpty() }?.let(::localizeOpeningHours)
            val phone = (tags["phone"] ?: tags["contact:phone"])?.trim()?.takeIf { it.isNotEmpty() }
            val website = PlaceDetailsCodec.normalizeWebsiteUrl(
                raw = tags["website"] ?: tags["contact:website"] ?: tags["url"],
                vkTag = tags["contact:vk"],
                telegramTag = tags["contact:telegram"]
            )
            val photoUrl = PlaceDetailsCodec.resolveOsmImageUrl(
                imageTag = tags["image"],
                commonsTag = tags["wikimedia_commons"]
            )
            val extras = mutableListOf<String>()
            tags["cuisine"]?.trim()?.takeIf { it.isNotEmpty() }?.let { extras.add("Кухня: ${it.replace('_', ' ')}") }
            if (tags["payment:credit_cards"] == "yes" || tags["payment:debit_cards"] == "yes") {
                extras.add("Оплата картой")
            }
            return PlaceDetails(
                address = address,
                openingHours = hours,
                phone = phone,
                website = website,
                photoUrl = photoUrl,
                extra = extras.takeIf { it.isNotEmpty() }?.joinToString(", ")
            )
        }

        internal fun localizeOpeningHours(raw: String): String {
            var s = raw.trim()
            if (s == "24/7") return "Круглосуточно"
            s = s.replace("Mo-Su", "Ежедневно")
                .replace("Mo-Fr", "Пн–Пт")
                .replace("Sa-Su", "Сб–Вс")
                .replace("Mo-Sa", "Пн–Сб")
                .replace("Mo-Th", "Пн–Чт")
                .replace("Fr-Sa", "Пт–Сб")
                .replace("Tu-Th", "Вт–Чт")
                .replace("Fr", "Пт")
                .replace("Sa", "Сб")
                .replace("Su", "Вс")
            return s
        }
    }
}
