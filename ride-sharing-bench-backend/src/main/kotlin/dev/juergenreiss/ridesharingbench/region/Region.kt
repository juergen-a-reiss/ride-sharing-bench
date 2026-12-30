// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import dev.juergenreiss.ridesharingbench.common.distanceMeters
import dev.juergenreiss.ridesharingbench.place.BoundingBox
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document
import java.time.Instant
import kotlin.math.PI
import kotlin.math.cos

/**
 * Regions scope the app (bench list, map, editor): a state ("Bayern"), an administrative
 * area or a natural region found in OpenStreetMap ("Unterfranken", "Rhön-Grabfeld",
 * "Rhön"), or a circle around a place ("Würzburg, 20 km").
 *
 * Region ids:
 *  - `state:DE-BY` — a country's subdivision from [RegionCatalog] (ISO 3166-2)
 *  - `osm:relation:62611` — an area from OpenStreetMap (via Nominatim)
 *  - `circle:49.79130,9.95350,20000` — latitude, longitude, radius in meters
 */
enum class RegionKind {
    /** A country's first-level subdivision: Bundesland, Kanton, Département ... */
    STATE,

    /** Between state and county, e.g. a Regierungsbezirk ("Unterfranken"). */
    DISTRICT,

    /** Landkreis / kreisfreie Stadt. */
    COUNTY,

    /** City, town, village or municipality. */
    MUNICIPALITY,
    POSTCODE,

    /** Anything else with an outline, e.g. a natural region ("Rhön"). */
    AREA,

    /** A circle around a place. */
    RADIUS,
}

/** What a country calls its first-level subdivisions — the label of the second dropdown. */
enum class SubdivisionType { STATE, CANTON, DEPARTMENT, REGION }

/** A region's outline for filtering: bounding box first (cheap, index-backed), then exact. */
sealed interface RegionShape {
    val bounds: BoundingBox
    fun contains(latitude: Double, longitude: Double): Boolean
}

data class CircleShape(val latitude: Double, val longitude: Double, val radiusMeters: Int) : RegionShape {
    override val bounds: BoundingBox
        get() {
            val dLat = radiusMeters / METERS_PER_DEGREE
            val dLon = radiusMeters / (METERS_PER_DEGREE * cos(latitude * PI / 180).coerceAtLeast(0.01))
            return BoundingBox(latitude - dLat, longitude - dLon, latitude + dLat, longitude + dLon)
        }

    override fun contains(latitude: Double, longitude: Double) =
        distanceMeters(this.latitude, this.longitude, latitude, longitude) <= radiusMeters
}

data class BoxShape(override val bounds: BoundingBox) : RegionShape {
    override fun contains(latitude: Double, longitude: Double) =
        latitude in bounds.south..bounds.north && longitude in bounds.west..bounds.east
}

/**
 * A (multi-)polygon: polygons -> rings (the first the outer one, the others holes) ->
 * points as (longitude, latitude), as in GeoJSON. Containment by ray casting over all rings
 * (even-odd), so holes work and slightly invalid outlines (simplified by Nominatim) don't
 * break anything — MongoDB's own `$geoWithin` would reject those.
 */
class PolygonShape(private val polygons: List<List<List<DoubleArray>>>) : RegionShape {
    override val bounds: BoundingBox = run {
        val points = polygons.flatMap { it.firstOrNull().orEmpty() }
        BoundingBox(points.minOf { it[1] }, points.minOf { it[0] }, points.maxOf { it[1] }, points.maxOf { it[0] })
    }

    override fun contains(latitude: Double, longitude: Double): Boolean {
        if (latitude !in bounds.south..bounds.north || longitude !in bounds.west..bounds.east) return false
        var inside = false
        for (polygon in polygons) {
            for (ring in polygon) {
                var j = ring.size - 1
                for (i in ring.indices) {
                    val (xi, yi) = ring[i][0] to ring[i][1]
                    val (xj, yj) = ring[j][0] to ring[j][1]
                    if ((yi > latitude) != (yj > latitude) && longitude < (xj - xi) * (latitude - yi) / (yj - yi) + xi) {
                        inside = !inside
                    }
                    j = i
                }
            }
        }
        return inside
    }

    companion object {
        /** From a GeoJSON geometry (Polygon or MultiPolygon); null for other types. */
        fun ofGeoJson(type: String, coordinates: List<*>): PolygonShape? {
            fun ring(value: Any?) = (value as List<*>).map { p -> (p as List<*>).let { doubleArrayOf((it[0] as Number).toDouble(), (it[1] as Number).toDouble()) } }
            fun polygon(value: Any?) = (value as List<*>).map(::ring).filter { it.size >= 4 }
            val polygons = when (type) {
                "Polygon" -> listOf(polygon(coordinates))
                "MultiPolygon" -> coordinates.map(::polygon)
                else -> return null
            }.filter { it.isNotEmpty() }
            return if (polygons.isEmpty()) null else PolygonShape(polygons)
        }
    }
}

private const val METERS_PER_DEGREE = 111_320.0

/** A region ready to filter by. */
data class ResolvedRegion(
    val id: String,
    val name: String,
    val kind: RegionKind,
    val shape: RegionShape,
    val latitude: Double,
    val longitude: Double,
    /** GeoJSON geometry of the outline (polygons only), for drawing it on the map. */
    val outline: String? = null,
    /** True when only an approximate box was available (OSM server unreachable or no data). */
    val approximate: Boolean = false,
)

const val REGION_COLLECTION = "regions"

/** Outlines fetched from Nominatim, kept so that every bench list request needn't ask again. */
@Document(REGION_COLLECTION)
data class CachedRegion(
    @Id val id: String,
    val name: String,
    val kind: RegionKind,
    val latitude: Double,
    val longitude: Double,
    /** GeoJSON geometry as JSON text — never interpreted by MongoDB (see PolygonShape). */
    val geometry: String,
    /** TTL index (RegionIndexes): outlines are refetched after a while. */
    val fetchedAt: Instant,
)
