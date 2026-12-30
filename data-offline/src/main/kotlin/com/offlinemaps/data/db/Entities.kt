package com.offlinemaps.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "tracks")
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val distanceMeters: Double = 0.0,
    val elevationGainMeters: Double = 0.0,
    val pointCount: Int = 0,
    val isActive: Boolean = false
)

@Entity(
    tableName = "track_points",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("trackId"), Index("timestampMs")]
)
data class TrackPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val trackId: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Float,
    val speedMps: Float?,
    val bearingDegrees: Float?,
    val timestampMs: Long
)

@Entity(
    tableName = "waypoints",
    indices = [Index("trackId"), Index("category")]
)
data class WaypointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String?,
    val category: String,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val trackId: Long?,
    val createdAtMs: Long
)

@Entity(tableName = "offline_regions")
data class OfflineRegionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
    val sizeBytes: Long,
    val downloadedBytes: Long,
    val minZoom: Int,
    val maxZoom: Int,
    val format: String,
    val status: String,
    val hasRoutingGraph: Boolean,
    val sha256Checksum: String?,
    val localPath: String?,
    val routingGraphPath: String?,
    val downloadUrl: String? = null,
    val styleUrl: String? = null,
    val updatedAtMs: Long
)

/**
 * Single-row cache (id = 1) holding the last valid GNSS fix for cold-start display.
 */
@Entity(tableName = "last_location")
data class LastLocationEntity(
    @PrimaryKey val id: Int = SINGLETON_ID,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Float,
    val bearingDegrees: Float?,
    val speedMps: Float?,
    val timestampMs: Long,
    val provider: String,
    val satellitesUsed: Int
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}

@Entity(
    tableName = "cached_routes",
    indices = [Index("isActive"), Index("profile")]
)
data class CachedRouteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val destinationName: String,
    val originLat: Double,
    val originLon: Double,
    val destLat: Double,
    val destLon: Double,
    val profile: String,
    val routeJson: String,
    val isActive: Boolean = false,
    val createdAtMs: Long
)

@Entity(
    tableName = "cached_places",
    indices = [Index("nameLower"), Index("slot")]
)
data class CachedPlaceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val nameLower: String,
    val categoryKey: String,
    val categoryLabelRu: String,
    val latitude: Double,
    val longitude: Double,
    val subtitle: String?,
    val slot: String?,
    val updatedAtMs: Long
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestampMs: Long
)
