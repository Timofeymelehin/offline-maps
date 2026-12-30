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
