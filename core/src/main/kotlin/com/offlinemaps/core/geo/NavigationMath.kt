package com.offlinemaps.core.geo

import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.routing.OfflineRoadGraphData
import com.offlinemaps.core.routing.RoadGraphNode
import kotlin.math.abs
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

    fun pointToSegmentMeters(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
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

    internal fun projectFraction(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
        val cosLat = cos(Math.toRadians((a.latitude + b.latitude) / 2.0))
        val mPerLat = 111_132.0
        val mPerLon = 111_320.0 * cosLat

        val px = (p.longitude - a.longitude) * mPerLon
        val py = (p.latitude - a.latitude) * mPerLat
        val bx = (b.longitude - a.longitude) * mPerLon
        val by = (b.latitude - a.latitude) * mPerLat

        val lenSq = bx * bx + by * by
        if (lenSq < 1e-6) return 0.0
        return ((px * bx + py * by) / lenSq).coerceIn(0.0, 1.0)
    }
}

data class RoadSpeedLimitInfo(
    val limitKmh: Int,
    val roadName: String?,
    val distanceMeters: Double,
    val isExceeding: Boolean,
    val excessKmh: Int
)

/**
 * Matches the current GNSS fix against cached OSM road edges to determine the local speed limit
 * completely offline and detect overspeeding beyond a configurable tolerance.
 */
object SpeedLimitEvaluator {
    private val NON_CAR_HIGHWAYS = setOf(
        "footway", "path", "steps", "pedestrian", "cycleway", "bridleway", "corridor"
    )

    fun findCurrentLimit(
        point: GeoPoint,
        graph: OfflineRoadGraphData,
        speedKmh: Int,
        toleranceKmh: Int = 15,
        maxSnapMeters: Double = 35.0
    ): RoadSpeedLimitInfo? {
        if (graph.nodes.isEmpty() || graph.edges.isEmpty()) return null

        val nodeMap = HashMap<Long, RoadGraphNode>(graph.nodes.size)
        for (n in graph.nodes) nodeMap[n.id] = n

        var bestLimit = 0
        var bestName: String? = null
        var bestDist = maxSnapMeters

        for (edge in graph.edges) {
            if (edge.highway.lowercase() in NON_CAR_HIGHWAYS) continue
            if (edge.maxSpeedKmh !in 5..150) continue
            val a = nodeMap[edge.fromId] ?: continue
            val b = nodeMap[edge.toId] ?: continue

            // Fast bounding-box prefilter so even 120k edges scan in under 1 ms.
            val minLat = minOf(a.lat, b.lat) - 0.001
            val maxLat = maxOf(a.lat, b.lat) + 0.001
            val minLon = minOf(a.lon, b.lon) - 0.002
            val maxLon = maxOf(a.lon, b.lon) + 0.002
            if (point.latitude !in minLat..maxLat || point.longitude !in minLon..maxLon) continue

            val dist = OffRouteDetector.pointToSegmentMeters(point, a.toGeoPoint(), b.toGeoPoint())
            if (dist < bestDist) {
                bestDist = dist
                bestLimit = edge.maxSpeedKmh
                bestName = edge.name
            }
        }

        if (bestLimit <= 0) return null
        val excess = (speedKmh - bestLimit).coerceAtLeast(0)
        return RoadSpeedLimitInfo(
            limitKmh = bestLimit,
            roadName = bestName,
            distanceMeters = bestDist,
            isExceeding = speedKmh > bestLimit + toleranceKmh,
            excessKmh = excess
        )
    }
}

data class RouteProgressMatch(
    val distanceFromRouteMeters: Double,
    val distanceAlongRouteMeters: Double
)

/**
 * Matches POIs against an active route corridor and samples evenly spaced waypoints for
 * downloading offline road graphs along a trip.
 */
object RouteCorridorMatcher {
    fun matchPointToRoute(
        point: GeoPoint,
        routeGeometry: List<GeoPoint>
    ): RouteProgressMatch? {
        if (routeGeometry.size < 2) return null

        var cumulativeBefore = 0.0
        var bestPerp = Double.MAX_VALUE
        var bestAlong = 0.0

        for (i in 1 until routeGeometry.size) {
            val a = routeGeometry[i - 1]
            val b = routeGeometry[i]
            val segLen = GeoMath.distanceMeters(a, b)
            val perp = OffRouteDetector.pointToSegmentMeters(point, a, b)
            if (perp < bestPerp) {
                bestPerp = perp
                val t = OffRouteDetector.projectFraction(point, a, b)
                bestAlong = cumulativeBefore + t * segLen
            }
            cumulativeBefore += segLen
        }

        return RouteProgressMatch(
            distanceFromRouteMeters = bestPerp,
            distanceAlongRouteMeters = bestAlong
        )
    }

    fun sampleRouteWaypoints(
        routeGeometry: List<GeoPoint>,
        stepMeters: Double = 2_200.0,
        maxSamples: Int = 12
    ): List<GeoPoint> {
        if (routeGeometry.isEmpty()) return emptyList()
        if (routeGeometry.size == 1 || maxSamples <= 1) return listOf(routeGeometry.first())

        var total = 0.0
        for (i in 1 until routeGeometry.size) {
            total += GeoMath.distanceMeters(routeGeometry[i - 1], routeGeometry[i])
        }
        if (total < 1.0) return listOf(routeGeometry.first())

        val idealSteps = ((total / stepMeters).toInt() + 1).coerceIn(2, maxSamples)
        val effectiveStep = total / (idealSteps - 1).coerceAtLeast(1)

        val sampled = mutableListOf(routeGeometry.first())
        var distAccum = 0.0
        var nextTarget = effectiveStep

        for (i in 1 until routeGeometry.size) {
            if (sampled.size >= maxSamples - 1) break
            val prev = routeGeometry[i - 1]
            val cur = routeGeometry[i]
            val segLen = GeoMath.distanceMeters(prev, cur)
            while (distAccum + segLen >= nextTarget && sampled.size < maxSamples - 1) {
                val frac = ((nextTarget - distAccum) / segLen).coerceIn(0.0, 1.0)
                val lat = prev.latitude + (cur.latitude - prev.latitude) * frac
                val lon = prev.longitude + (cur.longitude - prev.longitude) * frac
                val candidate = GeoPoint(lat, lon)
                if (GeoMath.distanceMeters(sampled.last(), candidate) > 50.0) {
                    sampled.add(candidate)
                }
                nextTarget += effectiveStep
            }
            distAccum += segLen
        }

        val last = routeGeometry.last()
        if (abs(sampled.last().latitude - last.latitude) > 1e-5 ||
            abs(sampled.last().longitude - last.longitude) > 1e-5
        ) {
            sampled.add(last)
        }
        return sampled
    }
}
