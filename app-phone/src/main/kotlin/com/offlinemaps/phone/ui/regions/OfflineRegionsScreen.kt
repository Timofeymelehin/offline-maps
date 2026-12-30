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
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import java.util.Locale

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {
        Text("Офлайн-регионы карт", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Занято в памяти: ${formatMb(state.totalUsedBytes)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(10.dp))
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

        Spacer(Modifier.height(12.dp))

        if (state.regions.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Регионы не добавлены", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Скачайте область прямо на вкладке «Карта», импортируйте .mbtiles/.pmtiles с телефона или вставьте прямую ссылку.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(state.regions, key = { it.id }) { region ->
                    RegionRow(
                        region = region,
                        progress = state.activeProgress[region.id],
                        onInstall = { viewModel.installRegion(region.id) },
                        onCancel = { viewModel.cancelDownload(region.id) },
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
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(region.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${region.format.name} • z${region.minZoom}-${region.maxZoom} • ${formatMb(region.sizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusChip(region.status)
            }

            if (progress != null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "${progress.phase.name} • ${formatMb(progress.bytesProcessed)} / ${formatMb(progress.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (progress != null) {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.Default.Close, contentDescription = "Отменить")
                    }
                } else if (region.status == RegionStatus.AVAILABLE || region.status == RegionStatus.CORRUPTED) {
                    IconButton(onClick = onInstall) {
                        Icon(Icons.Default.Download, contentDescription = "Скачать")
                    }
                }
                if (region.status == RegionStatus.INSTALLED) {
                    IconButton(onClick = onVerify) {
                        Icon(Icons.Default.VerifiedUser, contentDescription = "Проверить")
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Удалить")
                }
            }
        }
    }
}

@Composable
private fun StatusChip(status: RegionStatus) {
    val (label, color, icon) = when (status) {
        RegionStatus.INSTALLED -> Triple("Установлен", Color(0xFF66BB6A), Icons.Default.CheckCircle)
        RegionStatus.DOWNLOADING -> Triple("Загрузка…", Color(0xFFFFB300), Icons.Default.Download)
        RegionStatus.CORRUPTED -> Triple("Повреждён", Color(0xFFEF5350), Icons.Default.Error)
        RegionStatus.UPDATE_AVAILABLE -> Triple("Обновление", Color(0xFF29B6F6), Icons.Default.Download)
        RegionStatus.AVAILABLE -> Triple("Доступен", Color.Gray, Icons.Default.Download)
    }
    AssistChip(
        onClick = {},
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = color) }
    )
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
