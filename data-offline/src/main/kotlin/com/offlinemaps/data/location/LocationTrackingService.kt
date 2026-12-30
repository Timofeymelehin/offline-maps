package com.offlinemaps.data.location

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.offlinemaps.core.contract.LocationProvider
import com.offlinemaps.core.contract.RecordingState
import com.offlinemaps.core.contract.TrackRecorder
import com.offlinemaps.core.model.GnssStatusInfo
import com.offlinemaps.core.model.PowerProfile
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

/**
 * Autonomous foreground service (`foregroundServiceType="location"`) that keeps GNSS
 * tracking alive when the screen is off or the app is backgrounded.
 *
 * Automatically downgrades polling frequency when Battery Saver or low-battery broadcasts fire.
 */
@AndroidEntryPoint
class LocationTrackingService : LifecycleService() {

    @Inject lateinit var locationProvider: LocationProvider
    @Inject lateinit var trackRecorder: TrackRecorder

    private var trackingJob: Job? = null
    private var uiObserverJob: Job? = null
    private lateinit var powerManager: PowerManager
    private lateinit var notificationManager: NotificationManager

    private val powerSaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    if (powerManager.isPowerSaveMode) {
                        locationProvider.updatePowerProfile(PowerProfile.POWER_SAVER)
                    } else {
                        locationProvider.updatePowerProfile(PowerProfile.BALANCED)
                    }
                }
                Intent.ACTION_BATTERY_LOW -> {
                    locationProvider.updatePowerProfile(PowerProfile.POWER_SAVER)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()

        val filter = IntentFilter().apply {
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(Intent.ACTION_BATTERY_LOW)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(powerSaveReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(powerSaveReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> {
                stopTracking()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SET_PROFILE -> {
                val profileName = intent.getStringExtra(EXTRA_POWER_PROFILE)
                profileName?.let { name ->
                    runCatching { PowerProfile.valueOf(name) }
                        .onSuccess { locationProvider.updatePowerProfile(it) }
                }
            }
            else -> startTracking()
        }
        return START_STICKY
    }

    private fun startTracking() {
        if (trackingJob?.isActive == true) return

        if (powerManager.isPowerSaveMode) {
            locationProvider.updatePowerProfile(PowerProfile.POWER_SAVER)
        }

        val initialNotification = buildNotification("Autonomous GNSS active", "Acquiring satellites…")
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, initialNotification, serviceType)

        trackingJob = lifecycleScope.launch {
            // Re-subscribe to LocationManager automatically whenever PowerProfile changes.
            locationProvider.currentPowerProfile.collectLatest { profile ->
                locationProvider.locationUpdates(profile).collect { fix ->
                    trackRecorder.ingestLocationFix(fix)
                }
            }
        }

        uiObserverJob = lifecycleScope.launch {
            trackRecorder.recordingState.collectLatest { state ->
                val gnssText = formatGnssStatus(locationProvider.gnssStatus.value)
                val title = when (state) {
                    is RecordingState.Idle -> "Offline GNSS ready"
                    is RecordingState.Recording -> {
                        val distKm = state.distanceMeters / 1000.0
                        val prefix = if (state.isPaused) "Paused" else "Recording"
                        String.format(Locale.US, "%s • %.2f km (%d pts)", prefix, distKm, state.pointCount)
                    }
                }
                notificationManager.notify(NOTIFICATION_ID, buildNotification(title, gnssText))
            }
        }
    }

    private fun stopTracking() {
        trackingJob?.cancel()
        uiObserverJob?.cancel()
        trackingJob = null
        uiObserverJob = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(powerSaveReceiver) }
        stopTracking()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline GNSS Tracking",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows autonomous GPS/GLONASS/Galileo tracking state"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(title: String, text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .build()

    private fun formatGnssStatus(status: GnssStatusInfo): String = when (status) {
        is GnssStatusInfo.Disabled -> "GPS disabled"
        is GnssStatusInfo.ColdStart -> "Cold start (${status.satellitesVisible} sats)"
        is GnssStatusInfo.Acquiring -> "Acquiring (${status.satellitesUsed}/${status.satellitesVisible} sats)"
        is GnssStatusInfo.Locked -> "Locked ±${status.accuracyMeters.toInt()} m (${status.satellitesUsed} sats)"
        is GnssStatusInfo.SignalLost -> "Signal lost — using last cached fix"
    }

    companion object {
        const val CHANNEL_ID = "offline_gnss_channel"
        const val NOTIFICATION_ID = 4001
        const val ACTION_START = "com.offlinemaps.action.START_TRACKING"
        const val ACTION_STOP = "com.offlinemaps.action.STOP_TRACKING"
        const val ACTION_SET_PROFILE = "com.offlinemaps.action.SET_PROFILE"
        const val EXTRA_POWER_PROFILE = "extra_power_profile"

        fun start(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocationTrackingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
