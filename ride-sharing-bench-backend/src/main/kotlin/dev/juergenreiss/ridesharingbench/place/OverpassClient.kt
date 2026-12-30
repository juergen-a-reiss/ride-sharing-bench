// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.ssl.SslBundles
import org.springframework.http.MediaType
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.net.http.HttpClient
import java.time.Duration

class PlaceSourceUnavailableException(message: String) : RuntimeException(message)

data class OsmPlace(val id: String, val name: String, val kind: PlaceKind, val latitude: Double, val longitude: Double)

/** Bounding box in degrees. */
data class BoundingBox(val south: Double, val west: Double, val north: Double, val east: Double)

/** Source of place data for the catalogue — an interface so tests and a later bulk import can replace it. */
interface PlaceSource {
    fun placesIn(box: BoundingBox): List<OsmPlace>
}

/**
 * Reads place nodes from the OpenStreetMap Overpass API. Public instances are often at
 * capacity, so the configured endpoints are tried in order. Only used to fill our own
 * place catalogue (PlaceDirectory) once per region — never per user request after that.
 */
@Component
class OverpassClient(
    builder: RestClient.Builder,
    private val properties: RideSharingBenchProperties,
    sslBundles: ObjectProvider<SslBundles>,
) : PlaceSource {

    private val log = LoggerFactory.getLogger(OverpassClient::class.java)

    private val client: RestClient = builder
        .requestFactory(
            JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).apply {
                    // e.g. our own Overpass server with a certificate from the dev CA
                    properties.places.sslBundle?.let { sslContext(sslBundles.getObject().getBundle(it).createSslContext()) }
                }.build()
            ).apply { setReadTimeout(properties.places.timeout) }
        )
        .defaultHeader("User-Agent", "ride-sharing-bench-backend (Mitfahrbank)")
        .build()

    override fun placesIn(box: BoundingBox): List<OsmPlace> {
        val form = LinkedMultiValueMap<String, String>().apply { add("data", query(box)) }
        for (endpoint in properties.places.overpassUrls) {
            try {
                val response = client.post().uri(endpoint)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(form)
                    .retrieve()
                    .body(OverpassResponse::class.java)
                    ?: continue
                // Overpass reports query timeouts / memory limits as 200 with a "remark".
                if (response.remark?.contains("error", ignoreCase = true) == true) {
                    log.warn("Overpass {} answered with an error remark: {}", endpoint, response.remark)
                    continue
                }
                val places = response.elements.mapNotNull { it.toPlace() }
                log.info("Overpass {} returned {} places for {}", endpoint, places.size, box)
                return places
            } catch (e: RestClientException) {
                // Includes 5xx/429 and HTML error pages ("at capacity") served with 200.
                log.warn("Overpass {} failed: {}", endpoint, e.message?.take(200))
            }
        }
        throw PlaceSourceUnavailableException("No Overpass endpoint answered (${properties.places.overpassUrls.size} tried)")
    }

    private fun query(box: BoundingBox): String {
        val kinds = PlaceKind.entries.joinToString("|") { it.osmValue }
        return "[out:json][timeout:90];" +
            "node(${box.south},${box.west},${box.north},${box.east})[place~\"^($kinds)$\"][name];" +
            "out body;"
    }

    private data class OverpassResponse(val elements: List<OverpassElement> = emptyList(), val remark: String? = null)

    private data class OverpassElement(
        val type: String = "",
        val id: Long = 0,
        val lat: Double? = null,
        val lon: Double? = null,
        val tags: Map<String, String> = emptyMap(),
    ) {
        fun toPlace(): OsmPlace? {
            val kind = PlaceKind.ofOsm(tags["place"]) ?: return null
            val name = tags["name"]?.takeIf { it.isNotBlank() } ?: return null
            return OsmPlace("osm:$type:$id", name, kind, lat ?: return null, lon ?: return null)
        }
    }
}
