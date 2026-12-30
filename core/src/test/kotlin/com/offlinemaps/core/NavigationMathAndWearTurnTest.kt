package com.offlinemaps.core

import com.offlinemaps.core.geo.OffRouteDetector
import com.offlinemaps.core.geo.RulerCalculator
import com.offlinemaps.core.geo.SpeedCameraAlertDetector
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.Waypoint
import com.offlinemaps.core.sync.SyncCodec
import com.offlinemaps.core.sync.SyncPacket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationMathAndWearTurnTest {

    @Test
    fun rulerCalculatorSumsSegmentsAccurately() {
        val pts = listOf(
            GeoPoint(56.3200, 44.0000),
            GeoPoint(56.3250, 44.0000),
            GeoPoint(56.3300, 44.0000)
        )
        val total = RulerCalculator.totalDistanceMeters(pts)
        assertTrue("Expected ~1112 m, got $total", total in 1100.0..1130.0)
        assertEquals(0.0, RulerCalculator.totalDistanceMeters(pts.take(1)), 0.001)
    }

    @Test
    fun speedCameraDetectorFindsNearestWithinRadius() {
        val current = GeoPoint(56.3269, 44.0059)
        val wpts = listOf(
            Waypoint(1L, "Кафе", null, "cafe", GeoPoint(56.3270, 44.0059), null, 0L),
            Waypoint(2L, "Камера 1", null, "speed_camera", GeoPoint(56.3285, 44.0059), null, 0L),
            Waypoint(3L, "Камера далеко", null, "speed_camera", GeoPoint(56.3400, 44.0059), null, 0L)
        )
        val alert = SpeedCameraAlertDetector.findNearestAlert(current, wpts, radiusMeters = 350.0)
        assertNotNull(alert)
        assertEquals("Камера 1", alert!!.waypoint.name)
        assertNull(SpeedCameraAlertDetector.findNearestAlert(current, wpts, radiusMeters = 50.0))
    }

    @Test
    fun offRouteDetectorIdentifiesDeviation() {
        val route = listOf(
            GeoPoint(56.3200, 44.0000),
            GeoPoint(56.3300, 44.0000)
        )
        assertFalse(OffRouteDetector.isOffRoute(GeoPoint(56.3250, 44.0002), route, thresholdMeters = 45.0))
        assertTrue(OffRouteDetector.isOffRoute(GeoPoint(56.3250, 44.0020), route, thresholdMeters = 45.0))
    }

    @Test
    fun navigationTurnPacketSerializesForWearOs() {
        val packet = SyncPacket.NavigationTurnPacket(
            sequenceId = 77L,
            timestampMs = 1_700_000_000_000L,
            instruction = "Поверните направо на ул. Минина",
            distanceToTurnMeters = 140,
            totalRemainingMeters = 2_300,
            etaMinutes = 6,
            maneuverDirection = "right",
            speedKmh = 42,
            shouldVibrate = true
        )
        val decoded = SyncCodec.decode(SyncCodec.encode(packet))
        assertEquals(packet, decoded)
    }
}
