package com.offlinemaps.core.geo

import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Waypoint
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Distance ruler helper summing great-circle segments across ordered map tap points.
 */
object RulerCalculator {
    fun totalDistanceMeters(points: List<GeoPoint>): Double {
        if (points.size < 2) return 0.0
        var sum = 0.0
        for (i in 1 until points.size) {
            sum += GeoMath.distanceMeters(points[i - 1], points[i])
        }
        return sum
    }
}

data class SpeedCameraAlert(
    val waypoint: Waypoint,
    val distanceMeters: Double
)

/**
 * Offline speed camera detector comparing current GNSS point against locally stored camera POIs.
 */
object SpeedCameraAlertDetector {
    fun findNearestAlert(
        currentPoint: GeoPoint,
        waypoints: List<Waypoint>,
        radiusMeters: Double = 350.0
    ): SpeedCameraAlert? {
        return waypoints
            .asSequence()
            .filter { it.category == "speed_camera" }
            .map { SpeedCameraAlert(it, GeoMath.distanceMeters(currentPoint, it.point)) }
            .filter { it.distanceMeters <= radiusMeters }
            .minByOrNull { it.distanceMeters }
    }
}

/**
 * Detects deviation from an active route polyline for off-route rerouting prompts.
 */
object OffRouteDetector {
    fun distanceToRouteMeters(point: GeoPoint, routeGeometry: List<GeoPoint>): Double {
        if (routeGeometry.isEmpty()) return Double.MAX_VALUE
        if (routeGeometry.size == 1) return GeoMath.distanceMeters(point, routeGeometry.first())

        var minDist = Double.MAX_VALUE
        for (i in 1 until routeGeometry.size) {
            val d = pointToSegmentMeters(point, routeGeometry[i - 1], routeGeometry[i])
            if (d < minDist) minDist = d
        }
        return minDist
    }

    fun isOffRoute(
        point: GeoPoint,
        routeGeometry: List<GeoPoint>,
        thresholdMeters: Double = 45.0
    ): Boolean = routeGeometry.size >= 2 && distanceToRouteMeters(point, routeGeometry) > thresholdMeters

    private fun pointToSegmentMeters(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
        val cosLat = cos(Math.toRadians((a.latitude + b.latitude) / 2.0))
        val mPerLat = 111_132.0
        val mPerLon = 111_320.0 * cosLat

        val px = (p.longitude - a.longitude) * mPerLon
        val py = (p.latitude - a.latitude) * mPerLat
        val bx = (b.longitude - a.longitude) * mPerLon
        val by = (b.latitude - a.latitude) * mPerLat

        val lenSq = bx * bx + by * by
        if (lenSq < 1e-6) return sqrt(px * px + py * py)
        val t = ((px * bx + py * by) / lenSq).coerceIn(0.0, 1.0)
        val dx = px - t * bx
        val dy = py - t * by
        return sqrt(dx * dx + dy * dy)
    }
}
