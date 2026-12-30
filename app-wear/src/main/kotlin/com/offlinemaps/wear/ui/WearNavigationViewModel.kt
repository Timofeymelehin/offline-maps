package com.offlinemaps.wear.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.offlinemaps.core.contract.RecordingState
import com.offlinemaps.core.contract.TrackRecorder
import com.offlinemaps.core.contract.WearSyncTransport
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.LocationFix
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.sync.SyncPacket
import com.offlinemaps.wear.coordinator.WearMode
import com.offlinemaps.wear.coordinator.WearNavigationCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WearUiState(
    val mode: WearMode = WearMode.AUTONOMOUS,
    val fix: LocationFix? = null,
    val targetWaypoint: Waypoint? = null,
    val activeTurn: SyncPacket.NavigationTurnPacket? = null,
    val distanceToTargetMeters: Double? = null,
    val arrowAngleDegrees: Float = 0f,
    val headingDegrees: Float = 0f,
    val recordingState: RecordingState = RecordingState.Idle
)

@HiltViewModel
class WearNavigationViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val coordinator: WearNavigationCoordinator,
    private val trackRecorder: TrackRecorder,
    private val wearSync: WearSyncTransport
) : ViewModel(), SensorEventListener {

    private val _uiState = MutableStateFlow(WearUiState())
    val uiState: StateFlow<WearUiState> = _uiState.asStateFlow()

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    init {
        coordinator.start()
        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }

        viewModelScope.launch {
            coordinator.mode.collect { mode ->
                _uiState.update { it.copy(mode = mode) }
            }
        }
        viewModelScope.launch {
            coordinator.currentFix.collect { fix ->
                _uiState.update { recalculateTargetVector(it.copy(fix = fix)) }
            }
        }
        viewModelScope.launch {
            coordinator.nearbyPois.collect { pois ->
                _uiState.update { recalculateTargetVector(it.copy(targetWaypoint = pois.firstOrNull())) }
            }
        }
        viewModelScope.launch {
            coordinator.activeTurn.collect { turn ->
                _uiState.update { it.copy(activeTurn = turn) }
            }
        }
        viewModelScope.launch {
            trackRecorder.recordingState.collect { rec ->
                _uiState.update { it.copy(recordingState = rec) }
            }
        }
    }

    fun toggleRecording() {
        viewModelScope.launch {
            val isRecording = _uiState.value.recordingState is RecordingState.Recording
            if (_uiState.value.mode == WearMode.COMPANION) {
                val cmd = if (isRecording) {
                    SyncPacket.ControlCommandPacket.Command.STOP_RECORDING
                } else {
                    SyncPacket.ControlCommandPacket.Command.START_RECORDING
                }
                wearSync.sendPacket(
                    SyncPacket.ControlCommandPacket(
                        sequenceId = System.currentTimeMillis(),
                        timestampMs = System.currentTimeMillis(),
                        command = cmd
                    )
                )
            } else {
                if (isRecording) {
                    trackRecorder.stopRecording().onSuccess { track ->
                        // Best-effort sync back to phone when BT returns
                        wearSync.sendCompressedTrack(track)
                    }
                } else {
                    trackRecorder.startRecording("Watch Track ${System.currentTimeMillis() / 1000}")
                }
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            SensorManager.getOrientation(rotationMatrix, orientationAngles)
            val heading = ((Math.toDegrees(orientationAngles[0].toDouble()) + 360.0) % 360.0).toFloat()
            _uiState.update { recalculateTargetVector(it.copy(headingDegrees = heading)) }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun recalculateTargetVector(state: WearUiState): WearUiState {
        val fix = state.fix ?: return state
        val target = state.targetWaypoint ?: return state.copy(
            distanceToTargetMeters = null,
            arrowAngleDegrees = -state.headingDegrees
        )
        val distance = GeoMath.distanceMeters(fix.point, target.point)
        val bearing = GeoMath.bearingDegrees(fix.point, target.point)
        val relative = GeoMath.relativeBearingDegrees(bearing, state.headingDegrees)
        return state.copy(
            distanceToTargetMeters = distance,
            arrowAngleDegrees = relative
        )
    }

    override fun onCleared() {
        sensorManager.unregisterListener(this)
        super.onCleared()
    }
}
