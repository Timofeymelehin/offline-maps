package com.offlinemaps.wear.coordinator

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.offlinemaps.core.contract.LocationProvider
import com.offlinemaps.core.contract.TrackRecorder
import com.offlinemaps.core.contract.WearSyncTransport
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.LocationFix
import com.offlinemaps.core.model.PowerProfile
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.sync.SyncConnectionState
import com.offlinemaps.core.sync.SyncPacket
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

enum class WearMode {
    /** Phone is connected over Bluetooth; watch disables its own GPS radio to save battery. */
    COMPANION,

    /** Phone link absent/lost; watch uses its own built-in GNSS and local Room DB. */
    AUTONOMOUS
}

/**
 * Orchestrates seamless dual-mode operation between Companion (Bluetooth) and Autonomous (Watch GPS).
 * Automatically fails over to watch GNSS if Bluetooth packets stop arriving for > 15 seconds,
 * and delivers turn-by-turn navigation prompts with haptic vibration.
 */
@Singleton
class WearNavigationCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val locationProvider: LocationProvider,
    private val trackRecorder: TrackRecorder,
    private val wearSync: WearSyncTransport
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _mode = MutableStateFlow(WearMode.AUTONOMOUS)
    val mode: StateFlow<WearMode> = _mode.asStateFlow()

    private val _currentFix = MutableStateFlow<LocationFix?>(null)
    val currentFix: StateFlow<LocationFix?> = _currentFix.asStateFlow()

    private val _nearbyPois = MutableStateFlow<List<Waypoint>>(emptyList())
    val nearbyPois: StateFlow<List<Waypoint>> = _nearbyPois.asStateFlow()

    private val _activeTurn = MutableStateFlow<SyncPacket.NavigationTurnPacket?>(null)
    val activeTurn: StateFlow<SyncPacket.NavigationTurnPacket?> = _activeTurn.asStateFlow()

    private var watchGpsJob: Job? = null
    private var lastPhonePacketAtMs: Long = 0L

    fun start() {
        scope.launch {
            wearSync.refreshConnectionState()
            if (wearSync.connectionState.value == SyncConnectionState.CONNECTED_BLUETOOTH) {
                switchToMode(WearMode.COMPANION)
                requestPhoneSnapshot()
            } else {
                switchToMode(WearMode.AUTONOMOUS)
            }
        }

        scope.launch {
            wearSync.incomingPackets.collect { packet ->
                lastPhonePacketAtMs = System.currentTimeMillis()
                when (packet) {
                    is SyncPacket.LocationDeltaPacket -> {
                        if (_mode.value != WearMode.COMPANION) {
                            switchToMode(WearMode.COMPANION)
                        }
                        val fix = LocationFix(
                            point = GeoPoint(
                                latitude = packet.latitudeE6 / 1_000_000.0,
                                longitude = packet.longitudeE6 / 1_000_000.0,
                                altitudeMeters = packet.altitudeMeters?.toDouble()
                            ),
                            accuracyMeters = packet.accuracyDecimeters / 10f,
                            speedMps = packet.speedCms?.div(100f),
                            bearingDegrees = packet.bearingDegrees?.toFloat(),
                            timestampMs = packet.timestampMs,
                            provider = "phone-bt"
                        )
                        _currentFix.value = fix
                    }
                    is SyncPacket.NearbyPoisPacket -> {
                        _nearbyPois.value = packet.pois
                    }
                    is SyncPacket.NavigationTurnPacket -> {
                        _activeTurn.value = packet
                        if (packet.shouldVibrate) triggerTurnVibration()
                    }
                    else -> Unit
                }
            }
        }

        // Failover watchdog: if Bluetooth drops silently for > 15s, wake up watch GNSS.
        scope.launch {
            while (isActive) {
                delay(5_000L)
                val now = System.currentTimeMillis()
                if (_mode.value == WearMode.COMPANION && now - lastPhonePacketAtMs > BT_FAILOVER_TIMEOUT_MS) {
                    switchToMode(WearMode.AUTONOMOUS)
                }
            }
        }
    }

    private fun switchToMode(target: WearMode) {
        _mode.value = target
        when (target) {
            WearMode.COMPANION -> {
                watchGpsJob?.cancel()
                watchGpsJob = null
            }
            WearMode.AUTONOMOUS -> {
                if (watchGpsJob?.isActive == true) return
                watchGpsJob = scope.launch {
                    locationProvider.getLastKnownLocation()?.let { _currentFix.value = it }
                    locationProvider.locationUpdates(PowerProfile.BALANCED).collect { fix ->
                        _currentFix.value = fix
                        trackRecorder.ingestLocationFix(fix)
                    }
                }
            }
        }
    }

    @Suppress("MissingPermission")
    private fun triggerTurnVibration() {
        runCatching {
            val pattern = longArrayOf(0L, 120L, 80L, 120L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        }
    }

    fun requestPhoneSnapshot() {
        scope.launch {
            wearSync.sendPacket(
                SyncPacket.ControlCommandPacket(
                    sequenceId = System.currentTimeMillis(),
                    timestampMs = System.currentTimeMillis(),
                    command = SyncPacket.ControlCommandPacket.Command.REQUEST_SYNC_SNAPSHOT
                )
            )
        }
    }

    companion object {
        private const val BT_FAILOVER_TIMEOUT_MS = 15_000L
    }
}
