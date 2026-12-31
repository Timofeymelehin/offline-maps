package com.offlinemaps.phone.ui.map

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.RectF
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Park
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinemaps.core.contract.RecordingState
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.geo.OpenState
import com.offlinemaps.core.geo.OpeningHoursEvaluator
import com.offlinemaps.core.geo.RoadSpeedLimitInfo
import com.offlinemaps.phone.places.AlongRouteCategory
import com.offlinemaps.core.model.BoundingBox
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.GnssStatusInfo
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.model.SavedPlaceSlot
import com.offlinemaps.core.model.SearchHistoryEntry
import com.offlinemaps.core.model.TileFormat
import com.offlinemaps.phone.map.HeadingConeBuilder
import com.offlinemaps.phone.map.MapLayerStyle
import com.offlinemaps.phone.map.MapLibreAreaDownloader
import com.offlinemaps.phone.map.MapStyleFactory
import com.offlinemaps.phone.map.PoiMarkerBitmaps
import com.offlinemaps.phone.places.MapPlace
import com.offlinemaps.phone.places.PlaceDetailsCodec
import com.offlinemaps.phone.places.PlaceExtractor
import com.offlinemaps.phone.places.PlaceFilterGroup
import com.offlinemaps.phone.places.TapPlaceResolver
import com.offlinemaps.phone.traffic.TrafficProviderMode
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import java.util.Locale
import kotlin.math.roundToInt

private const val SOURCE_TRAFFIC = "source_traffic_flow"
private const val LAYER_TRAFFIC = "layer_traffic_flow"
private const val SOURCE_TRAFFIC_INCIDENTS_RASTER = "source_traffic_incidents_raster"
private const val LAYER_TRAFFIC_INCIDENTS_RASTER = "layer_traffic_incidents_raster"
private const val LAYER_HOUSENUMBERS = "layer_housenumbers"
private const val LAYER_VECTOR_POI_ICONS = "layer_vector_poi_icons"
private const val SOURCE_MAP_POIS = "source_map_pois"
private const val LAYER_MAP_POIS_SYMBOLS = "layer_map_pois_symbols"
private const val SOURCE_RULER = "source_ruler"
private const val LAYER_RULER_LINE = "layer_ruler_line"
private const val LAYER_RULER_POINTS = "layer_ruler_points"
private const val SOURCE_SPEED_CAMERAS = "source_speed_cameras"
private const val LAYER_SPEED_CAMERAS = "layer_speed_cameras"
private const val OPENFREEMAP_DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
private const val SOURCE_TRAFFIC_INCIDENTS = "source_traffic_incidents"
private const val LAYER_TRAFFIC_INCIDENTS = "layer_traffic_incidents"
private const val SOURCE_TRACK = "source_active_track"
private const val LAYER_TRACK = "layer_active_track"
private const val SOURCE_ROUTE_PREVIEW = "source_route_preview"
private const val SOURCE_ROUTE_ALTERNATIVES = "source_route_alternatives"
private const val LAYER_ROUTE_ALTERNATIVES = "layer_route_alternatives"
private const val SOURCE_ROUTE_VIA_POINTS = "source_route_via_points"
private const val LAYER_ROUTE_VIA_POINTS = "layer_route_via_points"
private const val LAYER_ROUTE_CASING = "layer_route_casing"
private const val LAYER_ROUTE_PREVIEW = "layer_route_preview"
private const val LAYER_ROUTE_FALLBACK = "layer_route_fallback"
private const val SOURCE_SELECTED_PLACE = "source_selected_place"
private const val LAYER_SELECTED_PLACE_PIN = "layer_selected_place_pin"
private const val SOURCE_USER_HEADING = "source_user_heading"
private const val LAYER_USER_HEADING = "layer_user_heading"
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

