package com.offlinemaps.phone.ui.map

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlinemaps.core.contract.InstallProgress
import com.offlinemaps.core.contract.LocationProvider
import com.offlinemaps.core.contract.OfflineMapRepository
import com.offlinemaps.core.contract.OfflinePlaceIndexRepository
import com.offlinemaps.core.contract.OfflineRouter
import com.offlinemaps.core.contract.RecordingState
import com.offlinemaps.core.contract.RouteCacheRepository
import com.offlinemaps.core.contract.TrackRecorder
import com.offlinemaps.core.contract.WearSyncTransport
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.geo.OffRouteDetector
import com.offlinemaps.core.geo.RoadSpeedLimitInfo
import com.offlinemaps.core.geo.RouteCorridorMatcher
import com.offlinemaps.core.geo.RulerCalculator
import com.offlinemaps.core.geo.SpeedCameraAlert
import com.offlinemaps.core.geo.SpeedCameraAlertDetector
import com.offlinemaps.core.geo.SpeedLimitEvaluator
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.CachedPlace
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.GnssStatusInfo
import com.offlinemaps.core.model.LocationFix
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.PowerProfile
import com.offlinemaps.core.model.RegionStatus
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.model.SavedPlaceSlot
import com.offlinemaps.core.model.SavedRoute
import com.offlinemaps.core.model.SearchHistoryEntry
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.sync.SyncConnectionState
import com.offlinemaps.core.sync.SyncPacket
import com.offlinemaps.data.location.LocationTrackingService
import com.offlinemaps.data.repository.LocalRoadGraphStore
import com.offlinemaps.phone.gpx.GpxSharer
import com.offlinemaps.phone.map.AreaDownloadEvent
import com.offlinemaps.phone.map.MapLayerStyle
import com.offlinemaps.phone.map.MapLibreAreaDownloader
import com.offlinemaps.phone.nav.VoiceNavigator
import com.offlinemaps.phone.places.AlongRouteCategory
import com.offlinemaps.phone.places.MapPlace
import com.offlinemaps.phone.places.NominatimPlaceSearcher
import com.offlinemaps.phone.places.OverpassPoiLoader
import com.offlinemaps.phone.places.PlaceCategoryMapper
import com.offlinemaps.phone.places.PlaceDetails
import com.offlinemaps.phone.places.PlaceDetailsCodec
import com.offlinemaps.phone.places.PlaceFilterGroup
import com.offlinemaps.phone.places.PlacePhotoResolver
import com.offlinemaps.phone.places.RoadGraphDownloadProgress
import com.offlinemaps.phone.places.RouteSpeedCameraLoader
import com.offlinemaps.phone.traffic.TrafficConfig
import com.offlinemaps.phone.traffic.TrafficPreferences
import com.offlinemaps.phone.traffic.TrafficProviderMode
import com.offlinemaps.phone.ui.saved.SavedNavigationBus
import com.offlinemaps.phone.ui.saved.SavedNavigationEvent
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
    val trafficIncidentTileUrl: String? = null,
    val trafficRefreshToken: Int = 0,
    val selectedPlace: MapPlace? = null,
    val isEnrichingSelectedPlace: Boolean = false,
    val visibleMapPlaces: List<MapPlace> = emptyList(),
    val mapPois: List<MapPlace> = emptyList(),
    val selectedPoiFilter: PlaceFilterGroup = PlaceFilterGroup.ALL,
    val isLoadingMapPois: Boolean = false,
    val searchQuery: String = "",
    val isSearchOverlayOpen: Boolean = false,
    val onlineSearchResults: List<MapPlace> = emptyList(),
    val offlineSearchResults: List<MapPlace> = emptyList(),
    val searchHistory: List<SearchHistoryEntry> = emptyList(),
    val isSearchingOnline: Boolean = false,
    val previewRoute: OfflineRoute? = null,
    val routeAlternatives: List<OfflineRoute> = emptyList(),
    val selectedRouteIndex: Int = 0,
    val routeViaPoints: List<MapPlace> = emptyList(),
    val routeSpeedCameras: List<Waypoint> = emptyList(),
    val alongRouteCategory: AlongRouteCategory? = null,
    val alongRouteResults: List<Pair<MapPlace, Double>> = emptyList(),
    val isLoadingAlongRoute: Boolean = false,
    val offlineRoadNodesCount: Int = 0,
    val offlineRoadEdgesCount: Int = 0,
    val offlineRoadGraphBytes: Long = 0L,
    val roadGraphDownloadProgress: RoadGraphDownloadProgress? = null,
    val cachedRoutes: List<SavedRoute> = emptyList(),
    val selectedRoutingProfile: RoutingProfile = RoutingProfile.CAR,
    val isNavigatingRoute: Boolean = false,
    val mapLayerStyle: MapLayerStyle = MapLayerStyle.SCHEME,
    val isNightMap: Boolean = false,
    val isVoiceMuted: Boolean = false,
    val isRulerMode: Boolean = false,
    val rulerPoints: List<GeoPoint> = emptyList(),
    val homeSlot: CachedPlace? = null,
    val workSlot: CachedPlace? = null,
    val parkingSlot: CachedPlace? = null,
    val speedCameraAlert: SpeedCameraAlert? = null,
    val roadSpeedLimit: RoadSpeedLimitInfo? = null,
    val speedLimitToleranceKmh: Int = 15,
    val speedKmh: Int = 0,
    val lastGpxMessage: String? = null,
    val followUser: Boolean = true,
    val recenterTrigger: Int = 0,
    val pendingCameraTarget: GeoPoint? = null,
    val pendingCameraTrigger: Int = 0
) {
    val rulerDistanceMeters: Double
        get() = RulerCalculator.totalDistanceMeters(rulerPoints)
}

