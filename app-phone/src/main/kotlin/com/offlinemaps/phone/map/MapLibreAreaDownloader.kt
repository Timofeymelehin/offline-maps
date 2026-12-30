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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
 * Pure guard preventing MapLibre's premature `isComplete()` trap.
 *
 * In MapLibre Android 11.5.2, `OfflineRegionStatus.isComplete()` simply evaluates
 * `completedResourceCount >= requiredResourceCount` — returning `true` on initial `0/0`
 * or `1/1` callbacks before TileJSON has been parsed and `isRequiredResourceCountPrecise` is true!
 */
object OfflineDownloadCompletionGuard {
    fun isTrulyComplete(
        isComplete: Boolean,
        isRequiredResourceCountPrecise: Boolean,
        requiredResourceCount: Long,
        completedResourceCount: Long,
        completedTileCount: Long
    ): Boolean {
        if (!isRequiredResourceCountPrecise) return false
        if (requiredResourceCount <= 0L) return false
        if (!isComplete || completedResourceCount < requiredResourceCount) return false
        return completedTileCount >= 0L && completedResourceCount > 0L
    }
}

sealed interface AreaDownloadEvent {
    data class Completed(val regionId: String, val regionName: String, val sizeBytes: Long) : AreaDownloadEvent
    data class Failed(val regionId: String, val regionName: String, val error: String) : AreaDownloadEvent
    data class Cancelled(val regionId: String, val regionName: String) : AreaDownloadEvent
}

/**
 * Singleton manager for MapLibre OfflineManager downloads.
 * Runs on an application-scoped Main dispatcher so switching Compose tabs NEVER cancels active
 * region downloads.
 */
