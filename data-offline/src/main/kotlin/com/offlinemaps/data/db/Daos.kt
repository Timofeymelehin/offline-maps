package com.offlinemaps.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Insert
    suspend fun insertTrack(track: TrackEntity): Long

    @Update
    suspend fun updateTrack(track: TrackEntity)

    @Query("SELECT * FROM tracks ORDER BY startedAtMs DESC")
    fun observeTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :trackId LIMIT 1")
    suspend fun getTrackById(trackId: Long): TrackEntity?

    @Query("SELECT * FROM tracks WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveTrack(): TrackEntity?

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteTrack(trackId: Long)

    @Insert
    suspend fun insertTrackPoint(point: TrackPointEntity): Long

    @Insert
    suspend fun insertTrackPoints(points: List<TrackPointEntity>)

    @Query("SELECT * FROM track_points WHERE trackId = :trackId ORDER BY timestampMs ASC")
    suspend fun getPointsForTrack(trackId: Long): List<TrackPointEntity>

    @Query("SELECT * FROM track_points WHERE trackId = :trackId ORDER BY timestampMs ASC")
    fun observePointsForTrack(trackId: Long): Flow<List<TrackPointEntity>>
}

@Dao
interface WaypointDao {
    @Insert
    suspend fun insertWaypoint(waypoint: WaypointEntity): Long

    @Insert
    suspend fun insertWaypoints(waypoints: List<WaypointEntity>)

    @Query("SELECT * FROM waypoints ORDER BY createdAtMs DESC")
    fun observeWaypoints(): Flow<List<WaypointEntity>>

    @Query("SELECT * FROM waypoints WHERE trackId = :trackId ORDER BY createdAtMs ASC")
    suspend fun getWaypointsForTrack(trackId: Long): List<WaypointEntity>

    @Query("DELETE FROM waypoints WHERE id = :waypointId")
    suspend fun deleteWaypoint(waypointId: Long)

    @Query("UPDATE waypoints SET name = :name WHERE id = :waypointId")
    suspend fun renameWaypoint(waypointId: Long, name: String)
}

@Dao
interface OfflineRegionDao {
    @Query("SELECT * FROM offline_regions ORDER BY name ASC")
    fun observeRegions(): Flow<List<OfflineRegionEntity>>

    @Query("SELECT * FROM offline_regions WHERE id = :regionId LIMIT 1")
    suspend fun getRegionById(regionId: String): OfflineRegionEntity?

    @Query("SELECT * FROM offline_regions WHERE status = 'INSTALLED'")
    suspend fun getInstalledRegions(): List<OfflineRegionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegion(region: OfflineRegionEntity)

    @Query("UPDATE offline_regions SET status = :status, downloadedBytes = :downloadedBytes, updatedAtMs = :updatedAtMs WHERE id = :regionId")
    suspend fun updateProgress(regionId: String, status: String, downloadedBytes: Long, updatedAtMs: Long)

    @Query("DELETE FROM offline_regions WHERE id = :regionId")
    suspend fun deleteRegion(regionId: String)
}

@Dao
interface LastLocationDao {
    @Query("SELECT * FROM last_location WHERE id = 1 LIMIT 1")
    suspend fun getLastLocation(): LastLocationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLastLocation(location: LastLocationEntity)
}

@Dao
interface CachedRouteDao {
    @Insert
    suspend fun insert(entity: CachedRouteEntity): Long

    @Query("UPDATE cached_routes SET isActive = 0")
    suspend fun clearAllActive()

    @Query("SELECT * FROM cached_routes WHERE isActive = 1 ORDER BY createdAtMs DESC LIMIT 1")
    fun observeActive(): Flow<CachedRouteEntity?>

    @Query("SELECT * FROM cached_routes ORDER BY createdAtMs DESC LIMIT 30")
    fun observeAll(): Flow<List<CachedRouteEntity>>

    @Query("SELECT * FROM cached_routes WHERE profile = :profile ORDER BY createdAtMs DESC LIMIT 30")
    suspend fun getByProfile(profile: String): List<CachedRouteEntity>

    @Query("DELETE FROM cached_routes WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CachedPlaceDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(places: List<CachedPlaceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(place: CachedPlaceEntity)

    @Query(
        "SELECT * FROM cached_places WHERE nameLower LIKE '%' || :q || '%' " +
            "OR LOWER(categoryLabelRu) LIKE '%' || :q || '%' " +
            "OR LOWER(COALESCE(subtitle, '')) LIKE '%' || :q || '%' " +
            "ORDER BY CASE WHEN slot IS NOT NULL THEN 0 ELSE 1 END, updatedAtMs DESC LIMIT :limit"
    )
    suspend fun search(q: String, limit: Int): List<CachedPlaceEntity>

    @Query(
        "SELECT * FROM cached_places " +
            "WHERE latitude BETWEEN :minLat AND :maxLat AND longitude BETWEEN :minLon AND :maxLon " +
            "ORDER BY CASE WHEN slot IS NOT NULL THEN 0 ELSE 1 END, updatedAtMs DESC LIMIT :limit"
    )
    fun observeInBounds(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        limit: Int
    ): Flow<List<CachedPlaceEntity>>

    @Query(
        "SELECT * FROM cached_places " +
            "WHERE latitude BETWEEN :minLat AND :maxLat AND longitude BETWEEN :minLon AND :maxLon " +
            "ORDER BY CASE WHEN slot IS NOT NULL THEN 0 ELSE 1 END, updatedAtMs DESC LIMIT :limit"
    )
    suspend fun getInBounds(
        minLat: Double,
        maxLat: Double,
        minLon: Double,
        maxLon: Double,
        limit: Int
    ): List<CachedPlaceEntity>

    @Query("SELECT * FROM cached_places WHERE slot = :slot LIMIT 1")
    fun observeBySlot(slot: String): Flow<CachedPlaceEntity?>

    @Query("SELECT * FROM cached_places WHERE slot = :slot LIMIT 1")
    suspend fun getBySlot(slot: String): CachedPlaceEntity?

    @Query("DELETE FROM cached_places WHERE slot = :slot")
    suspend fun clearSlot(slot: String)

    @Query("DELETE FROM cached_places WHERE categoryKey = 'speed_camera' OR LOWER(name) LIKE '%камера скорости%'")
    suspend fun deleteSpeedCameras()
}

@Dao
interface SearchHistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: SearchHistoryEntity)

    @Query("SELECT * FROM search_history ORDER BY timestampMs DESC LIMIT 15")
    fun observeRecent(): Flow<List<SearchHistoryEntity>>
}
