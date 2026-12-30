package com.offlinemaps.data.di

import android.content.Context
import androidx.room.Room
import com.offlinemaps.core.contract.LocationProvider
import com.offlinemaps.core.contract.OfflineMapRepository
import com.offlinemaps.core.contract.OfflinePlaceIndexRepository
import com.offlinemaps.core.contract.OfflineRouter
import com.offlinemaps.core.contract.RouteCacheRepository
import com.offlinemaps.core.contract.TrackRecorder
import com.offlinemaps.core.contract.WearSyncTransport
import com.offlinemaps.core.update.GitAutoUpdater
import com.offlinemaps.data.db.CachedPlaceDao
import com.offlinemaps.data.db.CachedRouteDao
import com.offlinemaps.data.db.LastLocationDao
import com.offlinemaps.data.db.OfflineMapsDatabase
import com.offlinemaps.data.db.OfflineRegionDao
import com.offlinemaps.data.db.SearchHistoryDao
import com.offlinemaps.data.db.TrackDao
import com.offlinemaps.data.db.WaypointDao
import com.offlinemaps.data.location.AndroidGnssLocationProvider
import com.offlinemaps.data.repository.LocalOfflineRouter
import com.offlinemaps.data.repository.OfflineMapRepositoryImpl
import com.offlinemaps.data.repository.OfflinePlaceIndexRepositoryImpl
import com.offlinemaps.data.repository.RouteCacheRepositoryImpl
import com.offlinemaps.data.repository.TrackRecorderImpl
import com.offlinemaps.data.sync.WearDataLayerSyncTransport
import com.offlinemaps.data.update.GitHubReleaseUpdater
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object OfflineDatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): OfflineMapsDatabase =
        Room.databaseBuilder(
            context,
            OfflineMapsDatabase::class.java,
            OfflineMapsDatabase.DB_NAME
        )
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideTrackDao(db: OfflineMapsDatabase): TrackDao = db.trackDao()

    @Provides
    fun provideWaypointDao(db: OfflineMapsDatabase): WaypointDao = db.waypointDao()

    @Provides
    fun provideOfflineRegionDao(db: OfflineMapsDatabase): OfflineRegionDao = db.offlineRegionDao()

    @Provides
    fun provideLastLocationDao(db: OfflineMapsDatabase): LastLocationDao = db.lastLocationDao()

    @Provides
    fun provideCachedRouteDao(db: OfflineMapsDatabase): CachedRouteDao = db.cachedRouteDao()

    @Provides
    fun provideCachedPlaceDao(db: OfflineMapsDatabase): CachedPlaceDao = db.cachedPlaceDao()

    @Provides
    fun provideSearchHistoryDao(db: OfflineMapsDatabase): SearchHistoryDao = db.searchHistoryDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class OfflineContractsModule {

    @Binds
    @Singleton
    abstract fun bindLocationProvider(impl: AndroidGnssLocationProvider): LocationProvider

    @Binds
    @Singleton
    abstract fun bindOfflineMapRepository(impl: OfflineMapRepositoryImpl): OfflineMapRepository

    @Binds
    @Singleton
    abstract fun bindTrackRecorder(impl: TrackRecorderImpl): TrackRecorder

    @Binds
    @Singleton
    abstract fun bindOfflineRouter(impl: LocalOfflineRouter): OfflineRouter

    @Binds
    @Singleton
    abstract fun bindRouteCacheRepository(impl: RouteCacheRepositoryImpl): RouteCacheRepository

    @Binds
    @Singleton
    abstract fun bindOfflinePlaceIndexRepository(impl: OfflinePlaceIndexRepositoryImpl): OfflinePlaceIndexRepository

    @Binds
    @Singleton
    abstract fun bindWearSyncTransport(impl: WearDataLayerSyncTransport): WearSyncTransport

    @Binds
    @Singleton
    abstract fun bindGitAutoUpdater(impl: GitHubReleaseUpdater): GitAutoUpdater
}
