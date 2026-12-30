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
import com.offlinemaps.phone.map.MapLibreAreaDownloader
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    private val _uiState = MutableStateFlow(RegionsUiState())
    val uiState: StateFlow<RegionsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            mapRepository.seedDefaultCatalogIfEmpty()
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
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onFilterChanged(installedOnly: Boolean) {
        _uiState.update { it.copy(showInstalledOnly = installedOnly) }
    }

    fun installRegion(region: OfflineRegion) {
        viewModelScope.launch {
            if (region.format == TileFormat.MAPLIBRE_OFFLINE) {
                areaDownloader.downloadArea(
                    regionName = region.name,
                    bounds = region.bounds,
                    minZoom = region.minZoom.toDouble(),
                    maxZoom = region.maxZoom.toDouble(),
                    styleUrl = region.styleUrl ?: MapLibreAreaDownloader.DEFAULT_STYLE_URL,
                    existingRegionId = region.id
                ).collect(::handleProgress)
            } else {
                mapRepository.installRegion(region.id).collect(::handleProgress)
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
                .collect(::handleProgress)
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
            areaDownloader.cancelAreaDownload(region.id)
        } else {
            mapRepository.cancelDownload(region.id)
        }
        _uiState.update { state ->
            val updated = state.activeProgress.toMutableMap().apply { remove(region.id) }
            state.copy(activeProgress = updated, statusMessage = "Загрузка «${region.name}» отменена")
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

    private fun handleProgress(progress: InstallProgress) {
        _uiState.update { state ->
            val updated = state.activeProgress.toMutableMap()
            val message = when (progress.phase) {
                InstallProgress.Phase.COMPLETED -> {
                    updated.remove(progress.regionId)
                    "Регион успешно скачан"
                }
                InstallProgress.Phase.FAILED -> {
                    updated.remove(progress.regionId)
                    progress.errorMessage ?: "Ошибка загрузки"
                }
                else -> {
                    updated[progress.regionId] = progress
                    null
                }
            }
            state.copy(activeProgress = updated, statusMessage = message ?: state.statusMessage)
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }
}
