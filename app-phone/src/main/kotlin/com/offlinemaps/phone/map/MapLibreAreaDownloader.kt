package com.offlinemaps.phone.map

import android.content.Context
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
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads vector tiles for an arbitrary visible bounding box directly via MapLibre OfflineManager.
 * Uses OpenFreeMap Liberty style (free, open-source, no API key required). Cached tiles render
 * completely offline in airplane mode.
 */
@Singleton
class MapLibreAreaDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mapRepository: OfflineMapRepository
) {
    private val offlineManager: OfflineManager
        get() = OfflineManager.getInstance(context)

    fun downloadArea(
        regionName: String,
        bounds: BoundingBox,
        minZoom: Double = 8.0,
        maxZoom: Double = 14.0,
        pixelRatio: Float = context.resources.displayMetrics.density,
        styleUrl: String = DEFAULT_STYLE_URL
    ): Flow<InstallProgress> = callbackFlow {
        val cleanName = regionName.trim().ifBlank { "Область ${System.currentTimeMillis() / 1000}" }
        val regionId = "ml_" + cleanName.lowercase().replace(Regex("[^a-z0-9_-]"), "_")
            .trim('_')
            .ifBlank { (System.currentTimeMillis() / 1000).toString() }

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
                    region.setObserver(object : MapLibreOfflineRegion.OfflineRegionObserver {
                        override fun onStatusChanged(status: OfflineRegionStatus) {
                            val required = status.requiredResourceCount.coerceAtLeast(1L)
                            val completed = status.completedResourceCount
                            if (status.isComplete) {
                                region.setDownloadState(MapLibreOfflineRegion.STATE_INACTIVE)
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

        awaitClose { }
    }

    fun deleteMapLibreRegion(regionName: String) {
        offlineManager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<MapLibreOfflineRegion>?) {
                val match = offlineRegions?.firstOrNull { region ->
                    runCatching { region.metadata.decodeToString() }.getOrNull() == regionName
                } ?: return
                match.delete(object : MapLibreOfflineRegion.OfflineRegionDeleteCallback {
                    override fun onDelete() = Unit
                    override fun onError(error: String) = Unit
                })
            }

            override fun onError(error: String) = Unit
        })
    }

    companion object {
        const val DEFAULT_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
    }
}
