package com.offlinemaps.data

import com.offlinemaps.core.contract.RouteCacheRepository
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.LocationFix
import com.offlinemaps.core.model.OfflineRoute
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.model.SavedRoute
import com.offlinemaps.data.db.OfflineRegionDao
import com.offlinemaps.data.db.OfflineRegionEntity
import com.offlinemaps.data.db.TrackDao
import com.offlinemaps.data.db.TrackEntity
import com.offlinemaps.data.db.TrackPointEntity
import com.offlinemaps.data.db.WaypointDao
import com.offlinemaps.data.db.WaypointEntity
import com.offlinemaps.data.repository.LocalOfflineRouter
import com.offlinemaps.data.repository.LocalRoadGraphStore
import com.offlinemaps.data.repository.OsrmInstructionFormatter
import com.offlinemaps.data.repository.TrackRecorderImpl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies offline-core repositories operate with zero network access:
 * - TrackRecorderImpl ignores stale cached fixes, suppresses stationary drift, tracks distance/elevation,
 *   and round-trips GPX 1.1 through Room DAOs.
 * - LocalOfflineRouter computes a valid direct-bearing route when no routing graph is installed.
 */
class OfflineZeroNetworkTest {

    @Test
    fun trackRecorderWorksFullyOfflineWithStaleAndDriftFiltering() = runTest {
        val trackDao = FakeTrackDao()
        val waypointDao = FakeWaypointDao()
        val recorder = TrackRecorderImpl(trackDao, waypointDao)

        val trackId = recorder.startRecording("Автономный поход").getOrThrow()

        // 1. Stale cached fix MUST be ignored.
        recorder.ingestLocationFix(
            LocationFix(
                point = GeoPoint(56.3269, 44.0059, 100.0),
                accuracyMeters = 10f,
                timestampMs = 1_000L,
                isStale = true
            )
        )
        assertEquals(0, trackDao.getPointsForTrack(trackId).size)

        // 2. First valid GNSS fix.
        recorder.ingestLocationFix(
            LocationFix(
                point = GeoPoint(56.32690, 44.00590, 100.0),
                accuracyMeters = 8f,
                timestampMs = 2_000L
            )
        )
        // 3. Stationary drift (< 3 m with poor accuracy) MUST be filtered out.
        recorder.ingestLocationFix(
            LocationFix(
                point = GeoPoint(56.32691, 44.00591, 100.5),
                accuracyMeters = 12f,
                timestampMs = 4_000L
            )
        )
        // 4. Genuine movement (~155 m north, +15 m climb).
        recorder.ingestLocationFix(
            LocationFix(
                point = GeoPoint(56.32830, 44.00590, 115.0),
                accuracyMeters = 5f,
                timestampMs = 60_000L
            )
        )

        recorder.addWaypoint("Родник", "Проверен офлайн", GeoPoint(56.3276, 44.0059, 108.0))
        val stopped = recorder.stopRecording().getOrThrow()

        assertEquals(2, stopped.pointCount)
        assertTrue("Expected distance > 140 m, got ${stopped.distanceMeters}", stopped.distanceMeters > 140.0)
        assertEquals(15.0, stopped.elevationGainMeters, 0.01)
        assertEquals(1, stopped.waypoints.size)
        assertFalse(stopped.isActive)

        // Export GPX and re-import completely offline.
        val gpx = recorder.exportTrackToGpx(trackId).getOrThrow()
        assertTrue(gpx.contains("<gpx version=\"1.1\""))
        assertTrue(gpx.contains("Родник"))

        val imported = recorder.importTrackFromGpx(gpx).getOrThrow()
        assertEquals(stopped.name, imported.name)
        assertEquals(2, imported.points.size)
        assertEquals(1, imported.waypoints.size)
    }

    @Test
    fun localOfflineRouterFallsBackCleanlyWithoutNetworkOrGraph() = runTest {
        val router = LocalOfflineRouter(FakeEmptyRegionDao(), offlineOnly = true)
        val origin = GeoPoint(56.3269, 44.0059)
        val dest = GeoPoint(56.3369, 44.0059)

        val route = router.calculateRoute(origin, dest, RoutingProfile.FOOT).getOrThrow()
        assertTrue(route.isFallbackStraightLine)
        assertTrue("Expected ~1112 m, got ${route.totalDistanceMeters}", route.totalDistanceMeters in 1100.0..1130.0)
        assertEquals(2, route.geometry.size)
        assertFalse(router.isRoutingGraphAvailable("rf_nizhny_novgorod"))
    }

    @Test
    fun osrmInstructionFormatterProducesNaturalRussianText() {
        assertEquals(
            "Поверните направо на ул. Большая Покровская",
            OsrmInstructionFormatter.formatRu("turn", "right", "ул. Большая Покровская")
        )
        assertEquals(
            "Вы прибыли в точку назначения",
            OsrmInstructionFormatter.formatRu("arrive", null, "")
        )
        assertEquals(
            "На кольце выезд на пл. Минина",
            OsrmInstructionFormatter.formatRu("roundabout", "right", "пл. Минина")
        )
    }

