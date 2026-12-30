package com.offlinemaps.phone.ui.update

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlinemaps.core.update.AppUpdateInfo
import com.offlinemaps.core.update.GitAutoUpdater
import com.offlinemaps.core.update.GitRepoConfig
import com.offlinemaps.core.update.UpdateState
import com.offlinemaps.phone.BuildConfig
import com.offlinemaps.phone.update.ApkInstaller
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class UpdateUiState(
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val owner: String = "",
    val repo: String = "",
    val updateState: UpdateState = UpdateState.Idle,
    val noticeMessage: String? = null
)

@HiltViewModel
class UpdateViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val updater: GitAutoUpdater
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        updater.getRepoConfig().let { cfg ->
            UpdateUiState(
                currentVersion = BuildConfig.VERSION_NAME,
                owner = cfg.owner,
                repo = cfg.repo
            )
        }
    )
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            updater.state.collect { state ->
                _uiState.update { it.copy(updateState = state) }
            }
        }
    }

    fun onOwnerChanged(value: String) {
        _uiState.update { it.copy(owner = value, noticeMessage = null) }
    }

    fun onRepoChanged(value: String) {
        _uiState.update { it.copy(repo = value, noticeMessage = null) }
    }

    fun saveRepoConfig() {
        val cfg = GitRepoConfig(_uiState.value.owner, _uiState.value.repo)
        if (!cfg.isValid) {
            _uiState.update { it.copy(noticeMessage = "Введите корректные owner и repo без пробелов") }
            return
        }
        updater.setRepoConfig(cfg)
        _uiState.update { it.copy(noticeMessage = "Репозиторий сохранён: ${cfg.owner}/${cfg.repo}") }
    }

    fun checkForUpdates() {
        saveRepoConfig()
        val cfg = GitRepoConfig(_uiState.value.owner, _uiState.value.repo)
        if (!cfg.isValid) return
        viewModelScope.launch {
            updater.checkForUpdate(BuildConfig.VERSION_NAME)
        }
    }

    fun downloadUpdate(info: AppUpdateInfo) {
        viewModelScope.launch {
            updater.downloadUpdate(info)
        }
    }

    fun installApk(apkPath: String) {
        ApkInstaller.install(context, apkPath)
            .onFailure { err ->
                _uiState.update { it.copy(noticeMessage = err.message) }
            }
    }
}
