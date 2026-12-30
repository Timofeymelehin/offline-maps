package com.offlinemaps.phone.ui.map

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinemaps.core.contract.RecordingState
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.GnssStatusInfo
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.TileFormat
import com.offlinemaps.core.sync.SyncConnectionState
import com.offlinemaps.phone.map.MapLibreAreaDownloader
import com.offlinemaps.phone.traffic.TrafficProviderMode
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale
import kotlin.math.roundToInt

private const val SOURCE_TRAFFIC = "source_traffic_flow"
private const val LAYER_TRAFFIC = "layer_traffic_flow"
private const val SOURCE_TRAFFIC_INCIDENTS = "source_traffic_incidents"
private const val LAYER_TRAFFIC_INCIDENTS = "layer_traffic_incidents"
private const val SOURCE_TRACK = "source_active_track"
private const val LAYER_TRACK = "layer_active_track"
private const val SOURCE_USER = "source_user_location"
private const val LAYER_USER_HALO = "layer_user_location_halo"
private const val LAYER_USER = "layer_user_location"
private const val SOURCE_WAYPOINTS = "source_waypoints"
private const val LAYER_WAYPOINTS = "layer_waypoints"

private const val CAT_TRAFFIC_JAM = "traffic_jam"
private const val CAT_TRAFFIC_ACCIDENT = "traffic_accident"
private const val CAT_TRAFFIC_ROADWORK = "traffic_roadwork"

object CameraZoomHelper {
    const val RECENTER_MIN_ZOOM = 15.5

    /**
     * Always zooms in to street level (15.5) when tapping MyLocation, or preserves a deeper zoom
     * if the user is already zoomed closer.
     */
    fun targetZoomForRecenter(currentZoom: Double): Double = maxOf(currentZoom, RECENTER_MIN_ZOOM)
}

