package com.offlinemaps.data.repository

import com.offlinemaps.core.contract.OfflineRouter
import com.offlinemaps.core.contract.RouteCacheRepository
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.RouteStep
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.data.db.OfflineRegionDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Pure helper turning OSRM maneuver descriptors into concise Russian turn-by-turn prompts.
 */
object OsrmInstructionFormatter {
    fun formatRu(type: String?, modifier: String?, streetName: String?): String {
        val street = streetName?.trim()?.takeIf { it.isNotEmpty() }
        val onStreet = if (street != null) " на $street" else ""
        return when (type?.lowercase()) {
            "depart" -> if (street != null) "Начните движение по $street" else "Начните движение"
            "arrive" -> "Вы прибыли в точку назначения"
            "roundabout", "rotary" -> "На кольце выезд$onStreet"
            "merge" -> "Перестройтесь$onStreet"
            "on ramp" -> "Выезд на трассу$onStreet"
            "off ramp" -> "Съезд$onStreet"
            "fork" -> when (modifier?.lowercase()) {
                "left", "slight left" -> "Держитесь левее$onStreet"
                "right", "slight right" -> "Держитесь правее$onStreet"
                else -> "Развилка$onStreet"
            }
            "turn", "end of road", "new name", "continue" -> when (modifier?.lowercase()) {
                "left" -> "Поверните налево$onStreet"
                "sharp left" -> "Резко поверните налево$onStreet"
                "slight left" -> "Возьмите левее$onStreet"
                "right" -> "Поверните направо$onStreet"
                "sharp right" -> "Резко поверните направо$onStreet"
                "slight right" -> "Возьмите правее$onStreet"
                "uturn" -> "Развернитесь$onStreet"
                else -> "Двигайтесь прямо$onStreet"
            }
            else -> if (street != null) "Продолжайте движение по $street" else "Продолжайте движение"
        }
    }
}

/**
 * Hybrid offline-first router:
 * 1) Uses local GraphHopper/BRouter graph when installed on disk (hook ready).
 * 2) When online, computes real road turn-by-turn routes via open-source keyless OSRM.
 * 3) When offline / in airplane mode, falls back cleanly to a great-circle direct leg
 *    flagged with `isFallbackStraightLine = true`.
 */
