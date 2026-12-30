// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import com.sun.net.httpserver.HttpServer
import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.support.StaticListableBeanFactory
import org.springframework.boot.ssl.SslBundles
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Against a real (local) HTTP server: the failure modes of public Overpass instances —
// 502, an HTML "at capacity" page served with 200, an error remark — must all lead to the
// next endpoint.
class OverpassClientTest {

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val queries = mutableListOf<String>()

    private val placesJson = """
        {"version":0.6,"elements":[
          {"type":"node","id":1,"lat":49.94,"lon":7.40,"tags":{"place":"town","name":"Kirchberg"}},
          {"type":"node","id":2,"lat":49.95,"lon":7.41,"tags":{"place":"suburb","name":"Denzen"}},
          {"type":"node","id":3,"lat":49.96,"lon":7.42,"tags":{"place":"hamlet","name":"Neuhof"}},
          {"type":"node","id":4,"lat":49.97,"lon":7.43,"tags":{"place":"village"}}
        ]}
    """.trimIndent()

    private fun respond(path: String, status: Int, contentType: String, body: String) {
        server.createContext(path) { exchange ->
            queries += URLDecoder.decode(exchange.requestBody.readAllBytes().decodeToString(), Charsets.UTF_8)
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", contentType)
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    private fun client(vararg paths: String): OverpassClient {
        server.start()
        val base = "http://127.0.0.1:${server.address.port}"
        val properties = RideSharingBenchProperties(
            places = RideSharingBenchProperties.Places(paths.map { base + it }, Duration.ofSeconds(5)),
        )
        return OverpassClient(RestClient.builder(), properties, StaticListableBeanFactory().getBeanProvider(SslBundles::class.java))
    }

    private val box = BoundingBox(49.75, 7.25, 50.25, 7.75)

    @AfterEach
    fun stop() = server.stop(0)

    @Test
    fun `parses places and drops hamlets and unnamed nodes`() {
        respond("/ok", 200, "application/json", placesJson)

        val places = client("/ok").placesIn(box)

        assertEquals(listOf("osm:node:1", "osm:node:2"), places.map { it.id })
        assertEquals(PlaceKind.SUBURB, places[1].kind)
        assertTrue(queries.single().contains("node(49.75,7.25,50.25,7.75)"))
        assertTrue(queries.single().contains("place~\"^(city|town|village|suburb|quarter)$\""))
    }

    @Test
    fun `falls back to the next endpoint on 502, on an HTML page and on an error remark`() {
        respond("/bad-gateway", 502, "text/plain", "# 502 Gateway Timeout — at capacity")
        respond("/html", 200, "text/html", "<html><body>at capacity</body></html>")
        respond("/remark", 200, "application/json", """{"elements":[],"remark":"runtime error: Query timed out"}""")
        respond("/ok", 200, "application/json", placesJson)

        val places = client("/bad-gateway", "/html", "/remark", "/ok").placesIn(box)

        assertEquals(2, places.size)
        assertEquals(4, queries.size)
    }

    @Test
    fun `reports unavailability when no endpoint answers`() {
        respond("/bad-gateway", 502, "text/plain", "at capacity")

        assertThrows<PlaceSourceUnavailableException> { client("/bad-gateway").placesIn(box) }
    }
}
