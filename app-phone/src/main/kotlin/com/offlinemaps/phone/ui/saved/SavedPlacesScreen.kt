package com.offlinemaps.phone.ui.saved

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.model.SavedPlaceSlot
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.phone.places.PlaceCategoryMapper
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SavedPlacesScreen(
    onOpenMap: () -> Unit,
    viewModel: SavedPlacesViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) }
    var renameTarget by remember { mutableStateOf<Waypoint?>(null) }
    var categoryFilter by remember { mutableStateOf("ALL") }

    val tabTitles = listOf(
        "Места (${state.waypoints.size})",
        "Маршруты (${state.cachedRoutes.size})",
        "Треки (${state.tracks.size})"
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = "Мои места и треки",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )

        state.message?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.clearMessage() }
            ) {
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        TabRow(selectedTabIndex = selectedTab) {
            tabTitles.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }

        when (selectedTab) {
            0 -> {
                val filteredWaypoints = remember(state.waypoints, categoryFilter) {
                    when (categoryFilter) {
                        "ALL" -> state.waypoints.filter { !it.category.startsWith("traffic_") && it.category != "speed_camera" }
                        "CAMERAS" -> state.waypoints.filter { it.category == "speed_camera" }
                        "TRAFFIC" -> state.waypoints.filter { it.category.startsWith("traffic_") }
                        else -> state.waypoints.filter { it.category == categoryFilter }
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item { Spacer(Modifier.height(4.dp)) }

                    // Quick slots: Home / Work / Parking
                    val slots = listOfNotNull(
                        state.homeSlot?.let { Triple(SavedPlaceSlot.HOME, Icons.Default.Home, it) },
                        state.workSlot?.let { Triple(SavedPlaceSlot.WORK, Icons.Default.Work, it) },
                        state.parkingSlot?.let { Triple(SavedPlaceSlot.PARKING, Icons.Default.LocalParking, it) }
                    )
                    if (slots.isNotEmpty()) {
                        items(slots, key = { "slot_${it.first.name}" }) { (slotType, icon, place) ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.openSlotOnMap(place, onOpenMap) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(place.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = place.categoryLabelRu,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { viewModel.clearSlot(slotType) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Очистить слот")
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = categoryFilter == "ALL",
                                onClick = { categoryFilter = "ALL" },
                                label = { Text("Избранное", style = MaterialTheme.typography.labelSmall) }
                            )
                            FilterChip(
                                selected = categoryFilter == "CAMERAS",
                                onClick = { categoryFilter = "CAMERAS" },
                                label = { Text("Камеры", style = MaterialTheme.typography.labelSmall) }
                            )
                            FilterChip(
                                selected = categoryFilter == "TRAFFIC",
                                onClick = { categoryFilter = "TRAFFIC" },
                                label = { Text("Отметки пробок", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    if (filteredWaypoints.isEmpty()) {
                        item {
                            Text(
                                text = "Пока нет сохранённых точек. Нажмите на любое место на карте и выберите «Сохранить».",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        items(filteredWaypoints, key = { it.id }) { wpt ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.openWaypointOnMap(wpt, onOpenMap) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Bookmark,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(wpt.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = wpt.description?.takeIf { it.isNotBlank() }
                                                ?: PlaceCategoryMapper.labelRu(wpt.category),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { renameTarget = wpt }) {
                                        Icon(Icons.Default.Edit, contentDescription = "Переименовать")
                                    }
                                    IconButton(onClick = { viewModel.deleteWaypoint(wpt.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Удалить")
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
            1 -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.cachedRoutes.isEmpty()) {
                        item {
                            Text(
                                text = "Кэшированных маршрутов пока нет. Постройте маршрут на карте — он сохранится для работы без интернета.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        items(state.cachedRoutes, key = { it.id }) { saved ->
                            val mins = (saved.route.estimatedDurationSeconds / 60L).coerceAtLeast(1L)
                            val profLabel = when (saved.profile) {
                                RoutingProfile.CAR -> "Авто"
                                RoutingProfile.BIKE -> "Вело"
                                RoutingProfile.FOOT -> "Пешком"
                            }
                            val dist = formatDist(saved.route.totalDistanceMeters)
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.openRouteOnMap(saved, onOpenMap) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.Directions, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(saved.destinationName, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "$profLabel • $dist • ~$mins мин" +
                                                if (saved.route.isFallbackStraightLine) " (по прямой)" else " (офлайн-кэш)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { viewModel.deleteRoute(saved.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Удалить маршрут")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.tracks.isEmpty()) {
                        item {
                            Text(
                                text = "Записанных треков пока нет. Нажмите красную кнопку записи на карте.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else {
                        items(state.tracks, key = { it.id }) { track ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(Icons.Default.Route, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(track.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            text = "${formatDist(track.distanceMeters)} • +${track.elevationGainMeters.roundToInt()} м • ${track.pointCount} т.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { viewModel.shareTrackGpx(track) }) {
                                        Icon(Icons.Default.Share, contentDescription = "Поделиться GPX")
                                    }
                                    IconButton(onClick = { viewModel.deleteTrack(track.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Удалить трек")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { target ->
        var text by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Переименовать точку") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Название") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameWaypoint(target.id, text)
                        renameTarget = null
                    },
                    enabled = text.isNotBlank()
                ) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Отмена") }
            }
        )
    }
}

private fun formatDist(meters: Double): String = if (meters >= 1000.0) {
    String.format(Locale.US, "%.1f км", meters / 1000.0)
} else {
    "${meters.roundToInt()} м"
}
