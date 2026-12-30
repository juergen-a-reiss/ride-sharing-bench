// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import dev.juergenreiss.ridesharingbench.common.distanceMeters
import org.slf4j.LoggerFactory
import org.springframework.data.mongodb.core.BulkOperations
import org.springframework.data.mongodb.core.FindAndReplaceOptions
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.stereotype.Service
import org.springframework.web.ErrorResponseException
import java.time.Instant
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

/** A bench's targets must be closer than this (line of sight). */
const val MAX_TARGET_DISTANCE_METERS = 20_000

/** A district belongs to the nearest city/town within this distance. */
const val DISTRICT_PARENT_MAX_METERS = 10_000

private const val METERS_PER_DEGREE_LATITUDE = 111_320.0

data class NearbyPlace(val place: Place, val distanceMeters: Double, val parentName: String?)

class PlaceDirectoryUnavailableException : ErrorResponseException(
    HttpStatus.SERVICE_UNAVAILABLE,
    ProblemDetail.forStatusAndDetail(
        HttpStatus.SERVICE_UNAVAILABLE,
        "The place directory for this region could not be loaded right now — please try again in a minute.",
    ),
    null,
)

/**
 * The catalogue is filled per grid cell (~28 x 18 km in Germany); a cell is either fully
 * imported or not at all. Shared by on-demand imports and the startup preload.
 */
object PlaceGrid {
    const val TILE_DEGREES = 0.25

    fun cell(degrees: Double) = floor(degrees / TILE_DEGREES).toInt()

    fun tileId(row: Int, column: Int) = "$row:$column"

    /** A rectangle of grid cells, both ends inclusive. */
    data class Cells(val rows: IntRange, val columns: IntRange) {
        val tileIds get() = rows.flatMap { row -> columns.map { column -> tileId(row, column) } }
        val box get() = BoundingBox(
            south = rows.first * TILE_DEGREES,
            west = columns.first * TILE_DEGREES,
            north = (rows.last + 1) * TILE_DEGREES,
            east = (columns.last + 1) * TILE_DEGREES,
        )
    }
}

/**
 * Our own catalogue of places that qualify as targets, in MongoDB with a 2dsphere index.
 * Filled from the PlaceSource (OpenStreetMap): for Germany by the background preload
 * after startup, elsewhere — and wherever the preload hasn't arrived yet — on demand the
 * first time a region is needed. Queries are always answered from MongoDB alone: fast,
 * shared by all backend instances, independent of the public Overpass servers.
 */
/** How far a "bei …" town may be. */
private const val NEAR_TOWN_MAX_METERS = 40_000.0

@Service
class PlaceDirectory(private val mongo: MongoTemplate, private val source: PlaceSource) {

    private val log = LoggerFactory.getLogger(PlaceDirectory::class.java)

    /** The nearest city or town (other than one called [excludeName]) within 40 km — "bei Würzburg (8 km)". */
    fun nearestTown(latitude: Double, longitude: Double, excludeName: String): NearbyTownResponse? {
        val town = mongo.findOne(
            Query(
                Criteria.where("location").nearSphere(GeoJsonPoint(longitude, latitude)).maxDistance(NEAR_TOWN_MAX_METERS)
                    .and("kind").`in`(PlaceKind.CITY, PlaceKind.TOWN)
                    .and("name").ne(excludeName),
            ),
            Place::class.java,
        ) ?: return null
        val km = distanceMeters(latitude, longitude, town.location.y, town.location.x) / 1000
        return NearbyTownResponse(town.name, km.roundToInt())
    }

