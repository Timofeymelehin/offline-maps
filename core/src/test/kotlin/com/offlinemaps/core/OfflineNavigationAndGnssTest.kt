package com.offlinemaps.core

import com.offlinemaps.core.filter.KalmanLocationFilter
import com.offlinemaps.core.geo.DouglasPeucker
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.geo.NmeaGsvParser
import com.offlinemaps.core.geo.RouteCorridorMatcher
import com.offlinemaps.core.geo.SpeedLimitEvaluator
import com.offlinemaps.core.geo.TrackDeltaEncoder
import com.offlinemaps.core.routing.OfflineRoadGraphData
import com.offlinemaps.core.routing.RoadGraphEdge
import com.offlinemaps.core.routing.RoadGraphNode
import com.offlinemaps.core.gpx.GpxCodec
import com.offlinemaps.core.model.ConstellationCounts
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.GnssStatusInfo
import com.offlinemaps.core.model.LocationFix
import com.offlinemaps.core.model.Track
import com.offlinemaps.core.model.TrackPoint
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.sync.SyncCodec
import com.offlinemaps.core.sync.SyncPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * End-to-end pure-Kotlin simulation of full airplane-mode navigation:
 * Multi-constellation GNSS (GPS + GLONASS + Galileo + BeiDou) -> Kalman filter ->
 * Tunnel loss & reset -> Track simplification -> BT delta chunking -> GPX 1.1 round-trip.
 */
class OfflineNavigationAndGnssTest {

    @Test
    fun constellationCountsFormatsGlonassOnlyAndMultiGnss() {
        val empty = ConstellationCounts()
        assertEquals(0, empty.total)
        assertEquals("", empty.formatShortRu())

        val glonassOnly = ConstellationCounts(glonass = 7)
        assertEquals(7, glonassOnly.total)
        assertEquals("ГЛОНАСС 7", glonassOnly.formatShortRu())

        val mixed = ConstellationCounts(gps = 5, glonass = 4, galileo = 2, beidou = 3)
        assertEquals(14, mixed.total)
        assertEquals("GPS 5 • ГЛОНАСС 4 • Gal 2 • BDS 3", mixed.formatShortRu())
    }

    @Test
    fun gnssStatusInfoExposesConstellationsForAllStates() {
        val counts = ConstellationCounts(gps = 6, glonass = 5, galileo = 3, beidou = 4, other = 1)
        assertEquals(ConstellationCounts(), GnssStatusInfo.Disabled.constellationsOrEmpty())
        assertEquals(counts, GnssStatusInfo.ColdStart(elapsedMs = 1000L, satellitesVisible = 19, constellations = counts).constellationsOrEmpty())
        assertEquals(counts, GnssStatusInfo.Acquiring(satellitesVisible = 19, satellitesUsed = 8, constellations = counts).constellationsOrEmpty())
        assertEquals(counts, GnssStatusInfo.Locked(satellitesVisible = 19, satellitesUsed = 12, accuracyMeters = 4.5f, constellations = counts).constellationsOrEmpty())
        assertEquals(counts, GnssStatusInfo.SignalLost(lastFixTimestampMs = 1000L, satellitesVisible = 2, constellations = counts).constellationsOrEmpty())
    }

    @Test
    fun nmeaGsvParserHandlesMultiConstellationDualFrequencyAndExpiry() {
        val parser = NmeaGsvParser(staleMs = 8_000L)

        // Initial 1 Hz burst across constellations
        val c1 = parser.ingest("\$GPGSV,3,1,11,03,32,200,30*71", nowMs = 1_000L)
        assertEquals(ConstellationCounts(gps = 11), c1)

        // Dual-frequency L5 GPS sentence within same epoch (< 900 ms) must not shrink count
        val c2 = parser.ingest("\$GPGSV,1,1,04,03,32,200,28*72", nowMs = 1_100L)
        assertEquals(ConstellationCounts(gps = 11), c2)

        // GLONASS, Galileo, BeiDou, QZSS
        parser.ingest("\$GLGSV,2,1,07,65,40,120,25*65", nowMs = 1_150L)
        parser.ingest("\$GAGSV,2,1,05,01,50,150,27*66", nowMs = 1_200L)
        parser.ingest("\$GBGSV,2,1,06,20,60,180,29*67", nowMs = 1_250L)
        val all = parser.ingest("\$GQGSV,1,1,02,193,10,080,15*68", nowMs = 1_300L)
        assertEquals(
            ConstellationCounts(gps = 11, glonass = 7, galileo = 5, beidou = 6, other = 2),
            all
        )

        // New epoch (>= 900 ms later) replaces GPS count
        val updated = parser.ingest("\$GPGSV,2,1,08,03,32,200,30*70", nowMs = 2_200L)
        assertEquals(
            ConstellationCounts(gps = 8, glonass = 7, galileo = 5, beidou = 6, other = 2),
            updated
        )

        // Stale entries (> 8_000 ms old) expire automatically
        val afterExpiry = parser.ingest("\$GLGSV,1,1,03,65,40,120,25*61", nowMs = 12_000L)
        assertEquals(ConstellationCounts(glonass = 3), afterExpiry)
    }

