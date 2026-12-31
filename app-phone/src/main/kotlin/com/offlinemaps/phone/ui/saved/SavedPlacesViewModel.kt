package com.offlinemaps.phone.ui.saved

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlinemaps.core.contract.OfflinePlaceIndexRepository
import com.offlinemaps.core.contract.RouteCacheRepository
import com.offlinemaps.core.contract.TrackRecorder
import com.offlinemaps.core.model.CachedPlace
import com.offlinemaps.core.model.SavedPlaceSlot
import com.offlinemaps.core.model.SavedRoute
import com.offlinemaps.core.model.Track
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.phone.gpx.GpxSharer
import com.offlinemaps.phone.places.MapPlace
import com.offlinemaps.phone.places.PlaceCategoryMapper
import com.offlinemaps.phone.places.PlaceFilterGroup
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SavedPlacesUiState(
    val waypoints: List<Waypoint> = emptyList(),
    val cachedRoutes: List<SavedRoute> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val homeSlot: CachedPlace? = null,
    val workSlot: CachedPlace? = null,
    val parkingSlot: CachedPlace? = null,
    val message: String? = null
)

@HiltViewModel
class SavedPlacesViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val trackRecorder: TrackRecorder,
    private val routeCache: RouteCacheRepository,
    private val placeIndex: OfflinePlaceIndexRepository,
    private val navigationBus: SavedNavigationBus
) : ViewModel() {

    private val _uiState = MutableStateFlow(SavedPlacesUiState())
    val uiState: StateFlow<SavedPlacesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            trackRecorder.observeWaypoints().collect { list ->
                _uiState.update { it.copy(waypoints = list) }
            }
        }
        viewModelScope.launch {
            routeCache.observeCachedRoutes().collect { routes ->
                _uiState.update { it.copy(cachedRoutes = routes) }
            }
        }
        viewModelScope.launch {
            trackRecorder.observeTracks().collect { tracks ->
                _uiState.update { it.copy(tracks = tracks) }
            }
        }
        viewModelScope.launch {
            placeIndex.observeSlot(SavedPlaceSlot.HOME).collect { slot ->
                _uiState.update { it.copy(homeSlot = slot) }
            }
        }
        viewModelScope.launch {
            placeIndex.observeSlot(SavedPlaceSlot.WORK).collect { slot ->
                _uiState.update { it.copy(workSlot = slot) }
            }
        }
        viewModelScope.launch {
            placeIndex.observeSlot(SavedPlaceSlot.PARKING).collect { slot ->
                _uiState.update { it.copy(parkingSlot = slot) }
            }
        }
    }

    fun openWaypointOnMap(waypoint: Waypoint, onNavigateToMap: () -> Unit) {
        val place = MapPlace(
            id = "saved_${waypoint.id}",
            name = waypoint.name,
            categoryKey = waypoint.category,
            categoryLabelRu = PlaceCategoryMapper.labelRu(waypoint.category),
            filterGroup = PlaceFilterGroup.SAVED,
            point = waypoint.point,
            subtitle = waypoint.description,
            isSavedWaypoint = true,
            waypointId = waypoint.id
        )
        navigationBus.showPlace(place)
        onNavigateToMap()
    }

    fun openSlotOnMap(slot: CachedPlace, onNavigateToMap: () -> Unit) {
        val place = MapPlace(
            id = slot.id,
            name = slot.name,
            categoryKey = slot.categoryKey,
            categoryLabelRu = slot.categoryLabelRu,
            filterGroup = PlaceFilterGroup.SAVED,
            point = slot.point,
            subtitle = slot.subtitle,
            isSavedWaypoint = true
        )
        navigationBus.showPlace(place)
        onNavigateToMap()
    }

    fun openRouteOnMap(savedRoute: SavedRoute, onNavigateToMap: () -> Unit) {
        navigationBus.openCachedRoute(savedRoute)
        onNavigateToMap()
    }

    fun renameWaypoint(waypointId: Long, newName: String) {
        viewModelScope.launch {
            trackRecorder.renameWaypoint(waypointId, newName)
            _uiState.update { it.copy(message = "Название обновлено") }
        }
    }

    fun deleteWaypoint(waypointId: Long) {
        viewModelScope.launch {
            trackRecorder.deleteWaypoint(waypointId)
            _uiState.update { it.copy(message = "Точка удалена") }
        }
    }

    fun deleteRoute(routeId: Long) {
        viewModelScope.launch {
            routeCache.deleteRoute(routeId)
            _uiState.update { it.copy(message = "Маршрут удалён") }
        }
    }

    fun shareTrackGpx(track: Track) {
        viewModelScope.launch {
            trackRecorder.exportTrackToGpx(track.id)
                .onSuccess { xml ->
                    GpxSharer.shareGpx(context, track.name, xml)
                        .onFailure { err ->
                            _uiState.update { it.copy(message = "Ошибка экспорта: ${err.message}") }
                        }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(message = "Ошибка GPX: ${err.message}") }
                }
        }
    }

    fun deleteTrack(trackId: Long) {
        viewModelScope.launch {
            trackRecorder.deleteTrack(trackId)
            _uiState.update { it.copy(message = "Трек удалён") }
        }
    }

    fun clearSlot(slot: SavedPlaceSlot) {
        viewModelScope.launch {
            placeIndex.clearSlot(slot)
            _uiState.update { it.copy(message = "Слот очищен") }
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }
}