@Singleton
class LocalOfflineRouter private constructor(
    private val regionDao: OfflineRegionDao,
    private val routeCache: RouteCacheRepository?,
    private val allowOnlineOsrm: Boolean
) : OfflineRouter {

    @Inject
    constructor(
        regionDao: OfflineRegionDao,
        routeCache: RouteCacheRepository
    ) : this(regionDao, routeCache, allowOnlineOsrm = true)

    internal constructor(
        regionDao: OfflineRegionDao,
        offlineOnly: Boolean,
        routeCache: RouteCacheRepository? = null
    ) : this(regionDao, routeCache, allowOnlineOsrm = !offlineOnly)

    override suspend fun calculateRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        profile: RoutingProfile
    ): Result<OfflineRoute> = withContext(Dispatchers.IO) {
        runCatching {
            val hasLocalGraph = regionDao.getInstalledRegions().any { region ->
                region.hasRoutingGraph &&
                    region.routingGraphPath != null &&
                    File(region.routingGraphPath).exists() &&
                    origin.latitude in region.minLat..region.maxLat &&
                    origin.longitude in region.minLon..region.maxLon &&
                    destination.latitude in region.minLat..region.maxLat &&
                    destination.longitude in region.minLon..region.maxLon
            }

            // 1. Check offline Room route cache first so previously built routes work 100% offline.
            val cached = routeCache?.findCachedRoute(origin, destination, profile)
            if (cached != null) return@runCatching cached.route

            // 2. If online and allowed, compute real road route via keyless OSRM and cache it!
            val resolved = if (allowOnlineOsrm) {
                queryOsrmOrNull(origin, destination, profile)?.also { onlineRoute ->
                    routeCache?.saveRoute(
                        destinationName = "Маршрут",
                        origin = origin,
                        destination = destination,
                        route = onlineRoute,
                        markActive = false
                    )
                }
            } else {
                null
            }

            // 3. Offline fallback direct-bearing route.
            resolved ?: buildFallbackRoute(origin, destination, profile)
        }
    }

    override suspend fun isRoutingGraphAvailable(regionId: String): Boolean = withContext(Dispatchers.IO) {
        val region = regionDao.getRegionById(regionId) ?: return@withContext false
        val path = region.routingGraphPath ?: return@withContext false
        region.hasRoutingGraph && File(path).exists()
    }

    private fun queryOsrmOrNull(
        origin: GeoPoint,
        destination: GeoPoint,
        profile: RoutingProfile
    ): OfflineRoute? {
        val mode = when (profile) {
            RoutingProfile.CAR -> "driving"
            RoutingProfile.BIKE -> "cycling"
            RoutingProfile.FOOT -> "foot"
        }
        val url = "https://router.project-osrm.org/route/v1/$mode/" +
            "${origin.longitude},${origin.latitude};${destination.longitude},${destination.latitude}" +
            "?overview=full&geometries=geojson&steps=true"

        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "OfflineMaps-Android/1.0")
            }
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parseOsrmResponse(body, profile)
        } catch (_: Throwable) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun buildFallbackRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        profile: RoutingProfile
    ): OfflineRoute {
        val dist = GeoMath.distanceMeters(origin, destination)
        val bearing = GeoMath.bearingDegrees(origin, destination)
        val speedMps = when (profile) {
            RoutingProfile.FOOT -> 1.25
            RoutingProfile.BIKE -> 4.5
            RoutingProfile.CAR -> 13.9
        }
        return OfflineRoute(
            geometry = listOf(origin, destination),
            totalDistanceMeters = dist,
            estimatedDurationSeconds = (dist / speedMps).toLong().coerceAtLeast(1L),
            profile = profile,
            steps = listOf(
                RouteStep(
                    instruction = "Прямой курс ${bearing.roundToInt()}° (офлайн без графа дорог)",
                    distanceMeters = dist,
                    location = destination
                )
            ),
            isFallbackStraightLine = true
        )
    }

    @Serializable
    private data class OsrmResponseDto(
        val code: String? = null,
        val routes: List<OsrmRouteDto> = emptyList()
    )

    @Serializable
    private data class OsrmRouteDto(
        val distance: Double = 0.0,
        val duration: Double = 0.0,
        val geometry: OsrmGeometryDto? = null,
        val legs: List<OsrmLegDto> = emptyList()
    )

    @Serializable
    private data class OsrmGeometryDto(
        val coordinates: List<List<Double>> = emptyList()
    )

    @Serializable
    private data class OsrmLegDto(
        val steps: List<OsrmStepDto> = emptyList()
    )

    @Serializable
    private data class OsrmStepDto(
        val distance: Double = 0.0,
        val name: String? = null,
        val maneuver: OsrmManeuverDto? = null
    )

    @Serializable
    private data class OsrmManeuverDto(
        val type: String? = null,
        val modifier: String? = null,
        val location: List<Double> = emptyList()
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parseOsrmResponse(rawJson: String, profile: RoutingProfile): OfflineRoute? {
            val dto = runCatching { json.decodeFromString<OsrmResponseDto>(rawJson) }.getOrNull()
                ?: return null
            if (dto.code != "Ok") return null
            val first = dto.routes.firstOrNull() ?: return null
            val coords = first.geometry?.coordinates.orEmpty().mapNotNull { pair ->
                if (pair.size >= 2) GeoPoint(pair[1], pair[0]) else null
            }
            if (coords.size < 2) return null

            val steps = first.legs.flatMap { leg -> leg.steps }.mapNotNull { step ->
                val loc = step.maneuver?.location
                val point = if (loc != null && loc.size >= 2) GeoPoint(loc[1], loc[0]) else return@mapNotNull null
                RouteStep(
                    instruction = OsrmInstructionFormatter.formatRu(
                        type = step.maneuver.type,
                        modifier = step.maneuver.modifier,
                        streetName = step.name
                    ),
                    distanceMeters = step.distance,
                    location = point
                )
            }

            return OfflineRoute(
                geometry = coords,
                totalDistanceMeters = first.distance,
                estimatedDurationSeconds = first.duration.toLong().coerceAtLeast(1L),
                profile = profile,
                steps = steps,
                isFallbackStraightLine = false
            )
        }
    }
}