    @Test
    fun osrmResponseParserExtractsRoadGeometryAndSteps() {
        val sampleJson = """
            {
              "code": "Ok",
              "routes": [{
                "distance": 1250.5,
                "duration": 180.0,
                "geometry": {
                  "type": "LineString",
                  "coordinates": [[44.0059, 56.3269], [44.0010, 56.3240], [43.9960, 56.3210]]
                },
                "legs": [{
                  "steps": [
                    { "distance": 600.0, "name": "ул. Пискунова", "maneuver": { "type": "depart", "location": [44.0059, 56.3269] } },
                    { "distance": 650.5, "name": "ул. Минина", "maneuver": { "type": "turn", "modifier": "left", "location": [44.0010, 56.3240] } },
                    { "distance": 0.0, "name": "", "maneuver": { "type": "arrive", "location": [43.9960, 56.3210] } }
                  ]
                }]
              }]
            }
        """.trimIndent()

        val parsed = LocalOfflineRouter.parseOsrmResponse(sampleJson, RoutingProfile.CAR)
        assertTrue(parsed != null)
        assertFalse(parsed!!.isFallbackStraightLine)
        assertEquals(3, parsed.geometry.size)
        assertEquals(3, parsed.steps.size)
        assertEquals(1250.5, parsed.totalDistanceMeters, 0.1)
        assertEquals("Поверните налево на ул. Минина", parsed.steps[1].instruction)
    }

    @Test
    fun offlineRouterUsesCachedRouteWhenOffline() = runTest {
        val origin = GeoPoint(56.3269, 44.0059)
        val dest = GeoPoint(56.3369, 44.0159)
        val cachedRoadRoute = OfflineRoute(
            geometry = listOf(origin, GeoPoint(56.3310, 44.0100), dest),
            totalDistanceMeters = 1_450.0,
            estimatedDurationSeconds = 180L,
            profile = RoutingProfile.CAR,
            isFallbackStraightLine = false
        )
        val cache = FakeRouteCacheRepository().apply {
            saveRoute("Кремль", origin, dest, cachedRoadRoute, markActive = true)
        }
        val router = LocalOfflineRouter(FakeEmptyRegionDao(), offlineOnly = true, routeCache = cache)
        val result = router.calculateRoute(origin, dest, RoutingProfile.CAR).getOrThrow()
        assertFalse("Expected cached road route, got fallback straight line", result.isFallbackStraightLine)
        assertEquals(3, result.geometry.size)
        assertEquals(1_450.0, result.totalDistanceMeters, 0.1)
    }

    @Test
    fun localOfflineRouterParsesMultipleOsrmAlternatives() {
        val sampleJson = """
            {
              "code": "Ok",
              "routes": [
                {
                  "distance": 1200.0,
                  "duration": 160.0,
                  "geometry": { "coordinates": [[44.000, 56.320], [44.010, 56.325]] },
                  "legs": [{ "steps": [] }]
                },
                {
                  "distance": 1500.0,
                  "duration": 210.0,
                  "geometry": { "coordinates": [[44.000, 56.320], [44.008, 56.318], [44.010, 56.325]] },
                  "legs": [{ "steps": [] }]
                }
              ]
            }
        """.trimIndent()
        val alts = LocalOfflineRouter.parseOsrmAlternatives(sampleJson, RoutingProfile.CAR)
        assertEquals(2, alts.size)
        assertEquals(1200.0, alts[0].totalDistanceMeters, 0.1)
        assertEquals(1500.0, alts[1].totalDistanceMeters, 0.1)
    }

    @Test
    fun localRoadGraphStoreExtractsOsmRoadsAndRoutesCompletelyOffline() = runTest {
        val sampleOsmMap = """
            {
              "elements": [
                { "type": "node", "id": 1, "lat": 56.3200, "lon": 44.0000 },
                { "type": "node", "id": 2, "lat": 56.3200, "lon": 44.0030 },
                { "type": "node", "id": 3, "lat": 56.3220, "lon": 44.0030 },
                {
                  "type": "way",
                  "id": 100,
                  "nodes": [1, 2, 3],
                  "tags": { "highway": "primary", "name": "Большая Покровская", "maxspeed": "40" }
                }
              ]
            }
        """.trimIndent()

        val graph = LocalRoadGraphStore.extractRoadsFromOsmMapJson(sampleOsmMap)
        assertEquals(3, graph.nodes.size)
        assertEquals(2, graph.edges.size)

        val router = LocalOfflineRouter(FakeEmptyRegionDao(), offlineOnly = true, inlineGraph = graph)
        val routes = router.calculateRouteAlternatives(
            origin = GeoPoint(56.3200, 44.0000),
            destination = GeoPoint(56.3220, 44.0030),
            profile = RoutingProfile.CAR
        ).getOrThrow()

        assertEquals(1, routes.size)
        assertFalse("Expected real offline road route via A*, got fallback straight line", routes[0].isFallbackStraightLine)
        assertEquals(3, routes[0].geometry.size)
    }

