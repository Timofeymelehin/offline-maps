package com.offlinemaps.phone.places

import com.offlinemaps.core.geo.OffRouteDetector
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.Waypoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Loads OSM speed cameras (`highway=speed_camera`) strictly along an active route corridor
 * (within 120 m of the route polyline). Merges cameras harvested passively from OSM 0.6 map calls
 * with live Overpass lookups so cameras keep appearing offline once seen.
 */
@Singleton
class RouteSpeedCameraLoader @Inject constructor() {

    private val harvestedCameras = ConcurrentHashMap<Long, Waypoint>()

    fun recordHarvestedCameras(cameras: List<Waypoint>) {
        for (cam in cameras) {
            harvestedCameras[cam.id] = cam
        }
    }

    suspend fun loadCamerasAlongRoute(
        route: OfflineRoute,
        maxDistanceFromRouteMeters: Double = 120.0
    ): List<Waypoint> = withContext(Dispatchers.IO) {
        if (route.geometry.size < 2) return@withContext emptyList()

        val bounds = computeCorridorBounds(route.geometry, padDegrees = 0.008)
        val live = fetchFromOverpass(bounds)
        recordHarvestedCameras(live)

        // Merge live + previously harvested cameras strictly along the route line.
        harvestedCameras.values
            .filter { cam ->
                bounds.contains(cam.point) &&
                    OffRouteDetector.distanceToRouteMeters(cam.point, route.geometry) <= maxDistanceFromRouteMeters
            }
            .distinctBy { "${(it.point.latitude * 10_000).toInt()}_${(it.point.longitude * 10_000).toInt()}" }
    }

    private fun fetchFromOverpass(bounds: BoundingBox): List<Waypoint> {
        val bbox = "${bounds.minLat},${bounds.minLon},${bounds.maxLat},${bounds.maxLon}"
        val query = "[out:json][timeout:6];node[\"highway\"=\"speed_camera\"]($bbox);out 80;"
        val body = "data=" + URLEncoder.encode(query, "UTF-8")

        for (endpoint in ENDPOINTS) {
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
                val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = parseSpeedCamerasJson(text)
                if (parsed.isNotEmpty()) return parsed
            } catch (_: Throwable) {
                // Ignore network failure and rely on harvested local cache.
            } finally {
                connection?.disconnect()
            }
        }
        return emptyList()
    }

    private fun computeCorridorBounds(points: List<GeoPoint>, padDegrees: Double): BoundingBox {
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
        return BoundingBox(
            minLat = minLat - padDegrees,
            minLon = minLon - padDegrees,
            maxLat = maxLat + padDegrees,
            maxLon = maxLon + padDegrees
        )
    }

    @Serializable
    private data class CameraResponseDto(
        val elements: List<CameraElementDto> = emptyList()
    )

    @Serializable
    private data class CameraElementDto(
        val type: String = "",
        val id: Long = 0L,
        val lat: Double? = null,
        val lon: Double? = null,
        val tags: Map<String, String> = emptyMap()
    )

    companion object {
        private val ENDPOINTS = listOf(
            "https://overpass.private.coffee/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
        )
        private val json = Json { ignoreUnknownKeys = true }

        fun parseSpeedCamerasJson(rawJson: String): List<Waypoint> {
            val dto = runCatching { json.decodeFromString<CameraResponseDto>(rawJson) }.getOrNull()
                ?: return emptyList()

            return dto.elements.mapNotNull { el ->
                if (el.type != "node") return@mapNotNull null
                val lat = el.lat ?: return@mapNotNull null
                val lon = el.lon ?: return@mapNotNull null
                if (el.tags["highway"] != "speed_camera") return@mapNotNull null
                val maxSpeed = el.tags["maxspeed"]?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }
                val name = if (maxSpeed != null) "Камера ($maxSpeed км/ч)" else "Камера скорости"
                val desc = if (maxSpeed != null) "Ограничение $maxSpeed км/ч • OSM" else "Контроль скорости • OSM"
                Waypoint(
                    id = -el.id.coerceAtLeast(1L),
                    name = name,
                    description = desc,
                    category = "speed_camera",
                    point = GeoPoint(lat, lon),
                    createdAtMs = 0L
                )
            }
        }
    }
}
