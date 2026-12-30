package com.offlinemaps.phone.ui.map

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlinemaps.core.contract.InstallProgress
import com.offlinemaps.core.contract.LocationProvider
import com.offlinemaps.core.contract.OfflineMapRepository
import com.offlinemaps.core.contract.OfflineRouter
import com.offlinemaps.core.contract.RecordingState
import com.offlinemaps.core.contract.TrackRecorder
import com.offlinemaps.core.contract.WearSyncTransport
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.GnssStatusInfo
import com.offlinemaps.core.model.LocationFix
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.PowerProfile
import com.offlinemaps.core.model.RegionStatus
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.sync.SyncConnectionState
import com.offlinemaps.core.sync.SyncPacket
import com.offlinemaps.data.location.LocationTrackingService
import com.offlinemaps.phone.map.AreaDownloadEvent
import com.offlinemaps.phone.map.MapLibreAreaDownloader
import com.offlinemaps.phone.places.MapPlace
import com.offlinemaps.phone.places.NominatimPlaceSearcher
import com.offlinemaps.phone.traffic.TrafficConfig
import com.offlinemaps.phone.traffic.TrafficPreferences
import com.offlinemaps.phone.traffic.TrafficProviderMode
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlin.math.roundToInt

data class MapUiState(
    val currentLocation: LocationFix? = null,
    val gnssStatus: GnssStatusInfo = GnssStatusInfo.Disabled,
    val recordingState: RecordingState = RecordingState.Idle,
    val activeTrackPoints: List<GeoPoint> = emptyList(),
    val waypoints: List<Waypoint> = emptyList(),
    val activeRegion: OfflineRegion? = null,
    val headingDegrees: Float = 0f,
    val powerProfile: PowerProfile = PowerProfile.BALANCED,
    val wearSyncState: SyncConnectionState = SyncConnectionState.DISCONNECTED,
    val areaDownloadProgress: InstallProgress? = null,
    val trafficConfig: TrafficConfig = TrafficConfig(),
    val trafficTileUrl: String? = null,
    val trafficRefreshToken: Int = 0,
    val selectedPlace: MapPlace? = null,
    val visibleMapPlaces: List<MapPlace> = emptyList(),
    val onlineSearchResults: List<MapPlace> = emptyList(),
    val isSearchingOnline: Boolean = false,
    val previewRoute: OfflineRoute? = null,
    val selectedRoutingProfile: RoutingProfile = RoutingProfile.CAR,
    val isNavigatingRoute: Boolean = false,
    val lastGpxMessage: String? = null,
    val followUser: Boolean = true,
    val recenterTrigger: Int = 0
)

