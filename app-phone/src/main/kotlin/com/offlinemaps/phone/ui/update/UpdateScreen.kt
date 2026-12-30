package com.offlinemaps.phone.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.offlinemaps.core.update.UpdateState
import java.util.Locale

@Composable
fun UpdateScreen(
    viewModel: UpdateViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Автообновления из Git", style = MaterialTheme.typography.headlineSmall)
        Text(
            text = "Текущая версия: v${state.currentVersion}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Репозиторий GitHub Releases", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = state.owner,
                    onValueChange = viewModel::onOwnerChanged,
                    label = { Text("Owner / организация") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = state.repo,
                    onValueChange = viewModel::onRepoChanged,
                    label = { Text("Название репозитория") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::saveRepoConfig) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Text(" Сохранить")
                    }
                    Button(
                        onClick = viewModel::checkForUpdates,
                        enabled = state.updateState !is UpdateState.Checking &&
                            state.updateState !is UpdateState.Downloading
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Text(" Проверить")
                    }
                }
            }
        }

        state.noticeMessage?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
        }

        UpdateStatusCard(
            updateState = state.updateState,
            onDownload = viewModel::downloadUpdate,
            onInstall = viewModel::installApk
        )
    }
}

@Composable
private fun UpdateStatusCard(
    updateState: UpdateState,
    onDownload: (com.offlinemaps.core.update.AppUpdateInfo) -> Unit,
    onInstall: (String) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (updateState) {
                is UpdateState.Idle -> {
                    Text(
                        "Навигация и GNSS полностью автономны. Интернет используется только при нажатии «Проверить».",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                is UpdateState.Checking -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator()
                        Text("Запрос последнего релиза в GitHub…")
                    }
                }
                is UpdateState.UpToDate -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Verified, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Установлена актуальная версия v${updateState.currentVersion}")
                    }
                }
                is UpdateState.Offline -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.CloudOff, contentDescription = null)
                        Text("Нет сети / авиарежим. Проверка обновлений отложена.")
                    }
                }
                is UpdateState.Available -> {
                    val info = updateState.info
                    Text("Доступна версия ${info.tagName}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = String.format(Locale.US, "Размер APK: %.1f МБ", info.apkSizeBytes / (1024.0 * 1024.0)),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Text(info.releaseNotes, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = { onDownload(info) }) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Text(" Скачать обновление")
                    }
                }
                is UpdateState.Downloading -> {
                    Text("Загрузка ${updateState.info.tagName}…", style = MaterialTheme.typography.titleSmall)
                    LinearProgressIndicator(
                        progress = { updateState.fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%.1f / %.1f МБ",
                            updateState.bytesDownloaded / (1024.0 * 1024.0),
                            updateState.totalBytes / (1024.0 * 1024.0)
                        ),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                is UpdateState.ReadyToInstall -> {
                    Text("APK ${updateState.info.tagName} готов к установке", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = { onInstall(updateState.apkPath) }) {
                        Icon(Icons.Default.InstallMobile, contentDescription = null)
                        Text(" Установить APK")
                    }
                }
                is UpdateState.Error -> {
                    Text(
                        text = updateState.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}
