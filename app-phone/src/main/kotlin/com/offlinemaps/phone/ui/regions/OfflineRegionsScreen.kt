package com.offlinemaps.phone.ui.regions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinemaps.core.contract.InstallProgress
import com.offlinemaps.core.model.OfflineRegion
import com.offlinemaps.core.model.RegionStatus
import com.offlinemaps.core.model.TileFormat
import java.util.Locale
import kotlin.math.roundToInt

object RegionActionResolver {
    /**
     * Allows starting (or retrying) a download whenever no active in-memory download is running
     * and the region is not already installed — even if Room still holds a stale DOWNLOADING flag.
     */
    fun canStartDownload(status: RegionStatus, hasActiveProgress: Boolean): Boolean =
        !hasActiveProgress && status != RegionStatus.INSTALLED
}

@Composable
fun OfflineRegionsScreen(
    viewModel: RegionsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var regionToDelete by remember { mutableStateOf<OfflineRegion?>(null) }
    var showUrlDialog by remember { mutableStateOf(false) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(viewModel::importFromUri)
    }

    val filteredRegions = remember(state.regions, state.searchQuery, state.showInstalledOnly) {
        state.regions.filter { region ->
            val matchesFilter = !state.showInstalledOnly || region.status == RegionStatus.INSTALLED
            val q = state.searchQuery.trim()
            val matchesQuery = q.isEmpty() || region.name.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }.sortedWith(
            compareByDescending<OfflineRegion> { it.status == RegionStatus.INSTALLED }
                .thenBy { it.name }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text("Офлайн-регионы РФ", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Занято в памяти: ${formatMb(state.totalUsedBytes)} • Всего в каталоге: ${state.regions.size}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = viewModel::onSearchQueryChanged,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("Поиск региона РФ…") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = !state.showInstalledOnly,
                onClick = { viewModel.onFilterChanged(false) },
                label = { Text("Все (${state.regions.size})") }
            )
            FilterChip(
                selected = state.showInstalledOnly,
                onClick = { viewModel.onFilterChanged(true) },
                label = {
                    val count = state.regions.count { it.status == RegionStatus.INSTALLED }
                    Text("Скачанные ($count)")
                }
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { filePicker.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.FileOpen, contentDescription = null)
                Text(" Импорт")
            }
            OutlinedButton(
                onClick = { showUrlDialog = true },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Link, contentDescription = null)
                Text(" По URL")
            }
        }

        state.statusMessage?.let { msg ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = msg,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(Modifier.height(10.dp))

        if (filteredRegions.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Ничего не найдено", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Попробуйте другой запрос, скачайте область прямо на карте или импортируйте .mbtiles/.pmtiles.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filteredRegions, key = { it.id }) { region ->
                    RegionRow(
                        region = region,
                        progress = state.activeProgress[region.id],
                        onInstall = { viewModel.installRegion(region) },
                        onCancel = { viewModel.cancelDownload(region) },
                        onVerify = { viewModel.verifyRegion(region.id) },
                        onDelete = { regionToDelete = region }
                    )
                }
            }
        }
    }

    if (showUrlDialog) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showUrlDialog = false },
            title = { Text("Скачать карту по ссылке") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Название региона") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("URL (.mbtiles или .pmtiles)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.downloadFromUrl(name.ifBlank { "Карта по URL" }, url)
                        showUrlDialog = false
                    }
                ) { Text("Скачать") }
            },
            dismissButton = {
                TextButton(onClick = { showUrlDialog = false }) { Text("Отмена") }
            }
        )
    }

    regionToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { regionToDelete = null },
            title = { Text("Удалить «${target.name}»?") },
            text = { Text("Локальные данные (${formatMb(target.sizeBytes)}) будут удалены с устройства.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteRegion(target)
                        regionToDelete = null
                    }
                ) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { regionToDelete = null }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun RegionRow(
    region: OfflineRegion,
    progress: InstallProgress?,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onVerify: () -> Unit,
    onDelete: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        val canDownload = RegionActionResolver.canStartDownload(
            status = region.status,
            hasActiveProgress = progress != null
        )
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(region.name, style = MaterialTheme.typography.titleMedium)
                    val sizePrefix = if (region.status == RegionStatus.INSTALLED) "" else "~"
                    val formatLabel = if (region.format == TileFormat.MAPLIBRE_OFFLINE) "Вектор" else region.format.name
                    Text(
                        text = "$formatLabel • z${region.minZoom}-${region.maxZoom} • $sizePrefix${formatMb(region.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val displayStatus = if (region.status == RegionStatus.DOWNLOADING && progress == null) {
                    RegionStatus.AVAILABLE
                } else {
                    region.status
                }
                StatusChip(
                    status = displayStatus,
                    onClick = {
                        if (canDownload) {
                            onInstall()
                        }
                    }
                )
            }

            if (progress != null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth()
                )
                val progressText = if (region.format == TileFormat.MAPLIBRE_OFFLINE) {
                    "Тайлы: ${(progress.fraction * 100).roundToInt()}% (${progress.bytesProcessed}/${progress.totalBytes})"
                } else {
                    "${formatMb(progress.bytesProcessed)} / ${formatMb(progress.totalBytes)}"
                }
                Text(text = progressText, style = MaterialTheme.typography.labelSmall)
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (progress != null) {
                    FilledTonalButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = null)
                        Text(" Отмена")
                    }
                } else if (canDownload) {
                    FilledTonalButton(onClick = onInstall) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Text(" Скачать")
                    }
                }
                if (region.status == RegionStatus.INSTALLED) {
                    IconButton(onClick = onVerify) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = "Проверить")
                    }
                }
                if (region.status == RegionStatus.INSTALLED || region.status == RegionStatus.CORRUPTED) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = "Удалить")
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusChip(status: RegionStatus, onClick: () -> Unit = {}) {
    val (label, color, icon) = when (status) {
        RegionStatus.INSTALLED -> Triple("Скачан", Color(0xFF66BB6A), Icons.Default.CheckCircle)
        RegionStatus.DOWNLOADING -> Triple("Загрузка…", Color(0xFFFFB300), Icons.Default.Download)
        RegionStatus.CORRUPTED -> Triple("Ошибка", Color(0xFFEF5350), Icons.Default.Error)
        RegionStatus.UPDATE_AVAILABLE -> Triple("Обновление", Color(0xFF29B6F6), Icons.Default.Download)
        RegionStatus.AVAILABLE -> Triple("Доступен", Color.Gray, Icons.Default.Download)
    }
    AssistChip(
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = color) }
    )
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