    private class FakeRouteCacheRepository : RouteCacheRepository {
        private val items = MutableStateFlow<List<SavedRoute>>(emptyList())
        override fun observeActiveRoute(): Flow<SavedRoute?> = items.map { l -> l.firstOrNull { it.isActive } }
        override fun observeCachedRoutes(): Flow<List<SavedRoute>> = items
        override suspend fun saveRoute(
            destinationName: String,
            origin: GeoPoint,
            destination: GeoPoint,
            route: OfflineRoute,
            markActive: Boolean
        ): Long {
            val id = items.value.size + 1L
            val saved = SavedRoute(id, destinationName, origin, destination, route.profile, route, markActive, 0L)
            items.value = items.value + saved
            return id
        }
        override suspend fun findCachedRoute(
            origin: GeoPoint,
            destination: GeoPoint,
            profile: RoutingProfile,
            maxEndpointDeltaMeters: Double
        ): SavedRoute? = items.value.firstOrNull { it.profile == profile }
        override suspend fun clearActiveRoute() { items.value = emptyList() }
        override suspend fun deleteRoute(id: Long) { items.value = items.value.filterNot { it.id == id } }
    }

    private class FakeTrackDao : TrackDao {
        private var nextTrackId = 1L
        private var nextPointId = 1L
        private val tracks = MutableStateFlow<List<TrackEntity>>(emptyList())
        private val points = MutableStateFlow<List<TrackPointEntity>>(emptyList())

        override suspend fun insertTrack(track: TrackEntity): Long {
            val id = nextTrackId++
            tracks.value = tracks.value + track.copy(id = id)
            return id
        }

        override suspend fun updateTrack(track: TrackEntity) {
            tracks.value = tracks.value.map { if (it.id == track.id) track else it }
        }

        override fun observeTracks(): Flow<List<TrackEntity>> = tracks

        override suspend fun getTrackById(trackId: Long): TrackEntity? =
            tracks.value.firstOrNull { it.id == trackId }

        override suspend fun getActiveTrack(): TrackEntity? =
            tracks.value.firstOrNull { it.isActive }

        override suspend fun deleteTrack(trackId: Long) {
            tracks.value = tracks.value.filterNot { it.id == trackId }
            points.value = points.value.filterNot { it.trackId == trackId }
        }

        override suspend fun insertTrackPoint(point: TrackPointEntity): Long {
            val id = nextPointId++
            points.value = points.value + point.copy(id = id)
            return id
        }

        override suspend fun insertTrackPoints(points: List<TrackPointEntity>) {
            points.forEach { insertTrackPoint(it) }
        }

        override suspend fun getPointsForTrack(trackId: Long): List<TrackPointEntity> =
            points.value.filter { it.trackId == trackId }.sortedBy { it.timestampMs }

        override fun observePointsForTrack(trackId: Long): Flow<List<TrackPointEntity>> =
            points.map { list -> list.filter { it.trackId == trackId }.sortedBy { it.timestampMs } }
    }

    private class FakeWaypointDao : WaypointDao {
        private var nextId = 1L
        private val items = MutableStateFlow<List<WaypointEntity>>(emptyList())

        override suspend fun insertWaypoint(waypoint: WaypointEntity): Long {
            val id = nextId++
            items.value = items.value + waypoint.copy(id = id)
            return id
        }

        override suspend fun insertWaypoints(waypoints: List<WaypointEntity>) {
            waypoints.forEach { insertWaypoint(it) }
        }

        override fun observeWaypoints(): Flow<List<WaypointEntity>> = items

        override suspend fun getWaypointsForTrack(trackId: Long): List<WaypointEntity> =
            items.value.filter { it.trackId == trackId }

        override suspend fun deleteWaypoint(waypointId: Long) {
            items.value = items.value.filterNot { it.id == waypointId }
        }

        override suspend fun renameWaypoint(waypointId: Long, name: String) {
            items.value = items.value.map { if (it.id == waypointId) it.copy(name = name) else it }
        }
    }

    private class FakeEmptyRegionDao : OfflineRegionDao {
        private val empty = MutableStateFlow<List<OfflineRegionEntity>>(emptyList())
        override fun observeRegions(): Flow<List<OfflineRegionEntity>> = empty
        override suspend fun getRegionById(regionId: String): OfflineRegionEntity? = null
        override suspend fun getInstalledRegions(): List<OfflineRegionEntity> = emptyList()
        override suspend fun upsertRegion(region: OfflineRegionEntity) = Unit
        override suspend fun updateProgress(regionId: String, status: String, downloadedBytes: Long, updatedAtMs: Long) = Unit
        override suspend fun deleteRegion(regionId: String) = Unit
    }
}
