package com.offlinemaps.core.routing

import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.RouteStep
import com.offlinemaps.core.model.RoutingProfile
import kotlinx.serialization.Serializable
import java.util.PriorityQueue
import kotlin.math.abs

@Serializable
data class RoadGraphNode(
    val id: Long,
    val lat: Double,
    val lon: Double
) {
    fun toGeoPoint(): GeoPoint = GeoPoint(lat, lon)
}

@Serializable
data class RoadGraphEdge(
    val fromId: Long,
    val toId: Long,
    val distanceMeters: Double,
    val highway: String,
    val name: String? = null,
    val maxSpeedKmh: Int = 50,
    val oneway: Boolean = false
)

@Serializable
data class OfflineRoadGraphData(
    val nodes: List<RoadGraphNode> = emptyList(),
    val edges: List<RoadGraphEdge> = emptyList()
)

/**
 * Pure Kotlin A* offline road router operating on cached OSM road graphs (no internet required).
 * Respects road access per [RoutingProfile], one-way streets for cars/bikes, max speeds,
 * intermediate via-points, and produces Russian turn-by-turn navigation prompts.
 */
object OfflineRoadGraphRouter {

    private const val MAX_SNAP_DISTANCE_METERS = 600.0
    private const val MAX_ITERATIONS = 60_000

    private val CAR_DISALLOWED = setOf(
        "footway", "path", "steps", "pedestrian", "cycleway", "bridleway", "corridor"
    )
    private val BIKE_DISALLOWED = setOf(
        "motorway", "motorway_link", "steps"
    )
    private val FOOT_DISALLOWED = setOf(
        "motorway", "motorway_link", "trunk"
    )

    private data class AdjEdge(
        val toId: Long,
        val distanceMeters: Double,
        val costSeconds: Double,
        val name: String?
    )

    private data class QueueNode(
        val id: Long,
        val fScore: Double
    )

    fun route(
        graph: OfflineRoadGraphData,
        origin: GeoPoint,
        destination: GeoPoint,
        viaPoints: List<GeoPoint> = emptyList(),
        profile: RoutingProfile = RoutingProfile.CAR
    ): OfflineRoute? {
        if (graph.nodes.isEmpty() || graph.edges.isEmpty()) return null

        val nodeMap = HashMap<Long, RoadGraphNode>(graph.nodes.size)
        for (n in graph.nodes) nodeMap[n.id] = n

        val adjacency = HashMap<Long, MutableList<AdjEdge>>()
        val connectedNodeIds = HashSet<Long>()
        for (edge in graph.edges) {
            if (!isAllowed(edge.highway, profile)) continue
            if (!nodeMap.containsKey(edge.fromId) || !nodeMap.containsKey(edge.toId)) continue

            val speedMps = effectiveSpeedMps(edge.highway, edge.maxSpeedKmh, profile)
            val cost = (edge.distanceMeters / speedMps).coerceAtLeast(0.1)

            adjacency.getOrPut(edge.fromId) { mutableListOf() }
                .add(AdjEdge(edge.toId, edge.distanceMeters, cost, edge.name))
            connectedNodeIds.add(edge.fromId)
            connectedNodeIds.add(edge.toId)

            val reverseAllowed = profile == RoutingProfile.FOOT || !edge.oneway
            if (reverseAllowed) {
                adjacency.getOrPut(edge.toId) { mutableListOf() }
                    .add(AdjEdge(edge.fromId, edge.distanceMeters, cost, edge.name))
            }
        }
        if (connectedNodeIds.isEmpty()) return null

        val waypoints = buildList {
            add(origin)
            addAll(viaPoints)
            add(destination)
        }

        val fullGeometry = mutableListOf<GeoPoint>()
        var totalDistance = 0.0
        var totalDuration = 0.0

        val maxSpeedMps = when (profile) {
            RoutingProfile.CAR -> 30.0
            RoutingProfile.BIKE -> 7.0
            RoutingProfile.FOOT -> 1.6
        }

        for (i in 0 until waypoints.size - 1) {
            val startPt = waypoints[i]
            val endPt = waypoints[i + 1]
            val startNode = findNearestNode(startPt, connectedNodeIds, nodeMap) ?: return null
            val endNode = findNearestNode(endPt, connectedNodeIds, nodeMap) ?: return null

            val leg = aStar(startNode, endNode, nodeMap, adjacency, maxSpeedMps) ?: return null
            if (fullGeometry.isEmpty()) {
                fullGeometry.add(startPt)
            }
            for (nodeId in leg.nodeIds) {
                val pt = nodeMap[nodeId]?.toGeoPoint() ?: continue
                if (fullGeometry.lastOrNull() != pt) fullGeometry.add(pt)
            }
            if (i == waypoints.size - 2 && fullGeometry.lastOrNull() != endPt) {
                fullGeometry.add(endPt)
            }
            totalDistance += leg.distanceMeters
            totalDuration += leg.durationSeconds
        }

        if (fullGeometry.size < 2) return null

        val steps = buildSteps(fullGeometry)
        return OfflineRoute(
            geometry = fullGeometry,
            totalDistanceMeters = totalDistance,
            estimatedDurationSeconds = totalDuration.toLong().coerceAtLeast(1L),
            profile = profile,
            steps = steps,
            isFallbackStraightLine = false
        )
    }

    private data class LegResult(
        val nodeIds: List<Long>,
        val distanceMeters: Double,
        val durationSeconds: Double
    )

