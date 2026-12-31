package com.offlinemaps.data.repository

import android.content.Context
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.routing.OfflineRoadGraphData
import com.offlinemaps.core.routing.RoadGraphEdge
import com.offlinemaps.core.routing.RoadGraphNode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistent gzip-compressed store for harvested OSM road graph data (`filesDir/routing_graphs`).
 * Enables true road-network turn-by-turn routing completely offline using [com.offlinemaps.core.routing.OfflineRoadGraphRouter].
 */
@Singleton
class LocalRoadGraphStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val mutex = Mutex()
    private val graphFile: File by lazy {
        val dir = File(context.filesDir, "routing_graphs").apply { mkdirs() }
        File(dir, "local_roads.json.gz")
    }

    @Volatile
    private var cachedGraph: OfflineRoadGraphData? = null
    private val cachedNodeMap = LinkedHashMap<Long, RoadGraphNode>()
    private val cachedEdgeMap = LinkedHashMap<String, RoadGraphEdge>()

    suspend fun getGraph(): OfflineRoadGraphData = withContext(Dispatchers.IO) {
        cachedGraph?.let { return@withContext it }
        mutex.withLock {
            cachedGraph?.let { return@withLock it }
            val loaded = loadFromDisk()
            cachedNodeMap.clear()
            cachedEdgeMap.clear()
            loaded.nodes.forEach { cachedNodeMap[it.id] = it }
            loaded.edges.forEach { cachedEdgeMap["${it.fromId}_${it.toId}"] = it }
            cachedGraph = loaded
            loaded
        }
    }

    suspend fun getStats(): Pair<Int, Int> {
        val g = getGraph()
        return g.nodes.size to g.edges.size
    }

    suspend fun hasRoadsNear(point: GeoPoint, maxDistanceMeters: Double = 600.0): Boolean {
        val g = getGraph()
        return g.nodes.any {
            GeoMath.distanceMeters(point, GeoPoint(it.lat, it.lon)) <= maxDistanceMeters
        }
    }

    /**
     * Merges road ways from an official OSM 0.6 `/api/0.6/map.json` response into the local graph.
     * Returns the number of newly added road segments.
     */
    suspend fun ingestOsmMapJson(rawJson: String): Int = withContext(Dispatchers.IO) {
        val extracted = extractRoadsFromOsmMapJson(rawJson)
        if (extracted.edges.isEmpty()) return@withContext 0

        mutex.withLock {
            if (cachedGraph == null) {
                val loaded = loadFromDisk()
                loaded.nodes.forEach { cachedNodeMap[it.id] = it }
                loaded.edges.forEach { cachedEdgeMap["${it.fromId}_${it.toId}"] = it }
            }

            var addedEdges = 0
            for (n in extracted.nodes) {
                cachedNodeMap.putIfAbsent(n.id, n)
            }
            for (e in extracted.edges) {
                val key = "${e.fromId}_${e.toId}"
                if (!cachedEdgeMap.containsKey(key)) {
                    if (cachedEdgeMap.size >= MAX_EDGES) {
                        val oldestKey = cachedEdgeMap.entries.firstOrNull()?.key
                        if (oldestKey != null) cachedEdgeMap.remove(oldestKey)
                    }
                    cachedEdgeMap[key] = e
                    addedEdges++
                }
            }

            if (addedEdges > 0) {
                val merged = OfflineRoadGraphData(
                    nodes = cachedNodeMap.values.toList(),
                    edges = cachedEdgeMap.values.toList()
                )
                cachedGraph = merged
                saveToDisk(merged)
            }
            addedEdges
        }
    }

    private fun loadFromDisk(): OfflineRoadGraphData = runCatching {
        if (!graphFile.exists() || graphFile.length() == 0L) return OfflineRoadGraphData()
        GZIPInputStream(graphFile.inputStream()).bufferedReader(Charsets.UTF_8).use { reader ->
            json.decodeFromString<OfflineRoadGraphData>(reader.readText())
        }
    }.getOrDefault(OfflineRoadGraphData())

    private fun saveToDisk(data: OfflineRoadGraphData) {
        runCatching {
            val tmp = File(graphFile.parentFile, "${graphFile.name}.tmp")
            GZIPOutputStream(tmp.outputStream()).bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(json.encodeToString(data))
            }
            tmp.renameTo(graphFile)
        }
    }

    @Serializable
    private data class OsmMapDto(
        val elements: List<OsmMapElementDto> = emptyList()
    )

    @Serializable
    private data class OsmMapElementDto(
        val type: String = "",
        val id: Long = 0L,
        val lat: Double? = null,
        val lon: Double? = null,
        val nodes: List<Long> = emptyList(),
        val tags: Map<String, String> = emptyMap()
    )

    companion object {
        private const val MAX_EDGES = 35_000
        private val json = Json { ignoreUnknownKeys = true }

        private val ROUTABLE_HIGHWAYS = setOf(
            "motorway", "motorway_link", "trunk", "trunk_link",
            "primary", "primary_link", "secondary", "secondary_link",
            "tertiary", "tertiary_link", "unclassified", "residential",
            "living_street", "service", "pedestrian", "footway",
            "path", "cycleway", "steps", "track"
        )

        fun extractRoadsFromOsmMapJson(rawJson: String): OfflineRoadGraphData {
            val dto = runCatching { json.decodeFromString<OsmMapDto>(rawJson) }.getOrNull()
                ?: return OfflineRoadGraphData()

            val allNodes = HashMap<Long, RoadGraphNode>(dto.elements.size)
            for (el in dto.elements) {
                if (el.type == "node" && el.lat != null && el.lon != null) {
                    allNodes[el.id] = RoadGraphNode(el.id, el.lat, el.lon)
                }
            }

            val usedNodes = LinkedHashMap<Long, RoadGraphNode>()
            val edges = mutableListOf<RoadGraphEdge>()

            for (el in dto.elements) {
                if (el.type != "way" || el.nodes.size < 2) continue
                val highway = el.tags["highway"]?.lowercase()?.trim() ?: continue
                if (highway !in ROUTABLE_HIGHWAYS) continue

                val onewayTag = el.tags["oneway"]?.lowercase()?.trim()
                val isReverseOneway = onewayTag == "-1"
                val isOneway = onewayTag == "yes" || onewayTag == "true" || onewayTag == "1" || isReverseOneway
                val name = el.tags["name:ru"]?.takeIf { it.isNotBlank() } ?: el.tags["name"]?.takeIf { it.isNotBlank() }
                val maxSpeed = el.tags["maxspeed"]?.filter { it.isDigit() }?.toIntOrNull()?.coerceIn(5, 150) ?: 50

                val nodeSeq = if (isReverseOneway) el.nodes.reversed() else el.nodes
                for (i in 0 until nodeSeq.size - 1) {
                    val a = allNodes[nodeSeq[i]] ?: continue
                    val b = allNodes[nodeSeq[i + 1]] ?: continue
                    val dist = GeoMath.distanceMeters(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon))
                    if (dist < 0.5) continue
                    usedNodes[a.id] = a
                    usedNodes[b.id] = b
                    edges.add(
                        RoadGraphEdge(
                            fromId = a.id,
                            toId = b.id,
                            distanceMeters = dist,
                            highway = highway,
                            name = name,
                            maxSpeedKmh = maxSpeed,
                            oneway = isOneway
                        )
                    )
                }
            }

            return OfflineRoadGraphData(
                nodes = usedNodes.values.toList(),
                edges = edges
            )
        }
    }
}
