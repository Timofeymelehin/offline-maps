package com.offlinemaps.core.filter

import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.LocationFix
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

interface LocationFilter {
    fun process(raw: LocationFix): LocationFix?
    fun reset()
}

/**
 * Adaptive 2D Kalman filter for GNSS coordinate jitter reduction.
 *
 * Uses reported horizontal accuracy (meters) as measurement variance R and
 * elapsed time (dt) scaled by expected movement speed as process noise Q.
 * Includes outlier rejection for improbable jumps during multipath reflection.
 */
class KalmanLocationFilter(
    private val processNoiseMetersPerSecond: Float = 3.0f,
    private val maxAccuracyMeters: Float = 250.0f,
    private val maxPlausibleSpeedMps: Float = 55.0f,
    private val minVarianceMetersSq: Double = 1.0
) : LocationFilter {

    private var variance: Double = -1.0
    private var lastLat: Double = 0.0
    private var lastLon: Double = 0.0
    private var lastTimestampMs: Long = 0L

    override fun process(raw: LocationFix): LocationFix? {
        if (!raw.point.latitude.isFinite() || !raw.point.longitude.isFinite()) return null
        if (raw.point.latitude !in -90.0..90.0 || raw.point.longitude !in -180.0..180.0) return null

        val accuracy = max(raw.accuracyMeters, 1.0f)
        if (accuracy > maxAccuracyMeters) {
            return null
        }

        if (variance < 0.0) {
            lastTimestampMs = raw.timestampMs
            lastLat = raw.point.latitude
            lastLon = raw.point.longitude
            variance = (accuracy * accuracy).toDouble()
            return raw.copy(isFiltered = true)
        }

        val dtMs = raw.timestampMs - lastTimestampMs
        if (dtMs <= 0L) {
            return null
        }
        val dtSec = dtMs / 1000.0

        // Reject extreme multipath spikes when distance implies impossible speed.
        val approxDistMeters = com.offlinemaps.core.geo.GeoMath.distanceMeters(
            GeoPoint(lastLat, lastLon),
            raw.point
        )
        val impliedSpeed = approxDistMeters / dtSec
        if (impliedSpeed > maxPlausibleSpeedMps && accuracy > 15f) {
            return null
        }

        // Prediction step: uncertainty grows over elapsed time.
        val q = processNoiseMetersPerSecond * processNoiseMetersPerSecond * dtSec
        variance += q

        // Measurement update step: Kalman gain K in [0, 1].
        val r = (accuracy * accuracy).toDouble()
        val k = variance / (variance + r)

        lastLat += k * (raw.point.latitude - lastLat)
        lastLon += k * (raw.point.longitude - lastLon)
        variance = max((1.0 - k) * variance, minVarianceMetersSq)
        lastTimestampMs = raw.timestampMs

        val smoothedAccuracy = sqrt(variance).toFloat()
        return raw.copy(
            point = raw.point.copy(latitude = lastLat, longitude = lastLon),
            accuracyMeters = smoothedAccuracy,
            isFiltered = true
        )
    }

    override fun reset() {
        variance = -1.0
        lastLat = 0.0
        lastLon = 0.0
        lastTimestampMs = 0L
    }
}

/**
 * Inverse-variance weighted moving average filter for lightweight smoothing on wearables.
 */
class MovingAverageLocationFilter(
    private val windowSize: Int = 4,
    private val maxAccuracyMeters: Float = 80.0f
) : LocationFilter {

    private val window = ArrayDeque<LocationFix>(windowSize)

    override fun process(raw: LocationFix): LocationFix? {
        if (raw.accuracyMeters > maxAccuracyMeters) return null
        if (window.size >= windowSize) {
            window.removeFirst()
        }
        window.addLast(raw)

        var weightSum = 0.0
        var latSum = 0.0
        var lonSum = 0.0
        var altSum = 0.0
        var altWeight = 0.0

        for (fix in window) {
            val acc = max(fix.accuracyMeters.toDouble(), 1.0)
            val w = 1.0 / (acc * acc)
            weightSum += w
            latSum += fix.point.latitude * w
            lonSum += fix.point.longitude * w
            fix.point.altitudeMeters?.let {
                altSum += it * w
                altWeight += w
            }
        }

        val avgLat = latSum / weightSum
        val avgLon = lonSum / weightSum
        val avgAlt = if (altWeight > 0.0) altSum / altWeight else raw.point.altitudeMeters
        val avgAcc = sqrt(1.0 / weightSum).toFloat().coerceAtLeast(abs(raw.accuracyMeters) * 0.5f)

        return raw.copy(
            point = GeoPoint(avgLat, avgLon, avgAlt),
            accuracyMeters = avgAcc,
            isFiltered = true
        )
    }

    override fun reset() {
        window.clear()
    }
}