@Composable
fun OfflineMapScreen(
    permissionGrantTick: Int = 0,
    viewModel: MapViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val latestState by rememberUpdatedState(state)
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var currentZoom by remember { mutableDoubleStateOf(12.0) }
    var lastHandledRecenter by remember { mutableIntStateOf(0) }
    var lastTrafficKey by remember { mutableStateOf("") }
    var didInitialCenter by remember { mutableStateOf(false) }
    var showDownloadAreaDialog by remember { mutableStateOf(false) }
    var showTrafficSettingsDialog by remember { mutableStateOf(false) }
    var pendingBounds by remember { mutableStateOf<BoundingBox?>(null) }

    LaunchedEffect(permissionGrantTick) {
        if (permissionGrantTick > 0) {
            viewModel.restartLocationUpdates()
        }
    }

    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    val mapView = remember {
        MapView(context).apply { onCreate(null) }
    }

    // Recenter & zoom directly whenever the user taps MyLocation OR on the very first fix.
    // Never blocked by map.style == null!
    LaunchedEffect(mapInstance, state.recenterTrigger, state.currentLocation?.timestampMs) {
        val map = mapInstance ?: return@LaunchedEffect
        val loc = state.currentLocation ?: return@LaunchedEffect
        val forceRecenter = state.recenterTrigger != lastHandledRecenter
        if (forceRecenter || !didInitialCenter) {
            lastHandledRecenter = state.recenterTrigger
            didInitialCenter = true
            val targetZoom = CameraZoomHelper.targetZoomForRecenter(map.cameraPosition.zoom)
            map.animateCamera(
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(loc.point.latitude, loc.point.longitude),
                    targetZoom
                ),
                600
            )
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                mapView.getMapAsync { map ->
                    mapInstance = map
                    map.uiSettings.isCompassEnabled = false
                    map.uiSettings.isAttributionEnabled = false
                    map.uiSettings.isLogoEnabled = false
                    map.setStyle(buildStyleBuilder(latestState.activeRegion)) { style ->
                        ensureOverlayLayers(style)
                        lastTrafficKey = syncTrafficRasterLayer(style, latestState)
                        updateGeoJsonSources(style, latestState)
                    }
                    map.addOnCameraMoveListener {
                        currentZoom = map.cameraPosition.zoom
                    }
                }
                mapView
            },
            update = {
                val map = mapInstance ?: return@AndroidView
                val style = map.style ?: return@AndroidView

                val expectedTrafficKey = trafficLayerKey(latestState)
                if (expectedTrafficKey != lastTrafficKey) {
                    lastTrafficKey = syncTrafficRasterLayer(style, latestState)
                }

                updateGeoJsonSources(style, latestState)
            }
        )

        // Top HUD: GNSS status, Traffic controls bar, download progress & toast banner
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GnssStatusBanner(
                status = state.gnssStatus,
                isStale = state.currentLocation?.isStale == true,
                accuracyMeters = state.currentLocation?.accuracyMeters,
                wearSyncState = state.wearSyncState,
                regionName = state.activeRegion?.name ?: "OpenFreeMap (онлайн / кэш)"
            )

            if (state.trafficConfig.isEnabled) {
                TrafficControlBar(
                    isLiveEnabled = state.trafficTileUrl != null,
                    onReportJam = {
                        viewModel.reportTrafficIncident(
                            CAT_TRAFFIC_JAM,
                            "Пробка",
                            mapCenterPoint(mapInstance)
                        )
                    },
                    onReportAccident = {
                        viewModel.reportTrafficIncident(
                            CAT_TRAFFIC_ACCIDENT,
                            "ДТП",
                            mapCenterPoint(mapInstance)
                        )
                    },
                    onReportRoadwork = {
                        viewModel.reportTrafficIncident(
                            CAT_TRAFFIC_ROADWORK,
                            "Ремонт дороги",
                            mapCenterPoint(mapInstance)
                        )
                    },
                    onOpenSettings = { showTrafficSettingsDialog = true }
                )
            }

            state.areaDownloadProgress?.let { progress ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    tonalElevation = 4.dp
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            text = "Скачивание области… ${(progress.fraction * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { progress.fraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            state.lastGpxMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                    modifier = Modifier.clickable { viewModel.clearMessage() }
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Right-side map tools: Compass, Traffic, Download visible area, Center-on-GPS, Power profile
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CompassRose(
                azimuthDegrees = state.headingDegrees,
                onClick = {
                    val map = mapInstance ?: return@CompassRose
                    map.animateCamera(
                        CameraUpdateFactory.newCameraPosition(
                            CameraPosition.Builder(map.cameraPosition).bearing(0.0).build()
                        )
                    )
                }
            )
            FilledTonalIconButton(
                onClick = { viewModel.toggleTraffic() },
                colors = if (state.trafficConfig.isEnabled) {
                    IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = Color(0xFFFFB300),
                        contentColor = Color.Black
                    )
                } else {
                    IconButtonDefaults.filledTonalIconButtonColors()
                }
            ) {
                Icon(Icons.Default.Traffic, contentDescription = "Пробки")
            }
            FilledTonalIconButton(
                onClick = {
                    val b = mapInstance?.projection?.visibleRegion?.latLngBounds
                    if (b != null) {
                        pendingBounds = BoundingBox(
                            minLat = b.latitudeSouth,
                            minLon = b.longitudeWest,
                            maxLat = b.latitudeNorth,
                            maxLon = b.longitudeEast
                        )
                        showDownloadAreaDialog = true
                    }
                }
            ) {
                Icon(Icons.Default.CloudDownload, contentDescription = "Скачать область")
            }
            FilledTonalIconButton(
                onClick = {
                    viewModel.requestRecenterOnUser()
                    val map = mapInstance
                    val loc = state.currentLocation
                    if (map != null && loc != null) {
                        val targetZoom = CameraZoomHelper.targetZoomForRecenter(map.cameraPosition.zoom)
                        map.animateCamera(
                            CameraUpdateFactory.newLatLngZoom(
                                LatLng(loc.point.latitude, loc.point.longitude),
                                targetZoom
                            ),
                            600
                        )
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = "Моё местоположение",
                    tint = if (state.currentLocation != null) MaterialTheme.colorScheme.primary else Color.Gray
                )
            }
            FilledTonalIconButton(onClick = { viewModel.cyclePowerProfile() }) {
                Icon(Icons.Default.BatterySaver, contentDescription = "Профиль питания")
            }
        }

        // Bottom HUD: Scale bar + Track recorder bar
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ScaleBar(
                latitude = state.currentLocation?.point?.latitude ?: 55.75,
                zoom = currentZoom
            )
            RecordingControlBar(
                recordingState = state.recordingState,
                powerProfileLabel = state.powerProfile.name,
                onStart = viewModel::startRecording,
                onTogglePause = viewModel::togglePauseRecording,
                onStop = viewModel::stopRecording,
                onAddWaypoint = viewModel::addWaypointAtCurrentLocation
            )
        }
    }

    if (showDownloadAreaDialog && pendingBounds != null) {
        var areaName by remember { mutableStateOf("Область ${System.currentTimeMillis() / 1000}") }
        var maxZoomSlider by remember { mutableFloatStateOf(currentZoom.toFloat().coerceIn(10f, 14f)) }

        AlertDialog(
            onDismissRequest = { showDownloadAreaDialog = false },
            title = { Text("Скачать видимую область") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = areaName,
                        onValueChange = { areaName = it },
                        label = { Text("Название области") },
                        singleLine = true
                    )
                    Text(
                        text = "Максимальный зум: ${maxZoomSlider.roundToInt()}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = maxZoomSlider,
                        onValueChange = { maxZoomSlider = it },
                        valueRange = 10f..15f,
                        steps = 4
                    )
                    Text(
                        text = "Векторные тайлы OpenFreeMap сохранятся в кэш MapLibre и будут работать в авиарежиме.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingBounds?.let { bounds ->
                            viewModel.downloadVisibleArea(
                                regionName = areaName,
                                bounds = bounds,
                                maxZoom = maxZoomSlider.roundToInt().toDouble()
                            )
                        }
                        showDownloadAreaDialog = false
                    }
                ) { Text("Скачать") }
            },
            dismissButton = {
                TextButton(onClick = { showDownloadAreaDialog = false }) { Text("Отмена") }
            }
        )
    }

    if (showTrafficSettingsDialog) {
        TrafficSettingsDialog(
            currentMode = state.trafficConfig.providerMode,
            currentTomTomKey = state.trafficConfig.tomTomApiKey,
            currentCustomUrl = state.trafficConfig.customTileUrl,
            onDismiss = { showTrafficSettingsDialog = false },
            onSave = { mode, key, url ->
                viewModel.updateTrafficConfig(mode, key, url)
                showTrafficSettingsDialog = false
            }
        )
    }
}