    private fun aStar(
        startId: Long,
        goalId: Long,
        nodeMap: Map<Long, RoadGraphNode>,
        adjacency: Map<Long, List<AdjEdge>>,
        heuristicSpeedMps: Double
    ): LegResult? {
        if (startId == goalId) {
            return LegResult(listOf(startId), 0.0, 0.0)
        }
        val goalNode = nodeMap[goalId] ?: return null
        val goalPt = goalNode.toGeoPoint()

        val gScore = HashMap<Long, Double>()
        val gDist = HashMap<Long, Double>()
        val cameFrom = HashMap<Long, Long>()
        val closed = HashSet<Long>()
        val open = PriorityQueue<QueueNode>(compareBy { it.fScore })

        gScore[startId] = 0.0
        gDist[startId] = 0.0
        val startH = GeoMath.distanceMeters(nodeMap[startId]!!.toGeoPoint(), goalPt) / heuristicSpeedMps
        open.add(QueueNode(startId, startH))

        var iterations = 0
        while (open.isNotEmpty() && iterations++ < MAX_ITERATIONS) {
            val current = open.poll() ?: break
            if (!closed.add(current.id)) continue

            if (current.id == goalId) {
                val path = ArrayList<Long>()
                var cursor: Long? = goalId
                while (cursor != null) {
                    path.add(cursor)
                    cursor = cameFrom[cursor]
                }
                path.reverse()
                return LegResult(
                    nodeIds = path,
                    distanceMeters = gDist[goalId] ?: 0.0,
                    durationSeconds = gScore[goalId] ?: 0.0
                )
            }

            val curCost = gScore[current.id] ?: continue
            val curDist = gDist[current.id] ?: 0.0
            val neighbors = adjacency[current.id] ?: continue
            for (edge in neighbors) {
                if (edge.toId in closed) continue
                val tentativeCost = curCost + edge.costSeconds
                val prevCost = gScore[edge.toId]
                if (prevCost == null || tentativeCost < prevCost) {
                    cameFrom[edge.toId] = current.id
                    gScore[edge.toId] = tentativeCost
                    gDist[edge.toId] = curDist + edge.distanceMeters
                    val h = GeoMath.distanceMeters(nodeMap[edge.toId]!!.toGeoPoint(), goalPt) / heuristicSpeedMps
                    open.add(QueueNode(edge.toId, tentativeCost + h))
                }
            }
        }
        return null
    }

    private fun findNearestNode(
        target: GeoPoint,
        candidates: Set<Long>,
        nodeMap: Map<Long, RoadGraphNode>
    ): Long? {
        var bestId: Long? = null
        var bestDist = MAX_SNAP_DISTANCE_METERS
        for (id in candidates) {
            val node = nodeMap[id] ?: continue
            val d = GeoMath.distanceMeters(target, node.toGeoPoint())
            if (d < bestDist) {
                bestDist = d
                bestId = id
            }
        }
        return bestId
    }

    private fun isAllowed(highway: String, profile: RoutingProfile): Boolean {
        val hw = highway.lowercase()
        return when (profile) {
            RoutingProfile.CAR -> hw !in CAR_DISALLOWED
            RoutingProfile.BIKE -> hw !in BIKE_DISALLOWED
            RoutingProfile.FOOT -> hw !in FOOT_DISALLOWED
        }
    }

    private fun effectiveSpeedMps(highway: String, maxSpeedKmh: Int, profile: RoutingProfile): Double {
        return when (profile) {
            RoutingProfile.FOOT -> 1.3
            RoutingProfile.BIKE -> 4.5
            RoutingProfile.CAR -> {
                val baseKmh = when (highway.lowercase()) {
                    "motorway", "motorway_link" -> 90
                    "trunk", "trunk_link" -> 75
                    "primary", "primary_link" -> 55
                    "secondary", "secondary_link" -> 45
                    "tertiary", "tertiary_link" -> 40
                    "residential", "living_street", "unclassified" -> 25
                    "service" -> 15
                    else -> 35
                }
                val kmh = if (maxSpeedKmh in 5..150) minOf(maxSpeedKmh, baseKmh + 15) else baseKmh
                kmh / 3.6
            }
        }
    }

    private fun buildSteps(geometry: List<GeoPoint>): List<RouteStep> {
        val steps = mutableListOf<RouteStep>()
        var accumulated = 0.0
        var lastInstruction = "Начните движение"
        var lastLoc = geometry.first()

        for (i in 1 until geometry.size) {
            val segLen = GeoMath.distanceMeters(geometry[i - 1], geometry[i])
            accumulated += segLen
            if (i < geometry.size - 1) {
                val b1 = GeoMath.bearingDegrees(geometry[i - 1], geometry[i])
                val b2 = GeoMath.bearingDegrees(geometry[i], geometry[i + 1])
                var delta = (b2 - b1).toDouble()
                while (delta > 180.0) delta -= 360.0
                while (delta < -180.0) delta += 360.0
                if (abs(delta) >= 38.0 && accumulated >= 25.0) {
                    steps.add(RouteStep(lastInstruction, accumulated, lastLoc))
                    lastInstruction = when {
                        delta <= -130.0 || delta >= 130.0 -> "Развернитесь"
                        delta < -38.0 -> "Поверните налево"
                        else -> "Поверните направо"
                    }
                    lastLoc = geometry[i]
                    accumulated = 0.0
                }
            }
        }
        steps.add(RouteStep(lastInstruction, accumulated, lastLoc))
        steps.add(RouteStep("Вы прибыли в точку назначения", 0.0, geometry.last()))
        return steps
    }
}
