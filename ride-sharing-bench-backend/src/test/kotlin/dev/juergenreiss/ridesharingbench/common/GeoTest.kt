// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.common

import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GeoTest {

    @Test
    fun `distance between Berlin and Hamburg is about 255 km`() {
        val meters = distanceMeters(52.5200, 13.4050, 53.5511, 9.9937)
        assertTrue(abs(meters - 255_300) < 1_000, "was $meters")
    }

    @Test
    fun `distance to itself is zero and symmetric otherwise`() {
        assertEquals(0.0, distanceMeters(49.95, 7.43, 49.95, 7.43))
        assertEquals(distanceMeters(49.95, 7.43, 50.15, 7.43), distanceMeters(50.15, 7.43, 49.95, 7.43), 1e-6)
    }

    @Test
    fun `bearings point north, east, south, west and differences wrap around`() {
        kotlin.test.assertEquals(0.0, bearingDegrees(50.0, 10.0, 50.1, 10.0), 0.01)
        kotlin.test.assertEquals(90.0, bearingDegrees(50.0, 10.0, 50.0, 10.1), 0.1)
        kotlin.test.assertEquals(180.0, bearingDegrees(50.0, 10.0, 49.9, 10.0), 0.01)
        kotlin.test.assertEquals(270.0, bearingDegrees(50.0, 10.0, 50.0, 9.9), 0.1)
        kotlin.test.assertEquals(20.0, angleBetween(350.0, 10.0), 1e-9)
        kotlin.test.assertEquals(180.0, angleBetween(90.0, 270.0), 1e-9)
    }
}
