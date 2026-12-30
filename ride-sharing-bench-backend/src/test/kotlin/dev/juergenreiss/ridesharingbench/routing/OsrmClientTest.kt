// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import com.sun.net.httpserver.HttpServer
import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Against a local stand-in for OSRM's /table service. */
class OsrmClientTest {

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private var lastQuery: String? = null

    @AfterEach
    fun stop() = server.stop(0)

    private fun client(status: Int, body: String): OsrmClient {
        server.createContext("/osrm/") { exchange ->
            lastQuery = exchange.requestURI.toString()
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val properties = RideSharingBenchProperties(
            routing = RideSharingBenchProperties.Routing(
                osrm = RideSharingBenchProperties.Osrm(url = "http://127.0.0.1:${server.address.port}/osrm/"),
            ),
        )
        return OsrmClient(RestClient.builder(), properties, null)
    }

    @Test
    fun `asks for sources x destinations and reads distances, durations and snap distances`() {
        val client = client(
            200,
            """{"code":"Ok","distances":[[1200.4,null]],"durations":[[95.6,null]],
               "sources":[{"distance":2.5}],"destinations":[{"distance":0.4},{"distance":7000}]}""",
        )

        val matrix = client.table(listOf(LatLon(50.0, 10.0)), listOf(LatLon(50.1, 10.1), LatLon(50.2, 10.2)))

        // OSRM order: longitude,latitude; destinations index after the sources.
        assertEquals(
            "/osrm/table/v1/driving/10.000000,50.000000;10.100000,50.100000;10.200000,50.200000" +
                "?sources=0&destinations=1;2&annotations=distance,duration",
            lastQuery,
        )
        assertEquals(RouteEstimate(1200, 96), matrix[0, 0])
        assertNull(matrix[0, 1]) // no route
        assertEquals(listOf(2.5), matrix.sourceSnapMeters)
        assertEquals(listOf(0.4, 7000.0), matrix.destinationSnapMeters)
    }

    @Test
    fun `errors and server failures make the road network unavailable`() {
        assertFailsWith<RoadNetworkUnavailableException> {
            client(400, """{"code":"InvalidQuery","message":"Query string malformed"}""").table(listOf(LatLon(50.0, 10.0)), listOf(LatLon(50.1, 10.1)))
        }
    }

    @Test
    fun `an answer that is not Ok is unavailable too`() {
        assertFailsWith<RoadNetworkUnavailableException> {
            client(200, """{"code":"NoTable","message":"no route"}""").table(listOf(LatLon(50.0, 10.0)), listOf(LatLon(50.1, 10.1)))
        }
    }

    @Test
    fun `route service gives the geometry through the points, as latitude and longitude`() {
        val client = client(
            200,
            """{"code":"Ok","routes":[{"distance":1234.6,"duration":99.4,
               "geometry":{"type":"LineString","coordinates":[[10.0,50.0],[10.05,50.01],[10.1,50.1]]}}]}""",
        )

        val route = client.route(listOf(LatLon(50.0, 10.0), LatLon(50.1, 10.1)))

        assertEquals("/osrm/route/v1/driving/10.000000,50.000000;10.100000,50.100000?overview=full&geometries=geojson", lastQuery)
        assertEquals(listOf(LatLon(50.0, 10.0), LatLon(50.01, 10.05), LatLon(50.1, 10.1)), route.geometry)
        assertEquals(RouteEstimate(1235, 99), route.estimate)
    }
}
