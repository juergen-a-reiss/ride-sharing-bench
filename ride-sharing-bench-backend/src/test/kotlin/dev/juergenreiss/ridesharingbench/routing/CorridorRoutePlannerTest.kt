// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CorridorRoutePlannerTest {

    private val planner = CorridorRoutePlanner(RideSharingBenchProperties())

    // Roughly east-west, ~10.7 km apart at 50° N.
    private val start = LatLon(50.0, 7.0)
    private val target = LatLon(50.0, 7.15)

    @Test
    fun `waypoints within 1000 m extra are on the way, in driving order`() {
        val plan = planner.plan(
            start, target,
            listOf(
                Waypoint("late", LatLon(50.0, 7.12)),
                Waypoint("early", LatLon(50.001, 7.03)), // ~110 m off the line
                Waypoint("off", LatLon(50.03, 7.075)), // ~3.3 km off the line in the middle
                Waypoint("behind", LatLon(50.0, 6.99)), // behind the start: ~1430 m extra
            ),
        )

        assertEquals(listOf("early", "late"), plan.onRoute.map { it.key })
        assertTrue(plan.onRoute.all { it.detourMeters in 0..1000 })
    }

    @Test
    fun `estimates use detour factor and average speed`() {
        val plan = planner.plan(start, target, emptyList())
        val lineOfSight = start.distanceTo(target)

        assertEquals((lineOfSight * 1.3).toInt().toDouble(), plan.direct.distanceMeters.toDouble(), 1.0)
        // 50 km/h = 13.9 m/s
        assertEquals(plan.direct.distanceMeters / (50 / 3.6), plan.direct.durationSeconds.toDouble(), 1.0)
    }

    @Test
    fun `search area contains the whole corridor`() {
        val area = planner.searchArea(start, target)
        val corner = LatLon(50.0, 6.9945) // ~400 m behind the start: still within 1000 m extra
        assertTrue(planner.plan(start, target, listOf(Waypoint("c", corner))).onRoute.isNotEmpty())
        assertTrue(area.center.distanceTo(corner) <= area.radiusMeters)
    }
}
