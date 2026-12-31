package com.offlinemaps.core

import com.offlinemaps.core.geo.OpenState
import com.offlinemaps.core.geo.OpeningHoursEvaluator
import com.offlinemaps.core.model.GeoPoint
import com.offlinemaps.core.model.RoutingProfile
import com.offlinemaps.core.routing.OfflineRoadGraphData
import com.offlinemaps.core.routing.OfflineRoadGraphRouter
import com.offlinemaps.core.routing.RoadGraphEdge
import com.offlinemaps.core.routing.RoadGraphNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpeningHoursAndRoadGraphTest {

    @Test
    fun openingHoursEvaluatorHandles24x7RangesRussianAndOvernight() {
        assertEquals(OpenState.OPEN_24_7, OpeningHoursEvaluator.evaluate("24/7", 1, 3 * 60).state)
        assertEquals(OpenState.OPEN_24_7, OpeningHoursEvaluator.evaluate("Круглосуточно", 7, 23 * 60).state)

        // Monday (1) 10:00 open, 22:00 closed; Saturday (6) 10:30 open
        val rule = "Mo-Fr 09:00-21:00; Sa-Su 10:00-18:00"
        assertEquals(OpenState.OPEN, OpeningHoursEvaluator.evaluate(rule, 1, 10 * 60).state)
        assertEquals(OpenState.CLOSED, OpeningHoursEvaluator.evaluate(rule, 1, 22 * 60).state)
        assertEquals(OpenState.OPEN, OpeningHoursEvaluator.evaluate(rule, 6, 10 * 60 + 30).state)
        assertEquals(OpenState.CLOSED, OpeningHoursEvaluator.evaluate(rule, 7, 19 * 60).state)

        // Russian localized string
        assertEquals(OpenState.OPEN, OpeningHoursEvaluator.evaluate("Пн–Пт 08:00-20:00", 3, 12 * 60).state)
        assertEquals(OpenState.CLOSED, OpeningHoursEvaluator.evaluate("Пн–Пт 08:00-20:00", 6, 12 * 60).state)

        // Overnight shift: 16:00-03:00 (Sunday 01:30 belongs to Saturday night shift!)
        val bar = "Sa 16:00-03:00"
        assertEquals(OpenState.OPEN, OpeningHoursEvaluator.evaluate(bar, 6, 23 * 60).state)
        assertEquals(OpenState.OPEN, OpeningHoursEvaluator.evaluate(bar, 7, 1 * 60 + 30).state)
        assertEquals(OpenState.CLOSED, OpeningHoursEvaluator.evaluate(bar, 7, 12 * 60).state)

        // Explicit off day
        assertEquals(OpenState.CLOSED, OpeningHoursEvaluator.evaluate("Mo-Sa 09:00-18:00; Su off", 7, 12 * 60).state)
        assertEquals(OpenState.UNKNOWN, OpeningHoursEvaluator.evaluate(null, 1, 12 * 60).state)
    }

    @Test
    fun offlineRoadGraphRouterFindsPathRespectingOnewayAccessAndViaPoints() {
        // Simple grid:
        // 1 (56.320, 44.000) --[primary]--> 2 (56.320, 44.002) --[primary]--> 3 (56.322, 44.002)
        // 1 --[footway]--> 3 (shortcut ONLY for pedestrians!)
        // 1 --[oneway]--> 4 (56.321, 44.000) (car cannot return 4->1)
        val graph = OfflineRoadGraphData(
            nodes = listOf(
                RoadGraphNode(1, 56.3200, 44.0000),
                RoadGraphNode(2, 56.3200, 44.0020),
                RoadGraphNode(3, 56.3220, 44.0020),
                RoadGraphNode(4, 56.3215, 44.0000)
            ),
            edges = listOf(
                RoadGraphEdge(1, 2, 125.0, "primary", "ул. Первая", 50, false),
                RoadGraphEdge(2, 3, 222.0, "primary", "ул. Вторая", 50, false),
                RoadGraphEdge(1, 3, 255.0, "footway", "Тропа", 10, false),
                RoadGraphEdge(1, 4, 166.0, "residential", "Односторонняя", 30, true)
            )
        )

        // Car MUST take 1 -> 2 -> 3 (turning left at node 2) and produce non-fallback route
        val carRoute = OfflineRoadGraphRouter.route(
            graph = graph,
            origin = GeoPoint(56.3200, 44.0000),
            destination = GeoPoint(56.3220, 44.0020),
            profile = RoutingProfile.CAR
        )
        assertNotNull(carRoute)
        assertFalse(carRoute!!.isFallbackStraightLine)
        assertEquals(3, carRoute.geometry.size)
        assertEquals(347.0, carRoute.totalDistanceMeters, 1.0)
        assertTrue(carRoute.steps.any { it.instruction.contains("Поверните") })

        // Pedestrian can use the shorter direct footway 1 -> 3 (~255 m)
        val footRoute = OfflineRoadGraphRouter.route(
            graph = graph,
            origin = GeoPoint(56.3200, 44.0000),
            destination = GeoPoint(56.3220, 44.0020),
            profile = RoutingProfile.FOOT
        )
        assertNotNull(footRoute)
        assertEquals(255.0, footRoute!!.totalDistanceMeters, 1.0)

        // Car cannot go backwards on one-way edge 4 -> 1
        val blockedReverse = OfflineRoadGraphRouter.route(
            graph = graph,
            origin = GeoPoint(56.3215, 44.0000),
            destination = GeoPoint(56.3200, 44.0000),
            profile = RoutingProfile.CAR
        )
        assertNull(blockedReverse)

        // Via-point 1 -> 2 -> 3 -> 2 (detour back to node 2)
        val viaRoute = OfflineRoadGraphRouter.route(
            graph = graph,
            origin = GeoPoint(56.3200, 44.0000),
            destination = GeoPoint(56.3200, 44.0020),
            viaPoints = listOf(GeoPoint(56.3220, 44.0020)),
            profile = RoutingProfile.CAR
        )
        assertNotNull(viaRoute)
        assertTrue("Expected via-point detour > 500 m, got ${viaRoute!!.totalDistanceMeters}", viaRoute.totalDistanceMeters > 500.0)
    }
}