@Singleton
class MapLibreAreaDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mapRepository: OfflineMapRepository
) {
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val offlineManager: OfflineManager by lazy {
        OfflineManager.getInstance(context).apply {
            setOfflineMapboxTileCountLimit(100_000L)
        }
    }

    private val activeNativeRegions = ConcurrentHashMap<String, MapLibreOfflineRegion>()
    private val cancelledRegionIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val _activeDownloads = MutableStateFlow<Map<String, InstallProgress>>(emptyMap())
    val activeDownloads: StateFlow<Map<String, InstallProgress>> = _activeDownloads.asStateFlow()

    private val _events = MutableSharedFlow<AreaDownloadEvent>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val events: SharedFlow<AreaDownloadEvent> = _events.asSharedFlow()

    fun startAreaDownload(
        regionName: String,
        bounds: BoundingBox,
        minZoom: Double = 6.0,
        maxZoom: Double = 12.0,
        pixelRatio: Float = context.resources.displayMetrics.density,
        styleUrl: String = DEFAULT_STYLE_URL,
        existingRegionId: String? = null
    ) {
        val cleanName = regionName.trim().ifBlank { "Область ${System.currentTimeMillis() / 1000}" }
        val regionId = existingRegionId
            ?: ("ml_" + cleanName.lowercase().replace(Regex("[^a-z0-9_-]"), "_")
                .trim('_')
                .ifBlank { (System.currentTimeMillis() / 1000).toString() })

        if (_activeDownloads.value.containsKey(regionId)) return
        cancelledRegionIds.remove(regionId)

        val estimatedTiles = RussianRegionsCatalog.estimateTileCount(
            bounds = bounds,
            minZoom = minZoom.toInt(),
            maxZoom = maxZoom.toInt()
        ).coerceAtLeast(1L)

        _activeDownloads.update {
            it + (regionId to InstallProgress(regionId, 0L, estimatedTiles, InstallProgress.Phase.PREPARING))
        }

        mainScope.launch(Dispatchers.IO) {
            mapRepository.registerOfflineRegion(
                OfflineRegion(
                    id = regionId,
                    name = cleanName,
                    bounds = bounds,
                    sizeBytes = estimatedTiles * 25_000L,
                    downloadedBytes = 0L,
                    minZoom = minZoom.toInt(),
                    maxZoom = maxZoom.toInt(),
                    format = TileFormat.MAPLIBRE_OFFLINE,
                    status = RegionStatus.DOWNLOADING,
                    styleUrl = styleUrl,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }

        mainScope.launch(Dispatchers.Main.immediate) {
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
                        // If user cancelled before async onCreate completed, abort immediately.
                        if (cancelledRegionIds.remove(regionId)) {
                            region.setDownloadState(MapLibreOfflineRegion.STATE_INACTIVE)
                            region.delete(object : MapLibreOfflineRegion.OfflineRegionDeleteCallback {
                                override fun onDelete() = Unit
                                override fun onError(error: String) = Unit
                            })
                            return
                        }
                        activeNativeRegions[regionId] = region
                        region.setObserver(object : MapLibreOfflineRegion.OfflineRegionObserver {
                            override fun onStatusChanged(status: OfflineRegionStatus) {
                                val required = if (status.isRequiredResourceCountPrecise && status.requiredResourceCount > 0L) {
                                    status.requiredResourceCount
                                } else {
                                    maxOf(estimatedTiles, status.requiredResourceCount, 1L)
                                }
                                val completed = status.completedResourceCount

                                val trulyComplete = OfflineDownloadCompletionGuard.isTrulyComplete(
                                    isComplete = status.isComplete,
                                    isRequiredResourceCountPrecise = status.isRequiredResourceCountPrecise,
                                    requiredResourceCount = status.requiredResourceCount,
                                    completedResourceCount = status.completedResourceCount,
                                    completedTileCount = status.completedTileCount
                                )

                                if (trulyComplete) {
                                    region.setDownloadState(MapLibreOfflineRegion.STATE_INACTIVE)
                                    activeNativeRegions.remove(regionId)
                                    _activeDownloads.update { it - regionId }

                                    mainScope.launch(Dispatchers.IO) {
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
                                    }
                                    _events.tryEmit(
                                        AreaDownloadEvent.Completed(
                                            regionId = regionId,
                                            regionName = cleanName,
                                            sizeBytes = status.completedResourceSize
                                        )
                                    )
                                } else {
                                    _activeDownloads.update {
                                        it + (regionId to InstallProgress(
                                            regionId = regionId,
                                            bytesProcessed = completed,
                                            totalBytes = required,
                                            phase = InstallProgress.Phase.COPYING
                                        ))
                                    }
                                }
                            }

                            override fun onError(error: OfflineRegionError) {
                                val msg = error.message.ifBlank { error.reason }
                                activeNativeRegions.remove(regionId)
                                _activeDownloads.update { it - regionId }
                                resetRegionStatusToAvailable(regionId, cleanName, bounds, minZoom, maxZoom, styleUrl)
                                _events.tryEmit(AreaDownloadEvent.Failed(regionId, cleanName, msg))
                            }

                            override fun mapboxTileCountLimitExceeded(limit: Long) {
                                activeNativeRegions.remove(regionId)
                                _activeDownloads.update { it - regionId }
                                resetRegionStatusToAvailable(regionId, cleanName, bounds, minZoom, maxZoom, styleUrl)
                                _events.tryEmit(
                                    AreaDownloadEvent.Failed(
                                        regionId,
                                        cleanName,
                                        "Превышен лимит тайлов ($limit) — уменьшите масштаб или область"
                                    )
                                )
                            }
                        })
                        region.setDownloadState(MapLibreOfflineRegion.STATE_ACTIVE)
                    }

                    override fun onError(error: String) {
                        activeNativeRegions.remove(regionId)
                        _activeDownloads.update { it - regionId }
                        resetRegionStatusToAvailable(regionId, cleanName, bounds, minZoom, maxZoom, styleUrl)
                        _events.tryEmit(AreaDownloadEvent.Failed(regionId, cleanName, error))
                    }
                }
            )
        }
    }

    fun cancelAreaDownload(region: OfflineRegion) {
        cancelledRegionIds.add(region.id)
        _activeDownloads.update { it - region.id }
        resetRegionStatusToAvailable(
            regionId = region.id,
            regionName = region.name,
            bounds = region.bounds,
            minZoom = region.minZoom.toDouble(),
            maxZoom = region.maxZoom.toDouble(),
            styleUrl = region.styleUrl ?: DEFAULT_STYLE_URL
        )
        mainScope.launch(Dispatchers.Main.immediate) {
            val existing = activeNativeRegions.remove(region.id)
            if (existing != null) {
                existing.setDownloadState(MapLibreOfflineRegion.STATE_INACTIVE)
                existing.delete(object : MapLibreOfflineRegion.OfflineRegionDeleteCallback {
                    override fun onDelete() = Unit
                    override fun onError(error: String) = Unit
                })
            }
            // Also sweep any leftover native MapLibre entries matching this name.
            deleteMapLibreRegion(region.name)
            _events.tryEmit(AreaDownloadEvent.Cancelled(region.id, region.name))
        }
    }

    fun deleteMapLibreRegion(regionName: String) {
        mainScope.launch(Dispatchers.Main.immediate) {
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
    }

    private fun resetRegionStatusToAvailable(
        regionId: String,
        regionName: String,
        bounds: BoundingBox,
        minZoom: Double,
        maxZoom: Double,
        styleUrl: String
    ) {
        mainScope.launch(Dispatchers.IO) {
            val est = RussianRegionsCatalog.estimateTileCount(bounds, minZoom.toInt(), maxZoom.toInt())
            mapRepository.registerOfflineRegion(
                OfflineRegion(
                    id = regionId,
                    name = regionName,
                    bounds = bounds,
                    sizeBytes = est * 25_000L,
                    downloadedBytes = 0L,
                    minZoom = minZoom.toInt(),
                    maxZoom = maxZoom.toInt(),
                    format = TileFormat.MAPLIBRE_OFFLINE,
                    status = RegionStatus.AVAILABLE,
                    styleUrl = styleUrl,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    companion object {
        const val DEFAULT_STYLE_URL = RussianRegionsCatalog.DEFAULT_OPEN_STYLE_URL
    }
}
