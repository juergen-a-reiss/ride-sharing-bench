// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PolylineTest {

    // A road due north, then a bend due east.
    private val road = listOf(LatLon(50.0, 10.0), LatLon(50.01, 10.0), LatLon(50.01, 10.02))

    @Test
    fun `distance from the road and the heading there`() {
        val passing = passing(road, LatLon(50.005, 10.0005))!! // ~36 m east of the northbound part
        assertEquals(36.0, passing.offMeters, 2.0)
        assertEquals(0.0, passing.headingDegrees, 1.0)

        assertEquals(90.0, passing(road, LatLon(50.0098, 10.015))!!.headingDegrees, 1.0)
    }

    @Test
    fun `the heading is taken over the stretch around the point, so the travel direction counts`() {
        val reversed = road.reversed()
        assertEquals(180.0, passing(reversed, LatLon(50.005, 10.0))!!.headingDegrees, 1.0)
        // Right at the bend: half northbound, half eastbound.
        assertEquals(45.0, passing(road, LatLon(50.01, 10.0))!!.headingDegrees, 5.0)
    }

    @Test
    fun `no heading for a route without length`() {
        assertNull(passing(listOf(LatLon(50.0, 10.0)), LatLon(50.0, 10.0)))
        assertNull(passing(listOf(LatLon(50.0, 10.0), LatLon(50.0, 10.0)), LatLon(50.0, 10.0)))
    }
}
