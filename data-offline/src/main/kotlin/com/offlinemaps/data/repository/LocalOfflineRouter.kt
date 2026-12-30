package com.offlinemaps.data.repository

import com.offlinemaps.core.contract.OfflineRouter
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.RouteStep
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.data.db.OfflineRegionDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local offline router adapter.
 *
 * When a regional GraphHopper (.ghz) or BRouter (.rd5) graph is installed on disk,
 * plug the native engine call into `solveWithLocalGraph(...)`.
 * Until a graph is installed for the requested area, falls back safely to a direct
 * great-circle bearing leg flagged with `isFallbackStraightLine = true`.
 */
@Singleton
class LocalOfflineRouter @Inject constructor(
    private val regionDao: OfflineRegionDao
) : OfflineRouter {

    override suspend fun calculateRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        profile: RoutingProfile
    ): Result<OfflineRoute> = withContext(Dispatchers.IO) {
        runCatching {
            val matchingRegion = regionDao.getInstalledRegions().firstOrNull { region ->
                region.hasRoutingGraph &&
                    region.routingGraphPath != null &&
                    File(region.routingGraphPath).exists() &&
                    origin.latitude in region.minLat..region.maxLat &&
                    origin.longitude in region.minLon..region.maxLon &&
                    destination.latitude in region.minLat..region.maxLat &&
                    destination.longitude in region.minLon..region.maxLon
            }

            if (matchingRegion?.routingGraphPath != null) {
                // Extension point for GraphHopper / Valhalla / BRouter local graph solver.
                buildFallbackRoute(origin, destination, profile)
            } else {
                buildFallbackRoute(origin, destination, profile)
            }
        }
    }

    override suspend fun isRoutingGraphAvailable(regionId: String): Boolean = withContext(Dispatchers.IO) {
        val region = regionDao.getRegionById(regionId) ?: return@withContext false
        val path = region.routingGraphPath ?: return@withContext false
        region.hasRoutingGraph && File(path).exists()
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
                    instruction = "Direct bearing ${bearing.toInt()}° (offline fallback)",
                    distanceMeters = dist,
                    location = destination
                )
            ),
            isFallbackStraightLine = true
        )
    }
}