@OptIn(ExperimentalMaterial3Api::class)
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
    var styleReadyTick by remember { mutableIntStateOf(0) }
    var lastTrafficKey by remember { mutableStateOf("") }
    var lastAppliedLayerStyle by remember { mutableStateOf(state.mapLayerStyle) }
    var lastHandledCameraTrigger by remember { mutableIntStateOf(0) }
    var didInitialCenter by remember { mutableStateOf(false) }
    var showDownloadAreaDialog by remember { mutableStateOf(false) }
    var showTrafficSettingsDialog by remember { mutableStateOf(false) }
    var showLayersDialog by remember { mutableStateOf(false) }
    var showExtraTools by remember { mutableStateOf(false) }
    var pendingBounds by remember { mutableStateOf<BoundingBox?>(null) }

    val hostView = LocalView.current
    DisposableEffect(state.isNavigatingRoute) {
        hostView.keepScreenOn = state.isNavigatingRoute
        onDispose { hostView.keepScreenOn = false }
    }

    LaunchedEffect(permissionGrantTick) {
        if (permissionGrantTick > 0) {
            viewModel.restartLocationUpdates()
        }
    }

    var mapInstance by remember { mutableStateOf<MapLibreMap?>(null) }
    val mapView = remember {
        MapView(context).apply { onCreate(null) }
    }

    val openSearchOverlayAction = {
        val map = mapInstance
        val refPoint = latestState.currentLocation?.point
            ?: mapCenterPoint(map)
            ?: GeoPoint(56.3269, 44.0059)
        val features = if (map != null) {
            val rect = RectF(0f, 0f, mapView.width.toFloat(), mapView.height.toFloat())
            runCatching { map.queryRenderedFeatures(rect) }.getOrDefault(emptyList())
        } else emptyList()
        val places = PlaceExtractor.collectNamedPlaces(
            features = features,
            savedWaypoints = latestState.waypoints,
            referenceCenter = refPoint
        )
        viewModel.updateVisibleMapPlaces(places)
        visibleBoundingBox(map)?.let { bounds ->
            viewModel.onViewportChanged(bounds, map?.cameraPosition?.zoom ?: currentZoom)
        }
        viewModel.openSearchOverlay()
    }

    // Recenter & zoom directly whenever the user taps MyLocation, navigates (3D Heading-Up), or on first fix.
    LaunchedEffect(mapInstance, state.recenterTrigger, state.currentLocation?.timestampMs, state.isNavigatingRoute) {
        val map = mapInstance ?: return@LaunchedEffect
        val loc = state.currentLocation ?: return@LaunchedEffect
        val forceRecenter = state.recenterTrigger != lastHandledRecenter
        if (state.isNavigatingRoute) {
            lastHandledRecenter = state.recenterTrigger
            didInitialCenter = true
            val bearing = loc.bearingDegrees?.toDouble() ?: state.headingDegrees.toDouble()
            map.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(loc.point.latitude, loc.point.longitude))
                        .zoom(16.8)
                        .tilt(45.0)
                        .bearing(bearing)
                        .build()
                ),
                450
            )
        } else if (forceRecenter || !didInitialCenter) {
            lastHandledRecenter = state.recenterTrigger
            didInitialCenter = true
            val targetZoom = CameraZoomHelper.targetZoomForRecenter(map.cameraPosition.zoom)
            map.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(loc.point.latitude, loc.point.longitude))
                        .zoom(targetZoom)
                        .tilt(0.0)
                        .build()
                ),
                600
            )
        }
    }

    LaunchedEffect(mapInstance, state.mapLayerStyle) {
        val map = mapInstance ?: return@LaunchedEffect
        if (state.mapLayerStyle != lastAppliedLayerStyle) {
            lastAppliedLayerStyle = state.mapLayerStyle
            val density = context.resources.displayMetrics.density
            map.setStyle(MapStyleFactory.buildStyleBuilder(state.mapLayerStyle, latestState.activeRegion)) { style ->
                ensureOverlayLayers(style, density, state.mapLayerStyle == MapLayerStyle.NIGHT)
                lastTrafficKey = syncTrafficRasterLayer(style, latestState)
                updateGeoJsonSources(style, latestState, currentZoom)
                styleReadyTick++
            }
        }
    }

    LaunchedEffect(mapInstance, state.pendingCameraTrigger) {
        val map = mapInstance ?: return@LaunchedEffect
        val target = state.pendingCameraTarget ?: return@LaunchedEffect
        if (state.pendingCameraTrigger != lastHandledCameraTrigger) {
            lastHandledCameraTrigger = state.pendingCameraTrigger
            map.animateCamera(
                CameraUpdateFactory.newLatLngZoom(
                    LatLng(target.latitude, target.longitude),
                    maxOf(map.cameraPosition.zoom, 15.5)
                ),
                550
            )
        }
    }

    // Deterministic GeoJSON & category-filter sync whenever state or style changes.
    LaunchedEffect(
        mapInstance,
        styleReadyTick,
        state.mapPois,
        state.selectedPoiFilter,
        state.selectedPlace,
        state.waypoints,
        state.activeTrackPoints,
        state.previewRoute,
        state.routeAlternatives,
        state.selectedRouteIndex,
        state.routeViaPoints,
        state.routeSpeedCameras,
        state.currentLocation,
        state.headingDegrees,
        state.rulerPoints,
        state.trafficConfig,
        state.trafficRefreshToken,
        currentZoom
    ) {
        val style = mapInstance?.style ?: return@LaunchedEffect
        val expectedTrafficKey = trafficLayerKey(state)
        if (expectedTrafficKey != lastTrafficKey) {
            lastTrafficKey = syncTrafficRasterLayer(style, state)
        }
        updateGeoJsonSources(style, state, currentZoom)
    }

    var wasPaused by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> {
                    mapView.onResume()
                    if (wasPaused) {
                        wasPaused = false
                        viewModel.onAppResumed()
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    wasPaused = true
                    mapView.onPause()
                }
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
                    val density = context.resources.displayMetrics.density
                    map.setStyle(MapStyleFactory.buildStyleBuilder(latestState.mapLayerStyle, latestState.activeRegion)) { style ->
                        ensureOverlayLayers(style, density, latestState.mapLayerStyle == MapLayerStyle.NIGHT)
                        lastTrafficKey = syncTrafficRasterLayer(style, latestState)
                        updateGeoJsonSources(style, latestState, currentZoom)
                        styleReadyTick++
                        visibleBoundingBox(map)?.let { bounds ->
                            viewModel.onViewportChanged(bounds, map.cameraPosition.zoom)
                        }
                    }
                    map.addOnCameraMoveListener {
                        currentZoom = map.cameraPosition.zoom
                    }
                    map.addOnCameraIdleListener {
                        val z = map.cameraPosition.zoom
                        currentZoom = z
                        visibleBoundingBox(map)?.let { bounds ->
                            viewModel.onViewportChanged(bounds, z)
                        }
                        if (z >= 14.0) {
                            val rect = RectF(0f, 0f, mapView.width.toFloat(), mapView.height.toFloat())
                            val vecFeatures = runCatching {
                                map.queryRenderedFeatures(rect, LAYER_VECTOR_POI_ICONS, "poi_transit")
                            }.getOrDefault(emptyList())
                            if (vecFeatures.isNotEmpty()) {
                                val ref = mapCenterPoint(map) ?: GeoPoint(56.3269, 44.0059)
                                val vecPlaces = PlaceExtractor.collectNamedPlaces(vecFeatures, emptyList(), ref)
                                viewModel.indexRenderedVectorPois(vecPlaces)
                            }
                        }
                    }
                    map.addOnMapClickListener { latLng ->
                        if (latestState.isRulerMode) {
                            viewModel.addRulerPoint(GeoPoint(latLng.latitude, latLng.longitude))
                            return@addOnMapClickListener true
                        }
                        val screenPt = map.projection.toScreenLocation(latLng)
                        val pad = 36f * density
                        val hitBox = RectF(
                            screenPt.x - pad,
                            screenPt.y - pad,
                            screenPt.x + pad,
                            screenPt.y + pad
                        )
                        val priorityFeatures = runCatching {
                            map.queryRenderedFeatures(
                                hitBox,
                                LAYER_WAYPOINTS,
                                LAYER_SPEED_CAMERAS,
                                LAYER_TRAFFIC_INCIDENTS,
                                LAYER_MAP_POIS_SYMBOLS,
                                LAYER_VECTOR_POI_ICONS,
                                "poi_transit"
                            )
                        }.getOrDefault(emptyList())
                        val features = if (priorityFeatures.isNotEmpty()) {
                            priorityFeatures
                        } else {
                            runCatching { map.queryRenderedFeatures(hitBox) }.getOrDefault(emptyList())
                        }
                        val visiblePois = filterPoisForMap(latestState.mapPois, latestState.selectedPoiFilter)
                        val clickableWaypoints = if (latestState.previewRoute != null) {
                            latestState.waypoints + latestState.routeSpeedCameras
                        } else {
                            latestState.waypoints.filter {
                                it.category != "speed_camera" &&
                                    !it.name.contains("камера скорости", ignoreCase = true)
                            }
                        }
                        val tapped = TapPlaceResolver.resolveTap(
                            tapPoint = GeoPoint(latLng.latitude, latLng.longitude),
                            currentZoom = map.cameraPosition.zoom,
                            density = density,
                            cachedMapPois = visiblePois,
                            waypoints = clickableWaypoints,
                            renderedFeatures = features
                        )
                        viewModel.selectPlace(tapped)
                        true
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

                updateGeoJsonSources(style, latestState, currentZoom)
            }
        )

        // Top HUD: Google/Yandex-style Address & Place Search Bar -> Category Pills -> Compact GNSS status
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Main floating search bar
            val displayQuery = state.selectedPlace?.name ?: state.searchQuery
            val hasActiveQuery = displayQuery.isNotBlank()
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                tonalElevation = 8.dp,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clickable(onClick = openSearchOverlayAction)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = if (hasActiveQuery) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = if (hasActiveQuery) displayQuery else "Поиск адреса или места",
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (hasActiveQuery) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasActiveQuery) {
                        IconButton(
                            onClick = viewModel::clearSearchAndSelection,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Очистить поиск",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else if (state.isLoadingMapPois) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else if (state.mapPois.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(end = 6.dp)
                        ) {
                            Text(
                                text = "${state.mapPois.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            // Horizontal category filter pills (Yandex/Google style)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PlaceFilterGroup.entries.forEach { group ->
                    val selected = state.selectedPoiFilter == group
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (selected) {
                            Color(placeBadgeColorHex(group))
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                        },
                        tonalElevation = 4.dp,
                        shadowElevation = 3.dp,
                        modifier = Modifier.clickable { viewModel.setSelectedPoiFilter(group) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = categoryIcon(group),
                                contentDescription = null,
                                tint = if (selected) Color.White else Color(placeBadgeColorHex(group)),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = group.labelRu,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            GnssStatusBanner(
                status = state.gnssStatus,
                isStale = state.currentLocation?.isStale == true,
                accuracyMeters = state.currentLocation?.accuracyMeters,
                hasFinePermission = viewModel.hasFineLocationPermission(),
                regionName = state.activeRegion?.name ?: "OpenFreeMap (онлайн / кэш)",
                onClick = viewModel::onGnssBannerTapped
            )

            if (state.isNavigatingRoute && state.previewRoute?.steps?.isNotEmpty() == true) {
                val nextStep = state.previewRoute!!.steps.first()
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF0D47A1).copy(alpha = 0.96f),
                    tonalElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = nextStep.instruction,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White
                            )
                            Text(
                                text = "${formatDistance(nextStep.distanceMeters)} • ${state.speedKmh} км/ч",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFBBDEFB)
                            )
                        }
                        IconButton(onClick = viewModel::toggleVoiceMute) {
                            Icon(
                                imageVector = if (state.isVoiceMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                contentDescription = "Голос",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            if (state.previewRoute != null) {
                state.speedCameraAlert?.let { alert ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFD32F2F).copy(alpha = 0.95f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Speed, contentDescription = null, tint = Color.White)
                            Text(
                                text = "Камера скорости через ${alert.distanceMeters.roundToInt()} м",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            if (state.isRulerMode) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF6A1B9A).copy(alpha = 0.94f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Линейка: ${formatDistance(state.rulerDistanceMeters)} (${state.rulerPoints.size} т.)",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                        Row {
                            IconButton(onClick = viewModel::undoRulerPoint) {
                                Icon(Icons.Default.Undo, contentDescription = "Отменить точку", tint = Color.White)
                            }
                            IconButton(onClick = viewModel::clearRuler) {
                                Icon(Icons.Default.Close, contentDescription = "Очистить", tint = Color.White)
                            }
                        }
                    }
                }
            }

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

            state.roadGraphDownloadProgress?.let { prog ->
                val frac = if (prog.totalTiles > 0) prog.completedTiles.toFloat() / prog.totalTiles else 0f
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    tonalElevation = 4.dp
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(
                            text = "${prog.label}: ${prog.completedTiles}/${prog.totalTiles}",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        if (prog.totalTiles <= 1 && prog.completedTiles == 0) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(
                                progress = { frac.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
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

        // Right-side map tools: compact primary set + expandable secondary tools
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
            FilledTonalIconButton(onClick = openSearchOverlayAction) {
                Icon(Icons.Default.Place, contentDescription = "Места")
            }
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
            FilledTonalIconButton(onClick = { showExtraTools = !showExtraTools }) {
                Icon(
                    imageVector = if (showExtraTools) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = "Ещё инструменты"
                )
            }
            if (showExtraTools) {
                FilledTonalIconButton(onClick = { showLayersDialog = true }) {
                    Icon(
                        imageVector = Icons.Default.Layers,
                        contentDescription = "Слои карты"
                    )
                }
                FilledTonalIconButton(
                    onClick = viewModel::toggleRulerMode,
                    colors = if (state.isRulerMode) {
                        IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color(0xFFAB47BC),
                            contentColor = Color.White
                        )
                    } else {
                        IconButtonDefaults.filledTonalIconButtonColors()
                    }
                ) {
                    Icon(Icons.Default.Straighten, contentDescription = "Линейка")
                }
                val isRecording = state.recordingState is RecordingState.Recording
                FilledTonalIconButton(
                    onClick = {
                        if (isRecording) viewModel.stopRecording() else viewModel.startRecording()
                    },
                    colors = if (isRecording) {
                        IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = Color(0xFFD32F2F),
                            contentColor = Color.White
                        )
                    } else {
                        IconButtonDefaults.filledTonalIconButtonColors()
                    }
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                        contentDescription = if (isRecording) "Стоп запись трека" else "Запись трека"
                    )
                }
                FilledTonalIconButton(onClick = viewModel::addWaypointAtCurrentLocation) {
                    Icon(Icons.Default.AddLocationAlt, contentDescription = "+ Точка")
                }
                FilledTonalIconButton(
                    onClick = {
                        visibleBoundingBox(mapInstance)?.let { bounds ->
                            pendingBounds = bounds
                            showDownloadAreaDialog = true
                        }
                    }
                ) {
                    Icon(Icons.Default.CloudDownload, contentDescription = "Скачать область")
                }
                FilledTonalIconButton(onClick = { viewModel.cyclePowerProfile() }) {
                    Icon(Icons.Default.BatterySaver, contentDescription = "Профиль питания")
                }
            }
        }

        // Bottom HUD: Full Yandex/Google-style Place Card sheet OR Scale bar + Track recorder bar
        val selectedPlace = state.selectedPlace
        if (selectedPlace != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                SelectedPlaceCard(
                    place = selectedPlace,
                    isEnriching = state.isEnrichingSelectedPlace,
                    currentLocation = state.currentLocation?.point,
                    route = state.previewRoute,
                    routeAlternatives = state.routeAlternatives,
                    selectedRouteIndex = state.selectedRouteIndex,
                    viaPoints = state.routeViaPoints,
                    alongRouteCategory = state.alongRouteCategory,
                    alongRouteResults = state.alongRouteResults,
                    isLoadingAlongRoute = state.isLoadingAlongRoute,
                    routingProfile = state.selectedRoutingProfile,
                    isNavigating = state.isNavigatingRoute,
                    onLoadPhoto = viewModel::loadPlacePhoto,
                    onSave = viewModel::saveSelectedPlace,
                    onRoute = { viewModel.buildOfflineRouteTo(selectedPlace) },
                    onSelectAlternative = viewModel::selectAlternativeRoute,
                    onSelectAlongRouteCategory = viewModel::searchAlongRoute,
                    onAddViaPoint = viewModel::addViaPointToRoute,
                    onRemoveViaPoint = viewModel::removeViaPoint,
                    onChangeProfile = viewModel::changeRoutingProfile,
                    onStartNav = {
                        viewModel.startRouteNavigation()
                        val map = mapInstance
                        val loc = state.currentLocation
                        if (map != null && loc != null) {
                            map.animateCamera(
                                CameraUpdateFactory.newLatLngZoom(
                                    LatLng(loc.point.latitude, loc.point.longitude),
                                    16.5
                                ),
                                550
                            )
                        }
                    },
                    onStopNav = viewModel::stopRouteNavigation,
                    onDismiss = viewModel::clearSelectedPlace
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.roadSpeedLimit != null || state.isNavigatingRoute || state.speedKmh >= 5) {
                    SpeedLimitAndSpeedBadge(
                        speedKmh = state.speedKmh,
                        limitInfo = state.roadSpeedLimit,
                        toleranceKmh = state.speedLimitToleranceKmh,
                        onCycleTolerance = viewModel::cycleSpeedLimitTolerance
                    )
                }
                ScaleBar(
                    latitude = state.currentLocation?.point?.latitude ?: 55.75,
                    zoom = currentZoom
                )
                if (state.recordingState is RecordingState.Recording) {
                    RecordingControlBar(
                        recordingState = state.recordingState,
                        powerProfileLabel = state.powerProfile.name,
                        speedKmh = state.speedKmh,
                        onStart = viewModel::startRecording,
                        onTogglePause = viewModel::togglePauseRecording,
                        onStop = viewModel::stopRecording,
                        onAddWaypoint = viewModel::addWaypointAtCurrentLocation,
                        onShareGpx = viewModel::shareActiveOrLatestTrackGpx
                    )
                }
            }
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
            onTestTomTomKey = viewModel::testTomTomApiKey,
            onDismiss = { showTrafficSettingsDialog = false },
            onSave = { mode, key, url ->
                viewModel.updateTrafficConfig(mode, key, url)
                showTrafficSettingsDialog = false
            }
        )
    }

    if (showLayersDialog) {
        AlertDialog(
            onDismissRequest = { showLayersDialog = false },
            title = { Text("Слои карты и офлайн-дороги") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MapLayerStyle.entries.forEach { layerStyle ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.setMapLayerStyle(layerStyle)
                                    showLayersDialog = false
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = state.mapLayerStyle == layerStyle,
                                onClick = {
                                    viewModel.setMapLayerStyle(layerStyle)
                                    showLayersDialog = false
                                }
                            )
                            Text(layerStyle.labelRu, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    HorizontalDivider()
                    Text(
                        text = "Офлайн-граф дорог (A*): ${state.offlineRoadEdgesCount} уч., ${state.offlineRoadNodesCount} узл. • ${formatBytes(state.offlineRoadGraphBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            val center = state.currentLocation?.point ?: mapCenterPoint(mapInstance)
                            if (center != null) {
                                viewModel.downloadCityRoadGraph(center)
                            }
                            showLayersDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CloudDownload, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Скачать дороги города (~8×8 км)")
                    }
                    if (state.previewRoute != null) {
                        FilledTonalButton(
                            onClick = {
                                viewModel.downloadActiveRouteCorridorRoads()
                                showLayersDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Directions, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Скачать коридор маршрута")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            visibleBoundingBox(mapInstance)?.let { bounds ->
                                viewModel.downloadOfflineRoadGraphHere(bounds)
                            }
                            showLayersDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Скачать текущий экран")
                    }
                    if (state.offlineRoadEdgesCount > 0) {
                        TextButton(
                            onClick = {
                                viewModel.clearOfflineRoadGraph()
                                showLayersDialog = false
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Очистить кэш дорог", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLayersDialog = false }) { Text("Закрыть") }
            }
        )
    }

    if (state.isSearchOverlayOpen) {
        val visibleBounds = visibleBoundingBox(mapInstance)
        val refPoint = state.currentLocation?.point ?: mapCenterPoint(mapInstance) ?: GeoPoint(56.3269, 44.0059)
        FullScreenSearchOverlay(
            query = state.searchQuery,
            visiblePlaces = state.visibleMapPlaces,
            mapPois = state.mapPois,
            offlineResults = state.offlineSearchResults,
            onlineResults = state.onlineSearchResults,
            searchHistory = state.searchHistory,
            hasActiveRoute = state.previewRoute != null,
            hasHome = state.homeSlot != null,
            hasWork = state.workSlot != null,
            hasParking = state.parkingSlot != null,
            isSearchingOnline = state.isSearchingOnline,
            isLoadingMapPois = state.isLoadingMapPois,
            referencePoint = refPoint,
            onQueryChange = { q -> viewModel.onSearchQueryChanged(q, refPoint, visibleBounds) },
            onSubmit = { q -> viewModel.submitSearch(q, refPoint, visibleBounds) },
            onAddViaPoint = { viaPlace ->
                viewModel.closeSearchOverlay()
                viewModel.addViaPointToRoute(viaPlace)
            },
            onRefreshMapPois = {
                val map = mapInstance
                visibleBoundingBox(map)?.let { bounds ->
                    viewModel.onViewportChanged(
                        bounds = bounds,
                        zoom = map?.cameraPosition?.zoom ?: currentZoom,
                        forceRefresh = true
                    )
                }
            },
            onSlotTap = { slot ->
                viewModel.closeSearchOverlay()
                viewModel.navigateToSlot(slot)
            },
            onSaveParking = { viewModel.saveSlotAtCurrentOrSelected(SavedPlaceSlot.PARKING) },
            onSaveHome = { viewModel.saveSlotAtCurrentOrSelected(SavedPlaceSlot.HOME) },
            onSaveWork = { viewModel.saveSlotAtCurrentOrSelected(SavedPlaceSlot.WORK) },
            onCategoryTap = { group ->
                viewModel.setSelectedPoiFilter(group)
                viewModel.closeSearchOverlay()
            },
            onDismiss = viewModel::closeSearchOverlay,
            onSelectPlace = { place ->
                if (state.searchQuery.trim().length >= 2) {
                    viewModel.recordSelectedSearchTerm(state.searchQuery)
                } else {
                    viewModel.recordSelectedSearchTerm(place.name)
                }
                viewModel.closeSearchOverlay()
                viewModel.selectPlace(place)
                val targetZoom = when (place.categoryKey) {
                    "city", "town", "village", "suburb", "administrative" -> 13.5
                    else -> maxOf(currentZoom, 16.5)
                }
                mapInstance?.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        LatLng(place.point.latitude, place.point.longitude),
                        targetZoom
                    ),
                    550
                )
            }
        )
    }
}

@Composable
private fun SelectedPlaceCard(
    place: MapPlace,
    isEnriching: Boolean,
    currentLocation: GeoPoint?,
    route: OfflineRoute?,
    routeAlternatives: List<OfflineRoute>,
    selectedRouteIndex: Int,
    viaPoints: List<MapPlace>,
    alongRouteCategory: AlongRouteCategory?,
    alongRouteResults: List<Pair<MapPlace, Double>>,
    isLoadingAlongRoute: Boolean,
    routingProfile: RoutingProfile,
    isNavigating: Boolean,
    onLoadPhoto: suspend (String) -> Bitmap?,
    onSave: () -> Unit,
    onRoute: () -> Unit,
    onSelectAlternative: (Int) -> Unit,
    onSelectAlongRouteCategory: (AlongRouteCategory) -> Unit,
    onAddViaPoint: (MapPlace) -> Unit,
    onRemoveViaPoint: (Int) -> Unit,
    onChangeProfile: (RoutingProfile) -> Unit,
    onStartNav: () -> Unit,
    onStopNav: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var showSteps by remember(route) { mutableStateOf(false) }
    val details = remember(place.subtitle) { PlaceDetailsCodec.decodeFromSubtitle(place.subtitle) }
    val photoBitmap by produceState<Bitmap?>(initialValue = null, key1 = details.photoUrl) {
        value = details.photoUrl?.let { url -> onLoadPhoto(url) }
    }
    val distMeters = currentLocation?.let { GeoMath.distanceMeters(it, place.point) }
    val distText = distMeters?.let(::formatDistance)
    val walkMins = distMeters?.let { ((it / 80.0).roundToInt()).coerceAtLeast(1) }
    val badgeColor = Color(placeBadgeColorHex(place.filterGroup))
    val coordsText = String.format(Locale.US, "%.5f, %.5f", place.point.latitude, place.point.longitude)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 10.dp,
        shadowElevation = 14.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 500.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Drag handle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )

            if (isEnriching) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                )
            }

            // Photo banner (shown only when a real image has loaded — offline cached in cacheDir/place_photos)
            photoBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = place.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(168.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }

            // Header: colored category icon + title + distance/walk ETA + close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = badgeColor,
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = categoryIcon(place.filterGroup),
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = place.name,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2
                    )
                    val meta = buildList {
                        add(place.categoryLabelRu)
                        if (distText != null) add(distText)
                        if (walkMins != null && walkMins <= 90) add("~$walkMins мин пешком")
                    }.joinToString(" • ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val openStatus = remember(details.openingHours) {
                        OpeningHoursEvaluator.evaluateNow(details.openingHours)
                    }
                    if (openStatus.state != OpenState.UNKNOWN) {
                        val statusColor = when (openStatus.state) {
                            OpenState.OPEN_24_7, OpenState.OPEN -> Color(0xFF2E7D32)
                            OpenState.CLOSED -> Color(0xFFD32F2F)
                            OpenState.UNKNOWN -> Color.Gray
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = statusColor.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = openStatus.labelRu,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Закрыть")
                }
            }

            // Action pills (Yandex / Google Maps style)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (route == null) {
                    Button(
                        onClick = onRoute,
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1976D2),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.Directions, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Маршрут")
                    }
                } else if (!isNavigating) {
                    Button(
                        onClick = onStartNav,
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF2E7D32),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.Navigation, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Поехали")
                    }
                } else {
                    Button(
                        onClick = onStopNav,
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.Stop, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Стоп")
                    }
                }

                FilledTonalButton(onClick = onSave, shape = RoundedCornerShape(20.dp)) {
                    Icon(
                        imageVector = if (place.isSavedWaypoint) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (place.isSavedWaypoint) "Сохранено" else "Сохранить")
                }

                details.phone?.let { phone ->
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                            }
                        },
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Icon(Icons.Default.Call, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Позвонить")
                    }
                }

                details.website?.let { url ->
                    OutlinedButton(
                        onClick = {
                            val normalized = if (url.startsWith("http")) url else "https://$url"
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
                            }
                        },
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Icon(Icons.Default.Language, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Сайт")
                    }
                }

                OutlinedButton(
                    onClick = {
                        val shareText = buildString {
                            append(place.name)
                            details.address?.let { append("\n$it") }
                            append("\n$coordsText")
                        }
                        runCatching {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            context.startActivity(Intent.createChooser(intent, "Поделиться местом"))
                        }
                    },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Icon(Icons.Default.Share, null, Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Поделиться")
                }
            }

            if (route != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = routingProfile == RoutingProfile.CAR,
                        onClick = { onChangeProfile(RoutingProfile.CAR) },
                        label = { Text("Авто", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Default.DirectionsCar, null, Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = routingProfile == RoutingProfile.BIKE,
                        onClick = { onChangeProfile(RoutingProfile.BIKE) },
                        label = { Text("Вело", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Default.DirectionsBike, null, Modifier.size(16.dp)) }
                    )
                    FilterChip(
                        selected = routingProfile == RoutingProfile.FOOT,
                        onClick = { onChangeProfile(RoutingProfile.FOOT) },
                        label = { Text("Пешком", style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Default.DirectionsWalk, null, Modifier.size(16.dp)) }
                    )
                }

                val mins = (route.estimatedDurationSeconds / 60L).coerceAtLeast(1L)
                val sourceTag = if (route.isFallbackStraightLine) "офлайн по прямой" else "по дорогам"
                if (routeAlternatives.size > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        routeAlternatives.forEachIndexed { idx, alt ->
                            val altMins = (alt.estimatedDurationSeconds / 60L).coerceAtLeast(1L)
                            FilterChip(
                                selected = idx == selectedRouteIndex,
                                onClick = { onSelectAlternative(idx) },
                                label = {
                                    Text(
                                        text = "Маршр. ${idx + 1}: $altMins мин • ${formatDistance(alt.totalDistanceMeters)}",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            )
                        }
                    }
                }
                if (viaPoints.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        viaPoints.forEachIndexed { idx, via ->
                            FilterChip(
                                selected = true,
                                onClick = { onRemoveViaPoint(idx) },
                                label = { Text("Заезд: ${via.name}", style = MaterialTheme.typography.labelSmall) },
                                trailingIcon = { Icon(Icons.Default.Close, null, Modifier.size(14.dp)) }
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { if (route.steps.isNotEmpty()) showSteps = !showSteps },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${formatDistance(route.totalDistanceMeters)} • ~$mins мин ($sourceTag)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (route.steps.isNotEmpty()) {
                        Icon(
                            imageVector = if (showSteps) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Шаги маршрута"
                        )
                    }
                }

                if (showSteps) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        route.steps.forEach { step ->
                            Text(
                                text = "• ${step.instruction} (${formatDistance(step.distanceMeters)})",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                // Along-route POI search («По пути»)
                Text(
                    text = "По пути:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AlongRouteCategory.entries.forEach { cat ->
                        val selected = alongRouteCategory == cat
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectAlongRouteCategory(cat) },
                            label = { Text(cat.labelRu, style = MaterialTheme.typography.labelSmall) },
                            leadingIcon = {
                                Icon(
                                    imageVector = categoryIcon(cat.filterGroup),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
                if (isLoadingAlongRoute) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                    )
                }
                if (alongRouteCategory != null && alongRouteResults.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        alongRouteResults.take(6).forEach { (poi, distAlong) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = poi.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "через ${formatDistance(distAlong)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = { onAddViaPoint(poi) }) {
                                    Text("+ Заезд", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                } else if (alongRouteCategory != null && !isLoadingAlongRoute) {
                    Text(
                        text = "В радиусе 500 м от маршрута ничего не найдено",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider()

            // Structured info rows (Address, Opening hours, Phone, Website, Extra, Coordinates)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val addressText = details.address ?: if (isEnriching) "Определяю адрес…" else null
                if (addressText != null) {
                    PlaceInfoRow(
                        icon = Icons.Default.LocationOn,
                        text = addressText,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                details.openingHours?.let { hours ->
                    val is24h = hours.contains("Круглосуточно", ignoreCase = true)
                    PlaceInfoRow(
                        icon = Icons.Default.AccessTime,
                        text = hours,
                        tint = if (is24h) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                details.phone?.let { phone ->
                    PlaceInfoRow(
                        icon = Icons.Default.Call,
                        text = phone,
                        tint = Color(0xFF1976D2),
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                            }
                        }
                    )
                }
                details.website?.let { url ->
                    val normalized = PlaceDetailsCodec.normalizeWebsiteUrl(url) ?: url
                    PlaceInfoRow(
                        icon = Icons.Default.Language,
                        text = PlaceDetailsCodec.formatWebsiteDisplay(normalized),
                        tint = Color(0xFF1976D2),
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
                            }
                        }
                    )
                }
                details.extra?.let { extra ->
                    PlaceInfoRow(
                        icon = Icons.Default.Place,
                        text = extra,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                PlaceInfoRow(
                    icon = Icons.Default.GpsFixed,
                    text = coordsText,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}

@Composable
private fun PlaceInfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = if (onClick != null) tint else MaterialTheme.colorScheme.onSurface,
            maxLines = 2
        )
    }
}

@Composable
private fun FullScreenSearchOverlay(
    query: String,
    visiblePlaces: List<MapPlace>,
    mapPois: List<MapPlace>,
    offlineResults: List<MapPlace>,
    onlineResults: List<MapPlace>,
    searchHistory: List<SearchHistoryEntry>,
    hasActiveRoute: Boolean,
    hasHome: Boolean,
    hasWork: Boolean,
    hasParking: Boolean,
    isSearchingOnline: Boolean,
    isLoadingMapPois: Boolean,
    referencePoint: GeoPoint,
    onQueryChange: (String) -> Unit,
    onSubmit: (String) -> Unit,
    onAddViaPoint: (MapPlace) -> Unit,
    onRefreshMapPois: () -> Unit,
    onSlotTap: (SavedPlaceSlot) -> Unit,
    onSaveParking: () -> Unit,
    onSaveHome: () -> Unit,
    onSaveWork: () -> Unit,
    onCategoryTap: (PlaceFilterGroup) -> Unit,
    onDismiss: () -> Unit,
    onSelectPlace: (MapPlace) -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val trimmedQuery = query.trim()

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    // Build suggestion rows WITHOUT filtering online address results by place.name!
    val suggestions = remember(trimmedQuery, visiblePlaces, mapPois, offlineResults, onlineResults, referencePoint) {
        if (trimmedQuery.length >= 2) {
            val seen = mutableListOf<Pair<MapPlace, Boolean>>() // pair(place, isOfflineOnly)
            fun addIfUnique(place: MapPlace, isOfflineOnly: Boolean) {
                val dup = seen.any { (existing, _) ->
                    existing.name.equals(place.name, ignoreCase = true) &&
                        GeoMath.distanceMeters(existing.point, place.point) < 35.0
                }
                if (!dup) seen.add(place to isOfflineOnly)
            }
            // 1. Live online address & place suggestions (Photon / Nominatim) — NEVER dropped!
            onlineResults.forEach { addIfUnique(it, false) }
            // 2. Offline Room matches (by name, category, AND street/house subtitle)
            offlineResults.forEach { addIfUnique(it, true) }
            // 3. Matching places already loaded on map
            val localPool = PlaceExtractor.filterAndSort(mapPois + visiblePlaces, PlaceFilterGroup.ALL, trimmedQuery, referencePoint)
            localPool.forEach { addIfUnique(it, true) }
            seen
        } else {
            val seen = LinkedHashMap<String, MapPlace>()
            (mapPois + visiblePlaces).forEach { p ->
                seen.putIfAbsent("${p.name.lowercase()}|${p.categoryKey}", p)
            }
            seen.values
                .sortedWith(
                    compareByDescending<MapPlace> { it.isSavedWaypoint }
                        .thenBy { GeoMath.distanceMeters(referencePoint, it.point) }
                )
                .map { it to false }
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top auto-focused search input bar
            Surface(
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = {
                        keyboardController?.hide()
                        onDismiss()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
                    }
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text(
                                        text = "Адрес, улица, дом или место…",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = query,
                                    onValueChange = onQueryChange,
                                    singleLine = true,
                                    textStyle = TextStyle(
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = MaterialTheme.typography.bodyLarge.fontSize
                                    ),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(
                                        onSearch = {
                                            keyboardController?.hide()
                                            onSubmit(query)
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(focusRequester)
                                )
                            }
                            if (isSearchingOnline) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = { onQueryChange("") },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Очистить", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    if (trimmedQuery.length >= 2) {
                        TextButton(onClick = {
                            keyboardController?.hide()
                            onSubmit(query)
                        }) {
                            Text("Найти")
                        }
                    }
                }
            }

            // Quick slots: Home, Work, Parking
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = hasHome,
                    onClick = { if (hasHome) onSlotTap(SavedPlaceSlot.HOME) else onSaveHome() },
                    label = { Text(if (hasHome) "Дом" else "+ Дом", style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = { Icon(Icons.Default.Home, null, Modifier.size(16.dp)) }
                )
                FilterChip(
                    selected = hasWork,
                    onClick = { if (hasWork) onSlotTap(SavedPlaceSlot.WORK) else onSaveWork() },
                    label = { Text(if (hasWork) "Работа" else "+ Работа", style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = { Icon(Icons.Default.Work, null, Modifier.size(16.dp)) }
                )
                FilterChip(
                    selected = hasParking,
                    onClick = { if (hasParking) onSlotTap(SavedPlaceSlot.PARKING) else onSaveParking() },
                    label = { Text(if (hasParking) "К машине" else "Парковка", style = MaterialTheme.typography.labelSmall) },
                    leadingIcon = { Icon(Icons.Default.LocalParking, null, Modifier.size(16.dp)) }
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                if (trimmedQuery.length < 2) {
                    // Quick categories
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PlaceFilterGroup.entries.filter { it != PlaceFilterGroup.ALL }.forEach { group ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onCategoryTap(group) },
                                    label = { Text(group.labelRu, style = MaterialTheme.typography.labelSmall) },
                                    leadingIcon = {
                                        Icon(
                                            categoryIcon(group),
                                            contentDescription = null,
                                            tint = Color(placeBadgeColorHex(group)),
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }

                    // Search history
                    if (searchHistory.isNotEmpty()) {
                        item {
                            Text(
                                text = "Недавние запросы",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                        items(searchHistory.take(6), key = { "hist_${it.query}" }) { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onQueryChange(entry.query)
                                        onSubmit(entry.query)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(
                                    Icons.Default.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = entry.query,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            HorizontalDivider(modifier = Modifier.padding(start = 50.dp))
                        }
                    }

                    // Nearby header
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Места рядом (${suggestions.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = onRefreshMapPois,
                                enabled = !isLoadingMapPois
                            ) {
                                Icon(Icons.Default.Refresh, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isLoadingMapPois) "Загрузка…" else "Обновить")
                            }
                        }
                    }
                }

                if (suggestions.isEmpty() && !isSearchingOnline) {
                    item {
                        Text(
                            text = if (trimmedQuery.length >= 2) {
                                "По запросу «$trimmedQuery» ничего не найдено. Проверьте название улицы/города или подключение к сети."
                            } else {
                                "Введите адрес (например, «Большая Покровская 20») или название места («Пятёрочка», «Аптека»)."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)
                        )
                    }
                }

                items(suggestions, key = { (place, off) -> "${place.id}_${if (off) "off" else "on"}" }) { (place, isOfflineOnly) ->
                    val dist = GeoMath.distanceMeters(referencePoint, place.point)
                    val details = PlaceDetailsCodec.decodeFromSubtitle(place.subtitle)
                    val isAddress = place.categoryLabelRu == "Адрес" || place.categoryKey in setOf("building", "street")
                    val badgeColor = if (isAddress) Color(0xFF546E7A) else Color(placeBadgeColorHex(place.filterGroup))
                    val openStatus = OpeningHoursEvaluator.evaluateNow(details.openingHours)
                    val subLine = buildList {
                        if (trimmedQuery.length >= 2 && isOfflineOnly) add("Офлайн")
                        if (openStatus.state != OpenState.UNKNOWN) add(openStatus.labelRu)
                        details.address?.let { add(it) }
                        if (details.address == null) add(place.categoryLabelRu)
                    }.joinToString(" • ")

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                keyboardController?.hide()
                                onSelectPlace(place)
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = badgeColor.copy(alpha = 0.14f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isAddress) Icons.Default.LocationOn else categoryIcon(place.filterGroup),
                                    contentDescription = null,
                                    tint = badgeColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = place.name,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = subLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = formatDistance(dist),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (hasActiveRoute) {
                                TextButton(
                                    onClick = {
                                        keyboardController?.hide()
                                        onAddViaPoint(place)
                                    }
                                ) {
                                    Text("+ Заезд", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 66.dp))
                }
            }
        }
    }
}

private fun formatDistance(meters: Double): String = if (meters >= 1000.0) {
    String.format(Locale.US, "%.1f км", meters / 1000.0)
} else {
    "${meters.roundToInt()} м"
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "${bytes / 1024L} КБ"
    else -> "$bytes Б"
}

@Composable
private fun SpeedLimitAndSpeedBadge(
    speedKmh: Int,
    limitInfo: RoadSpeedLimitInfo?,
    toleranceKmh: Int,
    onCycleTolerance: () -> Unit
) {
    val isExceeding = limitInfo?.isExceeding == true
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.clickable(onClick = onCycleTolerance)
    ) {
        limitInfo?.let { info ->
            Surface(
                shape = CircleShape,
                color = if (isExceeding) Color(0xFFD32F2F) else Color.White,
                border = BorderStroke(4.dp, Color(0xFFD32F2F)),
                shadowElevation = 6.dp,
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = info.limitKmh.toString(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isExceeding) Color.White else Color.Black,
                        maxLines = 1
                    )
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (isExceeding) Color(0xFFD32F2F) else Color.Black.copy(alpha = 0.72f),
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "$speedKmh км/ч",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
                Text(
                    text = "+$toleranceKmh",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.78f)
                )
            }
        }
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
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
            if (!isLiveEnabled) {
                Text(
                    text = "Живые пробки не подключены (нужен бесплатный ключ TomTom / XYZ). Показаны только ваши отметки — нажмите ⚙.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFFFB300),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenSettings() }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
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
    onTestTomTomKey: suspend (String) -> Result<Unit>,
    onDismiss: () -> Unit,
    onSave: (TrafficProviderMode, String, String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(currentMode) }
    var tomTomKey by remember { mutableStateOf(currentTomTomKey) }
    var customUrl by remember { mutableStateOf(currentCustomUrl) }
    var isTestingKey by remember { mutableStateOf(false) }
    var testStatusText by remember { mutableStateOf<String?>(null) }
    var testStatusOk by remember { mutableStateOf(false) }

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
                        onValueChange = {
                            tomTomKey = it
                            if (it.isNotBlank()) mode = TrafficProviderMode.TOMTOM_FREE_KEY
                            testStatusText = null
                        },
                        label = { Text("TomTom API Key") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://developer.tomtom.com/user/register"))
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Получить ключ", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = {
                                if (!isTestingKey) {
                                    isTestingKey = true
                                    testStatusText = null
                                    scope.launch {
                                        onTestTomTomKey(tomTomKey)
                                            .onSuccess {
                                                testStatusOk = true
                                                testStatusText = "Ключ работает ✓"
                                            }
                                            .onFailure { err ->
                                                testStatusOk = false
                                                testStatusText = err.message ?: "Ошибка проверки ключа"
                                            }
                                        isTestingKey = false
                                    }
                                }
                            },
                            enabled = !isTestingKey && tomTomKey.isNotBlank(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                if (isTestingKey) "Проверка…" else "Проверить",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                    testStatusText?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (testStatusOk) Color(0xFF66BB6A) else Color(0xFFEF5350)
                        )
                    }
                    Text(
                        "Бесплатный ключ выдаётся на developer.tomtom.com (без карты).",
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

private fun visibleBoundingBox(map: MapLibreMap?): BoundingBox? {
    val b = map?.projection?.visibleRegion?.latLngBounds ?: return null
    return BoundingBox(
        minLat = b.latitudeSouth,
        minLon = b.longitudeWest,
        maxLat = b.latitudeNorth,
        maxLon = b.longitudeEast
    )
}

private fun placeBadgeColorHex(group: PlaceFilterGroup): Int = when (group) {
    PlaceFilterGroup.FOOD -> AndroidColor.parseColor("#FF6D00")
    PlaceFilterGroup.SHOP -> AndroidColor.parseColor("#7B1FA2")
    PlaceFilterGroup.HEALTH -> AndroidColor.parseColor("#00897B")
    PlaceFilterGroup.FUEL -> AndroidColor.parseColor("#1976D2")
    PlaceFilterGroup.PARK -> AndroidColor.parseColor("#2E7D32")
    PlaceFilterGroup.TRANSPORT -> AndroidColor.parseColor("#0277BD")
    PlaceFilterGroup.SAVED -> AndroidColor.parseColor("#FFA000")
    PlaceFilterGroup.ALL -> AndroidColor.parseColor("#3949AB")
}

private fun categoryIcon(group: PlaceFilterGroup) = when (group) {
    PlaceFilterGroup.FOOD -> Icons.Default.Restaurant
    PlaceFilterGroup.SHOP -> Icons.Default.ShoppingBag
    PlaceFilterGroup.HEALTH -> Icons.Default.LocalHospital
    PlaceFilterGroup.FUEL -> Icons.Default.LocalGasStation
    PlaceFilterGroup.PARK -> Icons.Default.Park
    PlaceFilterGroup.TRANSPORT -> Icons.Default.DirectionsCar
    PlaceFilterGroup.SAVED -> Icons.Default.Bookmark
    PlaceFilterGroup.ALL -> Icons.Default.Place
}

private fun filterPoisForMap(places: List<MapPlace>, group: PlaceFilterGroup): List<MapPlace> {
    val nonCamera = places.filterNot {
        it.categoryKey.equals("speed_camera", ignoreCase = true) ||
            it.name.contains("камера скорости", ignoreCase = true)
    }
    return when (group) {
        PlaceFilterGroup.ALL -> nonCamera
        PlaceFilterGroup.SAVED -> nonCamera.filter { it.isSavedWaypoint }
        else -> nonCamera.filter { it.filterGroup == group }
    }
}

private fun buildStyleBuilder(region: OfflineRegion?, isNightMap: Boolean = false): Style.Builder = when {
    isNightMap -> Style.Builder().fromUri(OPENFREEMAP_DARK_STYLE_URL)
    region?.format == TileFormat.MBTILES && !region.localPath.isNullOrBlank() ->
        Style.Builder().fromJson(buildOfflineMbtilesStyleJson(region.localPath!!))
    region?.format == TileFormat.MAPLIBRE_OFFLINE && !region.styleUrl.isNullOrBlank() ->
        Style.Builder().fromUri(region.styleUrl!!)
    else ->
        Style.Builder().fromUri(MapLibreAreaDownloader.DEFAULT_STYLE_URL)
}

private fun trafficLayerKey(state: MapUiState): String = when {
    !state.trafficConfig.isEnabled -> "OFF"
    !state.trafficTileUrl.isNullOrBlank() ->
        "${state.trafficTileUrl}|${state.trafficIncidentTileUrl.orEmpty()}|${state.isNightMap}#${state.trafficRefreshToken}"
    else -> "MARKERS_ONLY"
}

private fun syncTrafficRasterLayer(style: Style, state: MapUiState): String {
    val key = trafficLayerKey(state)
    runCatching { style.removeLayer(LAYER_TRAFFIC_INCIDENTS_RASTER) }
    runCatching { style.removeSource(SOURCE_TRAFFIC_INCIDENTS_RASTER) }
    runCatching { style.removeLayer(LAYER_TRAFFIC) }
    runCatching { style.removeSource(SOURCE_TRAFFIC) }

    val baseUrl = state.trafficTileUrl
    if (state.trafficConfig.isEnabled && !baseUrl.isNullOrBlank()) {
        val resolvedUrl = if (baseUrl.contains("api.tomtom.com", ignoreCase = true)) {
            baseUrl
        } else {
            val separator = if (baseUrl.contains('?')) '&' else '?'
            "$baseUrl${separator}r=${state.trafficRefreshToken}"
        }
        val tileSet = TileSet("2.1.0", resolvedUrl)
        val source = RasterSource(SOURCE_TRAFFIC, tileSet, 256)
        val layer = RasterLayer(LAYER_TRAFFIC, SOURCE_TRAFFIC).withProperties(
            PropertyFactory.rasterOpacity(0.92f)
        )
        style.addSource(source)
        when {
            style.getLayer(LAYER_ROUTE_CASING) != null -> style.addLayerBelow(layer, LAYER_ROUTE_CASING)
            style.getLayer(LAYER_TRACK) != null -> style.addLayerBelow(layer, LAYER_TRACK)
            else -> style.addLayer(layer)
        }

        val incidentUrl = state.trafficIncidentTileUrl
        if (!incidentUrl.isNullOrBlank()) {
            val incTileSet = TileSet("2.1.0", incidentUrl)
            val incSource = RasterSource(SOURCE_TRAFFIC_INCIDENTS_RASTER, incTileSet, 256)
            val incLayer = RasterLayer(LAYER_TRAFFIC_INCIDENTS_RASTER, SOURCE_TRAFFIC_INCIDENTS_RASTER).withProperties(
                PropertyFactory.rasterOpacity(0.95f)
            )
            style.addSource(incSource)
            when {
                style.getLayer(LAYER_ROUTE_CASING) != null -> style.addLayerBelow(incLayer, LAYER_ROUTE_CASING)
                style.getLayer(LAYER_TRACK) != null -> style.addLayerBelow(incLayer, LAYER_TRACK)
                else -> style.addLayer(incLayer)
            }
        }
    }
    return key
}

@Composable
private fun GnssStatusBanner(
    status: GnssStatusInfo,
    isStale: Boolean,
    accuracyMeters: Float?,
    hasFinePermission: Boolean,
    regionName: String,
    onClick: () -> Unit
) {
    val accSuffix = if (accuracyMeters != null && !isStale) " • ±${accuracyMeters.roundToInt()} м" else ""
    val (icon, label, tint) = if (!hasFinePermission) {
        Triple(Icons.Default.GpsOff, "Включите точный GPS", Color(0xFFEF5350))
    } else {
        when (status) {
            is GnssStatusInfo.Disabled -> Triple(Icons.Default.GpsOff, "GPS выключен", Color(0xFFEF5350))
            is GnssStatusInfo.ColdStart -> Triple(
                Icons.Default.GpsNotFixed,
                "Холодный старт (${status.satellitesVisible} сп.)$accSuffix",
                Color(0xFFFFB300)
            )
            is GnssStatusInfo.Acquiring -> Triple(
                Icons.Default.GpsNotFixed,
                "Поиск сигнала (${status.satellitesUsed}/${status.satellitesVisible} сп.)$accSuffix",
                Color(0xFFFFB300)
            )
            is GnssStatusInfo.Locked -> {
                val satText = if (status.satellitesVisible > 0) {
                    "${status.satellitesUsed}/${status.satellitesVisible} сп."
                } else {
                    "${status.satellitesUsed} сп."
                }
                Triple(
                    Icons.Default.GpsFixed,
                    "GNSS ±${accuracyMeters?.roundToInt() ?: status.accuracyMeters.roundToInt()} м ($satText)",
                    Color(0xFF66BB6A)
                )
            }
            is GnssStatusInfo.SignalLost -> Triple(
                Icons.Default.GpsOff,
                "Нет сигнала — кэш",
                Color(0xFFFF7043)
            )
        }
    }
    val counts = status.constellationsOrEmpty()

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        tonalElevation = 4.dp,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        text = if (isStale) "$label • устар." else label,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = regionName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SatelliteBadge("GPS", counts.gps, Color(0xFF1976D2))
                    SatelliteBadge("ГЛО", counts.glonass, Color(0xFF2E7D32))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SatelliteBadge("Gal", counts.galileo, Color(0xFFF57C00))
                    SatelliteBadge("BDS", counts.beidou, Color(0xFF7B1FA2))
                    if (counts.other > 0) {
                        SatelliteBadge("Др", counts.other, Color(0xFF607D8B))
                    }
                }
            }
        }
    }
}

@Composable
private fun SatelliteBadge(
    label: String,
    count: Int,
    activeColor: Color
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (count > 0) {
            activeColor.copy(alpha = 0.16f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        }
    ) {
        Text(
            text = "$label $count",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (count > 0) FontWeight.SemiBold else FontWeight.Normal,
            color = if (count > 0) {
                activeColor
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            },
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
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
    speedKmh: Int,
    onStart: () -> Unit,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
    onAddWaypoint: () -> Unit,
    onShareGpx: () -> Unit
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
                        Text(
                            text = if (speedKmh > 0) "$speedKmh км/ч • готов" else "Готов к записи",
                            style = MaterialTheme.typography.titleSmall
                        )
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
                            text = "${recordingState.pointCount} т. • $speedKmh км/ч",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalIconButton(onClick = onShareGpx) {
                            Icon(Icons.Default.Share, contentDescription = "Поделиться GPX")
                        }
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

private fun ensureOverlayLayers(style: Style, density: Float, isNightMap: Boolean = false) {
    PoiMarkerBitmaps.registerAll(style, density)

    // Hide dull built-in OpenFreeMap POI layers and replace with Yandex/Google-style category pins + bold Russian labels.
    if (style.getSource("openmaptiles") != null) {
        style.getLayer("poi_r1")?.setProperties(PropertyFactory.visibility(Property.NONE))
        style.getLayer("poi_r7")?.setProperties(PropertyFactory.visibility(Property.NONE))
        style.getLayer("poi_r20")?.setProperties(PropertyFactory.visibility(Property.NONE))

        if (style.getLayer(LAYER_HOUSENUMBERS) == null) {
            val houseLabels = SymbolLayer(LAYER_HOUSENUMBERS, "openmaptiles").apply {
                setSourceLayer("housenumber")
                minZoom = 15.5f
                setProperties(
                    PropertyFactory.textField(Expression.get("housenumber")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                    PropertyFactory.textSize(11f),
                    PropertyFactory.textColor(
                        if (isNightMap) AndroidColor.parseColor("#CFD8DC") else AndroidColor.parseColor("#37474F")
                    ),
                    PropertyFactory.textHaloColor(
                        if (isNightMap) AndroidColor.parseColor("#11161A") else AndroidColor.WHITE
                    ),
                    PropertyFactory.textHaloWidth(1.5f)
                )
            }
            style.addLayer(houseLabels)
        }

        if (style.getLayer(LAYER_VECTOR_POI_ICONS) == null) {
            val vecPoiSymbols = SymbolLayer(LAYER_VECTOR_POI_ICONS, "openmaptiles").apply {
                setSourceLayer("poi")
                minZoom = 12.5f
                setFilter(
                    Expression.any(
                        Expression.has("name"),
                        Expression.has("name:nonlatin"),
                        Expression.has("name:ru")
                    )
                )
                setProperties(
                    PropertyFactory.iconImage(
                        Expression.match(
                            Expression.get("class"),
                            Expression.literal(PoiMarkerBitmaps.ICON_OTHER),
                            Expression.stop("cafe", Expression.literal(PoiMarkerBitmaps.ICON_FOOD)),
                            Expression.stop("restaurant", Expression.literal(PoiMarkerBitmaps.ICON_FOOD)),
                            Expression.stop("fast_food", Expression.literal(PoiMarkerBitmaps.ICON_FOOD)),
                            Expression.stop("bar", Expression.literal(PoiMarkerBitmaps.ICON_FOOD)),
                            Expression.stop("beer", Expression.literal(PoiMarkerBitmaps.ICON_FOOD)),
                            Expression.stop("bakery", Expression.literal(PoiMarkerBitmaps.ICON_FOOD)),
                            Expression.stop("shop", Expression.literal(PoiMarkerBitmaps.ICON_SHOP)),
                            Expression.stop("grocery", Expression.literal(PoiMarkerBitmaps.ICON_SHOP)),
                            Expression.stop("supermarket", Expression.literal(PoiMarkerBitmaps.ICON_SHOP)),
                            Expression.stop("clothing_store", Expression.literal(PoiMarkerBitmaps.ICON_SHOP)),
                            Expression.stop("alcohol_shop", Expression.literal(PoiMarkerBitmaps.ICON_SHOP)),
                            Expression.stop("pharmacy", Expression.literal(PoiMarkerBitmaps.ICON_HEALTH)),
                            Expression.stop("hospital", Expression.literal(PoiMarkerBitmaps.ICON_HEALTH)),
                            Expression.stop("clinic", Expression.literal(PoiMarkerBitmaps.ICON_HEALTH)),
                            Expression.stop("dentist", Expression.literal(PoiMarkerBitmaps.ICON_HEALTH)),
                            Expression.stop("fuel", Expression.literal(PoiMarkerBitmaps.ICON_FUEL)),
                            Expression.stop("bus", Expression.literal(PoiMarkerBitmaps.ICON_TRANSPORT)),
                            Expression.stop("rail", Expression.literal(PoiMarkerBitmaps.ICON_TRANSPORT)),
                            Expression.stop("bank", Expression.literal(PoiMarkerBitmaps.ICON_BANK)),
                            Expression.stop("atm", Expression.literal(PoiMarkerBitmaps.ICON_BANK)),
                            Expression.stop("park", Expression.literal(PoiMarkerBitmaps.ICON_PARK)),
                            Expression.stop("attraction", Expression.literal(PoiMarkerBitmaps.ICON_PARK)),
                            Expression.stop("museum", Expression.literal(PoiMarkerBitmaps.ICON_PARK)),
                            Expression.stop("lodging", Expression.literal(PoiMarkerBitmaps.ICON_HOTEL)),
                            Expression.stop("hotel", Expression.literal(PoiMarkerBitmaps.ICON_HOTEL))
                        )
                    ),
                    PropertyFactory.iconSize(0.85f),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                    PropertyFactory.iconPadding(3f),
                    PropertyFactory.textField(
                        Expression.coalesce(
                            Expression.get("name:ru"),
                            Expression.get("name:nonlatin"),
                            Expression.get("name"),
                            Expression.get("name:latin")
                        )
                    ),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(11.5f),
                    PropertyFactory.textAnchor(Property.TEXT_ANCHOR_LEFT),
                    PropertyFactory.textOffset(arrayOf(1.05f, 0f)),
                    PropertyFactory.textMaxWidth(9f),
                    PropertyFactory.textOptional(true),
                    PropertyFactory.textColor(
                        if (isNightMap) AndroidColor.parseColor("#ECEFF1") else AndroidColor.parseColor("#212121")
                    ),
                    PropertyFactory.textHaloColor(
                        if (isNightMap) AndroidColor.parseColor("#11161A") else AndroidColor.WHITE
                    ),
                    PropertyFactory.textHaloWidth(2.0f)
                )
            }
            style.addLayer(vecPoiSymbols)
        }
    }

    if (style.getSource(SOURCE_MAP_POIS) == null) {
        style.addSource(GeoJsonSource(SOURCE_MAP_POIS))
        style.addLayer(
            SymbolLayer(LAYER_MAP_POIS_SYMBOLS, SOURCE_MAP_POIS).apply {
                minZoom = 11.5f
                setProperties(
                    PropertyFactory.iconImage(Expression.get("iconId")),
                    PropertyFactory.iconSize(0.95f),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                    PropertyFactory.iconPadding(3f),
                    PropertyFactory.textField(Expression.get("name")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
                    PropertyFactory.textSize(12f),
                    PropertyFactory.textAnchor(Property.TEXT_ANCHOR_LEFT),
                    PropertyFactory.textOffset(arrayOf(1.1f, 0f)),
                    PropertyFactory.textMaxWidth(9f),
                    PropertyFactory.textOptional(true),
                    PropertyFactory.textColor(
                        if (isNightMap) AndroidColor.parseColor("#FFFFFF") else AndroidColor.parseColor("#1A1A1A")
                    ),
                    PropertyFactory.textHaloColor(
                        if (isNightMap) AndroidColor.parseColor("#0F1418") else AndroidColor.WHITE
                    ),
                    PropertyFactory.textHaloWidth(2.0f)
                )
            }
        )
    }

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
    if (style.getSource(SOURCE_ROUTE_ALTERNATIVES) == null) {
        style.addSource(GeoJsonSource(SOURCE_ROUTE_ALTERNATIVES))
        style.addLayer(
            LineLayer(LAYER_ROUTE_ALTERNATIVES, SOURCE_ROUTE_ALTERNATIVES).withProperties(
                PropertyFactory.lineColor(AndroidColor.parseColor("#78909C")),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineOpacity(0.72f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
    }
    if (style.getSource(SOURCE_ROUTE_PREVIEW) == null) {
        style.addSource(GeoJsonSource(SOURCE_ROUTE_PREVIEW))
        style.addLayer(
            LineLayer(LAYER_ROUTE_CASING, SOURCE_ROUTE_PREVIEW).withProperties(
                PropertyFactory.lineColor(AndroidColor.parseColor("#0D47A1")),
                PropertyFactory.lineWidth(9f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(LAYER_ROUTE_PREVIEW, SOURCE_ROUTE_PREVIEW).withProperties(
                PropertyFactory.lineColor(AndroidColor.parseColor("#2979FF")),
                PropertyFactory.lineWidth(5.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        )
        style.addLayer(
            LineLayer(LAYER_ROUTE_FALLBACK, SOURCE_ROUTE_PREVIEW).withProperties(
                PropertyFactory.lineColor(AndroidColor.parseColor("#00E676")),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineDasharray(arrayOf(2.0f, 1.5f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND)
            )
        )
    }
    if (style.getSource(SOURCE_ROUTE_VIA_POINTS) == null) {
        style.addSource(GeoJsonSource(SOURCE_ROUTE_VIA_POINTS))
        style.addLayer(
            CircleLayer(LAYER_ROUTE_VIA_POINTS, SOURCE_ROUTE_VIA_POINTS).withProperties(
                PropertyFactory.circleColor(AndroidColor.parseColor("#FF9800")),
                PropertyFactory.circleRadius(8f),
                PropertyFactory.circleStrokeWidth(2.5f),
                PropertyFactory.circleStrokeColor(AndroidColor.WHITE)
            )
        )
    }
    if (style.getSource(SOURCE_SELECTED_PLACE) == null) {
        style.addSource(GeoJsonSource(SOURCE_SELECTED_PLACE))
        style.addLayer(
            SymbolLayer(LAYER_SELECTED_PLACE_PIN, SOURCE_SELECTED_PLACE).withProperties(
                PropertyFactory.iconImage(PoiMarkerBitmaps.ICON_SELECTED),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                PropertyFactory.iconSize(1.0f),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        )
    }
    if (style.getSource(SOURCE_SPEED_CAMERAS) == null) {
        style.addSource(GeoJsonSource(SOURCE_SPEED_CAMERAS))
        style.addLayer(
            SymbolLayer(LAYER_SPEED_CAMERAS, SOURCE_SPEED_CAMERAS).withProperties(
                PropertyFactory.iconImage(PoiMarkerBitmaps.ICON_CAMERA),
                PropertyFactory.iconSize(0.9f),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.visibility(Property.NONE)
            )
        )
    }
    if (style.getSource(SOURCE_RULER) == null) {
        style.addSource(GeoJsonSource(SOURCE_RULER))
        style.addLayer(
            LineLayer(LAYER_RULER_LINE, SOURCE_RULER).withProperties(
                PropertyFactory.lineColor(AndroidColor.parseColor("#AB47BC")),
                PropertyFactory.lineWidth(4f),
                PropertyFactory.lineDasharray(arrayOf(1.5f, 1.5f))
            )
        )
        style.addLayer(
            CircleLayer(LAYER_RULER_POINTS, SOURCE_RULER).withProperties(
                PropertyFactory.circleColor(AndroidColor.parseColor("#CE93D8")),
                PropertyFactory.circleRadius(6f),
                PropertyFactory.circleStrokeWidth(2f),
                PropertyFactory.circleStrokeColor(AndroidColor.WHITE)
            )
        )
    }
    if (style.getSource(SOURCE_USER_HEADING) == null) {
        style.addSource(GeoJsonSource(SOURCE_USER_HEADING))
        style.addLayer(
            FillLayer(LAYER_USER_HEADING, SOURCE_USER_HEADING).withProperties(
                PropertyFactory.fillColor(AndroidColor.parseColor("#29B6F6")),
                PropertyFactory.fillOpacity(0.36f)
            )
        )
    }
    if (style.getSource(SOURCE_USER) == null) {
        style.addSource(GeoJsonSource(SOURCE_USER))
        style.addLayer(
            CircleLayer(LAYER_USER_HALO, SOURCE_USER).withProperties(
                PropertyFactory.circleColor(AndroidColor.parseColor("#29B6F6")),
                PropertyFactory.circleOpacity(0.24f),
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

private fun updateGeoJsonSources(style: Style, state: MapUiState, currentZoom: Double) {
    style.getSourceAs<GeoJsonSource>(SOURCE_TRACK)?.let { src ->
        if (state.activeTrackPoints.size >= 2) {
            val coords = state.activeTrackPoints.map { Point.fromLngLat(it.longitude, it.latitude) }
            src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(coords)))
        } else {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }
    // Sync vector POI layer category filter
    (style.getLayer(LAYER_VECTOR_POI_ICONS) as? SymbolLayer)?.let { layer ->
        val hasName = Expression.any(
            Expression.has("name"),
            Expression.has("name:nonlatin"),
            Expression.has("name:ru")
        )
        val filter = when (state.selectedPoiFilter) {
            PlaceFilterGroup.ALL -> hasName
            PlaceFilterGroup.SAVED -> Expression.literal(false)
            PlaceFilterGroup.FOOD -> Expression.all(
                hasName,
                Expression.`in`(
                    Expression.get("class"),
                    Expression.literal(arrayOf("cafe", "restaurant", "fast_food", "bar", "beer", "bakery"))
                )
            )
            PlaceFilterGroup.SHOP -> Expression.all(
                hasName,
                Expression.`in`(
                    Expression.get("class"),
                    Expression.literal(arrayOf("shop", "grocery", "supermarket", "clothing_store", "alcohol_shop"))
                )
            )
            PlaceFilterGroup.HEALTH -> Expression.all(
                hasName,
                Expression.`in`(
                    Expression.get("class"),
                    Expression.literal(arrayOf("pharmacy", "hospital", "clinic", "dentist"))
                )
            )
            PlaceFilterGroup.FUEL -> Expression.all(
                hasName,
                Expression.eq(Expression.get("class"), Expression.literal("fuel"))
            )
            PlaceFilterGroup.PARK -> Expression.all(
                hasName,
                Expression.`in`(
                    Expression.get("class"),
                    Expression.literal(arrayOf("park", "attraction", "museum"))
                )
            )
            PlaceFilterGroup.TRANSPORT -> Expression.all(
                hasName,
                Expression.`in`(
                    Expression.get("class"),
                    Expression.literal(arrayOf("bus", "rail", "airport"))
                )
            )
        }
        layer.setFilter(filter)
    }

    style.getSourceAs<GeoJsonSource>(SOURCE_MAP_POIS)?.let { src ->
        val filteredPois = filterPoisForMap(state.mapPois, state.selectedPoiFilter)
        val features = filteredPois.map { place ->
            Feature.fromGeometry(Point.fromLngLat(place.point.longitude, place.point.latitude)).apply {
                addStringProperty("id", place.id)
                addStringProperty("name", place.name)
                addStringProperty("class", place.categoryKey)
                addStringProperty("filterGroup", place.filterGroup.name)
                addStringProperty(
                    "iconId",
                    PoiMarkerBitmaps.iconIdForPlace(place.categoryKey, place.filterGroup, place.isSavedWaypoint)
                )
                place.subtitle?.let { addStringProperty("subtitle", it) }
                addBooleanProperty("isSaved", place.isSavedWaypoint)
            }
        }
        src.setGeoJson(FeatureCollection.fromFeatures(features))
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_WAYPOINTS)?.let { src ->
        val regular = state.waypoints.filter {
            !it.category.startsWith("traffic_") &&
                it.category != "speed_camera" &&
                !it.name.contains("камера скорости", ignoreCase = true)
        }
        val features = regular.map { wpt ->
            Feature.fromGeometry(Point.fromLngLat(wpt.point.longitude, wpt.point.latitude)).apply {
                addStringProperty("id", "saved_${wpt.id}")
                addStringProperty("name", wpt.name)
                addStringProperty("category", wpt.category)
                wpt.description?.let { addStringProperty("subtitle", it) }
                addNumberProperty("waypointId", wpt.id)
                addBooleanProperty("isSaved", true)
            }
        }
        src.setGeoJson(FeatureCollection.fromFeatures(features))
    }
    val hasRoute = state.previewRoute != null
    style.getSourceAs<GeoJsonSource>(SOURCE_SPEED_CAMERAS)?.let { src ->
        if (hasRoute) {
            val cameras = (state.waypoints.filter { it.category == "speed_camera" } + state.routeSpeedCameras)
            val features = cameras.map { wpt ->
                Feature.fromGeometry(Point.fromLngLat(wpt.point.longitude, wpt.point.latitude)).apply {
                    addStringProperty("id", "saved_${wpt.id}")
                    addStringProperty("name", wpt.name)
                    addStringProperty("category", wpt.category)
                    wpt.description?.let { addStringProperty("subtitle", it) }
                    addNumberProperty("waypointId", wpt.id)
                    addBooleanProperty("isSaved", true)
                }
            }
            src.setGeoJson(FeatureCollection.fromFeatures(features))
        } else {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }
    style.getLayer(LAYER_SPEED_CAMERAS)?.setProperties(
        PropertyFactory.visibility(if (hasRoute) Property.VISIBLE else Property.NONE)
    )
    style.getSourceAs<GeoJsonSource>(SOURCE_ROUTE_ALTERNATIVES)?.let { src ->
        val otherFeatures = state.routeAlternatives
            .filterIndexed { idx, _ -> idx != state.selectedRouteIndex }
            .filter { it.geometry.size >= 2 }
            .map { alt ->
                Feature.fromGeometry(
                    LineString.fromLngLats(alt.geometry.map { Point.fromLngLat(it.longitude, it.latitude) })
                )
            }
        src.setGeoJson(FeatureCollection.fromFeatures(otherFeatures))
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_ROUTE_VIA_POINTS)?.let { src ->
        val viaFeatures = state.routeViaPoints.map { via ->
            Feature.fromGeometry(Point.fromLngLat(via.point.longitude, via.point.latitude))
        }
        src.setGeoJson(FeatureCollection.fromFeatures(viaFeatures))
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_RULER)?.let { src ->
        val pts = state.rulerPoints
        val features = buildList {
            if (pts.size >= 2) {
                add(Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.longitude, it.latitude) })))
            }
            pts.forEach { add(Feature.fromGeometry(Point.fromLngLat(it.longitude, it.latitude))) }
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
    val route = state.previewRoute
    style.getSourceAs<GeoJsonSource>(SOURCE_ROUTE_PREVIEW)?.let { src ->
        val geom = route?.geometry
        if (geom != null && geom.size >= 2) {
            val coords = geom.map { Point.fromLngLat(it.longitude, it.latitude) }
            src.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(coords)))
        } else {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }
    val isFallback = route?.isFallbackStraightLine == true
    style.getLayer(LAYER_ROUTE_CASING)?.setProperties(
        PropertyFactory.visibility(if (route != null && !isFallback) Property.VISIBLE else Property.NONE)
    )
    style.getLayer(LAYER_ROUTE_PREVIEW)?.setProperties(
        PropertyFactory.visibility(if (route != null && !isFallback) Property.VISIBLE else Property.NONE)
    )
    style.getLayer(LAYER_ROUTE_FALLBACK)?.setProperties(
        PropertyFactory.visibility(if (route != null && isFallback) Property.VISIBLE else Property.NONE)
    )
    style.getSourceAs<GeoJsonSource>(SOURCE_SELECTED_PLACE)?.let { src ->
        val place = state.selectedPlace
        if (place != null) {
            src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(place.point.longitude, place.point.latitude)))
        } else {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }
    val fix = state.currentLocation
    style.getSourceAs<GeoJsonSource>(SOURCE_USER_HEADING)?.let { src ->
        if (fix != null) {
            val radiusMeters = GeoMath.metersPerPixel(fix.point.latitude, currentZoom) * 65.0
            val ring = HeadingConeBuilder.buildSectorPoints(
                center = fix.point,
                headingDegrees = state.headingDegrees,
                radiusMeters = radiusMeters
            ).map { Point.fromLngLat(it.longitude, it.latitude) }
            src.setGeoJson(Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))))
        } else {
            src.setGeoJson(FeatureCollection.fromFeatures(emptyArray()))
        }
    }
    style.getSourceAs<GeoJsonSource>(SOURCE_USER)?.let { src ->
        if (fix != null) {
            src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(fix.point.longitude, fix.point.latitude)))
        }
    }
}
