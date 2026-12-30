package com.offlinemaps.phone.ui.regions

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlinemaps.core.contract.InstallProgress
import com.offlinemaps.core.contract.OfflineMapRepository
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.RegionStatus
import com.offlinemaps.core.model.TileFormat
import com.offlinemaps.phone.map.AreaDownloadEvent
import com.offlinemaps.phone.map.MapLibreAreaDownloader
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject

data class RegionsUiState(
    val regions: List<OfflineRegion> = emptyList(),
    val searchQuery: String = "",
    val showInstalledOnly: Boolean = false,
    val totalUsedBytes: Long = 0L,
    val activeProgress: Map<String, InstallProgress> = emptyMap(),
    val statusMessage: String? = null
)

@HiltViewModel
class RegionsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mapRepository: OfflineMapRepository,
    private val areaDownloader: MapLibreAreaDownloader
) : ViewModel() {

    private val httpDownloads = MutableStateFlow<Map<String, InstallProgress>>(emptyMap())
    private val _uiState = MutableStateFlow(RegionsUiState())
    val uiState: StateFlow<RegionsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            mapRepository.seedDefaultCatalogIfEmpty()
            val activeIds = areaDownloader.activeDownloads.value.keys + httpDownloads.value.keys
            mapRepository.resetStaleDownloads(activeIds)
        }
        viewModelScope.launch {
            mapRepository.observeRegions().collect { regions ->
                val used = mapRepository.getTotalUsedBytes() +
                    regions.filter {
                        it.format == TileFormat.MAPLIBRE_OFFLINE && it.status == RegionStatus.INSTALLED
                    }.sumOf { it.sizeBytes }
                _uiState.update { it.copy(regions = regions, totalUsedBytes = used) }
            }
        }
        viewModelScope.launch {
            combine(areaDownloader.activeDownloads, httpDownloads) { ml, http ->
                http + ml
            }.collect { merged ->
                _uiState.update { it.copy(activeProgress = merged) }
            }
        }
        viewModelScope.launch {
            areaDownloader.events.collect { event ->
                val msg = when (event) {
                    is AreaDownloadEvent.Completed -> "Регион «${event.regionName}» скачан!"
                    is AreaDownloadEvent.Failed -> "Ошибка «${event.regionName}»: ${event.error}"
                    is AreaDownloadEvent.Cancelled -> "Загрузка «${event.regionName}» отменена"
                }
                _uiState.update { it.copy(statusMessage = msg) }
            }
        }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onFilterChanged(installedOnly: Boolean) {
        _uiState.update { it.copy(showInstalledOnly = installedOnly) }
    }

    fun installRegion(region: OfflineRegion) {
        if (region.format == TileFormat.MAPLIBRE_OFFLINE) {
            areaDownloader.startAreaDownload(
                regionName = region.name,
                bounds = region.bounds,
                minZoom = region.minZoom.toDouble(),
                maxZoom = region.maxZoom.toDouble(),
                styleUrl = region.styleUrl ?: MapLibreAreaDownloader.DEFAULT_STYLE_URL,
                existingRegionId = region.id
            )
            _uiState.update { it.copy(statusMessage = "Начата загрузка «${region.name}»…") }
        } else {
            viewModelScope.launch {
                mapRepository.installRegion(region.id).collect(::handleHttpProgress)
            }
        }
    }

    fun downloadFromUrl(regionName: String, url: String) {
        if (url.isBlank()) {
            _uiState.update { it.copy(statusMessage = "Введите прямую ссылку на .mbtiles или .pmtiles") }
            return
        }
        viewModelScope.launch {
            mapRepository.downloadRegionFromUrl(url = url, regionName = regionName)
                .collect(::handleHttpProgress)
        }
    }

    fun importFromUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Импорт файла…") }
            val result = withContext(Dispatchers.IO) {
                val fileName = resolveDisplayName(uri) ?: "imported_map.mbtiles"
                val tempFile = File(context.cacheDir, fileName)
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                    } ?: return@withContext Result.failure<OfflineRegion>(
                        IllegalStateException("Не удалось открыть выбранный файл")
                    )
                    mapRepository.importLocalPackage(tempFile.absolutePath)
                } finally {
                    tempFile.delete()
                }
            }
            result
                .onSuccess { region ->
                    _uiState.update { it.copy(statusMessage = "Импортирован регион «${region.name}»") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Ошибка импорта: ${err.message}") }
                }
        }
    }

    fun cancelDownload(region: OfflineRegion) {
        if (region.format == TileFormat.MAPLIBRE_OFFLINE) {
            areaDownloader.cancelAreaDownload(region)
        } else {
            mapRepository.cancelDownload(region.id)
            httpDownloads.update { it - region.id }
            _uiState.update { it.copy(statusMessage = "Загрузка «${region.name}» отменена") }
        }
    }

    fun verifyRegion(regionId: String) {
        viewModelScope.launch {
            val ok = mapRepository.verifyIntegrity(regionId)
            _uiState.update {
                it.copy(statusMessage = if (ok) "Целостность пакета подтверждена" else "Пакет повреждён")
            }
        }
    }

    fun deleteRegion(region: OfflineRegion) {
        viewModelScope.launch {
            if (region.format == TileFormat.MAPLIBRE_OFFLINE) {
                areaDownloader.deleteMapLibreRegion(region.name)
            }
            mapRepository.deleteRegion(region.id)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Регион «${region.name}» удалён") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(statusMessage = "Ошибка удаления: ${err.message}") }
                }
        }
    }

    private fun handleHttpProgress(progress: InstallProgress) {
        when (progress.phase) {
            InstallProgress.Phase.COMPLETED -> {
                httpDownloads.update { it - progress.regionId }
                _uiState.update { it.copy(statusMessage = "Регион успешно скачан") }
            }
            InstallProgress.Phase.FAILED -> {
                httpDownloads.update { it - progress.regionId }
                _uiState.update { it.copy(statusMessage = progress.errorMessage ?: "Ошибка загрузки") }
            }
            else -> {
                httpDownloads.update { it + (progress.regionId to progress) }
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }
}
