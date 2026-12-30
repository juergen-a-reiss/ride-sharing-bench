// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import dev.juergenreiss.ridesharingbench.place.PlaceKind
import org.junit.jupiter.api.Test
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The two benches at Estenfeld-Mühlhausen on the B19 (real data): one per side of the
 * road, "Richtung Würzburg" and "Richtung Schweinfurt". Travel headings as OSRM's routes
 * pass them (south-west towards Würzburg: ~233°, north-east: ~53°).
 */
class BenchDirectionTest {

    private val towardsWuerzburg = GeoJsonPoint(10.018982, 49.855689)
    private val towardsSchweinfurt = GeoJsonPoint(10.020961, 49.856135)
    private val wuerzburg = place("Würzburg", 9.9309779, 49.7933723)
    private val schweinfurt = place("Schweinfurt", 10.2333, 50.05)
    private val unterpleichfeld = place("Unterpleichfeld", 10.0448836, 49.8674655)
    private val veitshoechheim = place("Veitshöchheim", 9.8817, 49.8327)

    private fun place(name: String, lon: Double, lat: Double) = Target("osm:node:$name", name, PlaceKind.TOWN, null, GeoJsonPoint(lon, lat))

    private fun serves(bench: GeoJsonPoint, direction: Target?, target: Target, heading: Double?) =
        servesTrip(bench, direction, target.location, heading, directionToleranceDegrees = 60.0, travelHeadingToleranceDegrees = 90.0)

    @Test
    fun `a trip is offered only on the side of the road it passes`() {
        // Unterpleichfeld -> Würzburg: south-west.
        assertTrue(serves(towardsWuerzburg, wuerzburg, wuerzburg, 233.0))
        assertFalse(serves(towardsSchweinfurt, schweinfurt, wuerzburg, 237.0))
        // Würzburg -> Unterpleichfeld: north-east.
        assertFalse(serves(towardsWuerzburg, wuerzburg, unterpleichfeld, 53.0))
        assertTrue(serves(towardsSchweinfurt, schweinfurt, unterpleichfeld, 57.0))
    }

    @Test
    fun `the travel direction counts, not where the target lies`() {
        // Bergtheim -> Veitshöchheim runs south-west along the B19: "Richtung Würzburg" fits,
        // although Veitshöchheim lies further west than Würzburg.
        assertTrue(serves(towardsWuerzburg, wuerzburg, veitshoechheim, 233.0))
        assertFalse(serves(towardsSchweinfurt, schweinfurt, veitshoechheim, 237.0))
    }

    @Test
    fun `without a travel heading the line of sight to the target decides, benches without direction serve all`() {
        assertTrue(serves(towardsWuerzburg, wuerzburg, wuerzburg, null))
        assertFalse(serves(towardsSchweinfurt, schweinfurt, wuerzburg, null))
        assertTrue(serves(towardsSchweinfurt, null, wuerzburg, 237.0))
    }
}
