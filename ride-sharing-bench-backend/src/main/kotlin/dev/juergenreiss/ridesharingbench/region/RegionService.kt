// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import dev.juergenreiss.ridesharingbench.common.distanceMeters
import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import dev.juergenreiss.ridesharingbench.place.Place
import dev.juergenreiss.ridesharingbench.place.PlaceDirectory
import dev.juergenreiss.ridesharingbench.place.PlaceKind
import org.slf4j.LoggerFactory
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.roundToInt

/** The result of a region search; [complete] false: areas (Nominatim) were unavailable. */
data class RegionSearchResult(val regions: List<RegionResponse>, val complete: Boolean)

@Service
class RegionService(
    private val source: RegionSource,
    private val mongo: MongoTemplate,
    private val places: PlaceDirectory,
    private val properties: RideSharingBenchProperties,
) {
    private val log = LoggerFactory.getLogger(RegionService::class.java)
    private val json = JsonMapper.builder().build()
    private val config get() = properties.regions

    fun countries(): List<CountryResponse> = RegionCatalog.countries.map { CountryResponse(it.code, it.subdivisionType, it.bounds.toDto()) }

    fun subdivisions(countryCode: String): List<SubdivisionResponse> {
        RegionCatalog.country(countryCode) ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown country $countryCode")
        return RegionCatalog.subdivisions(countryCode).map { SubdivisionResponse(it.regionId, it.code, it.name, it.bounds.toDto()) }
    }

    /**
     * "Würzburg, 20 km" -> circles of 20 km around the places called Würzburg; "Unterfranken",
     * "Rhön-Grabfeld", "97070" -> areas from OpenStreetMap; plain "Würzburg" -> both (the
     * town's area and a circle of the default radius). Only inside [scopeId] if given.
     */
    fun search(query: String, countryCode: String, scopeId: String?): RegionSearchResult {
        val (text, radiusKm) = parse(query)
        if (text.length < 2) return RegionSearchResult(emptyList(), true)
        val radius = radiusKm?.let { (it * 1000).roundToInt().coerceIn(1_000, config.maxRadiusMeters) }
        val scope = scopeId?.let { resolve(it) }

        var complete = source.enabled
        val areas = if (!source.enabled) emptyList() else try {
            // Nominatim keeps to the scope's box; areas may reach beyond it (the Rhön lies
            // mostly in Hessen) — the bench filter then takes only what's inside.
            withoutLabelPoints(source.search(text, countryCode, scope?.shape?.bounds, config.searchLimit))
        } catch (e: RegionSourceUnavailableException) {
            complete = false
            emptyList()
        }
        val places = cataloguePlaces(text, scope)

        val results = mutableListOf<RegionResponse>()
        if (radius == null) {
            areas.filter { it.kind != RegionKind.POSTCODE }.forEach { results += it.toResponse() }
        }
        // Circles: around the catalogue places and the areas (with a radius given, or postcodes);
        // a place of exactly that name first ("Kirchberg, 5 km" -> Kirchberg, then Kirchberger Land).
        val centres = (
            places.map { Triple(it.name, it.location.y to it.location.x, null as String?) } +
                (if (radius != null) areas else areas.filter { it.kind == RegionKind.POSTCODE })
                    .map { Triple(it.name, it.latitude to it.longitude, it.context) }
            ).sortedBy { !it.first.equals(text, ignoreCase = true) }
        val circles = mutableListOf<RegionResponse>()
        for ((name, point, context) in centres) {
            // The same town from Nominatim and from the catalogue: one circle.
            if (circles.any { it.name == name && distanceMeters(it.latitude, it.longitude, point.first, point.second) < 3_000 }) continue
            circles += circle(name, point.first, point.second, radius ?: config.defaultRadiusMeters, context)
        }
        results += circles
        return RegionSearchResult(distinguished(results.take(config.searchLimit)), complete)
    }

    /**
     * Results the user couldn't tell apart (same name, kind and context — two villages
     * "Münchenreuth", two "Gebiet München") get their nearest town: "bei Waldsassen (8 km)".
     */
    private fun distinguished(results: List<RegionResponse>): List<RegionResponse> {
        val ambiguous = results.groupBy { Triple(it.name.lowercase(), it.kind, it.context) }.filterValues { it.size > 1 }.values.flatten().toSet()
        return results.map { region -> if (region in ambiguous) region.copy(near = places.nearestTown(region.latitude, region.longitude, region.name)) else region }
    }

    /** A region by id, ready to filter by — see [RegionKind] for the id formats. */
    fun resolve(id: String): ResolvedRegion = when {
        id.startsWith("circle:") -> resolveCircle(id)
        id.startsWith("state:") -> resolveState(id)
        OSM_REF.matches(id) -> resolveOsm(id)
        else -> throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown region id $id")
    }

    fun detail(id: String): RegionDetailResponse {
        val region = resolve(id)
        val bounds = region.shape.bounds
        return RegionDetailResponse(
            id = region.id,
            name = region.name,
            kind = region.kind,
            latitude = region.latitude,
            longitude = region.longitude,
            bounds = bounds.toDto(),
            radiusMeters = (region.shape as? CircleShape)?.radiusMeters,
            outline = region.outline,
            approximate = region.approximate,
        )
    }

    private fun resolveCircle(id: String): ResolvedRegion {
        val parts = id.removePrefix("circle:").split(",")
        val lat = parts.getOrNull(0)?.toDoubleOrNull()
        val lon = parts.getOrNull(1)?.toDoubleOrNull()
        val radius = parts.getOrNull(2)?.toIntOrNull()
        if (parts.size != 3 || lat == null || lon == null || radius == null || lat !in -90.0..90.0 || lon !in -180.0..180.0 ||
            radius !in 100..config.maxRadiusMeters
        ) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid circle region $id (latitude,longitude,radius up to ${config.maxRadiusMeters} m)")
        }
        return ResolvedRegion(id, "${radius / 1000} km", RegionKind.RADIUS, CircleShape(lat, lon, radius), lat, lon)
    }

    private fun resolveState(id: String): ResolvedRegion {
        val subdivision = RegionCatalog.subdivision(id.removePrefix("state:"))
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown region $id")
        cached(id)?.let { return it }
        val found = try {
            if (source.enabled) source.state(subdivision.name, subdivision.code.substringBefore("-")) else null
        } catch (e: RegionSourceUnavailableException) {
            null
        }
        if (found?.geometry != null) store(id, found.name, RegionKind.STATE, found)?.let { return it }
        // No outline (OSM server down, or the state isn't imported there): its rough box.
        val box = subdivision.bounds
        return ResolvedRegion(id, subdivision.name, RegionKind.STATE, BoxShape(box), (box.south + box.north) / 2, (box.west + box.east) / 2, approximate = true)
    }

    private fun resolveOsm(id: String): ResolvedRegion {
        cached(id)?.let { return it }
        val found = try {
            source.lookup(id)
        } catch (e: RegionSourceUnavailableException) {
            throw RegionUnavailableException()
        } ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown region $id")
        store(id, found.name, found.kind, found)?.let { return it }
        // A point (e.g. a place node "Rhön"): its box if it has a real extent, else a circle.
        val box = found.bounds
        val shape = if (box != null && distanceMeters(box.south, box.west, box.north, box.east) > 2_000) BoxShape(box)
        else CircleShape(found.latitude, found.longitude, config.defaultRadiusMeters)
        return ResolvedRegion(id, found.name, found.kind, shape, found.latitude, found.longitude)
    }

    private fun cached(id: String): ResolvedRegion? {
        val cached = mongo.findById(id, CachedRegion::class.java) ?: return null
        val shape = shapeOf(cached.geometry) ?: return null
        return ResolvedRegion(cached.id, cached.name, cached.kind, shape, cached.latitude, cached.longitude, cached.geometry)
    }

    private fun store(id: String, name: String, kind: RegionKind, found: FoundRegion): ResolvedRegion? {
        val geometry = found.geometry?.toString() ?: return null
        val shape = shapeOf(geometry) ?: return null
        mongo.save(CachedRegion(id, name, kind, found.latitude, found.longitude, geometry, Instant.now()))
        log.info("Cached outline of region {} ({})", id, name)
        return ResolvedRegion(id, name, kind, shape, found.latitude, found.longitude, geometry)
    }

    private fun shapeOf(geometry: String): PolygonShape? = try {
        val node = json.readTree(geometry)
        @Suppress("UNCHECKED_CAST")
        val coordinates = json.convertValue(node.path("coordinates"), List::class.java) as List<*>
        PolygonShape.ofGeoJson(node.path("type").asString(""), coordinates)
    } catch (e: Exception) {
        log.warn("Unusable region outline: {}", e.message)
        null
    }

    /** Catalogue places starting with [text], cities first — the circle search works without Nominatim. */
    private fun cataloguePlaces(text: String, scope: ResolvedRegion?): List<Place> {
        val pattern = Pattern.compile("^" + Pattern.quote(text), Pattern.CASE_INSENSITIVE)
        return mongo.find(Query(Criteria.where("name").regex(pattern)).limit(200), Place::class.java)
            .filter { scope == null || scope.shape.contains(it.location.y, it.location.x) }
            .sortedWith(compareBy<Place>({ !it.name.equals(text, ignoreCase = true) }, { KIND_ORDER.indexOf(it.kind) }, { it.name }))
            .take(5)
    }

    private fun circle(name: String, lat: Double, lon: Double, radius: Int, context: String?) = RegionResponse(
        id = String.format(Locale.ROOT, "circle:%.5f,%.5f,%d", lat, lon, radius),
        name = name,
        kind = RegionKind.RADIUS,
        context = context,
        latitude = lat,
        longitude = lon,
        bounds = CircleShape(lat, lon, radius).bounds.toDto(),
        radiusMeters = radius,
    )

    private fun FoundRegion.toResponse(): RegionResponse {
        val box = bounds ?: CircleShape(latitude, longitude, config.defaultRadiusMeters).bounds
        return RegionResponse(osmRef, name, kind, context, latitude, longitude, box.toDto(), null)
    }

    companion object {
        /**
         * OSM often maps an area twice: its boundary (way / relation) and a label node with the
         * same name ("Landkreis München"). The node has no outline — only Nominatim's rough box,
         * far larger than the area — so the user would see two equal entries for different
         * areas. Drop a node when an outlined area of the same name and kind contains it.
         */
        fun withoutLabelPoints(areas: List<FoundRegion>): List<FoundRegion> {
            val outlined = areas.filterNot { it.osmRef.startsWith("osm:node:") }
            return areas.filterNot { node ->
                node.osmRef.startsWith("osm:node:") && outlined.any { area ->
                    area.kind == node.kind && area.name.equals(node.name, ignoreCase = true) &&
                        area.bounds?.let { node.latitude in it.south..it.north && node.longitude in it.west..it.east } == true
                }
            }
        }

        private val OSM_REF = Regex("""osm:(node|way|relation):\d{1,12}""")
        /** Within this distance a town tells same-named results apart (GeoJSON point: meters). */
        private val KIND_ORDER = listOf(PlaceKind.CITY, PlaceKind.TOWN, PlaceKind.VILLAGE, PlaceKind.SUBURB, PlaceKind.QUARTER)

        // "Würzburg, 20 km", "Würzburg 20km Umkreis", "97070 +15 km", "Würzburg, Umkreis 5,5 km"
        private val WITH_RADIUS = Regex(
            """^(.*?)[\s,;]*(?:\+|umkreis|radius|within|around)?\s*(\d{1,3}(?:[.,]\d+)?)\s*km\b.*$""",
            RegexOption.IGNORE_CASE,
        )

        /** The search text and an optional radius in km. */
        fun parse(query: String): Pair<String, Double?> {
            val trimmed = query.trim()
            val match = WITH_RADIUS.matchEntire(trimmed) ?: return trimmed to null
            val text = match.groupValues[1].trim().trimEnd(',', ';').trim()
            return text to match.groupValues[2].replace(',', '.').toDouble()
        }

        /** How long fetched outlines are kept (TTL index in RegionIndexes). */
        val CACHE_TTL: Duration = Duration.ofDays(30)
    }
}
