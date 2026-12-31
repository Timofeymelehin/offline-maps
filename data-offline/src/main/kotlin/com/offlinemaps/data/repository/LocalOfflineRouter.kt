package com.offlinemaps.data.repository

import com.offlinemaps.core.contract.OfflineRouter
import com.offlinemaps.core.contract.RouteCacheRepository
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.RouteStep
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.routing.OfflineRoadGraphData
import com.offlinemaps.core.routing.OfflineRoadGraphRouter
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
 * 1) Checks offline Room route cache (for direct origin -> destination).
 * 2) When online, computes up to 3 alternative road routes (with optional via-points) via keyless OSRM.
 * 3) When offline, computes real road turn-by-turn routes via local A* [OfflineRoadGraphRouter] over harvested OSM roads.
 * 4) Falls back cleanly to a great-circle direct leg (`isFallbackStraightLine = true`) if no road graph covers the area.
 */
@Singleton
class LocalOfflineRouter private constructor(
    private val regionDao: OfflineRegionDao,
    private val routeCache: RouteCacheRepository?,
    private val roadGraphStore: LocalRoadGraphStore?,
    private val inlineGraphForTests: OfflineRoadGraphData?,
    private val allowOnlineOsrm: Boolean
) : OfflineRouter {

    @Inject
    constructor(
        regionDao: OfflineRegionDao,
        routeCache: RouteCacheRepository,
        roadGraphStore: LocalRoadGraphStore
    ) : this(regionDao, routeCache, roadGraphStore, inlineGraphForTests = null, allowOnlineOsrm = true)

    internal constructor(
        regionDao: OfflineRegionDao,
        offlineOnly: Boolean,
        routeCache: RouteCacheRepository? = null,
        inlineGraph: OfflineRoadGraphData? = null
    ) : this(regionDao, routeCache, roadGraphStore = null, inlineGraphForTests = inlineGraph, allowOnlineOsrm = !offlineOnly)

    override suspend fun calculateRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        profile: RoutingProfile
    ): Result<OfflineRoute> = calculateRouteAlternatives(origin, destination, emptyList(), profile)
        .map { it.first() }

    override suspend fun calculateRouteAlternatives(
        origin: GeoPoint,
        destination: GeoPoint,
        viaPoints: List<GeoPoint>,
        profile: RoutingProfile
    ): Result<List<OfflineRoute>> = withContext(Dispatchers.IO) {
        runCatching {
            // 1. Offline Room route cache (only for direct routes without extra via-points).
            if (viaPoints.isEmpty()) {
                val cached = routeCache?.findCachedRoute(origin, destination, profile)
                if (cached != null) return@runCatching listOf(cached.route)
            }

            // 2. Online keyless OSRM with alternatives & via-points.
            if (allowOnlineOsrm) {
                val onlineAlternatives = queryOsrmAlternatives(origin, destination, viaPoints, profile)
                if (onlineAlternatives.isNotEmpty()) {
                    if (viaPoints.isEmpty()) {
                        routeCache?.saveRoute(
                            destinationName = "Маршрут",
                            origin = origin,
                            destination = destination,
                            route = onlineAlternatives.first(),
                            markActive = false
                        )
                    }
                    return@runCatching onlineAlternatives
                }
            }

            // 3. Offline A* routing on locally harvested OSM road graph (100% offline!).
            val graph = inlineGraphForTests ?: roadGraphStore?.getGraph()
            if (graph != null && graph.edges.isNotEmpty()) {
                OfflineRoadGraphRouter.route(graph, origin, destination, viaPoints, profile)
                    ?.let { offlineRoadRoute ->
                        return@runCatching listOf(offlineRoadRoute)
                    }
            }

            // 4. Last-resort direct-bearing offline fallback (respecting via-points).
            listOf(buildFallbackRoute(origin, destination, viaPoints, profile))
        }
    }

    override suspend fun isRoutingGraphAvailable(regionId: String): Boolean = withContext(Dispatchers.IO) {
        val region = regionDao.getRegionById(regionId)
        val hasFileGraph = region != null && region.hasRoutingGraph && region.routingGraphPath?.let { File(it).exists() } == true
        val hasLocalOsmGraph = (inlineGraphForTests?.edges?.isNotEmpty() == true) ||
            ((roadGraphStore?.getStats()?.second ?: 0) > 0)
        hasFileGraph || hasLocalOsmGraph
    }

    private fun queryOsrmAlternatives(
        origin: GeoPoint,
        destination: GeoPoint,
        viaPoints: List<GeoPoint>,
        profile: RoutingProfile
    ): List<OfflineRoute> {
        val mode = when (profile) {
            RoutingProfile.CAR -> "driving"
            RoutingProfile.BIKE -> "cycling"
            RoutingProfile.FOOT -> "foot"
        }
        val coordsParam = buildList {
            add(origin)
            addAll(viaPoints)
            add(destination)
        }.joinToString(";") { "${it.longitude},${it.latitude}" }

        val url = "https://router.project-osrm.org/route/v1/$mode/$coordsParam" +
            "?overview=full&geometries=geojson&steps=true&alternatives=true"

        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "OfflineMaps-Android/1.0")
            }
            if (connection.responseCode !in 200..299) return emptyList()
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            parseOsrmAlternatives(body, profile)
        } catch (_: Throwable) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    private fun buildFallbackRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        viaPoints: List<GeoPoint>,
        profile: RoutingProfile
    ): OfflineRoute {
        val geom = buildList {
            add(origin)
            addAll(viaPoints)
            add(destination)
        }
        var totalDist = 0.0
        for (i in 1 until geom.size) {
            totalDist += GeoMath.distanceMeters(geom[i - 1], geom[i])
        }
        val bearing = GeoMath.bearingDegrees(origin, destination)
        val speedMps = when (profile) {
            RoutingProfile.FOOT -> 1.25
            RoutingProfile.BIKE -> 4.5
            RoutingProfile.CAR -> 13.9
        }
        return OfflineRoute(
            geometry = geom,
            totalDistanceMeters = totalDist,
            estimatedDurationSeconds = (totalDist / speedMps).toLong().coerceAtLeast(1L),
            profile = profile,
            steps = listOf(
                RouteStep(
                    instruction = "Прямой курс ${bearing.roundToInt()}° (офлайн без графа дорог)",
                    distanceMeters = totalDist,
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

        fun parseOsrmResponse(rawJson: String, profile: RoutingProfile): OfflineRoute? =
            parseOsrmAlternatives(rawJson, profile).firstOrNull()

        fun parseOsrmAlternatives(rawJson: String, profile: RoutingProfile): List<OfflineRoute> {
            val dto = runCatching { json.decodeFromString<OsrmResponseDto>(rawJson) }.getOrNull()
                ?: return emptyList()
            if (dto.code != "Ok") return emptyList()

            return dto.routes.take(3).mapNotNull { routeDto ->
                val coords = routeDto.geometry?.coordinates.orEmpty().mapNotNull { pair ->
                    if (pair.size >= 2) GeoPoint(pair[1], pair[0]) else null
                }
                if (coords.size < 2) return@mapNotNull null

                val steps = routeDto.legs.flatMap { leg -> leg.steps }.mapNotNull { step ->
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

                OfflineRoute(
                    geometry = coords,
                    totalDistanceMeters = routeDto.distance,
                    estimatedDurationSeconds = routeDto.duration.toLong().coerceAtLeast(1L),
                    profile = profile,
                    steps = steps,
                    isFallbackStraightLine = false
                )
            }
        }
    }
}
