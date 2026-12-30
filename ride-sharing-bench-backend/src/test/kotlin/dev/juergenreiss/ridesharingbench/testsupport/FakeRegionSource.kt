// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.testsupport

import dev.juergenreiss.ridesharingbench.place.BoundingBox
import dev.juergenreiss.ridesharingbench.region.FoundRegion
import dev.juergenreiss.ridesharingbench.region.RegionKind
import dev.juergenreiss.ridesharingbench.region.RegionSource
import dev.juergenreiss.ridesharingbench.region.RegionSourceUnavailableException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

/** A few areas around Kirchberg (Hunsrück, see FakePlaceSource) instead of Nominatim. */
class FakeRegionSource : RegionSource {
    var failing = false
    var lookups = 0

    override val enabled = true

    override fun search(text: String, countryCode: String, within: BoundingBox?, limit: Int): List<FoundRegion> {
        if (failing) throw RegionSourceUnavailableException("fake outage")
        return AREAS.filter { it.name.startsWith(text, ignoreCase = true) || (it.kind == RegionKind.POSTCODE && it.name == text) }
            .filter { within == null || (it.latitude in within.south..within.north && it.longitude in within.west..within.east) }
            .map { it.copy(geometry = null) }
            .take(limit)
    }

    override fun lookup(osmRef: String): FoundRegion? {
        lookups++
        if (failing) throw RegionSourceUnavailableException("fake outage")
        return AREAS.firstOrNull { it.osmRef == osmRef }
    }

    override fun state(name: String, countryCode: String): FoundRegion? {
        if (failing) throw RegionSourceUnavailableException("fake outage")
        return STATES.firstOrNull { it.name == name }
    }

    fun reset() {
        failing = false
        lookups = 0
    }

    companion object {
        private val json = JsonMapper.builder().build()

        /** A box as GeoJSON Polygon — optionally with a box-shaped hole. */
        fun box(south: Double, west: Double, north: Double, east: Double, hole: BoundingBox? = null): JsonNode {
            fun ring(b: BoundingBox) = "[[${b.west},${b.south}],[${b.east},${b.south}],[${b.east},${b.north}],[${b.west},${b.north}],[${b.west},${b.south}]]"
            val rings = listOfNotNull(ring(BoundingBox(south, west, north, east)), hole?.let(::ring))
            return json.readTree("""{"type":"Polygon","coordinates":[${rings.joinToString(",")}]}""")
        }

        /** Around Kirchberg (49.94, 7.41) — not Simmern (49.99, 7.52); a hole at Denzen (49.951, 7.419). */
        val KIRCHBERGER_LAND = FoundRegion(
            "osm:relation:100", "Kirchberger Land", RegionKind.COUNTY, 49.94, 7.40, BoundingBox(49.90, 7.35, 49.97, 7.47), "Rheinland-Pfalz",
            box(49.90, 7.35, 49.97, 7.47, hole = BoundingBox(49.949, 7.416, 49.953, 7.422)),
        )
        val POSTCODE_KIRCHBERG = FoundRegion("osm:node:200", "55481", RegionKind.POSTCODE, 49.944, 7.408, null, "Kirchberg (Hunsrück)")

        /** A place node without an outline. */
        val HUNSRUECK_REGION = FoundRegion("osm:node:300", "Hunsrückhöhen", RegionKind.AREA, 49.96, 7.45, BoundingBox(49.96, 7.45, 49.96, 7.45), null)
        val AREAS = listOf(KIRCHBERGER_LAND, POSTCODE_KIRCHBERG, HUNSRUECK_REGION)

        val RHEINLAND_PFALZ = FoundRegion("osm:relation:400", "Rheinland-Pfalz", RegionKind.STATE, 49.9, 7.3, null, null, box(48.97, 6.11, 50.94, 8.51))
        val STATES = listOf(RHEINLAND_PFALZ)
    }
}