@HiltViewModel
class MapViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val locationProvider: LocationProvider,
    private val trackRecorder: TrackRecorder,
    private val mapRepository: OfflineMapRepository,
    private val offlineRouter: OfflineRouter,
    private val routeCache: RouteCacheRepository,
    private val placeIndex: OfflinePlaceIndexRepository,
    private val placeSearcher: NominatimPlaceSearcher,
    private val overpassPoiLoader: OverpassPoiLoader,
    private val speedCameraLoader: RouteSpeedCameraLoader,
    private val roadGraphStore: LocalRoadGraphStore,
    private val savedNavigationBus: SavedNavigationBus,
    private val photoResolver: PlacePhotoResolver,
    private val voiceNavigator: VoiceNavigator,
    private val areaDownloader: MapLibreAreaDownloader,
    private val trafficPreferences: TrafficPreferences,
    private val wearSync: WearSyncTransport
) : ViewModel(), SensorEventListener {

    private val navPrefs = context.getSharedPreferences("nav_prefs", Context.MODE_PRIVATE)
    private val initialTraffic = trafficPreferences.load()
    private val _uiState = MutableStateFlow(
        MapUiState(
            trafficConfig = initialTraffic,
            trafficTileUrl = initialTraffic.resolveTileUrlTemplate(),
            trafficIncidentTileUrl = initialTraffic.resolveIncidentTileUrlTemplate(),
            speedLimitToleranceKmh = navPrefs.getInt("speed_limit_tolerance_kmh", 15)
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
    private var poiLoadJob: Job? = null
    private var enrichPlaceJob: Job? = null
    private var searchJob: Job? = null
    private var camerasLoadJob: Job? = null
    private var alongRouteJob: Job? = null
    private var roadGraphDownloadJob: Job? = null
    private var lastFetchedPoiCenter: GeoPoint? = null
    private var lastOffRouteRerouteMs: Long = 0L
    private var lastSpeedWarningMs: Long = 0L

    init {
        viewModelScope.launch {
            placeIndex.purgeSpeedCameras()
        }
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
            routeCache.observeCachedRoutes().collect { list ->
                _uiState.update { it.copy(cachedRoutes = list) }
            }
        }
        viewModelScope.launch {
            val stats = roadGraphStore.getDetailedStats()
            _uiState.update {
                it.copy(
                    offlineRoadNodesCount = stats.nodesCount,
                    offlineRoadEdgesCount = stats.edgesCount,
                    offlineRoadGraphBytes = stats.fileSizeBytes
                )
            }
        }
        viewModelScope.launch {
            savedNavigationBus.events.collect { event ->
                when (event) {
                    is SavedNavigationEvent.ShowPlace -> {
                        selectPlace(event.place)
                        _uiState.update {
                            it.copy(
                                pendingCameraTarget = event.place.point,
                                pendingCameraTrigger = it.pendingCameraTrigger + 1
                            )
                        }
                    }
                    is SavedNavigationEvent.OpenCachedRoute -> {
                        val saved = event.savedRoute
                        val dest = MapPlace(
                            id = "cached_${saved.id}",
                            name = saved.destinationName,
                            categoryKey = "poi",
                            categoryLabelRu = "Кэшированный маршрут",
                            filterGroup = PlaceFilterGroup.SAVED,
                            point = saved.destination,
                            isSavedWaypoint = true
                        )
                        _uiState.update {
                            it.copy(
                                selectedPlace = dest,
                                previewRoute = saved.route,
                                routeAlternatives = listOf(saved.route),
                                selectedRouteIndex = 0,
                                selectedRoutingProfile = saved.profile,
                                pendingCameraTarget = saved.destination,
                                pendingCameraTrigger = it.pendingCameraTrigger + 1
                            )
                        }
                        refreshRouteCameras(saved.route)
                    }
                }
            }
        }
        viewModelScope.launch {
            // Restore active cached route automatically on launch (works 100% offline!).
            routeCache.observeActiveRoute().collect { active ->
                if (active != null && _uiState.value.previewRoute == null) {
                    _uiState.update {
                        it.copy(
                            previewRoute = active.route,
                            routeAlternatives = listOf(active.route),
                            selectedRouteIndex = 0,
                            selectedRoutingProfile = active.profile,
                            selectedPlace = MapPlace(
                                id = "cached_${active.id}",
                                name = active.destinationName,
                                categoryKey = "poi",
                                categoryLabelRu = "Кэшированный маршрут",
                                filterGroup = PlaceFilterGroup.SAVED,
                                point = active.destination,
                                isSavedWaypoint = true
                            )
                        )
                    }
                    refreshRouteCameras(active.route)
                }
            }
        }
        viewModelScope.launch {
            placeIndex.observeSearchHistory().collect { history ->
                _uiState.update { it.copy(searchHistory = history) }
            }
        }
        viewModelScope.launch {
            placeIndex.observeSlot(SavedPlaceSlot.HOME).collect { home ->
                _uiState.update { it.copy(homeSlot = home) }
            }
        }
        viewModelScope.launch {
            placeIndex.observeSlot(SavedPlaceSlot.WORK).collect { work ->
                _uiState.update { it.copy(workSlot = work) }
            }
        }
        viewModelScope.launch {
            placeIndex.observeSlot(SavedPlaceSlot.PARKING).collect { parking ->
                _uiState.update { it.copy(parkingSlot = parking) }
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

    fun setMapLayerStyle(style: MapLayerStyle) {
        _uiState.update {
            val isNight = style == MapLayerStyle.NIGHT
            it.copy(
                mapLayerStyle = style,
                isNightMap = isNight,
                trafficTileUrl = it.trafficConfig.resolveTileUrlTemplate(isNightMap = isNight),
                lastGpxMessage = "Слой карты: ${style.labelRu}"
            )
        }
    }

    fun downloadOfflineRoadGraphHere(bounds: BoundingBox) {
        viewModelScope.launch {
            _uiState.update { it.copy(lastGpxMessage = "Загрузка графа дорог…") }
            val added = overpassPoiLoader.downloadRoadGraphArea(bounds)
            val stats = roadGraphStore.getDetailedStats()
            _uiState.update {
                it.copy(
                    offlineRoadNodesCount = stats.nodesCount,
                    offlineRoadEdgesCount = stats.edgesCount,
                    offlineRoadGraphBytes = stats.fileSizeBytes,
                    lastGpxMessage = if (added > 0) {
                        "Добавлено $added уч. дорог (всего ${stats.edgesCount} для офлайн-маршрутов)"
                    } else {
                        "Граф дорог актуален или нет сети (всего ${stats.edgesCount} уч.)"
                    }
                )
            }
        }
    }

    fun downloadCityRoadGraph(center: GeoPoint) {
        roadGraphDownloadJob?.cancel()
        roadGraphDownloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    roadGraphDownloadProgress = RoadGraphDownloadProgress(0, 1, 0, "Дороги города"),
                    lastGpxMessage = "Загрузка дорожного графа города…"
                )
            }
            val added = try {
                overpassPoiLoader.downloadCityRoadGraph(center) { prog ->
                    _uiState.update { it.copy(roadGraphDownloadProgress = prog) }
                }
            } finally {
                _uiState.update { it.copy(roadGraphDownloadProgress = null) }
            }
            val stats = roadGraphStore.getDetailedStats()
            _uiState.update {
                it.copy(
                    offlineRoadNodesCount = stats.nodesCount,
                    offlineRoadEdgesCount = stats.edgesCount,
                    offlineRoadGraphBytes = stats.fileSizeBytes,
                    lastGpxMessage = if (added > 0) {
                        "Город загружен: +$added уч. (всего ${stats.edgesCount} уч.)"
                    } else {
                        "Новые дороги не добавлены (всего ${stats.edgesCount} уч.)"
                    }
                )
            }
        }
    }

    fun downloadActiveRouteCorridorRoads() {
        val route = _uiState.value.previewRoute ?: return
        roadGraphDownloadJob?.cancel()
        roadGraphDownloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    roadGraphDownloadProgress = RoadGraphDownloadProgress(0, 1, 0, "Коридор маршрута"),
                    lastGpxMessage = "Загрузка дорог вдоль маршрута…"
                )
            }
            val added = try {
                overpassPoiLoader.downloadCorridorRoadGraph(route) { prog ->
                    _uiState.update { it.copy(roadGraphDownloadProgress = prog) }
                }
            } finally {
                _uiState.update { it.copy(roadGraphDownloadProgress = null) }
            }
            val stats = roadGraphStore.getDetailedStats()
            _uiState.update {
                it.copy(
                    offlineRoadNodesCount = stats.nodesCount,
                    offlineRoadEdgesCount = stats.edgesCount,
                    offlineRoadGraphBytes = stats.fileSizeBytes,
                    lastGpxMessage = if (added > 0) {
                        "Коридор загружен: +$added уч. (всего ${stats.edgesCount} уч.)"
                    } else {
                        "Коридор актуален или нет сети (всего ${stats.edgesCount} уч.)"
                    }
                )
            }
        }
    }

    fun clearOfflineRoadGraph() {
        viewModelScope.launch {
            roadGraphStore.clearGraph()
            _uiState.update {
                it.copy(
                    offlineRoadNodesCount = 0,
                    offlineRoadEdgesCount = 0,
                    offlineRoadGraphBytes = 0L,
                    roadSpeedLimit = null,
                    lastGpxMessage = "Кэш офлайн-дорог очищен"
                )
            }
        }
    }

    fun cycleSpeedLimitTolerance() {
        val next = when (_uiState.value.speedLimitToleranceKmh) {
            0 -> 10
            10 -> 15
            15 -> 20
            else -> 0
        }
        navPrefs.edit().putInt("speed_limit_tolerance_kmh", next).apply()
        _uiState.update {
            it.copy(
                speedLimitToleranceKmh = next,
                lastGpxMessage = "Порог превышения: +$next км/ч"
            )
        }
    }

    fun toggleNightMap() {
        val next = if (_uiState.value.mapLayerStyle == MapLayerStyle.NIGHT) {
            MapLayerStyle.SCHEME
        } else {
            MapLayerStyle.NIGHT
        }
        setMapLayerStyle(next)
    }

    fun toggleVoiceMute() {
        val muted = voiceNavigator.toggleMute()
        _uiState.update {
            it.copy(
                isVoiceMuted = muted,
                lastGpxMessage = if (muted) "Голосовые подсказки выключены" else "Голосовые подсказки включены"
            )
        }
    }

    fun toggleRulerMode() {
        _uiState.update {
            val next = !it.isRulerMode
            it.copy(
                isRulerMode = next,
                rulerPoints = if (next) it.rulerPoints else emptyList(),
                lastGpxMessage = if (next) "Линейка: нажимайте точки на карте" else null
            )
        }
    }

    fun addRulerPoint(point: GeoPoint) {
        _uiState.update { it.copy(rulerPoints = it.rulerPoints + point) }
    }

    fun undoRulerPoint() {
        _uiState.update { it.copy(rulerPoints = it.rulerPoints.dropLast(1)) }
    }

    fun clearRuler() {
        _uiState.update { it.copy(rulerPoints = emptyList()) }
    }

    fun saveSlotAtCurrentOrSelected(slot: SavedPlaceSlot) {
        val target = _uiState.value.selectedPlace?.point ?: _uiState.value.currentLocation?.point
        if (target == null) {
            _uiState.update { it.copy(lastGpxMessage = "Нет координат для сохранения") }
            return
        }
        val name = when (slot) {
            SavedPlaceSlot.HOME -> _uiState.value.selectedPlace?.name ?: "Дом"
            SavedPlaceSlot.WORK -> _uiState.value.selectedPlace?.name ?: "Работа"
            SavedPlaceSlot.PARKING -> "Моя парковка"
        }
        viewModelScope.launch {
            placeIndex.saveSlot(slot, name, target)
            val msg = when (slot) {
                SavedPlaceSlot.HOME -> "«Дом» сохранён"
                SavedPlaceSlot.WORK -> "«Работа» сохранена"
                SavedPlaceSlot.PARKING -> "Место парковки сохранено"
            }
            _uiState.update { it.copy(lastGpxMessage = msg) }
        }
    }

    fun navigateToSlot(slot: SavedPlaceSlot) {
        val saved = when (slot) {
            SavedPlaceSlot.HOME -> _uiState.value.homeSlot
            SavedPlaceSlot.WORK -> _uiState.value.workSlot
            SavedPlaceSlot.PARKING -> _uiState.value.parkingSlot
        }
        if (saved == null) {
            _uiState.update { it.copy(lastGpxMessage = "Сначала сохраните это место") }
            return
        }
        val place = MapPlace(
            id = saved.id,
            name = saved.name,
            categoryKey = saved.categoryKey,
            categoryLabelRu = saved.categoryLabelRu,
            filterGroup = PlaceFilterGroup.SAVED,
            point = saved.point,
            subtitle = saved.subtitle,
            isSavedWaypoint = true
        )
        selectPlace(place)
        buildOfflineRouteTo(place)
    }

    fun addSpeedCameraHere(fallbackPoint: GeoPoint?) {
        val point = _uiState.value.currentLocation?.point ?: fallbackPoint ?: return
        viewModelScope.launch {
            trackRecorder.addWaypoint(
                name = "Камера скорости",
                description = "Офлайн-предупреждение",
                point = point,
                category = "speed_camera"
            ).onSuccess {
                val msg = if (_uiState.value.previewRoute != null) {
                    "Камера скорости добавлена"
                } else {
                    "Камера скорости добавлена (отображается при маршруте)"
                }
                _uiState.update { it.copy(lastGpxMessage = msg) }
            }
        }
    }

    fun toggleTraffic() {
        val current = _uiState.value.trafficConfig
        val updated = current.copy(isEnabled = !current.isEnabled)
        trafficPreferences.save(updated)
        val tileUrl = updated.resolveTileUrlTemplate(isNightMap = _uiState.value.isNightMap)
        val incidentUrl = updated.resolveIncidentTileUrlTemplate()
        _uiState.update {
            it.copy(
                trafficConfig = updated,
                trafficTileUrl = tileUrl,
                trafficIncidentTileUrl = incidentUrl,
                trafficRefreshToken = it.trafficRefreshToken + 1,
                lastGpxMessage = when {
                    !updated.isEnabled -> "Слой пробок выключен"
                    tileUrl != null -> "Онлайн-пробки включены"
                    else -> "Живые пробки не подключены — добавьте ключ TomTom / XYZ в настройках (⚙)"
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
        val tileUrl = updated.resolveTileUrlTemplate(isNightMap = _uiState.value.isNightMap)
        val incidentUrl = updated.resolveIncidentTileUrlTemplate()
        _uiState.update {
            it.copy(
                trafficConfig = updated,
                trafficTileUrl = tileUrl,
                trafficIncidentTileUrl = incidentUrl,
                trafficRefreshToken = it.trafficRefreshToken + 1,
                lastGpxMessage = if (tileUrl != null) "Источник пробок обновлён" else "Режим локальных отметок"
            )
        }
        syncTrafficRefreshLoop()
    }

    suspend fun testTomTomApiKey(key: String): Result<Unit> = trafficPreferences.validateTomTomKey(key)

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

    fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun onAppResumed() {
        if (hasLocationPermission() && _uiState.value.gnssStatus.constellationsOrEmpty().total == 0) {
            restartLocationUpdates()
        }
    }

    fun onGnssBannerTapped() {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val gpsEnabled = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        val fine = hasFineLocationPermission()
        when {
            !fine -> _uiState.update {
                it.copy(lastGpxMessage = "Для спутников нужно разрешение «Точное местоположение» в настройках приложения")
            }
            !gpsEnabled -> _uiState.update {
                it.copy(lastGpxMessage = "Включите геолокацию (GPS) в настройках телефона")
            }
            else -> {
                val counts = _uiState.value.gnssStatus.constellationsOrEmpty()
                if (counts.total == 0) {
                    restartLocationUpdates()
                    _uiState.update {
                        it.copy(
                            lastGpxMessage = "Перезапущен поиск спутников (1 Гц). В помещении сигнал слабый — проверьте у окна или на улице"
                        )
                    }
                } else {
                    val summary = counts.formatShortRu().ifEmpty { "всего ${counts.total}" }
                    _uiState.update {
                        it.copy(lastGpxMessage = "Видимые спутники: $summary")
                    }
                }
            }
        }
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
                    val speedKmh = ((fix.speedMps ?: 0f) * 3.6f).roundToInt().coerceAtLeast(0)
                    val cameraAlert = if (_uiState.value.previewRoute != null) {
                        SpeedCameraAlertDetector.findNearestAlert(
                            currentPoint = fix.point,
                            waypoints = _uiState.value.waypoints + _uiState.value.routeSpeedCameras
                        )
                    } else {
                        null
                    }
                    if (cameraAlert != null && _uiState.value.isNavigatingRoute) {
                        voiceNavigator.speak("Впереди камера скорости через ${cameraAlert.distanceMeters.roundToInt()} метров")
                    }
                    val limitInfo = SpeedLimitEvaluator.findCurrentLimit(
                        point = fix.point,
                        graph = roadGraphStore.getGraph(),
                        speedKmh = speedKmh,
                        toleranceKmh = _uiState.value.speedLimitToleranceKmh
                    )
                    val nowMs = System.currentTimeMillis()
                    if (limitInfo?.isExceeding == true &&
                        (_uiState.value.isNavigatingRoute || speedKmh >= 25) &&
                        nowMs - lastSpeedWarningMs > 20_000L
                    ) {
                        lastSpeedWarningMs = nowMs
                        voiceNavigator.speak("Превышение скорости. Ограничение ${limitInfo.limitKmh}")
                    }
                    _uiState.update {
                        it.copy(
                            currentLocation = fix,
                            speedKmh = speedKmh,
                            speedCameraAlert = cameraAlert,
                            roadSpeedLimit = limitInfo
                        )
                    }
                    handleNavigationTick(fix, speedKmh)
                    pushFixToWatchIfConnected(fix)
                }
        }
    }

    private suspend fun handleNavigationTick(fix: LocationFix, speedKmh: Int) {
        val state = _uiState.value
        val route = state.previewRoute ?: return
        if (!state.isNavigatingRoute) return

        val nextStep = route.steps.firstOrNull()
        val distToTurn = nextStep?.let { GeoMath.distanceMeters(fix.point, it.location).roundToInt() } ?: 0

        if (state.wearSyncState == SyncConnectionState.CONNECTED_BLUETOOTH && nextStep != null) {
            wearSync.sendPacket(
                SyncPacket.NavigationTurnPacket(
                    sequenceId = syncSeq.incrementAndGet(),
                    timestampMs = fix.timestampMs,
                    instruction = nextStep.instruction,
                    distanceToTurnMeters = distToTurn,
                    totalRemainingMeters = route.totalDistanceMeters.roundToInt(),
                    etaMinutes = (route.estimatedDurationSeconds / 60L).toInt().coerceAtLeast(1),
                    maneuverDirection = "straight",
                    speedKmh = speedKmh,
                    shouldVibrate = distToTurn in 1..150
                )
            )
        }

        // Auto-reroute when deviating > 45 m from a real road route.
        val now = System.currentTimeMillis()
        if (!route.isFallbackStraightLine &&
            now - lastOffRouteRerouteMs > REROUTE_COOLDOWN_MS &&
            OffRouteDetector.isOffRoute(fix.point, route.geometry, thresholdMeters = 45.0)
        ) {
            lastOffRouteRerouteMs = now
            state.selectedPlace?.let { dest ->
                voiceNavigator.speak("Вы сошли с маршрута. Перестраиваю.", force = true)
                buildOfflineRouteTo(dest, state.selectedRoutingProfile)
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

    fun shareActiveOrLatestTrackGpx() {
        viewModelScope.launch {
            val activeId = (_uiState.value.recordingState as? RecordingState.Recording)?.trackId
            val targetId = activeId
            if (targetId == null) {
                _uiState.update { it.copy(lastGpxMessage = "Во время записи нажмите ещё раз для экспорта GPX") }
                return@launch
            }
            trackRecorder.exportTrackToGpx(targetId)
                .onSuccess { xml ->
                    val name = (_uiState.value.recordingState as? RecordingState.Recording)?.trackName ?: "track"
                    GpxSharer.shareGpx(context, name, xml)
                        .onFailure { err ->
                            _uiState.update { it.copy(lastGpxMessage = "Ошибка шаринга: ${err.message}") }
                        }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(lastGpxMessage = "Ошибка экспорта: ${err.message}") }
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

    fun setSelectedPoiFilter(group: PlaceFilterGroup) {
        _uiState.update { it.copy(selectedPoiFilter = group) }
    }

    suspend fun loadPlacePhoto(url: String): Bitmap? = photoResolver.loadBitmap(url)

    fun selectPlace(place: MapPlace) {
        enrichPlaceJob?.cancel()
        val rawDetails = PlaceDetailsCodec.decodeFromSubtitle(place.subtitle)
        val isStaleBadPhoto = !place.isSavedWaypoint &&
            !PlacePhotoResolver.isLandmarkCategory(place.categoryKey) &&
            rawDetails.photoUrl?.let { url ->
                url.contains("wikimedia.org", ignoreCase = true) ||
                    url.contains("wikipedia.org", ignoreCase = true)
            } == true
        val initialDetails = if (isStaleBadPhoto) rawDetails.copy(photoUrl = null) else rawDetails
        val sanitizedPlace = if (isStaleBadPhoto) {
            place.copy(subtitle = PlaceDetailsCodec.encodeToSubtitle(initialDetails))
        } else {
            place
        }
        _uiState.update { it.copy(selectedPlace = sanitizedPlace, isEnrichingSelectedPlace = false) }

        val needsEnrichment = !sanitizedPlace.isSavedWaypoint && (
            initialDetails.address.isNullOrBlank() ||
                initialDetails.website.isNullOrBlank() ||
                initialDetails.photoUrl.isNullOrBlank() ||
                sanitizedPlace.name == "Точка на карте" ||
                sanitizedPlace.name.startsWith("Дом ")
            )
        if (!needsEnrichment) return

        enrichPlaceJob = viewModelScope.launch {
            _uiState.update { it.copy(isEnrichingSelectedPlace = true) }
            try {
                var activeSelectionId = sanitizedPlace.id
                var merged = sanitizedPlace
                var details = initialDetails
                var websiteFromBrandOnly = false
                val isGenericName = { name: String ->
                    name == "Точка на карте" || name.startsWith("Дом ")
                }

                // 1. Tiny exact OSM 0.6 lookup to recover website, VK/Telegram, hours, phone, image, wikidata.
                var wikidataId: String? = null
                var brandWikidataId: String? = null
                if (details.website.isNullOrBlank() || details.photoUrl.isNullOrBlank() ||
                    details.address.isNullOrBlank() || details.openingHours.isNullOrBlank() ||
                    details.phone.isNullOrBlank() || isGenericName(merged.name)
                ) {
                    val exact = overpassPoiLoader.findExactPlaceNear(sanitizedPlace.point, sanitizedPlace.name)
                    if (exact != null) {
                        wikidataId = exact.wikidataId
                        brandWikidataId = exact.brandWikidataId
                        val exactDetails = PlaceDetailsCodec.decodeFromSubtitle(exact.place.subtitle)
                        details = PlaceDetails(
                            address = details.address ?: exactDetails.address,
                            openingHours = details.openingHours ?: exactDetails.openingHours,
                            phone = details.phone ?: exactDetails.phone,
                            website = details.website ?: exactDetails.website,
                            photoUrl = details.photoUrl ?: exactDetails.photoUrl,
                            extra = details.extra ?: exactDetails.extra
                        )
                        val updatedSubtitle = PlaceDetailsCodec.encodeToSubtitle(details)
                        val useExactIdentity = isGenericName(merged.name)
                        merged = if (useExactIdentity) {
                            exact.place.copy(point = sanitizedPlace.point, subtitle = updatedSubtitle ?: exact.place.subtitle)
                        } else {
                            merged.copy(
                                subtitle = updatedSubtitle ?: merged.subtitle,
                                categoryLabelRu = if (merged.categoryLabelRu == "Место") exact.place.categoryLabelRu else merged.categoryLabelRu
                            )
                        }
                        if (_uiState.value.selectedPlace?.id == activeSelectionId) {
                            activeSelectionId = merged.id
                            _uiState.update { it.copy(selectedPlace = merged) }
                        }
                    }
                }

                // 2. Exact `wikidata` gives both website & photo; `brand:wikidata` gives ONLY website (never another branch's photo).
                if (wikidataId != null && (details.website.isNullOrBlank() || details.photoUrl.isNullOrBlank())) {
                    val (wikiSite, wikiPhoto) = photoResolver.resolveWikidataWebsiteAndPhoto(wikidataId)
                    if (!wikiSite.isNullOrBlank() || !wikiPhoto.isNullOrBlank()) {
                        details = details.copy(
                            website = details.website ?: wikiSite,
                            photoUrl = details.photoUrl ?: wikiPhoto
                        )
                        val updatedSubtitle = PlaceDetailsCodec.encodeToSubtitle(details)
                        merged = merged.copy(subtitle = updatedSubtitle ?: merged.subtitle)
                        if (_uiState.value.selectedPlace?.id == activeSelectionId) {
                            activeSelectionId = merged.id
                            _uiState.update { it.copy(selectedPlace = merged) }
                        }
                    }
                } else if (brandWikidataId != null && details.website.isNullOrBlank()) {
                    val brandSite = photoResolver.resolveWikidataWebsiteOnly(brandWikidataId)
                    if (!brandSite.isNullOrBlank()) {
                        websiteFromBrandOnly = true
                        details = details.copy(website = brandSite)
                        val updatedSubtitle = PlaceDetailsCodec.encodeToSubtitle(details)
                        merged = merged.copy(subtitle = updatedSubtitle ?: merged.subtitle)
                        if (_uiState.value.selectedPlace?.id == activeSelectionId) {
                            activeSelectionId = merged.id
                            _uiState.update { it.copy(selectedPlace = merged) }
                        }
                    }
                }

                // 3. Nominatim reverse lookup if address is still missing or name is still generic.
                if (details.address.isNullOrBlank() || isGenericName(merged.name)) {
                    val enriched = placeSearcher.reverseLookup(sanitizedPlace.point)
                    if (enriched != null) {
                        val enrichedDetails = PlaceDetailsCodec.decodeFromSubtitle(enriched.subtitle)
                        details = PlaceDetails(
                            address = enrichedDetails.address ?: details.address,
                            openingHours = details.openingHours ?: enrichedDetails.openingHours,
                            phone = details.phone ?: enrichedDetails.phone,
                            website = details.website ?: enrichedDetails.website,
                            photoUrl = details.photoUrl ?: enrichedDetails.photoUrl,
                            extra = details.extra ?: enrichedDetails.extra
                        )
                        val updatedSubtitle = PlaceDetailsCodec.encodeToSubtitle(details)
                        merged = if (!isGenericName(merged.name)) {
                            merged.copy(
                                subtitle = updatedSubtitle ?: merged.subtitle,
                                categoryLabelRu = if (merged.categoryLabelRu == "Место") enriched.categoryLabelRu else merged.categoryLabelRu
                            )
                        } else {
                            enriched.copy(point = sanitizedPlace.point, subtitle = updatedSubtitle ?: enriched.subtitle)
                        }
                        if (_uiState.value.selectedPlace?.id == activeSelectionId) {
                            activeSelectionId = merged.id
                            _uiState.update { it.copy(selectedPlace = merged) }
                        }
                    }
                }

                // 4. Resolve photo (skipping og:image for brand-only URLs and Wikipedia/Commons for non-landmarks).
                if (details.photoUrl.isNullOrBlank()) {
                    val resolvedPhoto = photoResolver.resolvePhotoUrl(
                        place = merged,
                        details = details,
                        allowWebsiteOgImage = !websiteFromBrandOnly
                    )
                    if (!resolvedPhoto.isNullOrBlank()) {
                        details = details.copy(photoUrl = resolvedPhoto)
                        val updatedSubtitle = PlaceDetailsCodec.encodeToSubtitle(details)
                        merged = merged.copy(subtitle = updatedSubtitle)
                        if (_uiState.value.selectedPlace?.id == activeSelectionId) {
                            activeSelectionId = merged.id
                            _uiState.update { it.copy(selectedPlace = merged) }
                        }
                    }
                }

                if (merged != place && merged.categoryKey != "speed_camera") {
                    placeIndex.indexPlaces(
                        listOf(
                            CachedPlace(
                                id = merged.id,
                                name = merged.name,
                                categoryKey = merged.categoryKey,
                                categoryLabelRu = merged.categoryLabelRu,
                                point = merged.point,
                                subtitle = merged.subtitle
                            )
                        )
                    )
                }
            } finally {
                _uiState.update { it.copy(isEnrichingSelectedPlace = false) }
            }
        }
    }

    fun clearSelectedPlace() {
        enrichPlaceJob?.cancel()
        camerasLoadJob?.cancel()
        alongRouteJob?.cancel()
        viewModelScope.launch { routeCache.clearActiveRoute() }
        _uiState.update {
            it.copy(
                selectedPlace = null,
                isEnrichingSelectedPlace = false,
                previewRoute = null,
                routeAlternatives = emptyList(),
                selectedRouteIndex = 0,
                routeViaPoints = emptyList(),
                routeSpeedCameras = emptyList(),
                alongRouteCategory = null,
                alongRouteResults = emptyList(),
                isLoadingAlongRoute = false,
                isNavigatingRoute = false,
                speedCameraAlert = null
            )
        }
    }

    fun indexRenderedVectorPois(places: List<MapPlace>) {
        if (places.isEmpty()) return
        val existing = _uiState.value.mapPois
        val fresh = places.filter { vec ->
            existing.none { cached ->
                cached.name.equals(vec.name, ignoreCase = true) &&
                    GeoMath.distanceMeters(cached.point, vec.point) < 40.0
            }
        }
        if (fresh.isEmpty()) return
        viewModelScope.launch {
            placeIndex.indexPlaces(
                fresh.map {
                    CachedPlace(
                        id = if (it.id.startsWith("ovp_") || it.id.startsWith("osm_")) it.id else "vec_${it.id}",
                        name = it.name,
                        categoryKey = it.categoryKey,
                        categoryLabelRu = it.categoryLabelRu,
                        point = it.point,
                        subtitle = it.subtitle
                    )
                }
            )
        }
    }

    fun updateVisibleMapPlaces(places: List<MapPlace>) {
        _uiState.update { it.copy(visibleMapPlaces = places, onlineSearchResults = emptyList()) }
        indexRenderedVectorPois(places)
    }

    fun onViewportChanged(bounds: BoundingBox, zoom: Double, forceRefresh: Boolean = false) {
        viewModelScope.launch {
            val cached = placeIndex.getPlacesInBounds(bounds, limit = 300).map { it.toMapPlace() }
            if (cached.isNotEmpty() || _uiState.value.mapPois.isEmpty()) {
                _uiState.update { it.copy(mapPois = cached) }
            }
        }

        if (zoom < MIN_POI_FETCH_ZOOM && !forceRefresh) return
        val center = GeoPoint(
            latitude = (bounds.minLat + bounds.maxLat) / 2.0,
            longitude = (bounds.minLon + bounds.maxLon) / 2.0
        )
        val lastCenter = lastFetchedPoiCenter
        val movedEnough = lastCenter == null || GeoMath.distanceMeters(lastCenter, center) > POI_REFETCH_DISTANCE_METERS
        if (!forceRefresh && !movedEnough) return

        poiLoadJob?.cancel()
        poiLoadJob = viewModelScope.launch {
            if (!forceRefresh) delay(POI_FETCH_DEBOUNCE_MS)
            _uiState.update { it.copy(isLoadingMapPois = true) }
            try {
                val fetched = overpassPoiLoader.fetchPoisInBounds(bounds)
                if (fetched.isNotEmpty()) {
                    placeIndex.indexPlaces(
                        fetched.map {
                            CachedPlace(
                                id = it.id,
                                name = it.name,
                                categoryKey = it.categoryKey,
                                categoryLabelRu = it.categoryLabelRu,
                                point = it.point,
                                subtitle = it.subtitle
                            )
                        }
                    )
                    lastFetchedPoiCenter = center
                    val refreshed = placeIndex.getPlacesInBounds(bounds, limit = 300).map { it.toMapPlace() }
                    val (_, totalEdges) = roadGraphStore.getStats()
                    _uiState.update { it.copy(mapPois = refreshed, offlineRoadEdgesCount = totalEdges) }
                } else if (forceRefresh) {
                    _uiState.update {
                        it.copy(lastGpxMessage = "Новые места не найдены (офлайн или сервер недоступен)")
                    }
                }
            } finally {
                _uiState.update { it.copy(isLoadingMapPois = false) }
            }
        }
    }

    private fun CachedPlace.toMapPlace(): MapPlace = MapPlace(
        id = id,
        name = name,
        categoryKey = categoryKey,
        categoryLabelRu = categoryLabelRu,
        filterGroup = PlaceCategoryMapper.filterGroup(categoryKey, isSaved = slot != null),
        point = point,
        subtitle = subtitle,
        isSavedWaypoint = slot != null
    )

    fun openSearchOverlay(initialQuery: String = _uiState.value.searchQuery) {
        _uiState.update { it.copy(isSearchOverlayOpen = true, searchQuery = initialQuery) }
    }

    fun closeSearchOverlay() {
        _uiState.update { it.copy(isSearchOverlayOpen = false) }
    }

    fun clearSearchAndSelection() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                searchQuery = "",
                onlineSearchResults = emptyList(),
                offlineSearchResults = emptyList(),
                isSearchingOnline = false
            )
        }
        clearSelectedPlace()
    }

    fun recordSelectedSearchTerm(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        viewModelScope.launch { placeIndex.recordSearchQuery(clean) }
    }

    fun onSearchQueryChanged(query: String, biasPoint: GeoPoint?, bounds: BoundingBox?) {
        _uiState.update { it.copy(searchQuery = query) }
        val clean = query.trim()
        searchJob?.cancel()
        if (clean.length < 2) {
            _uiState.update {
                it.copy(
                    onlineSearchResults = emptyList(),
                    offlineSearchResults = emptyList(),
                    isSearchingOnline = false
                )
            }
            return
        }
        searchJob = viewModelScope.launch {
            val offlineHits = placeIndex.searchOffline(clean, limit = 25).map { it.toMapPlace() }
            _uiState.update { it.copy(offlineSearchResults = offlineHits) }

            delay(SEARCH_DEBOUNCE_MS)
            _uiState.update { it.copy(isSearchingOnline = true) }
            try {
                val onlineHits = placeSearcher.autocomplete(clean, biasPoint, bounds, limit = 10)
                if (onlineHits.isNotEmpty()) {
                    indexOnlinePlaces(onlineHits)
                }
                _uiState.update { it.copy(onlineSearchResults = onlineHits) }
            } finally {
                _uiState.update { it.copy(isSearchingOnline = false) }
            }
        }
    }

    fun submitSearch(query: String, biasPoint: GeoPoint?, bounds: BoundingBox?) {
        val clean = query.trim()
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        if (clean.length < 2) return

        searchJob = viewModelScope.launch {
            placeIndex.recordSearchQuery(clean)
            val offlineHits = placeIndex.searchOffline(clean, limit = 25).map { it.toMapPlace() }
            _uiState.update { it.copy(offlineSearchResults = offlineHits, isSearchingOnline = true) }
            try {
                val autoHits = placeSearcher.autocomplete(clean, biasPoint, bounds, limit = 12)
                val finalOnline = if (autoHits.size < 3) {
                    val extra = placeSearcher.search(clean, bounds, limit = 12)
                    (autoHits + extra).distinctBy { "${it.name.lowercase()}_${(it.point.latitude * 1000).toInt()}_${(it.point.longitude * 1000).toInt()}" }
                } else {
                    autoHits
                }
                if (finalOnline.isNotEmpty()) {
                    indexOnlinePlaces(finalOnline)
                }
                _uiState.update {
                    it.copy(
                        onlineSearchResults = finalOnline,
                        lastGpxMessage = if (offlineHits.isEmpty() && finalOnline.isEmpty()) "Ничего не найдено" else null
                    )
                }
            } finally {
                _uiState.update { it.copy(isSearchingOnline = false) }
            }
        }
    }

    fun searchPlacesHybrid(query: String, bounds: BoundingBox?) {
        submitSearch(query, _uiState.value.currentLocation?.point, bounds)
    }

    private suspend fun indexOnlinePlaces(places: List<MapPlace>) {
        placeIndex.indexPlaces(
            places.map {
                CachedPlace(
                    id = it.id,
                    name = it.name,
                    categoryKey = it.categoryKey,
                    categoryLabelRu = it.categoryLabelRu,
                    point = it.point,
                    subtitle = it.subtitle
                )
            }
        )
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
        profile: RoutingProfile = _uiState.value.selectedRoutingProfile,
        viaPoints: List<MapPlace> = _uiState.value.routeViaPoints
    ) {
        val origin = _uiState.value.currentLocation?.point
        if (origin == null) {
            _uiState.update { it.copy(lastGpxMessage = "Сначала дождитесь координат GPS для маршрута") }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    selectedRoutingProfile = profile,
                    selectedPlace = place,
                    routeViaPoints = viaPoints
                )
            }
            offlineRouter.calculateRouteAlternatives(
                origin = origin,
                destination = place.point,
                viaPoints = viaPoints.map { it.point },
                profile = profile
            )
                .onSuccess { alternatives ->
                    val route = alternatives.first()
                    routeCache.saveRoute(
                        destinationName = place.name,
                        origin = origin,
                        destination = place.point,
                        route = route,
                        markActive = true
                    )
                    val modeLabel = when {
                        route.isFallbackStraightLine -> "офлайн по прямой"
                        alternatives.size > 1 -> "вариантов: ${alternatives.size}"
                        else -> "по дорогам (кэш офлайн)"
                    }
                    _uiState.update {
                        it.copy(
                            selectedPlace = place,
                            previewRoute = route,
                            routeAlternatives = alternatives,
                            selectedRouteIndex = 0,
                            lastGpxMessage = "Маршрут: $modeLabel (${route.totalDistanceMeters.roundToInt()} м)"
                        )
                    }
                    refreshRouteCameras(route)
                }
                .onFailure { err ->
                    _uiState.update { it.copy(lastGpxMessage = "Ошибка маршрута: ${err.message}") }
                }
        }
    }

    fun selectAlternativeRoute(index: Int) {
        val alts = _uiState.value.routeAlternatives
        if (index !in alts.indices) return
        val chosen = alts[index]
        _uiState.update {
            it.copy(
                previewRoute = chosen,
                selectedRouteIndex = index
            )
        }
        refreshRouteCameras(chosen)
    }

    fun addViaPointToRoute(viaPlace: MapPlace) {
        val currentDest = _uiState.value.selectedPlace ?: return
        val currentVia = _uiState.value.routeViaPoints
        if (currentVia.any { it.id == viaPlace.id }) {
            _uiState.update { it.copy(lastGpxMessage = "«${viaPlace.name}» уже в маршруте") }
            return
        }
        val updatedVia = currentVia + viaPlace
        buildOfflineRouteTo(currentDest, _uiState.value.selectedRoutingProfile, updatedVia)
        _uiState.update { it.copy(lastGpxMessage = "Добавлен заезд: ${viaPlace.name}") }
    }

    fun removeViaPoint(index: Int) {
        val currentVia = _uiState.value.routeViaPoints
        if (index !in currentVia.indices) return
        val updatedVia = currentVia.filterIndexed { i, _ -> i != index }
        val currentDest = _uiState.value.selectedPlace ?: return
        buildOfflineRouteTo(currentDest, _uiState.value.selectedRoutingProfile, updatedVia)
    }

    private fun refreshRouteCameras(route: OfflineRoute) {
        camerasLoadJob?.cancel()
        camerasLoadJob = viewModelScope.launch {
            val cams = speedCameraLoader.loadCamerasAlongRoute(route)
            if (_uiState.value.previewRoute != null) {
                _uiState.update { it.copy(routeSpeedCameras = cams) }
            }
        }
    }

    fun changeRoutingProfile(profile: RoutingProfile) {
        _uiState.update { it.copy(selectedRoutingProfile = profile) }
        val place = _uiState.value.selectedPlace ?: return
        buildOfflineRouteTo(place, profile, _uiState.value.routeViaPoints)
    }

    fun startRouteNavigation() {
        val firstInstruction = _uiState.value.previewRoute?.steps?.firstOrNull()?.instruction
            ?: "Маршрут построен. Начинаем движение."
        voiceNavigator.speak(firstInstruction, force = true)
        _uiState.update {
            it.copy(
                isNavigatingRoute = true,
                followUser = true,
                recenterTrigger = it.recenterTrigger + 1,
                lastGpxMessage = "Навигация запущена (3D + голос)"
            )
        }
    }

    fun searchAlongRoute(category: AlongRouteCategory) {
        val route = _uiState.value.previewRoute ?: return
        if (_uiState.value.alongRouteCategory == category) {
            alongRouteJob?.cancel()
            _uiState.update {
                it.copy(
                    alongRouteCategory = null,
                    alongRouteResults = emptyList(),
                    isLoadingAlongRoute = false
                )
            }
            return
        }
        alongRouteJob?.cancel()
        alongRouteJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    alongRouteCategory = category,
                    alongRouteResults = emptyList(),
                    isLoadingAlongRoute = true
                )
            }
            try {
                var minLat = Double.MAX_VALUE
                var maxLat = -Double.MAX_VALUE
                var minLon = Double.MAX_VALUE
                var maxLon = -Double.MAX_VALUE
                for (p in route.geometry) {
                    if (p.latitude < minLat) minLat = p.latitude
                    if (p.latitude > maxLat) maxLat = p.latitude
                    if (p.longitude < minLon) minLon = p.longitude
                    if (p.longitude > maxLon) maxLon = p.longitude
                }
                val padBounds = BoundingBox(minLat - 0.008, minLon - 0.008, maxLat + 0.008, maxLon + 0.008)
                val cachedOffline = placeIndex.getPlacesInBounds(padBounds, limit = 300).map { it.toMapPlace() }
                val offlinePool = (cachedOffline + _uiState.value.mapPois).distinctBy { it.id }

                val initialOfflineMatches = offlinePool.mapNotNull { place ->
                    val m = RouteCorridorMatcher.matchPointToRoute(place.point, route.geometry) ?: return@mapNotNull null
                    if (m.distanceFromRouteMeters <= 500.0 && place.filterGroup == category.filterGroup) {
                        place to m.distanceAlongRouteMeters
                    } else null
                }.sortedBy { it.second }
                if (initialOfflineMatches.isNotEmpty()) {
                    _uiState.update { it.copy(alongRouteResults = initialOfflineMatches) }
                }

                val results = overpassPoiLoader.fetchAlongRoutePois(
                    route = route,
                    category = category,
                    offlinePool = offlinePool
                )
                if (results.isNotEmpty()) {
                    placeIndex.indexPlaces(
                        results.map { (p, _) ->
                            CachedPlace(
                                id = p.id,
                                name = p.name,
                                categoryKey = p.categoryKey,
                                categoryLabelRu = p.categoryLabelRu,
                                point = p.point,
                                subtitle = p.subtitle
                            )
                        }
                    )
                }
                if (_uiState.value.alongRouteCategory == category) {
                    _uiState.update { it.copy(alongRouteResults = results) }
                }
            } finally {
                _uiState.update { it.copy(isLoadingAlongRoute = false) }
            }
        }
    }

    fun stopRouteNavigation() {
        camerasLoadJob?.cancel()
        alongRouteJob?.cancel()
        viewModelScope.launch { routeCache.clearActiveRoute() }
        _uiState.update {
            it.copy(
                isNavigatingRoute = false,
                previewRoute = null,
                routeAlternatives = emptyList(),
                selectedRouteIndex = 0,
                routeViaPoints = emptyList(),
                routeSpeedCameras = emptyList(),
                alongRouteCategory = null,
                alongRouteResults = emptyList(),
                isLoadingAlongRoute = false,
                speedCameraAlert = null
            )
        }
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
        poiLoadJob?.cancel()
        enrichPlaceJob?.cancel()
        searchJob?.cancel()
        camerasLoadJob?.cancel()
        voiceNavigator.release()
        sensorManager.unregisterListener(this)
        super.onCleared()
    }

    companion object {
        private const val TRAFFIC_REFRESH_INTERVAL_MS = 120_000L
        private const val REROUTE_COOLDOWN_MS = 25_000L
        private const val MIN_POI_FETCH_ZOOM = 13.0
        private const val POI_REFETCH_DISTANCE_METERS = 280.0
        private const val POI_FETCH_DEBOUNCE_MS = 450L
        private const val SEARCH_DEBOUNCE_MS = 300L
    }
}
