// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import dev.juergenreiss.ridesharingbench.place.BoundingBox
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.ssl.SslBundles
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import tools.jackson.databind.JsonNode
import java.net.http.HttpClient
import java.time.Duration
import java.util.Locale

class RegionSourceUnavailableException(message: String) : RuntimeException(message)

/** An area found in OpenStreetMap. */
data class FoundRegion(
    /** "osm:relation:62611". */
    val osmRef: String,
    val name: String,
    val kind: RegionKind,
    val latitude: Double,
    val longitude: Double,
    val bounds: BoundingBox?,
    /** Where it lies, e.g. "Bayern" for Unterfranken. */
    val context: String?,
    /** GeoJSON geometry (only from [RegionSource.lookup] / [RegionSource.state]). */
    val geometry: JsonNode? = null,
)

/** Areas and their outlines — Nominatim on our own OSM server; a fake in tests. */
interface RegionSource {
    /** False: not configured; region search then offers circles around catalogue places only. */
    val enabled: Boolean

    /** Areas by name ("Unterfranken", "Rhön") or postcode, inside [within] if given. */
    fun search(text: String, countryCode: String, within: BoundingBox?, limit: Int): List<FoundRegion>

    /** One area with its outline; null if unknown. */
    fun lookup(osmRef: String): FoundRegion?

    /** A country's subdivision ("Bayern") with its outline; null if not in the data. */
    fun state(name: String, countryCode: String): FoundRegion?
}

