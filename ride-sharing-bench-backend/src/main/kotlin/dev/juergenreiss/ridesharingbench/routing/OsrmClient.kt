// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.springframework.boot.ssl.SslBundles
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import tools.jackson.databind.JsonNode
import java.net.http.HttpClient
import java.time.Duration
import java.util.Locale
import kotlin.math.roundToInt

class RoadNetworkUnavailableException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Road distances and travel times between points (row = source, column = destination).
 * A cell is null when no route exists.
 */
data class RouteMatrix(
    val legs: List<List<RouteEstimate?>>,
    /** How far each source / destination had to be moved to reach the nearest road, in meters. */
    val sourceSnapMeters: List<Double>,
    val destinationSnapMeters: List<Double>,
) {
    operator fun get(source: Int, destination: Int) = legs[source][destination]
}

/** A road route through given points: its line on the map and its totals. */
data class RoadRoute(val geometry: List<LatLon>, val estimate: RouteEstimate)

/** Source of road routing — an interface so tests can replace the OSRM server. */
interface RoadNetwork {
    fun table(sources: List<LatLon>, destinations: List<LatLon>): RouteMatrix

    /** The route through [points] in this order (at least two). */
    fun route(points: List<LatLon>): RoadRoute
}

/** OSRM's table service (https://project-osrm.org/docs/v5.24.0/api/#table-service). */
class OsrmClient(builder: RestClient.Builder, properties: RideSharingBenchProperties, sslBundles: SslBundles?) : RoadNetwork {

    private val config = properties.routing.osrm

    private val client: RestClient = builder
        .baseUrl(config.url.trimEnd('/'))
        .requestFactory(
            JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).apply {
                    config.sslBundle?.let { sslContext(requireNotNull(sslBundles).getBundle(it).createSslContext()) }
                }.build()
            ).apply { setReadTimeout(config.timeout) }
        )
        .build()

    override fun table(sources: List<LatLon>, destinations: List<LatLon>): RouteMatrix {
        require(sources.isNotEmpty() && destinations.isNotEmpty())
        val path = "/table/v1/${config.profile}/${coordinates(sources + destinations)}" +
            "?sources=${sources.indices.joinToString(";")}" +
            "&destinations=${destinations.indices.joinToString(";") { (it + sources.size).toString() }}" +
            "&annotations=distance,duration"
        val response = get(path, "table")

        fun cell(matrix: String, s: Int, d: Int) = response.path(matrix).path(s).path(d).takeIf { it.isNumber }?.asDouble()
        val legs = sources.indices.map { s ->
            destinations.indices.map { d ->
                val distance = cell("distances", s, d)
                val duration = cell("durations", s, d)
                if (distance == null || duration == null) null else RouteEstimate(distance.roundToInt(), duration.roundToInt())
            }
        }
        fun snaps(name: String, count: Int) = (0 until count).map { response.path(name).path(it).path("distance").asDouble(0.0) }
        return RouteMatrix(legs, snaps("sources", sources.size), snaps("destinations", destinations.size))
    }

    /** OSRM's route service (https://project-osrm.org/docs/v5.24.0/api/#route-service), full geometry. */
    override fun route(points: List<LatLon>): RoadRoute {
        require(points.size >= 2)
        val response = get("/route/v1/${config.profile}/${coordinates(points)}?overview=full&geometries=geojson", "route")
        val route = response.path("routes").path(0)
        val coordinates = route.path("geometry").path("coordinates")
        val geometry = (0 until coordinates.size()).map { coordinates.path(it) }.map { LatLon(it.path(1).asDouble(), it.path(0).asDouble()) }
        if (geometry.size < 2) throw RoadNetworkUnavailableException("OSRM sent a route without geometry")
        return RoadRoute(geometry, RouteEstimate(route.path("distance").asDouble().roundToInt(), route.path("duration").asDouble().roundToInt()))
    }

    // OSRM wants longitude,latitude — 6 decimals are ~0.1 m.
    private fun coordinates(points: List<LatLon>) =
        points.joinToString(";") { String.format(Locale.ROOT, "%.6f,%.6f", it.longitude, it.latitude) }

    /**
     * Read as a tree: the table's matrices contain null for "no route", which typed Kotlin
     * lists (List<List<Double?>>) don't survive in Jackson's Kotlin module.
     */
    private fun get(path: String, service: String): JsonNode {
        val response = try {
            client.get().uri(path)
                .retrieve()
                .onStatus({ it.isError }) { _, _ -> } // OSRM explains errors in the JSON body
                .body(JsonNode::class.java)
        } catch (e: RestClientException) {
            throw RoadNetworkUnavailableException("OSRM $service request failed: ${e.message?.take(200)}", e)
        } ?: throw RoadNetworkUnavailableException("OSRM sent no body")
        val code = response.path("code").asString()
        if (code != "Ok") throw RoadNetworkUnavailableException("OSRM answered $code: ${response.path("message").asString()}")
        return response
    }
}
