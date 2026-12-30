// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import dev.juergenreiss.ridesharingbench.common.PageResponse
import dev.juergenreiss.ridesharingbench.common.distanceMeters
import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import dev.juergenreiss.ridesharingbench.place.MAX_TARGET_DISTANCE_METERS
import dev.juergenreiss.ridesharingbench.place.BoundingBox
import dev.juergenreiss.ridesharingbench.place.PlaceDirectory
import dev.juergenreiss.ridesharingbench.region.ResolvedRegion
import dev.juergenreiss.ridesharingbench.common.toPageResponse
import org.slf4j.LoggerFactory
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Pageable
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.geo.Point
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.geo.GeoJsonPolygon
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import java.util.regex.Pattern
import kotlin.math.roundToInt
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException

/** Upper bound for nearby / search results. */
const val MAX_BENCHES_FOUND = 30

/** See BenchService.candidateBox. */
private const val CANDIDATE_BOX_PADDING_DEGREES = 0.5

@Service
class BenchService(
    private val repository: BenchRepository,
    private val places: PlaceDirectory,
    private val mongo: MongoTemplate,
    properties: RideSharingBenchProperties,
) {
    private val config = properties.benches


    private val log = LoggerFactory.getLogger(BenchService::class.java)

    // Only index-backed sort keys (see BenchIndexes) — an arbitrary client-chosen sort
    // would force an in-memory sort over the whole collection.
    private val sortableProperties = setOf("name")
    private val defaultSort = Sort.by("name")

    /**
     * [text]: only benches whose name contains it (case-insensitive). [types]: only these kinds.
     * [region]: only benches inside it — candidates by bounding box (index-backed), then the
     * exact outline in memory and paging there (fine for thousands of benches).
     */
    fun findAll(
        status: BenchStatus?,
        types: Set<BenchType>?,
        text: String?,
        region: ResolvedRegion?,
        pageable: Pageable,
    ): PageResponse<BenchResponse> {
        val page = withValidatedSort(pageable)
        val search = text?.trim()?.takeIf { it.isNotEmpty() }
        val result = if (search == null && types.isNullOrEmpty() && region == null) {
            if (status != null) repository.findByStatus(status, page) else repository.findAll(page)
        } else {
            val criteria = Criteria()
            // A regex without anchor can't use an index — fine for thousands of benches.
            if (search != null) criteria.and("name").regex(Pattern.compile(Pattern.quote(search), Pattern.CASE_INSENSITIVE))
            if (status != null) criteria.and("status").`is`(status)
            if (!types.isNullOrEmpty()) criteria.and("type").`in`(types)
            if (region != null) criteria.and("location").within(candidateBox(region.shape.bounds))
            val query = Query(criteria)
            if (region == null) {
                val total = mongo.count(query, Bench::class.java)
                PageImpl(mongo.find(query.with(page), Bench::class.java), page, total)
            } else {
                val inside = mongo.find(query.with(page.sort), Bench::class.java)
                    .filter { region.shape.contains(it.location.y, it.location.x) }
                PageImpl(inside.drop(page.offset.toInt()).take(page.pageSize), page, inside.size.toLong())
            }
        }
        return result.toPageResponse { it.toResponse() }
    }

    /**
     * The region's bounding box as a GeoJSON polygon, padded: its edges are great circles on
     * the sphere, which bulge away from the parallels — without padding, benches just inside
     * the southern edge of a wide box could be missed.
     */
    private fun candidateBox(box: BoundingBox): GeoJsonPolygon {
        val pad = CANDIDATE_BOX_PADDING_DEGREES
        val south = (box.south - pad).coerceAtLeast(-89.0)
        val north = (box.north + pad).coerceAtMost(89.0)
        val west = (box.west - pad).coerceAtLeast(-179.9)
        val east = (box.east + pad).coerceAtMost(179.9)
        return GeoJsonPolygon(Point(west, south), Point(east, south), Point(east, north), Point(west, north), Point(west, south))
    }

    fun findById(id: String): BenchResponse = load(id).toResponse()

    /** Active benches around a point, nearest first. */
    fun nearby(latitude: Double, longitude: Double, radiusMeters: Int): List<NearbyBenchResponse> {
        val query = Query(
            Criteria.where("location").nearSphere(GeoJsonPoint(longitude, latitude)).maxDistance(radiusMeters.toDouble())
                .and("status").`is`(BenchStatus.ACTIVE)
        ).limit(MAX_BENCHES_FOUND)
        return mongo.find(query, Bench::class.java).map {
            NearbyBenchResponse(it.toResponse(), distanceMeters(latitude, longitude, it.location.y, it.location.x).roundToInt())
        }
    }

    /**
     * Active benches whose name contains [text] (case-insensitive). A regex without anchor
     * can't use an index — fine for thousands of benches; a text / Atlas search index later.
     */
    fun search(text: String): List<BenchResponse> {
        val pattern = Pattern.compile(Pattern.quote(text.trim()), Pattern.CASE_INSENSITIVE)
        val query = Query(Criteria.where("name").regex(pattern).and("status").`is`(BenchStatus.ACTIVE))
            .with(Sort.by("name")).limit(MAX_BENCHES_FOUND)
        return mongo.find(query, Bench::class.java).map { it.toResponse() }
    }

    fun create(request: BenchRequest): BenchResponse {
        if (request.version != null) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "version must not be set when creating a bench")
        }
        val location = request.location!!.toGeoJson()
        val direction = resolveDirection(request.directionId, location, current = null)
        val saved = repository.save(
            Bench(
                name = request.name!!.trim(),
                description = request.description,
                location = location,
                address = request.address?.toDocument(),
                targets = resolveTargets(request.targetIds, location, direction, current = emptyList()),
                direction = direction,
                type = request.type,
                status = request.status,
            )
        )
        log.info("Created bench {} ('{}')", saved.id, saved.name)
        return saved.toResponse()
    }

    fun update(id: String, request: BenchRequest): BenchResponse {
        val expectedVersion = request.version
            ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "version is required when updating a bench")
        val bench = load(id)
        if (bench.version != expectedVersion) throw conflict(id)
        bench.name = request.name!!.trim()
        bench.description = request.description
        val location = request.location!!.toGeoJson()
        val direction = resolveDirection(request.directionId, location, current = bench.direction)
        bench.targets = resolveTargets(request.targetIds, location, direction, current = bench.targets)
        bench.direction = direction
        bench.location = location
        bench.address = request.address?.toDocument()
        bench.type = request.type
        bench.status = request.status
        val saved = try {
            repository.save(bench) // the @Version check also catches a concurrent writer
        } catch (_: OptimisticLockingFailureException) {
            throw conflict(id)
        }
        log.info("Updated bench {} to version {}", saved.id, saved.version)
        return saved.toResponse()
    }

    fun delete(id: String) {
        if (!repository.existsById(id)) throw notFound(id)
        repository.deleteById(id)
        log.info("Deleted bench {}", id)
    }

    /**
     * Turns the requested ids into target snapshots and enforces the rules: only places
     * from the catalogue (cities, towns, villages, districts), at most 20 km from the bench.
     * Targets the bench already has are kept as stored — only new ids need the catalogue,
     * so editing a bench rarely depends on it.
     */
    private fun resolveTargets(ids: List<String>, location: GeoJsonPoint, direction: Target?, current: List<Target>): List<Target> {
        val wanted = ids.map { it.trim() }.distinct()
        val known = current.associateBy { it.id }
        val newIds = wanted.filter { it !in known }
        val nearby = if (newIds.isEmpty()) emptyMap()
        else places.nearby(location.y, location.x).associateBy { it.place.id }

        return wanted.map { id ->
            val target = known[id] ?: nearby[id]?.let {
                Target(it.place.id, it.place.name, it.place.kind, it.parentName, it.place.location)
            } ?: throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Unknown target '$id' — targets must be cities, towns, villages or districts within " +
                    "${MAX_TARGET_DISTANCE_METERS / 1000} km of the bench",
            )
            val distance = distanceMeters(location.y, location.x, target.location.y, target.location.x)
            if (distance > MAX_TARGET_DISTANCE_METERS) {
                throw ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Target '${target.name}' is ${"%.1f".format(distance / 1000)} km away — at most " +
                        "${MAX_TARGET_DISTANCE_METERS / 1000} km are allowed",
                )
            }
            if (direction != null && !isInDirection(location, direction, target.location, config.directionToleranceDegrees)) {
                throw ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Target '${target.name}' doesn't lie in the bench's direction (${direction.name})",
                )
            }
            target
        }
    }

    /** The direction: a catalogue place within 50 km, kept as stored if unchanged. */
    private fun resolveDirection(id: String?, location: GeoJsonPoint, current: Target?): Target? {
        val wanted = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (current?.id == wanted) return current
        val place = places.nearby(location.y, location.x, config.maxDirectionDistanceMeters).firstOrNull { it.place.id == wanted }
            ?: throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Unknown direction '$wanted' — it must be a place within ${config.maxDirectionDistanceMeters / 1000} km of the bench",
            )
        return Target(place.place.id, place.place.name, place.place.kind, place.parentName, place.place.location)
    }

    private fun load(id: String): Bench = repository.findById(id).orElseThrow { notFound(id) }

    private fun withValidatedSort(pageable: Pageable): Pageable {
        val unknown = pageable.sort.map { it.property }.filter { it !in sortableProperties }.toList()
        if (unknown.isNotEmpty()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported sort property: $unknown (allowed: $sortableProperties)")
        }
        val sort = if (pageable.sort.isSorted) pageable.sort else defaultSort
        return PageRequest.of(pageable.pageNumber, pageable.pageSize, sort.and(Sort.by("_id"))) // stable paging
    }

    private fun notFound(id: String) = ResponseStatusException(HttpStatus.NOT_FOUND, "Bench $id not found")

    private fun conflict(id: String) = ResponseStatusException(
        HttpStatus.CONFLICT, "Bench $id was modified by someone else — reload and try again",
    )
}

private fun GeoPointDto.toGeoJson() = GeoJsonPoint(longitude!!, latitude!!)

private fun AddressDto.toDocument() = Address(street, postalCode, city, countryCode)
