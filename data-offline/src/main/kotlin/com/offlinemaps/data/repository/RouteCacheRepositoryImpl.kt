package com.offlinemaps.data.repository

import com.offlinemaps.core.contract.RouteCacheRepository
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.model.SavedRoute
import com.offlinemaps.data.db.CachedRouteDao
import com.offlinemaps.data.db.CachedRouteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RouteCacheRepositoryImpl @Inject constructor(
    private val dao: CachedRouteDao
) : RouteCacheRepository {

    private val json = Json { ignoreUnknownKeys = true }

    override fun observeActiveRoute(): Flow<SavedRoute?> =
        dao.observeActive().map { it?.toDomainOrNull() }

    override fun observeCachedRoutes(): Flow<List<SavedRoute>> =
        dao.observeAll().map { list -> list.mapNotNull { it.toDomainOrNull() } }

    override suspend fun saveRoute(
        destinationName: String,
        origin: GeoPoint,
        destination: GeoPoint,
        route: OfflineRoute,
        markActive: Boolean
    ): Long = withContext(Dispatchers.IO) {
        if (markActive) dao.clearAllActive()
        dao.insert(
            CachedRouteEntity(
                destinationName = destinationName,
                originLat = origin.latitude,
                originLon = origin.longitude,
                destLat = destination.latitude,
                destLon = destination.longitude,
                profile = route.profile.name,
                routeJson = json.encodeToString(route),
                isActive = markActive,
                createdAtMs = System.currentTimeMillis()
            )
        )
    }

    override suspend fun findCachedRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        profile: RoutingProfile,
        maxEndpointDeltaMeters: Double
    ): SavedRoute? = withContext(Dispatchers.IO) {
        dao.getByProfile(profile.name)
            .mapNotNull { it.toDomainOrNull() }
            .firstOrNull { saved ->
                !saved.route.isFallbackStraightLine &&
                    GeoMath.distanceMeters(saved.origin, origin) <= maxEndpointDeltaMeters &&
                    GeoMath.distanceMeters(saved.destination, destination) <= maxEndpointDeltaMeters
            }
    }

    override suspend fun clearActiveRoute() = withContext(Dispatchers.IO) {
        dao.clearAllActive()
    }

    override suspend fun deleteRoute(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteById(id)
    }

    private fun CachedRouteEntity.toDomainOrNull(): SavedRoute? {
        val decoded = runCatching { json.decodeFromString<OfflineRoute>(routeJson) }.getOrNull()
            ?: return null
        val p = runCatching { RoutingProfile.valueOf(profile) }.getOrDefault(RoutingProfile.CAR)
        return SavedRoute(
            id = id,
            destinationName = destinationName,
            origin = GeoPoint(originLat, originLon),
            destination = GeoPoint(destLat, destLon),
            profile = p,
            route = decoded,
            isActive = isActive,
            createdAtMs = createdAtMs
        )
    }
}