@Composable
private fun TrafficControlBar(
    isLiveEnabled: Boolean,
    onReportJam: () -> Unit,
    onReportAccident: () -> Unit,
    onReportRoadwork: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = false,
                    onClick = onReportJam,
                    label = { Text("Пробка", style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Traffic,
                            contentDescription = null,
                            tint = Color(0xFFE53935),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                FilterChip(
                    selected = false,
                    onClick = onReportAccident,
                    label = { Text("ДТП", style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.ReportProblem,
                            contentDescription = null,
                            tint = Color(0xFFFF3D00),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                FilterChip(
                    selected = false,
                    onClick = onReportRoadwork,
                    label = { Text("Ремонт", style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = {
                        Icon(
                            Icons.Default.Construction,
                            contentDescription = null,
                            tint = Color(0xFFFFB300),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Настройки пробок",
                    tint = if (isLiveEnabled) Color(0xFF66BB6A) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TrafficSettingsDialog(
    currentMode: TrafficProviderMode,
    currentTomTomKey: String,
    currentCustomUrl: String,
    onDismiss: () -> Unit,
    onSave: (TrafficProviderMode, String, String) -> Unit
) {
    var mode by remember { mutableStateOf(currentMode) }
    var tomTomKey by remember { mutableStateOf(currentTomTomKey) }
    var customUrl by remember { mutableStateOf(currentCustomUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки слоя пробок") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { mode = TrafficProviderMode.LOCAL_ONLY }
                ) {
                    RadioButton(
                        selected = mode == TrafficProviderMode.LOCAL_ONLY,
                        onClick = { mode = TrafficProviderMode.LOCAL_ONLY }
                    )
                    Text("Локальные отметки (офлайн)", style = MaterialTheme.typography.bodyMedium)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { mode = TrafficProviderMode.TOMTOM_FREE_KEY }
                ) {
                    RadioButton(
                        selected = mode == TrafficProviderMode.TOMTOM_FREE_KEY,
                        onClick = { mode = TrafficProviderMode.TOMTOM_FREE_KEY }
                    )
                    Text("TomTom Traffic (Free API Key)", style = MaterialTheme.typography.bodyMedium)
                }
                if (mode == TrafficProviderMode.TOMTOM_FREE_KEY) {
                    OutlinedTextField(
                        value = tomTomKey,
                        onValueChange = { tomTomKey = it },
                        label = { Text("TomTom API Key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Бесплатный ключ выдаётся на developer.tomtom.com.",
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { mode = TrafficProviderMode.CUSTOM_XYZ_URL }
                ) {
                    RadioButton(
                        selected = mode == TrafficProviderMode.CUSTOM_XYZ_URL,
                        onClick = { mode = TrafficProviderMode.CUSTOM_XYZ_URL }
                    )
                    Text("Свой XYZ тайл-сервер", style = MaterialTheme.typography.bodyMedium)
                }
                if (mode == TrafficProviderMode.CUSTOM_XYZ_URL) {
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = { customUrl = it },
                        label = { Text("https://.../{z}/{x}/{y}.png") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(mode, tomTomKey, customUrl) }) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

private fun mapCenterPoint(map: MapLibreMap?): GeoPoint? {
    val target = map?.cameraPosition?.target ?: return null
    return GeoPoint(target.latitude, target.longitude)
}

private fun buildStyleBuilder(region: OfflineRegion?): Style.Builder = when {
    region?.format == TileFormat.MBTILES && !region.localPath.isNullOrBlank() ->
        Style.Builder().fromJson(buildOfflineMbtilesStyleJson(region.localPath!!))
    region?.format == TileFormat.MAPLIBRE_OFFLINE && !region.styleUrl.isNullOrBlank() ->
        Style.Builder().fromUri(region.styleUrl!!)
    else ->
        Style.Builder().fromUri(MapLibreAreaDownloader.DEFAULT_STYLE_URL)
}

private fun trafficLayerKey(state: MapUiState): String {
    return if (state.trafficConfig.isEnabled && !state.trafficTileUrl.isNullOrBlank()) {
        "${state.trafficTileUrl}#${state.trafficRefreshToken}"
    } else {
        "OFF"
    }
}

private fun syncTrafficRasterLayer(style: Style, state: MapUiState): String {
    val key = trafficLayerKey(state)
    runCatching { style.removeLayer(LAYER_TRAFFIC) }
    runCatching { style.removeSource(SOURCE_TRAFFIC) }

    val baseUrl = state.trafficTileUrl
    if (state.trafficConfig.isEnabled && !baseUrl.isNullOrBlank()) {
        val separator = if (baseUrl.contains('?')) '&' else '?'
        val versionedUrl = "$baseUrl${separator}r=${state.trafficRefreshToken}"
        val tileSet = TileSet("2.1.0", versionedUrl)
        val source = RasterSource(SOURCE_TRAFFIC, tileSet, 256)
        val layer = RasterLayer(LAYER_TRAFFIC, SOURCE_TRAFFIC).withProperties(
            PropertyFactory.rasterOpacity(0.85f)
        )
        style.addSource(source)
        if (style.getLayer(LAYER_TRACK) != null) {
            style.addLayerBelow(layer, LAYER_TRACK)
        } else {
            style.addLayer(layer)
        }
    }
    return key
}

@Composable
private fun GnssStatusBanner(
    status: GnssStatusInfo,
    isStale: Boolean,
    accuracyMeters: Float?,
    wearSyncState: SyncConnectionState,
    regionName: String
) {
    val (icon, label, tint) = when (status) {
        is GnssStatusInfo.Disabled -> Triple(Icons.Default.GpsOff, "GPS выключен", Color(0xFFEF5350))
        is GnssStatusInfo.ColdStart -> Triple(
            Icons.Default.GpsNotFixed,
            "Холодный старт (${status.satellitesVisible} сп.)",
            Color(0xFFFFB300)
        )
        is GnssStatusInfo.Acquiring -> Triple(
            Icons.Default.GpsNotFixed,
            "Поиск сигнала (${status.satellitesUsed}/${status.satellitesVisible} сп.)",
            Color(0xFFFFB300)
        )
        is GnssStatusInfo.Locked -> Triple(
            Icons.Default.GpsFixed,
            "GNSS ±${accuracyMeters?.roundToInt() ?: status.accuracyMeters.roundToInt()} м (${status.satellitesUsed} сп.)",
            Color(0xFF66BB6A)
        )
        is GnssStatusInfo.SignalLost -> Triple(
            Icons.Default.GpsOff,
            "Нет сигнала — кэш",
            Color(0xFFFF7043)
        )
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        text = if (isStale) "$label • устар." else label,
                        style = MaterialTheme.typography.labelLarge
                    )
                    val constText = when (status) {
                        is GnssStatusInfo.ColdStart -> status.constellations.formatShortRu()
                        is GnssStatusInfo.Acquiring -> status.constellations.formatShortRu()
                        is GnssStatusInfo.Locked -> status.constellations.formatShortRu()
                        else -> ""
                    }
                    if (constText.isNotEmpty()) {
                        Text(
                            text = constText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = regionName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Watch,
                    contentDescription = "Wear OS",
                    tint = if (wearSyncState == SyncConnectionState.CONNECTED_BLUETOOTH) {
                        Color(0xFF66BB6A)
                    } else {
                        Color.Gray
                    },
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun CompassRose(azimuthDegrees: Float, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 4.dp,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            rotate(-azimuthDegrees, pivot = center) {
                val north = Path().apply {
                    moveTo(center.x, 0f)
                    lineTo(center.x - 6.dp.toPx(), center.y)
                    lineTo(center.x + 6.dp.toPx(), center.y)
                    close()
                }
                val south = Path().apply {
                    moveTo(center.x, size.height)
                    lineTo(center.x - 6.dp.toPx(), center.y)
                    lineTo(center.x + 6.dp.toPx(), center.y)
                    close()
                }
                drawPath(north, color = Color(0xFFE53935))
                drawPath(south, color = Color(0xFFB0BEC5))
            }
        }
    }
}

@Composable
private fun ScaleBar(latitude: Double, zoom: Double) {
    val metersPerPx = GeoMath.metersPerPixel(latitude, zoom)
    val barPx = 96f
    val rawMeters = metersPerPx * barPx
    val label = if (rawMeters >= 1000.0) {
        String.format(Locale.US, "%.1f км", rawMeters / 1000.0)
    } else {
        "${rawMeters.roundToInt()} м"
    }

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = Color.Black.copy(alpha = 0.55f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = Color.White)
            Spacer(Modifier.height(2.dp))
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(3.dp)
                    .background(Color.White)
            )
        }
    }
}

@Composable
private fun RecordingControlBar(
    recordingState: RecordingState,
    powerProfileLabel: String,
    onStart: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
    onAddWaypoint: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            when (recordingState) {
                is RecordingState.Idle -> {
                    Column {
                        Text("Готов к записи", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Профиль: $powerProfileLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalIconButton(onClick = onAddWaypoint) {
                            Icon(Icons.Default.AddLocationAlt, contentDescription = "Точка")
                        }
                        FloatingActionButton(
                            onClick = onStart,
                            containerColor = Color(0xFFD32F2F),
                            contentColor = Color.White,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Default.FiberManualRecord, contentDescription = "Старт")
                        }
                    }
                }
                is RecordingState.Recording -> {
                    Column {
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.2f км • +%.0f м",
                                recordingState.distanceMeters / 1000.0,
                                recordingState.elevationGainMeters
                            ),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${recordingState.pointCount} точек • ${recordingState.elapsedSeconds} с",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalIconButton(onClick = onAddWaypoint) {
                            Icon(Icons.Default.AddLocationAlt, contentDescription = "Точка")
                        }
                        FilledTonalIconButton(onClick = onTogglePause) {
                            Icon(
                                imageVector = if (recordingState.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (recordingState.isPaused) "Продолжить" else "Пауза"
                            )
                        }
                        FloatingActionButton(
                            onClick = onStop,
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = Color.White,
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "Стоп")
                        }
                    }
                }
            }
        }
    }
}

private fun buildOfflineMbtilesStyleJson(localPath: String): String = """
    {
      "version": 8,
      "name": "OfflineMapsBase",
      "sources": {
        "offline-tiles": {
          "type": "vector",
          "url": "mbtiles://$localPath"
        }
      },
      "layers": [
        {
          "id": "background",
          "type": "background",
          "paint": { "background-color": "#162019" }
        }
      ]
    }
""".trimIndent()

private fun ensureOverlayLayers(style: Style) {
    if (style.getSource(SOURCE_TRACK) == null) {
        style.addSource(GeoJsonSource(SOURCE_TRACK))
        style.addLayer(
            LineLayer(LAYER_TRACK, SOURCE_TRACK).withProperties(
                PropertyFactory.lineColor(AndroidColor.parseColor("#FF6D00")),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getSource(SOURCE_WAYPOINTS) == null) {
        style.addSource(GeoJsonSource(SOURCE_WAYPOINTS))
        style.addLayer(
            CircleLayer(LAYER_WAYPOINTS, SOURCE_WAYPOINTS).withProperties(
                PropertyFactory.circleColor(AndroidColor.parseColor("#FFB300")),
                PropertyFactory.circleRadius(6.5f),
                PropertyFactory.circleStrokeWidth(2f),
                PropertyFactory.circleStrokeColor(AndroidColor.WHITE)
            )
        )
    }
    if (style.getSource(SOURCE_TRAFFIC_INCIDENTS) == null) {
        style.addSource(GeoJsonSource(SOURCE_TRAFFIC_INCIDENTS))
        style.addLayer(
            CircleLayer(LAYER_TRAFFIC_INCIDENTS, SOURCE_TRAFFIC_INCIDENTS).withProperties(
                PropertyFactory.circleColor(
                    Expression.match(
                        Expression.get("category"),
                        Expression.color(AndroidColor.parseColor("#E53935")),
                        Expression.stop(CAT_TRAFFIC_JAM, Expression.color(AndroidColor.parseColor("#E53935"))),
                        Expression.stop(CAT_TRAFFIC_ACCIDENT, Expression.color(AndroidColor.parseColor("#FF3D00"))),
                        Expression.stop(CAT_TRAFFIC_ROADWORK, Expression.color(AndroidColor.parseColor("#FFB300")))
                    )
                ),
                PropertyFactory.circleRadius(9f),
                PropertyFactory.circleStrokeWidth(2.5f),
                PropertyFactory.circleStrokeColor(AndroidColor.WHITE)
            )
        )
    }
    if (style.getSource(SOURCE_USER) == null) {
        style.addSource(GeoJsonSource(SOURCE_USER))
        style.addLayer(
            CircleLayer(LAYER_USER_HALO, SOURCE_USER).withProperties(
                PropertyFactory.circleColor(AndroidColor.parseColor("#29B6F6")),
                PropertyFactory.circleOpacity(0.28f),
                PropertyFactory.circleRadius(22f)
            )
        )
        style.addLayer(
            CircleLayer(LAYER_USER, SOURCE_USER).withProperties(
                PropertyFactory.circleColor(AndroidColor.parseColor("#0288D1")),
                PropertyFactory.circleRadius(9f),
                PropertyFactory.circleStrokeWidth(3f),
                PropertyFactory.circleStrokeColor(AndroidColor.WHITE)
            )
        )
    }
}

private fun updateGeoJsonSources(style: Style, state: MapUiState) {
    style.getSourceAs<GeoJsonSource>(SOURCE_TRACK)?.let { src ->
        if (state.activeTrackPoints.size >= 2) {
            val coords = state.activeTrackPoints.map { Point.fromLngLat(it.longitude, it.latitude) }
            src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(coords)))
        } else {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_WAYPOINTS)?.let { src ->
        val regular = state.waypoints.filter { !it.category.startsWith("traffic_") }
        val features = regular.map {
            Feature.fromGeometry(Point.fromLngLat(it.point.longitude, it.point.latitude))
        }
        src.setGeoJson(FeatureCollection.fromFeatures(features))
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_TRAFFIC_INCIDENTS)?.let { src ->
        if (state.trafficConfig.isEnabled) {
            val incidents = state.waypoints.filter { it.category.startsWith("traffic_") }
            val features = incidents.map { wpt ->
                Feature.fromGeometry(Point.fromLngLat(wpt.point.longitude, wpt.point.latitude)).apply {
                    addStringProperty("category", wpt.category)
                    addStringProperty("name", wpt.name)
                }
            }
            src.setGeoJson(FeatureCollection.fromFeatures(features))
        } else {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_USER)?.let { src ->
        val fix = state.currentLocation
        if (fix != null) {
            src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(fix.point.longitude, fix.point.latitude)))
        }
    }
}