@Component
class NominatimClient(
    builder: RestClient.Builder,
    private val properties: RideSharingBenchProperties,
    sslBundles: ObjectProvider<SslBundles>,
) : RegionSource {

    private val log = LoggerFactory.getLogger(NominatimClient::class.java)
    private val config get() = properties.regions

    override val enabled get() = !config.nominatimUrl.isNullOrBlank()

    private val client: RestClient by lazy {
        builder
            .baseUrl(config.nominatimUrl!!.trimEnd('/'))
            .requestFactory(
                JdkClientHttpRequestFactory(
                    HttpClient.newBuilder().connectTimeout(config.connectTimeout).apply {
                        config.sslBundle?.let { sslContext(sslBundles.getObject().getBundle(it).createSslContext()) }
                    }.build()
                ).apply { setReadTimeout(config.timeout) }
            )
            .defaultHeader("User-Agent", "ride-sharing-bench-backend (Mitfahrbank)")
            .build()
    }

    override fun search(text: String, countryCode: String, within: BoundingBox?, limit: Int): List<FoundRegion> {
        val trimmed = text.trim()
        val postcode = trimmed.takeIf { POSTCODE.matches(it) }
        fun query(q: String) = get("/search") { params ->
            if (postcode != null) params["postalcode"] = postcode else params["q"] = q
            params["countrycodes"] = countryCode.lowercase()
            params["limit"] = limit * 2
            within?.let { params["viewbox"] = viewbox(it); params["bounded"] = 1 }
        }.mapNotNull { it.toRegion() }
        var found = query(trimmed)
        // German counties are named "Landkreis Rhön-Grabfeld": a plain "Rhön-Grabfeld" finds
        // only the municipalities in it — ask for the county too.
        if (postcode == null && countryCode.equals("DE", true) && COUNTY_PREFIX.none { trimmed.startsWith(it, true) } &&
            found.none { it.kind == RegionKind.COUNTY && it.name.contains(trimmed, true) }
        ) {
            found = query("Landkreis $trimmed").filter { it.kind == RegionKind.COUNTY } + found
        }
        // Areas named like the text first (the county before the towns that only lie in it).
        return found.distinctBy { it.osmRef }
            .sortedBy { !it.name.contains(trimmed, ignoreCase = true) }
            .take(limit)
    }

    override fun lookup(osmRef: String): FoundRegion? {
        val (type, id) = osmRef.removePrefix("osm:").split(":").let { it[0] to it[1] }
        return get("/lookup") { params ->
            params["osm_ids"] = type.first().uppercaseChar() + id
            withOutline(params)
        }.firstNotNullOfOrNull { it.toRegion() }
    }

    override fun state(name: String, countryCode: String): FoundRegion? =
        get("/search") { params ->
            params["q"] = name
            params["featureType"] = "state"
            params["countrycodes"] = countryCode.lowercase()
            params["limit"] = 1
            withOutline(params)
        }.firstNotNullOfOrNull { it.toRegion() }?.takeIf { it.kind == RegionKind.STATE && it.geometry != null }

    private fun withOutline(params: MutableMap<String, Any>) {
        // Simplified to ~500 m: plenty for "which benches lie inside", and small enough to draw.
        params["polygon_geojson"] = 1
        params["polygon_threshold"] = config.outlineToleranceDegrees
    }

    /**
     * GET [path] with the query parameters [fill] puts into the map. They go in as URI
     * template variables, so user text is fully encoded (`{`, `}`, `+`, `&` ...) instead
     * of being read as part of the template.
     */
    private fun get(path: String, fill: (MutableMap<String, Any>) -> Unit): List<JsonNode> {
        if (!enabled) throw RegionSourceUnavailableException("No Nominatim configured")
        val params = linkedMapOf<String, Any>("format" to "jsonv2").also(fill)
        val response = try {
            client.get().uri { uri ->
                uri.path(path)
                params.keys.forEach { uri.queryParam(it, "{$it}") }
                uri.build(params)
            }.retrieve().body(JsonNode::class.java)
        } catch (e: RestClientException) {
            log.warn("Nominatim {} failed: {}", path, e.message?.take(200))
            throw RegionSourceUnavailableException("Nominatim failed: ${e.message?.take(200)}")
        }
        return response?.takeIf { it.isArray }?.toList().orEmpty()
    }

    private fun viewbox(box: BoundingBox) = String.format(Locale.ROOT, "%.5f,%.5f,%.5f,%.5f", box.west, box.north, box.east, box.south)

    private fun JsonNode.toRegion(): FoundRegion? {
        val category = path("category").asString("")
        if (category !in AREA_CATEGORIES) return null
        val osmType = path("osm_type").asString("")
        val osmId = path("osm_id").asLong(0)
        val name = path("name").asString("").ifBlank { path("display_name").asString("").substringBefore(",") }
        if (osmType.isBlank() || osmId == 0L || name.isBlank()) return null
        val box = path("boundingbox").takeIf { it.isArray && it.size() == 4 }?.let { b ->
            BoundingBox(b[0].asString().toDouble(), b[2].asString().toDouble(), b[1].asString().toDouble(), b[3].asString().toDouble())
        }
        val context = path("display_name").asString("").split(",").map { it.trim() }
            .drop(1).filter { it.isNotBlank() && it != name && !POSTCODE.matches(it) }.dropLast(1).takeLast(2).joinToString(", ")
        return FoundRegion(
            osmRef = "osm:$osmType:$osmId",
            name = name,
            kind = kindOf(path("addresstype").asString(""), category, path("type").asString(""), path("place_rank").asInt(30)),
            latitude = path("lat").asString("0").toDouble(),
            longitude = path("lon").asString("0").toDouble(),
            bounds = box,
            context = context.ifBlank { null },
            geometry = path("geojson").takeIf { it.isObject && it.path("type").asString("") in setOf("Polygon", "MultiPolygon") },
        )
    }

    private fun kindOf(addressType: String, category: String, type: String, rank: Int): RegionKind = when {
        addressType == "postcode" || type == "postcode" -> RegionKind.POSTCODE
        addressType == "state" -> RegionKind.STATE
        addressType == "state_district" -> RegionKind.DISTRICT
        addressType == "county" -> RegionKind.COUNTY
        addressType in MUNICIPALITY_TYPES -> RegionKind.MUNICIPALITY
        // Some administrative levels come without a specific type (e.g. "Unterfranken",
        // a Regierungsbezirk): Nominatim's rank tells the level.
        category == "boundary" && type == "administrative" -> when {
            rank <= 8 -> RegionKind.STATE
            rank <= 10 -> RegionKind.DISTRICT
            rank <= 12 -> RegionKind.COUNTY
            else -> RegionKind.MUNICIPALITY
        }
        else -> RegionKind.AREA
    }

    companion object {
        val POSTCODE = Regex("""\d{4,5}""")
        private val COUNTY_PREFIX = listOf("Landkreis ", "Kreis ", "Lkr.", "LK ")
        private val MUNICIPALITY_TYPES = setOf("city", "town", "village", "municipality", "city_district", "borough", "suburb")

        /** Areas, not streets, buildings or shops. */
        private val AREA_CATEGORIES = setOf("boundary", "place", "natural", "landuse", "leisure")
    }
}