@HiltViewModel
class MapViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val locationProvider: LocationProvider,
    private val trackRecorder: TrackRecorder,
    private val mapRepository: OfflineMapRepository,
    private val offlineRouter: OfflineRouter,
    private val placeSearcher: NominatimPlaceSearcher,
    private val areaDownloader: MapLibreAreaDownloader,
    private val trafficPreferences: TrafficPreferences,
    private val wearSync: WearSyncTransport
) : ViewModel(), SensorEventListener {

    private val initialTraffic = trafficPreferences.load()
    private val _uiState = MutableStateFlow(
        MapUiState(
            trafficConfig = initialTraffic,
            trafficTileUrl = initialTraffic.resolveTileUrlTemplate()
        )
    )
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private val syncSeq = AtomicLong(1L)
    private var locationJob: Job? = null
    private var trafficRefreshJob: Job? = null

    init {
        viewModelScope.launch {
            locationProvider.getLastKnownLocation()?.let { cached ->
                _uiState.update { it.copy(currentLocation = cached) }
            }
        }
        viewModelScope.launch {
            locationProvider.gnssStatus.collect { status ->
                _uiState.update { it.copy(gnssStatus = status) }
            }
        }
        viewModelScope.launch {
            locationProvider.currentPowerProfile.collect { profile ->
                _uiState.update { it.copy(powerProfile = profile) }
            }
        }
        viewModelScope.launch {
            trackRecorder.recordingState.collect { rec ->
                _uiState.update { it.copy(recordingState = rec) }
            }
        }
        viewModelScope.launch {
            trackRecorder.observeActiveTrackPoints().collect { pts ->
                _uiState.update { it.copy(activeTrackPoints = pts) }
            }
        }
        viewModelScope.launch {
            trackRecorder.observeWaypoints().collect { wpts ->
                _uiState.update { it.copy(waypoints = wpts) }
            }
        }
        viewModelScope.launch {
            mapRepository.observeRegions().collect { regions ->
                val installed = regions.firstOrNull { it.status == RegionStatus.INSTALLED }
                _uiState.update { it.copy(activeRegion = installed) }
            }
        }
        viewModelScope.launch {
            wearSync.connectionState.collect { syncState ->
                _uiState.update { it.copy(wearSyncState = syncState) }
            }
        }
        viewModelScope.launch {
            wearSync.incomingPackets.collect { packet ->
                if (packet is SyncPacket.ControlCommandPacket) {
                    handleWatchCommand(packet.command)
                }
            }
        }

        restartLocationUpdates()
        syncTrafficRefreshLoop()

        viewModelScope.launch {
            areaDownloader.activeDownloads.collect { downloads ->
                _uiState.update { it.copy(areaDownloadProgress = downloads.values.firstOrNull()) }
            }
        }
        viewModelScope.launch {
            areaDownloader.events.collect { event ->
                val msg = when (event) {
                    is AreaDownloadEvent.Completed -> "Область «${event.regionName}» скачана для офлайна"
                    is AreaDownloadEvent.Failed -> "Ошибка загрузки «${event.regionName}»: ${event.error}"
                    is AreaDownloadEvent.Cancelled -> "Загрузка «${event.regionName}» отменена"
                }
                _uiState.update { it.copy(lastGpxMessage = msg) }
            }
        }

        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun toggleTraffic() {
        val current = _uiState.value.trafficConfig
        val updated = current.copy(isEnabled = !current.isEnabled)
        trafficPreferences.save(updated)
        val tileUrl = updated.resolveTileUrlTemplate()
        _uiState.update {
            it.copy(
                trafficConfig = updated,
                trafficTileUrl = tileUrl,
                trafficRefreshToken = it.trafficRefreshToken + 1,
                lastGpxMessage = when {
                    !updated.isEnabled -> "Слой пробок выключен"
                    tileUrl != null -> "Онлайн-пробки включены"
                    else -> "Пробки: локальные отметки (для онлайн-слоя укажите ключ/URL в настройках)"
                }
            )
        }
        syncTrafficRefreshLoop()
    }

    fun updateTrafficConfig(
        mode: TrafficProviderMode,
        tomTomKey: String,
        customUrl: String
    ) {
        val updated = _uiState.value.trafficConfig.copy(
            isEnabled = true,
            providerMode = mode,
            tomTomApiKey = tomTomKey.trim(),
            customTileUrl = customUrl.trim()
        )
        trafficPreferences.save(updated)
        val tileUrl = updated.resolveTileUrlTemplate()
        _uiState.update {
            it.copy(
                trafficConfig = updated,
                trafficTileUrl = tileUrl,
                trafficRefreshToken = it.trafficRefreshToken + 1,
                lastGpxMessage = if (tileUrl != null) {
                    "Источник пробок обновлён"
                } else {
                    "Режим локальных отметок пробок"
                }
            )
        }
        syncTrafficRefreshLoop()
    }

    fun reportTrafficIncident(category: String, label: String, fallbackPoint: GeoPoint?) {
        val target = _uiState.value.currentLocation?.point ?: fallbackPoint ?: return
        viewModelScope.launch {
            trackRecorder.addWaypoint(
                name = label,
                description = "Дорожное событие (офлайн-отметка)",
                point = target,
                category = category
            ).onSuccess {
                _uiState.update { it.copy(lastGpxMessage = "Отмечено: $label") }
                wearSync.sendNearbyPois(_uiState.value.waypoints, target, radiusMeters = 5_000.0)
            }
        }
    }

    private fun syncTrafficRefreshLoop() {
        trafficRefreshJob?.cancel()
        val cfg = _uiState.value.trafficConfig
        if (cfg.isEnabled && _uiState.value.trafficTileUrl != null) {
            trafficRefreshJob = viewModelScope.launch {
                while (isActive) {
                    delay(TRAFFIC_REFRESH_INTERVAL_MS)
                    _uiState.update { it.copy(trafficRefreshToken = it.trafficRefreshToken + 1) }
                }
            }
        }
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    fun restartLocationUpdates() {
        if (!hasLocationPermission()) {
            _uiState.update { it.copy(lastGpxMessage = "Разрешите доступ к геолокации в настройках") }
            return
        }
        locationJob?.cancel()
        locationJob = viewModelScope.launch {
            locationProvider.getLastKnownLocation()?.let { cached ->
                _uiState.update { state ->
                    if (state.currentLocation == null) state.copy(currentLocation = cached) else state
                }
            }
            locationProvider.locationUpdates()
                .catch { err ->
                    _uiState.update {
                        it.copy(lastGpxMessage = "Ошибка GNSS: ${err.message ?: "нет разрешения"}")
                    }
                }
                .collect { fix ->
                    _uiState.update { it.copy(currentLocation = fix) }
                    pushFixToWatchIfConnected(fix)
                }
        }
    }

    fun downloadVisibleArea(
        regionName: String,
        bounds: BoundingBox,
        maxZoom: Double
    ) {
        areaDownloader.startAreaDownload(
            regionName = regionName,
            bounds = bounds,
            minZoom = (maxZoom - 5.0).coerceAtLeast(6.0),
            maxZoom = maxZoom
        )
        _uiState.update { it.copy(lastGpxMessage = "Начата загрузка области «$regionName»…") }
    }

    fun startRecording() {
        viewModelScope.launch {
            val name = "Трек ${System.currentTimeMillis() / 1000}"
            trackRecorder.startRecording(name)
            LocationTrackingService.start(context)
        }
    }

    fun togglePauseRecording() {
        viewModelScope.launch {
            val current = _uiState.value.recordingState
            if (current is RecordingState.Recording) {
                if (current.isPaused) trackRecorder.resumeRecording()
                else trackRecorder.pauseRecording()
            }
        }
    }

    fun stopRecording() {
        viewModelScope.launch {
            trackRecorder.stopRecording().onSuccess { track ->
                LocationTrackingService.stop(context)
                _uiState.update {
                    it.copy(lastGpxMessage = "Сохранён трек «${track.name}» (${track.pointCount} точек)")
                }
                if (_uiState.value.wearSyncState == SyncConnectionState.CONNECTED_BLUETOOTH) {
                    wearSync.sendCompressedTrack(track)
                }
            }
        }
    }

    fun addWaypointAtCurrentLocation() {
        val fix = _uiState.value.currentLocation ?: return
        viewModelScope.launch {
            val num = _uiState.value.waypoints.size + 1
            trackRecorder.addWaypoint(
                name = "Точка #$num",
                description = "Отмечена автономно (±${fix.accuracyMeters.roundToInt()} м)",
                point = fix.point
            ).onSuccess {
                _uiState.update { state -> state.copy(lastGpxMessage = "Путевая точка #$num сохранена") }
                wearSync.sendNearbyPois(_uiState.value.waypoints, fix.point, radiusMeters = 5_000.0)
            }
        }
    }

    fun exportLastTrackToGpx() {
        viewModelScope.launch {
            val activeId = (_uiState.value.recordingState as? RecordingState.Recording)?.trackId
            if (activeId == null) {
                _uiState.update { it.copy(lastGpxMessage = "Сначала начните запись трека") }
                return@launch
            }
            trackRecorder.exportTrackToGpx(activeId)
                .onSuccess { xml ->
                    _uiState.update { it.copy(lastGpxMessage = "GPX готов (${xml.length} байт)") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(lastGpxMessage = "Ошибка экспорта: ${err.message}") }
                }
        }
    }

    fun cyclePowerProfile() {
        val next = when (_uiState.value.powerProfile) {
            PowerProfile.HIGH_ACCURACY -> PowerProfile.BALANCED
            PowerProfile.BALANCED -> PowerProfile.POWER_SAVER
            PowerProfile.POWER_SAVER -> PowerProfile.STATIONARY
            PowerProfile.STATIONARY -> PowerProfile.HIGH_ACCURACY
        }
        locationProvider.updatePowerProfile(next)
    }

    fun requestRecenterOnUser() {
        if (!hasLocationPermission()) {
            _uiState.update { it.copy(lastGpxMessage = "Нет разрешения на геолокацию") }
            return
        }
        if (locationJob?.isActive != true) {
            restartLocationUpdates()
        }
        _uiState.update {
            it.copy(
                followUser = true,
                recenterTrigger = it.recenterTrigger + 1,
                lastGpxMessage = if (it.currentLocation == null) "Определяю местоположение…" else null
            )
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(lastGpxMessage = null) }
    }

    fun selectPlace(place: MapPlace) {
        _uiState.update { it.copy(selectedPlace = place, previewRoute = null) }
    }

    fun clearSelectedPlace() {
        _uiState.update {
            it.copy(
                selectedPlace = null,
                previewRoute = null,
                isNavigatingRoute = false
            )
        }
    }

    fun updateVisibleMapPlaces(places: List<MapPlace>) {
        _uiState.update { it.copy(visibleMapPlaces = places, onlineSearchResults = emptyList()) }
    }

    fun searchPlacesOnline(query: String, bounds: BoundingBox?) {
        if (query.trim().length < 2) {
            _uiState.update { it.copy(onlineSearchResults = emptyList(), isSearchingOnline = false) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isSearchingOnline = true) }
            val results = placeSearcher.search(query, bounds)
            _uiState.update {
                it.copy(
                    onlineSearchResults = results,
                    isSearchingOnline = false,
                    lastGpxMessage = if (results.isEmpty()) "Онлайн-поиск ничего не вернул (проверьте сеть)" else null
                )
            }
        }
    }

    fun saveSelectedPlace() {
        val place = _uiState.value.selectedPlace ?: return
        if (place.isSavedWaypoint) {
            _uiState.update { it.copy(lastGpxMessage = "Место «${place.name}» уже сохранено") }
            return
        }
        viewModelScope.launch {
            trackRecorder.addWaypoint(
                name = place.name,
                description = place.subtitle ?: place.categoryLabelRu,
                point = place.point,
                category = place.categoryKey.ifBlank { "poi" }
            ).onSuccess { saved ->
                _uiState.update {
                    it.copy(
                        selectedPlace = place.copy(isSavedWaypoint = true, waypointId = saved.id),
                        lastGpxMessage = "Место «${place.name}» сохранено"
                    )
                }
                wearSync.sendNearbyPois(_uiState.value.waypoints, place.point, radiusMeters = 5_000.0)
            }
        }
    }

    fun buildOfflineRouteTo(
        place: MapPlace,
        profile: RoutingProfile = _uiState.value.selectedRoutingProfile
    ) {
        val origin = _uiState.value.currentLocation?.point
        if (origin == null) {
            _uiState.update { it.copy(lastGpxMessage = "Сначала дождитесь координат GPS для маршрута") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(selectedRoutingProfile = profile, selectedPlace = place) }
            offlineRouter.calculateRoute(origin, place.point, profile)
                .onSuccess { route ->
                    val modeLabel = if (route.isFallbackStraightLine) "офлайн по прямой" else "по дорогам"
                    _uiState.update {
                        it.copy(
                            selectedPlace = place,
                            previewRoute = route,
                            lastGpxMessage = "Маршрут $modeLabel (${route.totalDistanceMeters.roundToInt()} м)"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(lastGpxMessage = "Ошибка маршрута: ${err.message}") }
                }
        }
    }

    fun changeRoutingProfile(profile: RoutingProfile) {
        _uiState.update { it.copy(selectedRoutingProfile = profile) }
        val place = _uiState.value.selectedPlace ?: return
        buildOfflineRouteTo(place, profile)
    }

    fun startRouteNavigation() {
        _uiState.update {
            it.copy(
                isNavigatingRoute = true,
                followUser = true,
                recenterTrigger = it.recenterTrigger + 1,
                lastGpxMessage = "Навигация запущена"
            )
        }
    }

    fun stopRouteNavigation() {
        _uiState.update { it.copy(isNavigatingRoute = false, previewRoute = null) }
    }

    private suspend fun pushFixToWatchIfConnected(fix: LocationFix) {
        if (_uiState.value.wearSyncState != SyncConnectionState.CONNECTED_BLUETOOTH) return
        val rec = _uiState.value.recordingState as? RecordingState.Recording
        val packet = SyncPacket.LocationDeltaPacket(
            sequenceId = syncSeq.incrementAndGet(),
            timestampMs = fix.timestampMs,
            latitudeE6 = (fix.point.latitude * 1_000_000.0).toLong(),
            longitudeE6 = (fix.point.longitude * 1_000_000.0).toLong(),
            isDelta = false,
            altitudeMeters = fix.point.altitudeMeters?.roundToInt(),
            accuracyDecimeters = (fix.accuracyMeters * 10f).roundToInt(),
            speedCms = fix.speedMps?.let { (it * 100f).roundToInt() },
            bearingDegrees = fix.bearingDegrees?.roundToInt(),
            isRecording = rec != null && !rec.isPaused,
            totalDistanceMeters = rec?.distanceMeters?.roundToInt() ?: 0
        )
        wearSync.sendPacket(packet)
    }

    private fun handleWatchCommand(command: SyncPacket.ControlCommandPacket.Command) {
        when (command) {
            SyncPacket.ControlCommandPacket.Command.START_RECORDING -> startRecording()
            SyncPacket.ControlCommandPacket.Command.PAUSE_RECORDING -> togglePauseRecording()
            SyncPacket.ControlCommandPacket.Command.RESUME_RECORDING -> togglePauseRecording()
            SyncPacket.ControlCommandPacket.Command.STOP_RECORDING -> stopRecording()
            SyncPacket.ControlCommandPacket.Command.ADD_WAYPOINT_HERE -> addWaypointAtCurrentLocation()
            SyncPacket.ControlCommandPacket.Command.REQUEST_SYNC_SNAPSHOT -> {
                _uiState.value.currentLocation?.let { fix ->
                    viewModelScope.launch {
                        pushFixToWatchIfConnected(fix)
                        wearSync.sendNearbyPois(_uiState.value.waypoints, fix.point, 5_000.0)
                    }
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            SensorManager.getOrientation(rotationMatrix, orientationAngles)
            val azimuthDeg = ((Math.toDegrees(orientationAngles[0].toDouble()) + 360.0) % 360.0).toFloat()
            _uiState.update { it.copy(headingDegrees = azimuthDeg) }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onCleared() {
        locationJob?.cancel()
        trafficRefreshJob?.cancel()
        sensorManager.unregisterListener(this)
        super.onCleared()
    }

    companion object {
        private const val TRAFFIC_REFRESH_INTERVAL_MS = 120_000L
    }
}