    @Test
    fun fullOfflinePipelineFromGlonassFixesToBluetoothChunksAndGpx() {
        val filter = KalmanLocationFilter(maxAccuracyMeters = 250f)
        val rawFixes = (0 until 150).map { i ->
            val lat = 56.3269 + i * 0.00025 + if (i % 7 == 0) 0.00008 else 0.0
            val lon = 44.0059 + i * 0.00018
            LocationFix(
                point = GeoPoint(lat, lon, 120.0 + i * 0.5),
                accuracyMeters = if (i % 10 == 0) 140f else 8f,
                timestampMs = 1_700_000_000_000L + i * 2_000L,
                provider = "gps",
                satellitesUsed = 9
            )
        }

        val trackPoints = rawFixes.mapNotNull { raw ->
            filter.process(raw)?.let { filtered ->
                TrackPoint(
                    point = filtered.point,
                    accuracyMeters = filtered.accuracyMeters,
                    timestampMs = filtered.timestampMs
                )
            }
        }
        assertTrue("Expected >= 100 valid smoothed fixes, got ${trackPoints.size}", trackPoints.size >= 100)

        // Simplify & delta-encode for offline Bluetooth sync to Wear OS watch.
        val simplified = DouglasPeucker.simplify(trackPoints, toleranceMeters = 4.0)
        assertTrue(simplified.size <= trackPoints.size)

        val deltaStream = TrackDeltaEncoder.encode(simplified)
        val chunks = SyncCodec.chunkTrackDeltas(
            sequenceStart = 1L,
            timestampMs = 1_700_000_300_000L,
            trackId = 7L,
            trackName = "Нижний Новгород • ГЛОНАСС",
            baseLatE6 = deltaStream.baseLatE6,
            baseLonE6 = deltaStream.baseLonE6,
            baseTimestampSec = deltaStream.baseTimestampSec,
            deltas = deltaStream.deltas
        )
        assertTrue(chunks.isNotEmpty())
        for (chunk in chunks) {
            val encodedBytes = SyncCodec.encode(chunk)
            assertTrue(
                "Bluetooth chunk exceeds safe 80 KB ceiling: ${encodedBytes.size}",
                encodedBytes.size <= SyncPaths.MAX_MESSAGE_BYTES
            )
        }

        // GPX 1.1 round-trip strictly offline.
        val track = Track(
            id = 7L,
            name = "Офлайн-маршрут ГЛОНАСС",
            startedAtMs = trackPoints.first().timestampMs,
            endedAtMs = trackPoints.last().timestampMs,
            points = trackPoints,
            waypoints = listOf(
                Waypoint(
                    name = "Привал",
                    point = trackPoints[trackPoints.size / 2].point,
                    createdAtMs = trackPoints[trackPoints.size / 2].timestampMs
                )
            )
        )
        val xml = GpxCodec.encode(track)
        val decoded = GpxCodec.decode(xml).getOrThrow()
        assertEquals(track.name, decoded.name)
        assertEquals(trackPoints.size, decoded.points.size)
        assertEquals(1, decoded.waypoints.size)
        assertTrue(decoded.distanceMeters > 1_000.0)
    }

