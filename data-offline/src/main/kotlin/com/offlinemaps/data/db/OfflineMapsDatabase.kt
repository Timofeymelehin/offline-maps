package com.offlinemaps.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrackEntity::class,
        TrackPointEntity::class,
        WaypointEntity::class,
        OfflineRegionEntity::class,
        LastLocationEntity::class,
        CachedRouteEntity::class,
        CachedPlaceEntity::class,
        SearchHistoryEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class OfflineMapsDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun waypointDao(): WaypointDao
    abstract fun offlineRegionDao(): OfflineRegionDao
    abstract fun lastLocationDao(): LastLocationDao
    abstract fun cachedRouteDao(): CachedRouteDao
    abstract fun cachedPlaceDao(): CachedPlaceDao
    abstract fun searchHistoryDao(): SearchHistoryDao

    companion object {
        const val DB_NAME = "offline_maps.db"
    }
}
