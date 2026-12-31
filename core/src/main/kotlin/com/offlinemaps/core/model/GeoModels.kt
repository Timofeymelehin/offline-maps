package com.offlinemaps.core.model

import kotlinx.serialization.Serializable

/**
 * Geographic coordinate in WGS84 degrees.
 */
@Serializable
data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double? = null
)

/**
 * Normalized location fix produced by an autonomous GNSS provider.
 */
@Serializable
data class LocationFix(
    val point: GeoPoint,
    val accuracyMeters: Float,
    val bearingDegrees: Float? = null,
    val speedMps: Float? = null,
    val timestampMs: Long,
    val provider: String = "gnss",
    val satellitesUsed: Int = 0,
    val isStale: Boolean = false,
    val isFiltered: Boolean = false
)

/**
 * Visible/used satellite counts broken down by GNSS constellation (works 100% offline).
 */
@Serializable
data class ConstellationCounts(
    val gps: Int = 0,
    val glonass: Int = 0,
    val galileo: Int = 0,
    val beidou: Int = 0,
    val other: Int = 0
) {
    val total: Int
        get() = gps + glonass + galileo + beidou + other

    fun formatShortRu(): String = buildList {
        if (gps > 0) add("GPS $gps")
        if (glonass > 0) add("ГЛОНАСС $glonass")
        if (galileo > 0) add("Gal $galileo")
        if (beidou > 0) add("BDS $beidou")
        if (other > 0) add("Др. $other")
    }.joinToString(" • ")
}

/**
 * GNSS hardware state machine used to surface cold-start and signal-loss states.
 */
@Serializable
sealed interface GnssStatusInfo {
    @Serializable
    data object Disabled : GnssStatusInfo

    @Serializable
    data class ColdStart(
        val elapsedMs: Long,
        val satellitesVisible: Int = 0,
        val constellations: ConstellationCounts = ConstellationCounts()
    ) : GnssStatusInfo

    @Serializable
    data class Acquiring(
        val satellitesVisible: Int,
        val satellitesUsed: Int,
        val constellations: ConstellationCounts = ConstellationCounts()
    ) : GnssStatusInfo

    @Serializable
    data class Locked(
        val satellitesVisible: Int,
        val satellitesUsed: Int,
        val accuracyMeters: Float,
        val constellations: ConstellationCounts = ConstellationCounts()
    ) : GnssStatusInfo

    @Serializable
    data class SignalLost(
        val lastFixTimestampMs: Long?,
        val satellitesVisible: Int = 0,
        val constellations: ConstellationCounts = ConstellationCounts()
    ) : GnssStatusInfo

    fun constellationsOrEmpty(): ConstellationCounts = when (this) {
        is Disabled -> ConstellationCounts()
        is ColdStart -> constellations
        is Acquiring -> constellations
        is Locked -> constellations
        is SignalLost -> constellations
    }
}

/**
 * Battery-aware polling profiles. No profile relies on cellular or Wi-Fi triangulation.
 */
enum class PowerProfile(
    val minTimeMs: Long,
    val minDistanceMeters: Float,
    val maxAcceptableAccuracyMeters: Float
) {
    /** Active navigation / downhill / technical terrain. */
    HIGH_ACCURACY(minTimeMs = 1_000L, minDistanceMeters = 2f, maxAcceptableAccuracyMeters = 25f),

    /** Standard hiking / cycling track recording. */
    BALANCED(minTimeMs = 5_000L, minDistanceMeters = 10f, maxAcceptableAccuracyMeters = 40f),

    /** Automatic fallback when system Battery Saver is active or battery < 20%. */
    POWER_SAVER(minTimeMs = 15_000L, minDistanceMeters = 25f, maxAcceptableAccuracyMeters = 60f),

    /** Camp / stationary detection to preserve GNSS radio power. */
    STATIONARY(minTimeMs = 60_000L, minDistanceMeters = 50f, maxAcceptableAccuracyMeters = 80f)
}

@Serializable
data class TrackPoint(
    val id: Long = 0L,
    val trackId: Long = 0L,
    val point: GeoPoint,
    val accuracyMeters: Float,
    val speedMps: Float? = null,
    val bearingDegrees: Float? = null,
    val timestampMs: Long
)

@Serializable
data class Waypoint(
    val id: Long = 0L,
    val name: String,
    val description: String? = null,
    val category: String = "poi",
    val point: GeoPoint,
    val trackId: Long? = null,
    val createdAtMs: Long
)

@Serializable
data class Track(
    val id: Long = 0L,
    val name: String,
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val distanceMeters: Double = 0.0,
    val elevationGainMeters: Double = 0.0,
    val pointCount: Int = 0,
    val isActive: Boolean = false,
    val points: List<TrackPoint> = emptyList(),
    val waypoints: List<Waypoint> = emptyList()
)

@Serializable
data class BoundingBox(
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double
) {
    fun contains(point: GeoPoint): Boolean =
        point.latitude in minLat..maxLat && point.longitude in minLon..maxLon
}

enum class RegionStatus {
    AVAILABLE,
    DOWNLOADING,
    INSTALLED,
    CORRUPTED,
    UPDATE_AVAILABLE
}

enum class TileFormat(val extension: String) {
    MBTILES("mbtiles"),
    PMTILES("pmtiles"),
    MAPLIBRE_OFFLINE("maplibre")
}

@Serializable
data class OfflineRegion(
    val id: String,
    val name: String,
    val bounds: BoundingBox,
    val sizeBytes: Long,
    val downloadedBytes: Long = 0L,
    val minZoom: Int = 0,
    val maxZoom: Int = 14,
    val format: TileFormat = TileFormat.MBTILES,
    val status: RegionStatus = RegionStatus.AVAILABLE,
    val hasRoutingGraph: Boolean = false,
    val sha256Checksum: String? = null,
    val localPath: String? = null,
    val routingGraphPath: String? = null,
    val downloadUrl: String? = null,
    val styleUrl: String? = null,
    val updatedAtMs: Long = 0L
)

enum class RoutingProfile {
    FOOT,
    BIKE,
    CAR
}

@Serializable
data class RouteStep(
    val instruction: String,
    val distanceMeters: Double,
    val location: GeoPoint
)

@Serializable
data class OfflineRoute(
    val geometry: List<GeoPoint>,
    val totalDistanceMeters: Double,
    val estimatedDurationSeconds: Long,
    val profile: RoutingProfile,
    val steps: List<RouteStep> = emptyList(),
    val isFallbackStraightLine: Boolean = false
)

enum class SavedPlaceSlot {
    HOME,
    WORK,
    PARKING
}

@Serializable
data class CachedPlace(
    val id: String,
    val name: String,
    val categoryKey: String,
    val categoryLabelRu: String,
    val point: GeoPoint,
    val subtitle: String? = null,
    val slot: SavedPlaceSlot? = null,
    val updatedAtMs: Long = 0L
)

@Serializable
data class SearchHistoryEntry(
    val query: String,
    val timestampMs: Long
)

@Serializable
data class SavedRoute(
    val id: Long = 0L,
    val destinationName: String,
    val origin: GeoPoint,
    val destination: GeoPoint,
    val profile: RoutingProfile,
    val route: OfflineRoute,
    val isActive: Boolean = false,
    val createdAtMs: Long = 0L
)
