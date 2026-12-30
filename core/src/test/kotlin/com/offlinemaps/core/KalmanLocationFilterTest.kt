package com.offlinemaps.core

import com.offlinemaps.core.filter.KalmanLocationFilter
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.LocationFix
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KalmanLocationFilterTest {

    @Test
    fun rejectsLowAccuracyFix() {
        val filter = KalmanLocationFilter(maxAccuracyMeters = 250f)
        val bad = LocationFix(
            point = GeoPoint(55.7558, 37.6173),
            accuracyMeters = 320f,
            timestampMs = 1_000L
        )
        assertNull(filter.process(bad))
    }

    @Test
    fun acceptsIndoorColdStartFixWithinThreshold() {
        val filter = KalmanLocationFilter()
        val indoor = LocationFix(
            point = GeoPoint(56.3269, 44.0059),
            accuracyMeters = 150f,
            timestampMs = 1_000L
        )
        assertNotNull(filter.process(indoor))
    }

    @Test
    fun rejectsMultipathSpike() {
        val filter = KalmanLocationFilter(maxPlausibleSpeedMps = 55f)
        filter.process(
            LocationFix(GeoPoint(55.75580, 37.61730), accuracyMeters = 8f, timestampMs = 1_000L)
        )
        // ~58 m/s jump with degraded accuracy should be rejected as multipath spike.
        val spike = filter.process(
            LocationFix(GeoPoint(55.75620, 37.61790), accuracyMeters = 25f, timestampMs = 2_000L)
        )
        assertNull(spike)
    }

    @Test
    fun smoothsCoordinateJitter() {
        val filter = KalmanLocationFilter()
        val first = filter.process(
            LocationFix(GeoPoint(55.75580, 37.61730), accuracyMeters = 8f, timestampMs = 1_000L)
        )
        assertNotNull(first)

        // Realistic ~15 m drift with lower accuracy (25 m) over 1 s.
        val jittered = filter.process(
            LocationFix(GeoPoint(55.75592, 37.61742), accuracyMeters = 25f, timestampMs = 2_000L)
        )
        assertNotNull(jittered)
        // Filtered point should stay strictly between initial and jittered sample.
        assertTrue(jittered!!.point.latitude in 55.75580..55.75592)
        assertTrue(jittered.point.latitude < 55.75588)
    }

    @Test
    fun resetClearsStateAfterSignalLoss() {
        val filter = KalmanLocationFilter()
        filter.process(LocationFix(GeoPoint(55.0, 37.0), accuracyMeters = 5f, timestampMs = 1_000L))
        filter.reset()

        val afterReset = filter.process(
            LocationFix(GeoPoint(59.9343, 30.3351), accuracyMeters = 5f, timestampMs = 2_000L)
        )
        assertNotNull(afterReset)
        assertTrue(afterReset!!.point.latitude > 59.9)
    }
}
