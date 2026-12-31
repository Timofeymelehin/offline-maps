package com.offlinemaps.core.contract

import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.CachedPlace
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.GnssStatusInfo
import com.offlinemaps.core.model.LocationFix
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.PowerProfile
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.model.SavedPlaceSlot
import com.offlinemaps.core.model.SavedRoute
import com.offlinemaps.core.model.SearchHistoryEntry
import com.offlinemaps.core.model.Track
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.sync.SyncConnectionState
import com.offlinemaps.core.sync.SyncPacket
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Autonomous GNSS provider contract.
 * Implementations MUST operate solely on GNSS hardware (GPS/GLONASS/Galileo/BeiDou)
 * and passive cached fixes without network triangulation.
 */
interface LocationProvider {
    val gnssStatus: StateFlow<GnssStatusInfo>
    val currentPowerProfile: StateFlow<PowerProfile>

    fun locationUpdates(profile: PowerProfile = currentPowerProfile.value): Flow<LocationFix>
    suspend fun getLastKnownLocation(): LocationFix?
    fun updatePowerProfile(profile: PowerProfile)
}

data class InstallProgress(
    val regionId: String,
    val bytesProcessed: Long,
    val totalBytes: Long,
    val phase: Phase,
    val errorMessage: String? = null
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesProcessed.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f

    enum class Phase {
        PREPARING,
        COPYING,
        VERIFYING,
        INDEXING,
        COMPLETED,
        FAILED
    }
}

/**
 * Manages offline regional map packages (MBTiles / PMTiles) and optional routing graphs
 * inside app-private internal storage.
 */
interface OfflineMapRepository {
    fun observeRegions(): Flow<List<OfflineRegion>>
    fun installRegion(regionId: String): Flow<InstallProgress>
    fun downloadRegionFromUrl(
        url: String,
        regionName: String,
        bounds: BoundingBox? = null
    ): Flow<InstallProgress>
    fun cancelDownload(regionId: String)
    suspend fun resetStaleDownloads(activeIds: Set<String>)
    suspend fun seedDefaultCatalogIfEmpty()
    suspend fun registerOfflineRegion(region: OfflineRegion): Result<Unit>
    suspend fun importLocalPackage(filePath: String, regionName: String? = null): Result<OfflineRegion>
    suspend fun deleteRegion(regionId: String): Result<Unit>
    suspend fun verifyIntegrity(regionId: String): Boolean
    suspend fun getTileSourcePath(regionId: String): String?
    suspend fun getTotalUsedBytes(): Long
}

sealed interface RecordingState {
    data object Idle : RecordingState
    data class Recording(
        val trackId: Long,
        val trackName: String,
        val distanceMeters: Double,
        val elevationGainMeters: Double,
        val elapsedSeconds: Long,
        val pointCount: Int,
        val isPaused: Boolean
    ) : RecordingState
}

/**
 * Controls background track recording, waypoint persistence, and GPX import/export.
 */
interface TrackRecorder {
    val recordingState: StateFlow<RecordingState>

    suspend fun startRecording(name: String): Result<Long>
    suspend fun pauseRecording()
    suspend fun resumeRecording()
    suspend fun stopRecording(): Result<Track>
    suspend fun addWaypoint(
        name: String,
        description: String? = null,
        point: GeoPoint,
        category: String = "poi"
    ): Result<Waypoint>
    fun observeTracks(): Flow<List<Track>>
    fun observeWaypoints(): Flow<List<Waypoint>>
    fun observeActiveTrackPoints(): Flow<List<GeoPoint>>
    suspend fun exportTrackToGpx(trackId: Long): Result<String>
    suspend fun importTrackFromGpx(gpxXml: String): Result<Track>
    suspend fun ingestLocationFix(fix: LocationFix)
    suspend fun deleteWaypoint(waypointId: Long) = Unit
    suspend fun renameWaypoint(waypointId: Long, newName: String) = Unit
    suspend fun deleteTrack(trackId: Long) = Unit
}

/**
 * Offline routing engine contract (GraphHopper / Valhalla / BRouter / local A* OSM graph adapters).
 */
interface OfflineRouter {
    suspend fun calculateRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        profile: RoutingProfile = RoutingProfile.FOOT
    ): Result<OfflineRoute>

    suspend fun calculateRouteAlternatives(
        origin: GeoPoint,
        destination: GeoPoint,
        viaPoints: List<GeoPoint> = emptyList(),
        profile: RoutingProfile = RoutingProfile.FOOT
    ): Result<List<OfflineRoute>> = calculateRoute(origin, destination, profile).map { listOf(it) }

    suspend fun isRoutingGraphAvailable(regionId: String): Boolean
}

/**
 * Persists built routes in local SQLite/Room so routes built online work 100% offline later.
 */
interface RouteCacheRepository {
    fun observeActiveRoute(): Flow<SavedRoute?>
    fun observeCachedRoutes(): Flow<List<SavedRoute>>
    suspend fun saveRoute(
        destinationName: String,
        origin: GeoPoint,
        destination: GeoPoint,
        route: OfflineRoute,
        markActive: Boolean = true
    ): Long
    suspend fun findCachedRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        profile: RoutingProfile,
        maxEndpointDeltaMeters: Double = 250.0
    ): SavedRoute?
    suspend fun clearActiveRoute()
    suspend fun deleteRoute(id: Long)
}

/**
 * Local offline index for POIs, search history, and quick-access Home/Work/Parking slots.
 */
interface OfflinePlaceIndexRepository {
    suspend fun indexPlaces(places: List<CachedPlace>)
    suspend fun searchOffline(query: String, limit: Int = 30): List<CachedPlace>
    fun observePlacesInBounds(bounds: BoundingBox, limit: Int = 250): Flow<List<CachedPlace>>
    suspend fun getPlacesInBounds(bounds: BoundingBox, limit: Int = 250): List<CachedPlace>
    fun observeSearchHistory(): Flow<List<SearchHistoryEntry>>
    suspend fun recordSearchQuery(query: String)
    suspend fun saveSlot(slot: SavedPlaceSlot, name: String, point: GeoPoint, subtitle: String? = null)
    fun observeSlot(slot: SavedPlaceSlot): Flow<CachedPlace?>
    suspend fun getSlot(slot: SavedPlaceSlot): CachedPlace?
    suspend fun clearSlot(slot: SavedPlaceSlot)
    suspend fun purgeSpeedCameras() = Unit
}

/**
 * Local Bluetooth transport contract between phone and Wear OS watch (no internet).
 */
interface WearSyncTransport {
    val connectionState: StateFlow<SyncConnectionState>
    val incomingPackets: Flow<SyncPacket>

    suspend fun sendPacket(packet: SyncPacket): Result<Unit>
    suspend fun sendCompressedTrack(track: Track): Result<Unit>
    suspend fun sendNearbyPois(waypoints: List<Waypoint>, center: GeoPoint, radiusMeters: Double): Result<Unit>
    suspend fun refreshConnectionState()
}
