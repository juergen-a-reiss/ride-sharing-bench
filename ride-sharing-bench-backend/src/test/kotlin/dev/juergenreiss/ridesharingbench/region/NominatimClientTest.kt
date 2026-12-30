// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import com.sun.net.httpserver.HttpServer
import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.support.StaticListableBeanFactory
import org.springframework.boot.ssl.SslBundles
import org.springframework.web.client.RestClient
import java.net.InetSocketAddress
import java.net.URLDecoder
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Against a local stand-in for Nominatim: the search text must arrive exactly as typed. */
class NominatimClientTest {

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val rawQueries = mutableListOf<String>()

    @AfterEach
    fun stop() = server.stop(0)

    private fun client(): NominatimClient {
        server.createContext("/nominatim/") { exchange ->
            rawQueries += exchange.requestURI.rawQuery
            val bytes = "[]".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val properties = RideSharingBenchProperties(
            regions = RideSharingBenchProperties.Regions(nominatimUrl = "http://127.0.0.1:${server.address.port}/nominatim"),
        )
        return NominatimClient(RestClient.builder(), properties, StaticListableBeanFactory().getBeanProvider(SslBundles::class.java))
    }

    /** The decoded value of [name] in a raw query string. */
    private fun param(rawQuery: String, name: String): String? = rawQuery.split("&")
        .map { it.split("=", limit = 2) }
        .firstOrNull { it[0] == name }
        ?.let { URLDecoder.decode(it[1], Charsets.UTF_8) }

    @Test
    fun `search text with template braces, plus and ampersand is sent encoded`() {
        val client = client()

        val found = client.search("Rhön {x} + Grabfeld & Co", "DE", null, 5)

        assertEquals(emptyList(), found)
        val first = rawQueries.first()
        // A raw "+" would be read as a space, a raw "&" would start a new parameter.
        assertEquals("Rhön {x} + Grabfeld & Co", param(first, "q"))
        assertTrue("{" !in first && "+" !in first, first)
        assertEquals("jsonv2", param(first, "format"))
        assertEquals("de", param(first, "countrycodes"))
    }
}
