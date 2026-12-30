package com.offlinemaps.phone.map

import android.content.Context
import com.offlinemaps.core.catalog.RussianRegionsCatalog
import com.offlinemaps.core.contract.InstallProgress
import com.offlinemaps.core.contract.OfflineMapRepository
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.RegionStatus
import com.offlinemaps.core.model.TileFormat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion as MapLibreOfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads vector tiles for an arbitrary bounding box (visible area or RF catalog region)
 * directly via MapLibre OfflineManager using free OpenFreeMap Liberty tiles.
 */
@Singleton
class MapLibreAreaDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mapRepository: OfflineMapRepository
) {
    private val offlineManager: OfflineManager by lazy {
        OfflineManager.getInstance(context).apply {
            setOfflineMapboxTileCountLimit(100_000L)
        }
    }

    private val activeRegions = ConcurrentHashMap<String, MapLibreOfflineRegion>()

    fun downloadArea(
        regionName: String,
        bounds: BoundingBox,
        minZoom: Double = 6.0,
        maxZoom: Double = 12.0,
        pixelRatio: Float = context.resources.displayMetrics.density,
        styleUrl: String = DEFAULT_STYLE_URL,
        existingRegionId: String? = null
    ): Flow<InstallProgress> = callbackFlow {
        val cleanName = regionName.trim().ifBlank { "Область ${System.currentTimeMillis() / 1000}" }
        val regionId = existingRegionId
            ?: ("ml_" + cleanName.lowercase().replace(Regex("[^a-z0-9_-]"), "_")
                .trim('_')
                .ifBlank { (System.currentTimeMillis() / 1000).toString() })

        trySend(InstallProgress(regionId, 0L, 1L, InstallProgress.Phase.PREPARING))

        val latLngBounds = LatLngBounds.Builder()
            .include(LatLng(bounds.maxLat, bounds.maxLon))
            .include(LatLng(bounds.minLat, bounds.minLon))
            .build()

        val definition = OfflineTilePyramidRegionDefinition(
            styleUrl,
            latLngBounds,
            minZoom,
            maxZoom,
            pixelRatio
        )
        val metadata = cleanName.encodeToByteArray()

        offlineManager.createOfflineRegion(
            definition,
            metadata,
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(region: MapLibreOfflineRegion) {
                    activeRegions[regionId] = region
                    region.setObserver(object : MapLibreOfflineRegion.OfflineRegionObserver {
                        override fun onStatusChanged(status: OfflineRegionStatus) {
                            val required = status.requiredResourceCount.coerceAtLeast(1L)
                            val completed = status.completedResourceCount
                            if (status.isComplete) {
                                region.setDownloadState(MapLibreOfflineRegion.STATE_INACTIVE)
                                activeRegions.remove(regionId)
                                launch {
                                    mapRepository.registerOfflineRegion(
                                        OfflineRegion(
                                            id = regionId,
                                            name = cleanName,
                                            bounds = bounds,
                                            sizeBytes = status.completedResourceSize,
                                            downloadedBytes = status.completedResourceSize,
                                            minZoom = minZoom.toInt(),
                                            maxZoom = maxZoom.toInt(),
                                            format = TileFormat.MAPLIBRE_OFFLINE,
                                            status = RegionStatus.INSTALLED,
                                            styleUrl = styleUrl,
                                            updatedAtMs = System.currentTimeMillis()
                                        )
                                    )
                                    trySend(
                                        InstallProgress(
                                            regionId = regionId,
                                            bytesProcessed = status.completedResourceSize,
                                            totalBytes = status.completedResourceSize,
                                            phase = InstallProgress.Phase.COMPLETED
                                        )
                                    )
                                    close()
                                }
                            } else {
                                trySend(
                                    InstallProgress(
                                        regionId = regionId,
                                        bytesProcessed = completed,
                                        totalBytes = required,
                                        phase = InstallProgress.Phase.COPYING
                                    )
                                )
                            }
                        }

                        override fun onError(error: OfflineRegionError) {
                            activeRegions.remove(regionId)
                            trySend(
                                InstallProgress(
                                    regionId = regionId,
                                    bytesProcessed = 0L,
                                    totalBytes = 0L,
                                    phase = InstallProgress.Phase.FAILED,
                                    errorMessage = error.message
                                )
                            )
                            close()
                        }

                        override fun mapboxTileCountLimitExceeded(limit: Long) {
                            activeRegions.remove(regionId)
                            trySend(
                                InstallProgress(
                                    regionId = regionId,
                                    bytesProcessed = 0L,
                                    totalBytes = 0L,
                                    phase = InstallProgress.Phase.FAILED,
                                    errorMessage = "Превышен лимит тайлов ($limit) — уменьшите масштаб или область"
                                )
                            )
                            close()
                        }
                    })
                    region.setDownloadState(MapLibreOfflineRegion.STATE_ACTIVE)
                }

                override fun onError(error: String) {
                    activeRegions.remove(regionId)
                    trySend(
                        InstallProgress(
                            regionId = regionId,
                            bytesProcessed = 0L,
                            totalBytes = 0L,
                            phase = InstallProgress.Phase.FAILED,
                            errorMessage = error
                        )
                    )
                    close()
                }
            }
        )

        awaitClose {
            activeRegions.remove(regionId)?.setDownloadState(MapLibreOfflineRegion.STATE_INACTIVE)
        }
    }

    fun cancelAreaDownload(regionId: String) {
        activeRegions.remove(regionId)?.let { region ->
            region.setDownloadState(MapLibreOfflineRegion.STATE_INACTIVE)
            region.delete(object : MapLibreOfflineRegion.OfflineRegionDeleteCallback {
                override fun onDelete() = Unit
                override fun onError(error: String) = Unit
            })
        }
    }

    fun deleteMapLibreRegion(regionName: String) {
        offlineManager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<MapLibreOfflineRegion>?) {
                val matches = offlineRegions?.filter { region ->
                    runCatching { region.metadata.decodeToString() }.getOrNull() == regionName
                }.orEmpty()
                matches.forEach { match ->
                    match.delete(object : MapLibreOfflineRegion.OfflineRegionDeleteCallback {
                        override fun onDelete() = Unit
                        override fun onError(error: String) = Unit
                    })
                }
            }

            override fun onError(error: String) = Unit
        })
    }

    companion object {
        const val DEFAULT_STYLE_URL = RussianRegionsCatalog.DEFAULT_OPEN_STYLE_URL
    }
}
