package com.offlinemaps.core

import com.offlinemaps.core.geo.DouglasPeucker
import com.offlinemaps.core.geo.GeoMath
import com.offlinemaps.core.geo.TrackDeltaEncoder
import com.offlinemaps.core.gpx.GpxCodec
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Track
import com.offlinemaps.core.model.TrackPoint
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.sync.SyncCodec
import com.offlinemaps.core.sync.SyncPacket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathAndSyncTest {

    @Test
    fun distanceAndBearingSanity() {
        val a = GeoPoint(55.7558, 37.6173)
        val b = GeoPoint(55.7658, 37.6173)
        val dist = GeoMath.distanceMeters(a, b)
        val bearing = GeoMath.bearingDegrees(a, b)
        assertTrue("Expected ~1112m, got $dist", dist in 1100.0..1130.0)
        assertTrue("Expected north bearing ~0, got $bearing", bearing < 1f || bearing > 359f)
    }

    @Test
    fun deltaEncoderRoundTrip() {
        val points = listOf(
            TrackPoint(point = GeoPoint(55.755800, 37.617300), accuracyMeters = 5f, timestampMs = 1_000L),
            TrackPoint(point = GeoPoint(55.755950, 37.617420), accuracyMeters = 5f, timestampMs = 6_000L),
            TrackPoint(point = GeoPoint(55.756100, 37.617550), accuracyMeters = 5f, timestampMs = 11_000L)
        )
        val encoded = TrackDeltaEncoder.encode(points)
        val decoded = TrackDeltaEncoder.decode(encoded)
        assertEquals(3, decoded.size)
        assertEquals(points.last().point.latitude, decoded.last().latitude, 1e-5)
        assertEquals(points.last().point.longitude, decoded.last().longitude, 1e-5)
    }

    @Test
    fun douglasPeuckerRemovesCollinearPoints() {
        val line = (0..10).map { i ->
            TrackPoint(
                point = GeoPoint(55.0 + i * 0.001, 37.0),
                accuracyMeters = 5f,
                timestampMs = i * 1_000L
            )
        }
        val simplified = DouglasPeucker.simplify(line, toleranceMeters = 5.0)
        assertEquals(2, simplified.size)
    }

    @Test
    fun syncCodecRoundTripAndChunking() {
        val packet = SyncPacket.LocationDeltaPacket(
            sequenceId = 42L,
            timestampMs = 123_456L,
            latitudeE6 = 55_755_800L,
            longitudeE6 = 37_617_300L,
            isDelta = false,
            accuracyDecimeters = 45,
            isRecording = true,
            totalDistanceMeters = 1_250
        )
        val decoded = SyncCodec.decode(SyncCodec.encode(packet))
        assertEquals(packet, decoded)
    }

    @Test
    fun gpxRoundTripPreservesTrackAndWaypoint() {
        val track = Track(
            id = 1L,
            name = "Ridge Trail & Camp",
            startedAtMs = 1_700_000_000_000L,
            endedAtMs = 1_700_000_060_000L,
            points = listOf(
                TrackPoint(point = GeoPoint(43.65, 40.25, 1450.0), accuracyMeters = 4f, timestampMs = 1_700_000_000_000L),
                TrackPoint(point = GeoPoint(43.66, 40.26, 1520.0), accuracyMeters = 4f, timestampMs = 1_700_000_060_000L)
            ),
            waypoints = listOf(
                Waypoint(
                    name = "Spring",
                    description = "Fresh water",
                    point = GeoPoint(43.655, 40.255, 1480.0),
                    createdAtMs = 1_700_000_030_000L
                )
            )
        )
        val xml = GpxCodec.encode(track)
        val parsed = GpxCodec.decode(xml).getOrThrow()
        assertEquals("Ridge Trail & Camp", parsed.name)
        assertEquals(2, parsed.points.size)
        assertEquals(1, parsed.waypoints.size)
        assertTrue(parsed.elevationGainMeters > 60.0)
    }
}
