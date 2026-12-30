package com.offlinemaps.core.geo

import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.TrackPoint
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    /**
     * Haversine great-circle distance between two WGS84 points in meters.
     */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)

        val sinDLat = sin(dLat / 2.0)
        val sinDLon = sin(dLon / 2.0)
        val h = sinDLat * sinDLat + cos(lat1) * cos(lat2) * sinDLon * sinDLon
        val c = 2.0 * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
        return EARTH_RADIUS_METERS * c
    }

    /**
     * Initial compass bearing from [from] to [to] in degrees [0, 360).
     */
    fun bearingDegrees(from: GeoPoint, to: GeoPoint): Float {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLon = Math.toRadians(to.longitude - from.longitude)

        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val deg = Math.toDegrees(atan2(y, x))
        return ((deg + 360.0) % 360.0).toFloat()
    }

    /**
     * Shortest signed angular delta in [-180, 180] from current heading to target bearing.
     */
    fun relativeBearingDegrees(targetBearing: Float, deviceHeading: Float): Float {
        var delta = (targetBearing - deviceHeading) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    /**
     * Ground resolution in meters per pixel at a given latitude and MapLibre zoom level.
     */
    fun metersPerPixel(latitude: Double, zoom: Double, tileSize: Int = 512): Double {
        val clampedLat = latitude.coerceIn(-85.0511, 85.0511)
        val circumference = 2.0 * PI * EARTH_RADIUS_METERS
        return (cos(Math.toRadians(clampedLat)) * circumference) / (tileSize * Math.pow(2.0, zoom))
    }
}

/**
 * Ramer-Douglas-Peucker simplification for compressing recorded tracks before BT sync.
 */
object DouglasPeucker {
    fun simplify(points: List<TrackPoint>, toleranceMeters: Double): List<TrackPoint> {
        if (points.size <= 2 || toleranceMeters <= 0.0) return points

        var maxDist = 0.0
        var index = 0
        val start = points.first().point
        val end = points.last().point

        for (i in 1 until points.lastIndex) {
            val d = perpendicularDistanceMeters(points[i].point, start, end)
            if (d > maxDist) {
                maxDist = d
                index = i
            }
        }

        return if (maxDist > toleranceMeters) {
            val left = simplify(points.subList(0, index + 1), toleranceMeters)
            val right = simplify(points.subList(index, points.size), toleranceMeters)
            left.dropLast(1) + right
        } else {
            listOf(points.first(), points.last())
        }
    }

    private fun perpendicularDistanceMeters(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
        val cosLat = cos(Math.toRadians((a.latitude + b.latitude) / 2.0))
        val metersPerDegLat = 111_132.0
        val metersPerDegLon = 111_320.0 * cosLat

        val px = (p.longitude - a.longitude) * metersPerDegLon
        val py = (p.latitude - a.latitude) * metersPerDegLat
        val bx = (b.longitude - a.longitude) * metersPerDegLon
        val by = (b.latitude - a.latitude) * metersPerDegLat

        val segLenSq = bx * bx + by * by
        if (segLenSq < 1e-6) return sqrt(px * px + py * py)

        val t = ((px * bx + py * by) / segLenSq).coerceIn(0.0, 1.0)
        val dx = px - t * bx
        val dy = py - t * by
        return sqrt(dx * dx + dy * dy)
    }
}

/**
 * Compact microdegree (1e-6 deg ≈ 0.11m) delta encoder for Bluetooth Wear OS packets.
 */
object TrackDeltaEncoder {
    private const val SCALE = 1_000_000.0

    data class EncodedDeltaStream(
        val baseLatE6: Long,
        val baseLonE6: Long,
        val baseTimestampSec: Long,
        /** Flat array of triples: [dLatE6, dLonE6, dTimeSec] relative to previous sample. */
        val deltas: LongArray
    )

    fun encode(points: List<TrackPoint>): EncodedDeltaStream {
        require(points.isNotEmpty()) { "Cannot delta-encode an empty point list" }

        val first = points.first()
        var prevLat = (first.point.latitude * SCALE).roundToLong()
        var prevLon = (first.point.longitude * SCALE).roundToLong()
        var prevTime = first.timestampMs / 1000L

        val deltas = LongArray((points.size - 1) * 3)
        for (i in 1 until points.size) {
            val pt = points[i]
            val latE6 = (pt.point.latitude * SCALE).roundToLong()
            val lonE6 = (pt.point.longitude * SCALE).roundToLong()
            val timeSec = pt.timestampMs / 1000L
            val offset = (i - 1) * 3
            deltas[offset] = latE6 - prevLat
            deltas[offset + 1] = lonE6 - prevLon
            deltas[offset + 2] = timeSec - prevTime
            prevLat = latE6
            prevLon = lonE6
            prevTime = timeSec
        }

        return EncodedDeltaStream(
            baseLatE6 = (first.point.latitude * SCALE).roundToLong(),
            baseLonE6 = (first.point.longitude * SCALE).roundToLong(),
            baseTimestampSec = first.timestampMs / 1000L,
            deltas = deltas
        )
    }

    fun decode(stream: EncodedDeltaStream): List<GeoPoint> {
        val result = ArrayList<GeoPoint>(1 + stream.deltas.size / 3)
        var latE6 = stream.baseLatE6
        var lonE6 = stream.baseLonE6
        result.add(GeoPoint(latE6 / SCALE, lonE6 / SCALE))

        var i = 0
        while (i + 2 < stream.deltas.size) {
            latE6 += stream.deltas[i]
            lonE6 += stream.deltas[i + 1]
            result.add(GeoPoint(latE6 / SCALE, lonE6 / SCALE))
            i += 3
        }
        return result
    }

    fun isDeltaSignificant(previous: GeoPoint, current: GeoPoint, minMeters: Double = 2.0): Boolean {
        return abs(previous.latitude - current.latitude) > 1e-6 ||
            abs(previous.longitude - current.longitude) > 1e-6 ||
            GeoMath.distanceMeters(previous, current) >= minMeters
    }
}
