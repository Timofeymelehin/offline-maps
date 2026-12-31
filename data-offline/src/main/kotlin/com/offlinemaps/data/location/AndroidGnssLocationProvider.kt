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
import com.offlinemaps.core.model.ConstellationCounts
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
 * Autonomous GNSS-first LocationProvider built directly on Android [LocationManager].
 *
 * Uses `GPS_PROVIDER` as the primary source (100% offline in airplane mode).
 * Before the first GNSS lock (e.g., cold start or indoors), also accepts fresh cached/fallback
 * fixes from AOSP `FUSED_PROVIDER` (Android 12+) and `PASSIVE_PROVIDER` so the user sees their
 * position immediately while GNSS satellites acquire. Once GNSS locks, GNSS fixes take strict
 * priority.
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
    private var lastGnssFixTimestampMs: Long? = null
    @Volatile
    private var lastAnyFixTimestampMs: Long? = null
    @Volatile
    private var satellitesVisible: Int = 0
    @Volatile
    private var satellitesUsed: Int = 0
    @Volatile
    private var lastConstellations: ConstellationCounts = ConstellationCounts()
    @Volatile
    private var startedAtMs: Long = 0L

    override fun updatePowerProfile(profile: PowerProfile) {
        _currentPowerProfile.value = profile
    }

    @SuppressLint("MissingPermission")
    override suspend fun getLastKnownLocation(): LocationFix? {
        val candidates = mutableListOf<LocationFix>()

        lastLocationDao.getLastLocation()?.let { entity ->
            candidates.add(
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
            )
        }

        val providers = buildList {
            add(LocationManager.GPS_PROVIDER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(LocationManager.FUSED_PROVIDER)
            }
            add(LocationManager.PASSIVE_PROVIDER)
        }

        for (p in providers) {
            runCatching { locationManager.getLastKnownLocation(p) }
                .getOrNull()
                ?.let { loc -> candidates.add(loc.toLocationFix(satellitesUsed = 0, isStale = true)) }
        }

        return candidates.maxByOrNull { it.timestampMs }
    }

    @SuppressLint("MissingPermission")
    override fun locationUpdates(profile: PowerProfile): Flow<LocationFix> = callbackFlow {
        val hasGps = runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        val hasFused = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { locationManager.isProviderEnabled(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)

        if (!hasGps && !hasFused) {
            _gnssStatus.value = GnssStatusInfo.Disabled
            getLastKnownLocation()?.let { trySend(it) }
            awaitClose { }
            return@callbackFlow
        }

        filter.reset()
        startedAtMs = SystemClock.elapsedRealtime()
        lastGnssFixTimestampMs = null
        lastAnyFixTimestampMs = null
        _gnssStatus.value = GnssStatusInfo.ColdStart(elapsedMs = 0L)

        // Immediately emit freshest cached position so UI can center and show a dot right away.
        launch(Dispatchers.IO) {
            getLastKnownLocation()?.let { trySend(it) }
        }

        val mainHandler = Handler(Looper.getMainLooper())
        val currentGpsCancel = CancellationSignal()
        val currentFusedCancel = CancellationSignal()

        val gnssCallback = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                var visible = 0
                var used = 0
                var gps = 0
                var glonass = 0
                var galileo = 0
                var beidou = 0
                var other = 0
                for (i in 0 until status.satelliteCount) {
                    visible++
                    if (status.usedInFix(i)) used++
                    when (status.getConstellationType(i)) {
                        GnssStatus.CONSTELLATION_GPS -> gps++
                        GnssStatus.CONSTELLATION_GLONASS -> glonass++
                        GnssStatus.CONSTELLATION_GALILEO -> galileo++
                        GnssStatus.CONSTELLATION_BEIDOU -> beidou++
                        else -> other++
                    }
                }
                satellitesVisible = visible
                satellitesUsed = used
                val counts = ConstellationCounts(gps, glonass, galileo, beidou, other)
                lastConstellations = counts

                if (lastGnssFixTimestampMs == null) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAtMs
                    _gnssStatus.value = if (used > 0 || visible >= 4) {
                        GnssStatusInfo.Acquiring(visible, used, counts)
                    } else {
                        GnssStatusInfo.ColdStart(elapsed, visible, counts)
                    }
                } else {
                    when (val current = _gnssStatus.value) {
                        is GnssStatusInfo.Locked -> _gnssStatus.value = current.copy(
                            satellitesVisible = visible,
                            satellitesUsed = used,
                            constellations = counts
                        )
                        is GnssStatusInfo.SignalLost -> _gnssStatus.value = current.copy(
                            satellitesVisible = visible,
                            constellations = counts
                        )
                        else -> Unit
                    }
                }
            }
        }

        fun acceptFix(location: Location, isPrimaryGnss: Boolean) {
            // Once primary GNSS has locked, ignore secondary fallback fixes so position stays pure GNSS.
            if (!isPrimaryGnss && lastGnssFixTimestampMs != null) {
                val gnssAge = System.currentTimeMillis() - (lastGnssFixTimestampMs ?: 0L)
                if (gnssAge < SIGNAL_LOST_TIMEOUT_MS) return
            }

            val raw = location.toLocationFix(
                satellitesUsed = if (isPrimaryGnss) satellitesUsed else 0,
                isStale = false
            )
            val filtered = filter.process(raw) ?: raw.copy(isFiltered = false)

            if (isPrimaryGnss) {
                lastGnssFixTimestampMs = filtered.timestampMs
            }
            lastAnyFixTimestampMs = filtered.timestampMs

            _gnssStatus.value = GnssStatusInfo.Locked(
                satellitesVisible = satellitesVisible,
                satellitesUsed = if (isPrimaryGnss) satellitesUsed else 0,
                accuracyMeters = filtered.accuracyMeters,
                constellations = lastConstellations
            )

            scope.launch {
                lastLocationDao.saveLastLocation(filtered.toEntity())
            }
            trySend(filtered)
        }

        val gpsListener = object : LocationListener {
            override fun onLocationChanged(location: Location) = acceptFix(location, isPrimaryGnss = true)

            override fun onProviderDisabled(provider: String) {
                if (provider == LocationManager.GPS_PROVIDER) {
                    filter.reset()
                    if (!hasFused) _gnssStatus.value = GnssStatusInfo.Disabled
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

        val fallbackListener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val isGps = location.provider == LocationManager.GPS_PROVIDER
                acceptFix(location, isPrimaryGnss = isGps)
            }

            @Deprecated("Deprecated in Android Q")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        val watchdogJob = launch {
            while (isActive) {
                delay(5_000L)
                val now = System.currentTimeMillis()
                val lastFix = lastAnyFixTimestampMs
                if (lastFix == null) {
                    val elapsed = SystemClock.elapsedRealtime() - startedAtMs
                    if (elapsed > COLD_START_TIMEOUT_MS) {
                        _gnssStatus.value = GnssStatusInfo.SignalLost(
                            lastFixTimestampMs = null,
                            satellitesVisible = satellitesVisible,
                            constellations = lastConstellations
                        )
                    } else {
                        _gnssStatus.value = if (satellitesVisible >= 4) {
                            GnssStatusInfo.Acquiring(satellitesVisible, satellitesUsed, lastConstellations)
                        } else {
                            GnssStatusInfo.ColdStart(elapsed, satellitesVisible, lastConstellations)
                        }
                    }
                } else if (now - lastFix > SIGNAL_LOST_TIMEOUT_MS) {
                    filter.reset()
                    _gnssStatus.value = GnssStatusInfo.SignalLost(
                        lastFixTimestampMs = lastFix,
                        satellitesVisible = satellitesVisible,
                        constellations = lastConstellations
                    )
                }
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (hasGps) {
                    locationManager.registerGnssStatusCallback(context.mainExecutor, gnssCallback)
                    runCatching {
                        locationManager.getCurrentLocation(
                            LocationManager.GPS_PROVIDER,
                            currentGpsCancel,
                            context.mainExecutor
                        ) { loc ->
                            if (loc != null) acceptFix(loc, isPrimaryGnss = true)
                        }
                    }
                }
            } else if (hasGps) {
                @Suppress("DEPRECATION")
                locationManager.registerGnssStatusCallback(gnssCallback, mainHandler)
            }

            if (hasGps) {
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    profile.minTimeMs.coerceAtMost(2_000L),
                    0f,
                    gpsListener,
                    mainHandler.looper
                )
            }

            // AOSP FUSED_PROVIDER fallback (Android 12+) gives instant indoor fix while waiting for GNSS.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasFused) {
                runCatching {
                    locationManager.getCurrentLocation(
                        LocationManager.FUSED_PROVIDER,
                        currentFusedCancel,
                        context.mainExecutor
                    ) { loc ->
                        if (loc != null && lastGnssFixTimestampMs == null) {
                            acceptFix(loc, isPrimaryGnss = loc.provider == LocationManager.GPS_PROVIDER)
                        }
                    }
                    locationManager.requestLocationUpdates(
                        LocationManager.FUSED_PROVIDER,
                        3_000L,
                        0f,
                        fallbackListener,
                        mainHandler.looper
                    )
                }
            }

            runCatching {
                locationManager.requestLocationUpdates(
                    LocationManager.PASSIVE_PROVIDER,
                    1_000L,
                    0f,
                    fallbackListener,
                    mainHandler.looper
                )
            }
        } catch (se: SecurityException) {
            _gnssStatus.value = GnssStatusInfo.Disabled
            close(se)
        }

        awaitClose {
            currentGpsCancel.cancel()
            currentFusedCancel.cancel()
            watchdogJob.cancel()
            runCatching { locationManager.removeUpdates(gpsListener) }
            runCatching { locationManager.removeUpdates(fallbackListener) }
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
