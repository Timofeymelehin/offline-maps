package com.offlinemaps.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        TrackEntity::class,
        TrackPointEntity::class,
        WaypointEntity::class,
        OfflineRegionEntity::class,
        LastLocationEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class OfflineMapsDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun waypointDao(): WaypointDao
    abstract fun offlineRegionDao(): OfflineRegionDao
    abstract fun lastLocationDao(): LastLocationDao

    companion object {
        const val DB_NAME = "offline_maps.db"
    }
}
