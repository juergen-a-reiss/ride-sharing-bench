// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import dev.juergenreiss.ridesharingbench.place.BoundingBox
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RegionShapeTest {

    private fun ring(vararg points: Pair<Double, Double>) = points.map { listOf(it.first, it.second) } // (lon, lat)

    @Test
    fun `circles contain what lies within the radius`() {
        val circle = CircleShape(49.7913, 9.9535, 20_000) // Würzburg, 20 km
        assertTrue(circle.contains(49.85, 10.1)) // towards Kitzingen, ~12 km
        assertFalse(circle.contains(50.05, 10.23)) // Schweinfurt, ~36 km
        assertTrue(circle.bounds.north > 49.97 && circle.bounds.south < 49.62)
    }

    @Test
    fun `polygons honour holes and multi-polygons`() {
        val outer = ring(10.0 to 50.0, 11.0 to 50.0, 11.0 to 51.0, 10.0 to 51.0, 10.0 to 50.0)
        val hole = ring(10.4 to 50.4, 10.6 to 50.4, 10.6 to 50.6, 10.4 to 50.6, 10.4 to 50.4)
        val island = ring(12.0 to 50.0, 12.5 to 50.0, 12.5 to 50.5, 12.0 to 50.0)
        val shape = PolygonShape.ofGeoJson("MultiPolygon", listOf(listOf(outer, hole), listOf(island)))!!
        assertTrue(shape.contains(50.2, 10.2))
        assertFalse(shape.contains(50.5, 10.5)) // in the hole
        assertTrue(shape.contains(50.1, 12.4)) // in the island
        assertFalse(shape.contains(50.7, 11.5))
        assertEquals(10.0, shape.bounds.west)
        assertEquals(12.5, shape.bounds.east)
        assertNull(PolygonShape.ofGeoJson("Point", listOf(10.0, 50.0)))
    }

    @Test
    fun `the search text may carry a radius`() {
        assertEquals("Würzburg" to 20.0, RegionService.parse("Würzburg, 20 km"))
        assertEquals("Würzburg" to 20.0, RegionService.parse("Würzburg 20km Umkreis"))
        assertEquals("Würzburg" to 5.5, RegionService.parse("Würzburg, Umkreis 5,5 km"))
        assertEquals("97070" to 15.0, RegionService.parse("97070 +15 km"))
        assertEquals("Rhön-Grabfeld" to null, RegionService.parse(" Rhön-Grabfeld "))
    }

    @Test
    fun `subdivisions are sorted by name, ignoring case and umlauts`() {
        val names = RegionCatalog.subdivisions("DE").map { it.name }
        assertEquals(16, names.size)
        assertEquals(listOf("Baden-Württemberg", "Bayern", "Berlin", "Brandenburg"), names.take(4))
        assertEquals("Thüringen", names.last())
    }

    @Test
    fun `a label node of an outlined area is dropped, other nodes stay`() {
        // As Nominatim answers "München": the district's boundary and its label node.
        val district = FoundRegion("osm:relation:62580", "Landkreis München", RegionKind.COUNTY, 48.108, 11.431, BoundingBox(47.92, 11.39, 48.30, 11.85), "Bayern")
        val label = FoundRegion("osm:node:240032857", "Landkreis München", RegionKind.COUNTY, 48.073, 11.632, BoundingBox(47.37, 10.93, 48.77, 12.33), "Bayern")
        val hamlet = FoundRegion("osm:node:1276703136", "München", RegionKind.AREA, 48.697, 13.464, BoundingBox(48.68, 13.44, 48.72, 13.48), "Landkreis Passau, Bayern")
        // Same name, but outside the boundary: another area.
        val elsewhere = label.copy(osmRef = "osm:node:1", latitude = 50.0, longitude = 10.0)

        assertEquals(listOf(district, hamlet, elsewhere), RegionService.withoutLabelPoints(listOf(district, label, hamlet, elsewhere)))
    }
}
