package com.offlinemaps.phone.map

import com.offlinemaps.core.model.GeoPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure geometry helper building a closed GeoJSON sector polygon showing the direction
 * the device is facing (Yandex-Maps-style light cone radiating from the user location dot).
 */
object HeadingConeBuilder {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun buildSectorPoints(
        center: GeoPoint,
        headingDegrees: Float,
        radiusMeters: Double,
        halfAngleDegrees: Double = 28.0,
        steps: Int = 12
    ): List<GeoPoint> {
        val safeRadius = radiusMeters.coerceIn(10.0, 50_000.0)
        val clampedSteps = steps.coerceAtLeast(3)
        val points = ArrayList<GeoPoint>(clampedSteps + 3)

        points.add(center)
        val startAngle = headingDegrees - halfAngleDegrees
        val stepDeg = (halfAngleDegrees * 2.0) / clampedSteps
        val cosLat = cos(Math.toRadians(center.latitude)).coerceAtLeast(0.05)

        for (i in 0..clampedSteps) {
            val bearingRad = Math.toRadians(startAngle + stepDeg * i)
            val northMeters = safeRadius * cos(bearingRad)
            val eastMeters = safeRadius * sin(bearingRad)
            val dLat = (northMeters / EARTH_RADIUS_METERS) * (180.0 / PI)
            val dLon = (eastMeters / (EARTH_RADIUS_METERS * cosLat)) * (180.0 / PI)
            points.add(GeoPoint(center.latitude + dLat, center.longitude + dLon))
        }

        // Close polygon ring back to center.
        points.add(center)
        return points
    }
}
