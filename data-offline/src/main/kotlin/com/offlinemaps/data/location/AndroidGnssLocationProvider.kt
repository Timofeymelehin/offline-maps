package com.offlinemaps.data.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.offlinemaps.core.contract.LocationProvider
import com.offlinemaps.core.filter.KalmanLocationFilter
import com.offlinemaps.core.filter.LocationFilter
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.GnssStatusInfo
import com.offlinemaps.core.model.LocationFix
import com.offlinemaps.core.model.PowerProfile
import com.offlinemaps.data.db.LastLocationDao
import com.offlinemaps.data.db.LastLocationEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure GNSS LocationProvider built directly on Android [LocationManager].
 *
 * Strictly avoids NETWORK_PROVIDER and cellular/Wi-Fi triangulation so behavior is identical
 * in airplane mode and deep backcountry without internet.
 *
 * Uses minDistance = 0f so stationary users get their first fix immediately upon locking 4+
 * satellites; track recording distance deduplication lives in TrackRecorderImpl.
 */
@Singleton
class AndroidGnssLocationProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lastLocationDao: LastLocationDao
) : LocationProvider {

    private val locationManager: LocationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val filter: LocationFilter = KalmanLocationFilter(maxAccuracyMeters = 250f)

    private val _gnssStatus = MutableStateFlow<GnssStatusInfo>(GnssStatusInfo.Disabled)
    override val gnssStatus: StateFlow<GnssStatusInfo> = _gnssStatus.asStateFlow()

    private val _currentPowerProfile = MutableStateFlow(PowerProfile.BALANCED)
    override val currentPowerProfile: StateFlow<PowerProfile> = _currentPowerProfile.asStateFlow()

    @Volatile
    private var lastFixTimestampMs: Long? = null
    @Volatile
    private var satellitesVisible: Int = 0
    @Volatile
    private var satellitesUsed: Int = 0
    @Volatile
    private var startedAtMs: Long = 0L

    override fun updatePowerProfile(profile: PowerProfile) {
        _currentPowerProfile.value = profile
    }

    @SuppressLint("MissingPermission")
    override suspend fun getLastKnownLocation(): LocationFix? {
        val cached = lastLocationDao.getLastLocation()?.let { entity ->
            LocationFix(
                point = GeoPoint(entity.latitude, entity.longitude, entity.altitudeMeters),
                accuracyMeters = entity.accuracyMeters,
                bearingDegrees = entity.bearingDegrees,
                speedMps = entity.speedMps,
                timestampMs = entity.timestampMs,
                provider = entity.provider,
                satellitesUsed = entity.satellitesUsed,
                isStale = true,
                isFiltered = true
            )
        }

        // Compare with OS GPS cached fix (never NETWORK_PROVIDER).
        val osGps = runCatching {
            locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        }.getOrNull()?.toLocationFix(satellitesUsed = 0, isStale = true)

        return when {
            cached == null -> osGps
            osGps == null -> cached
            osGps.timestampMs >= cached.timestampMs -> osGps
            else -> cached
        }
    }

    @SuppressLint("MissingPermission")
    override fun locationUpdates(profile: PowerProfile): Flow<LocationFix> = callbackFlow {
        if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            _gnssStatus.value = GnssStatusInfo.Disabled
            getLastKnownLocation()?.let { trySend(it) }
            awaitClose { }
            return@callbackFlow
        }

        filter.reset()
        startedAtMs = SystemClock.elapsedRealtime()
        lastFixTimestampMs = null
        _gnssStatus.value = GnssStatusInfo.ColdStart(elapsedMs = 0L)

        // Immediately emit cached position (marked stale) so UI shows an anchor during cold start.
        launch(Dispatchers.IO) {
            getLastKnownLocation()?.let { trySend(it) }
        }

        val mainHandler = Handler(Looper.getMainLooper())
        val currentLocCancel = CancellationSignal()

        val gnssCallback = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                var visible = 0
                var used = 0
                for (i in 0 until status.satelliteCount) {
                    visible++
                    if (status.usedInFix(i)) used++
                }
                satellitesVisible = visible
                satellitesUsed = used

                if (lastFixTimestampMs == null) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAtMs
                    _gnssStatus.value = if (used > 0 || visible >= 4) {
                        GnssStatusInfo.Acquiring(visible, used)
                    } else {
                        GnssStatusInfo.ColdStart(elapsed, visible)
                    }
                }
            }
        }

        fun acceptFix(location: Location) {
            val raw = location.toLocationFix(satellitesUsed = satellitesUsed, isStale = false)
            val filtered = filter.process(raw) ?: raw.copy(isFiltered = false)

            lastFixTimestampMs = filtered.timestampMs
            _gnssStatus.value = GnssStatusInfo.Locked(
                satellitesVisible = satellitesVisible,
                satellitesUsed = satellitesUsed,
                accuracyMeters = filtered.accuracyMeters
            )

            scope.launch {
                lastLocationDao.saveLastLocation(filtered.toEntity())
            }
            trySend(filtered)
        }

        val gpsListener = object : LocationListener {
            override fun onLocationChanged(location: Location) = acceptFix(location)

            override fun onProviderDisabled(provider: String) {
                if (provider == LocationManager.GPS_PROVIDER) {
                    filter.reset()
                    _gnssStatus.value = GnssStatusInfo.Disabled
                }
            }

            override fun onProviderEnabled(provider: String) {
                if (provider == LocationManager.GPS_PROVIDER) {
                    startedAtMs = SystemClock.elapsedRealtime()
                    _gnssStatus.value = GnssStatusInfo.ColdStart(0L)
                }
            }

            @Deprecated("Deprecated in Android Q")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        // Passive listener only assists before the first GNSS fix (picks up cached OS GPS fixes
        // triggered by system/other apps without enabling cellular/Wi-Fi triangulation).
        val passiveListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (lastFixTimestampMs == null && location.provider == LocationManager.GPS_PROVIDER) {
                    acceptFix(location)
                }
            }

            @Deprecated("Deprecated in Android Q")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        val watchdogJob = launch {
            while (isActive) {
                delay(5_000L)
                val now = System.currentTimeMillis()
                val lastFix = lastFixTimestampMs
                if (lastFix == null) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAtMs
                    if (elapsed > COLD_START_TIMEOUT_MS) {
                        _gnssStatus.value = GnssStatusInfo.SignalLost(
                            lastFixTimestampMs = null,
                            satellitesVisible = satellitesVisible
                        )
                    } else {
                        _gnssStatus.value = if (satellitesVisible >= 4) {
                            GnssStatusInfo.Acquiring(satellitesVisible, satellitesUsed)
                        } else {
                            GnssStatusInfo.ColdStart(elapsed, satellitesVisible)
                        }
                    }
                } else if (now - lastFix > SIGNAL_LOST_TIMEOUT_MS) {
                    filter.reset()
                    _gnssStatus.value = GnssStatusInfo.SignalLost(
                        lastFixTimestampMs = lastFix,
                        satellitesVisible = satellitesVisible
                    )
                }
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                locationManager.registerGnssStatusCallback(context.mainExecutor, gnssCallback)
                // Kick off an immediate single-shot GNSS fix request to speed up cold start.
                runCatching {
                    locationManager.getCurrentLocation(
                        LocationManager.GPS_PROVIDER,
                        currentLocCancel,
                        context.mainExecutor
                    ) { loc ->
                        if (loc != null && lastFixTimestampMs == null) {
                            acceptFix(loc)
                        }
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                locationManager.registerGnssStatusCallback(gnssCallback, mainHandler)
            }

            // minDistance = 0f guarantees stationary fixes arrive as soon as satellites lock.
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                profile.minTimeMs.coerceAtMost(2_000L),
                0f,
                gpsListener,
                mainHandler.looper
            )

            runCatching {
                locationManager.requestLocationUpdates(
                    LocationManager.PASSIVE_PROVIDER,
                    1_000L,
                    0f,
                    passiveListener,
                    mainHandler.looper
                )
            }
        } catch (se: SecurityException) {
            _gnssStatus.value = GnssStatusInfo.Disabled
            close(se)
        }

        awaitClose {
            currentLocCancel.cancel()
            watchdogJob.cancel()
            runCatching { locationManager.removeUpdates(gpsListener) }
            runCatching { locationManager.removeUpdates(passiveListener) }
            runCatching { locationManager.unregisterGnssStatusCallback(gnssCallback) }
        }
    }

    private fun Location.toLocationFix(satellitesUsed: Int, isStale: Boolean): LocationFix = LocationFix(
        point = GeoPoint(
            latitude = latitude,
            longitude = longitude,
            altitudeMeters = if (hasAltitude()) altitude else null
        ),
        accuracyMeters = if (hasAccuracy()) accuracy else 999f,
        bearingDegrees = if (hasBearing()) bearing else null,
        speedMps = if (hasSpeed()) speed else null,
        timestampMs = if (time > 0L) time else System.currentTimeMillis(),
        provider = provider ?: LocationManager.GPS_PROVIDER,
        satellitesUsed = satellitesUsed,
        isStale = isStale
    )

    private fun LocationFix.toEntity(): LastLocationEntity = LastLocationEntity(
        id = LastLocationEntity.SINGLETON_ID,
        latitude = point.latitude,
        longitude = point.longitude,
        altitudeMeters = point.altitudeMeters,
        accuracyMeters = accuracyMeters,
        bearingDegrees = bearingDegrees,
        speedMps = speedMps,
        timestampMs = timestampMs,
        provider = provider,
        satellitesUsed = satellitesUsed
    )

    companion object {
        private const val COLD_START_TIMEOUT_MS = 90_000L
        private const val SIGNAL_LOST_TIMEOUT_MS = 30_000L
    }
}