    @Test
    fun tunnelLossResetPreventsTeleportSpikeOnReacquisition() {
        val filter = KalmanLocationFilter(maxAccuracyMeters = 250f)
        assertNotNull(
            filter.process(
                LocationFix(GeoPoint(56.3200, 44.0000), accuracyMeters = 6f, timestampMs = 1_000L)
            )
        )
        // Enter tunnel -> watchdog resets Kalman filter
        filter.reset()

        // Exit tunnel 1 km away 5 seconds later -> must lock immediately without lagging behind
        val exited = filter.process(
            LocationFix(GeoPoint(56.3290, 44.0000), accuracyMeters = 7f, timestampMs = 6_000L)
        )
        assertNotNull(exited)
        assertEquals(56.3290, exited!!.point.latitude, 0.0001)
    }

    @Test
    fun wearRelativeBearingWrapsCleanlyAcrossNorth() {
        // Target due north (0 deg), watch facing 350 deg -> arrow should turn +10 deg right.
        val right = GeoMath.relativeBearingDegrees(targetBearing = 0f, deviceHeading = 350f)
        assertEquals(10f, right, 0.01f)

        // Target at 350 deg, watch facing 10 deg -> arrow should turn -20 deg left.
        val left = GeoMath.relativeBearingDegrees(targetBearing = 350f, deviceHeading = 10f)
        assertEquals(-20f, left, 0.01f)
    }

    @Test
    fun speedLimitEvaluatorSnapsToCarRoadAndChecksTolerance() {
        val graph = OfflineRoadGraphData(
            nodes = listOf(
                RoadGraphNode(1L, 56.3200, 44.0000),
                RoadGraphNode(2L, 56.3220, 44.0000),
                RoadGraphNode(3L, 56.3200, 44.00005),
                RoadGraphNode(4L, 56.3220, 44.00005)
            ),
            edges = listOf(
                RoadGraphEdge(1L, 2L, 222.0, "primary", "ул. Минина", maxSpeedKmh = 60),
                // Footway closer to probe point must be ignored
                RoadGraphEdge(3L, 4L, 222.0, "footway", "Тротуар", maxSpeedKmh = 10)
            )
        )
        val probe = GeoPoint(56.3210, 44.00004)
        val ok = SpeedLimitEvaluator.findCurrentLimit(probe, graph, speedKmh = 72, toleranceKmh = 15)
        assertNotNull(ok)
        assertEquals(60, ok!!.limitKmh)
        assertEquals("ул. Минина", ok.roadName)
        assertEquals(false, ok.isExceeding)
        assertEquals(12, ok.excessKmh)

        val over = SpeedLimitEvaluator.findCurrentLimit(probe, graph, speedKmh = 78, toleranceKmh = 15)
        assertNotNull(over)
        assertEquals(true, over!!.isExceeding)
        assertEquals(18, over.excessKmh)
    }

    @Test
    fun routeCorridorMatcherComputesDetourAlongDistanceAndSamples() {
        val route = listOf(
            GeoPoint(56.3200, 44.0000),
            GeoPoint(56.3300, 44.0000),
            GeoPoint(56.3400, 44.0000)
        )
        // Roughly halfway up the first segment (~555 m), slightly east (~124 m)
        val match = RouteCorridorMatcher.matchPointToRoute(GeoPoint(56.3250, 44.0020), route)
        assertNotNull(match)
        assertTrue("Expected detour ~124 m, got ${match!!.distanceFromRouteMeters}", match.distanceFromRouteMeters in 100.0..150.0)
        assertTrue("Expected along ~555 m, got ${match.distanceAlongRouteMeters}", match.distanceAlongRouteMeters in 500.0..620.0)

        // Second segment midpoint (~1667 m)
        val match2 = RouteCorridorMatcher.matchPointToRoute(GeoPoint(56.3350, 44.0000), route)
        assertNotNull(match2)
        assertTrue("Expected along ~1667 m, got ${match2!!.distanceAlongRouteMeters}", match2.distanceAlongRouteMeters in 1600.0..1750.0)

        // Sampling always includes start and end and respects maxSamples
        val samples = RouteCorridorMatcher.sampleRouteWaypoints(route, stepMeters = 600.0, maxSamples = 5)
        assertTrue(samples.size in 2..5)
        assertEquals(route.first(), samples.first())
        assertEquals(route.last(), samples.last())
    }
}