    /** Places within [radiusMeters] of the point, nearest first, districts with their town. */
    fun nearby(latitude: Double, longitude: Double, radiusMeters: Int = MAX_TARGET_DISTANCE_METERS): List<NearbyPlace> {
        // Search a little wider, so districts near the edge still find their town.
        val searchRadius = (radiusMeters + DISTRICT_PARENT_MAX_METERS).toDouble()
        ensureImported(latitude, longitude, searchRadius)

        val query = Query(Criteria.where("location").nearSphere(GeoJsonPoint(longitude, latitude)).maxDistance(searchRadius))
        val candidates = mongo.find(query, Place::class.java)
        val towns = candidates.filter { it.kind.isCityOrTown }

        return candidates.mapNotNull { place ->
            val distance = distanceMeters(latitude, longitude, place.location.y, place.location.x)
            if (distance > radiusMeters) return@mapNotNull null
            NearbyPlace(place, distance, if (place.kind.isDistrict) parentOf(place, towns) else null)
        }
    }

    /** The ids among [tileIds] whose cells are imported already. */
    fun importedTiles(tileIds: Collection<String>): Set<String> =
        mongo.find(Query(Criteria.where("_id").`in`(tileIds)), PlaceTile::class.java).map { it.id }.toSet()

    /**
     * Loads all places of [cells] from the source in one request and marks the cells as
     * imported. Idempotent (upserts). Throws PlaceSourceUnavailableException.
     */
    fun importCells(cells: PlaceGrid.Cells): Int {
        val places = source.placesIn(cells.box)
        val now = Instant.now()
        if (places.isNotEmpty()) {
            val bulk = mongo.bulkOps(BulkOperations.BulkMode.UNORDERED, Place::class.java)
            places.forEach { osm ->
                bulk.replaceOne(
                    Query(Criteria.where("_id").`is`(osm.id)),
                    Place(osm.id, osm.name, osm.kind, GeoJsonPoint(osm.longitude, osm.latitude), now),
                    FindAndReplaceOptions.options().upsert(),
                )
            }
            bulk.execute()
        }
        // Marked only after the places are stored: a crash in between means a re-import, never a gap.
        val tiles = mongo.bulkOps(BulkOperations.BulkMode.UNORDERED, PlaceTile::class.java)
        cells.tileIds.forEach { id ->
            tiles.replaceOne(Query(Criteria.where("_id").`is`(id)), PlaceTile(id, now), FindAndReplaceOptions.options().upsert())
        }
        tiles.execute()
        return places.size
    }

    private fun parentOf(district: Place, towns: List<Place>): String? = towns
        .map { it to distanceMeters(district.location.y, district.location.x, it.location.y, it.location.x) }
        .filter { (_, distance) -> distance <= DISTRICT_PARENT_MAX_METERS }
        .minByOrNull { (_, distance) -> distance }
        ?.first?.name

    private fun ensureImported(latitude: Double, longitude: Double, radiusMeters: Double) {
        val dLat = radiusMeters / METERS_PER_DEGREE_LATITUDE
        val dLon = radiusMeters / (METERS_PER_DEGREE_LATITUDE * cos(Math.toRadians(latitude)))
        val wanted = PlaceGrid.Cells(
            PlaceGrid.cell(latitude - dLat)..PlaceGrid.cell(latitude + dLat),
            PlaceGrid.cell(longitude - dLon)..PlaceGrid.cell(longitude + dLon),
        )
        val imported = importedTiles(wanted.tileIds)
        val missing = wanted.rows.flatMap { row -> wanted.columns.map { row to it } }
            .filter { (row, column) -> PlaceGrid.tileId(row, column) !in imported }
        if (missing.isEmpty()) return

        // One request for the rectangle covering all missing cells.
        val cells = PlaceGrid.Cells(
            missing.minOf { it.first }..missing.maxOf { it.first },
            missing.minOf { it.second }..missing.maxOf { it.second },
        )
        try {
            val count = importCells(cells)
            log.info("Imported {} places on demand for {}", count, cells.box)
        } catch (e: PlaceSourceUnavailableException) {
            log.warn("Could not import places for {}: {}", cells.box, e.message)
            throw PlaceDirectoryUnavailableException()
        }
    }
}
