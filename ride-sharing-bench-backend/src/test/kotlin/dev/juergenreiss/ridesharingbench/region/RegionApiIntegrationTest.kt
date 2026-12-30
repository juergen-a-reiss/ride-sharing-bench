// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import dev.juergenreiss.ridesharingbench.TestcontainersConfiguration
import dev.juergenreiss.ridesharingbench.bench.Bench
import dev.juergenreiss.ridesharingbench.place.Place
import dev.juergenreiss.ridesharingbench.place.PlaceKind
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSourceConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.FakeRegionSource
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_ISSUER
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_MONGODB
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_NO_PRELOAD
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.everyItem
import org.hamcrest.Matchers.hasItem
import org.hamcrest.Matchers.notNullValue
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.query.Query
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import kotlin.test.assertEquals

// Same context as the other @SpringBootTest classes (shared, cached).
@SpringBootTest(properties = [TEST_PROPERTY_MONGODB, TEST_PROPERTY_ISSUER, TEST_PROPERTY_NO_PRELOAD])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakePlaceSourceConfiguration::class)
class RegionApiIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var mongo: MongoTemplate
    @Autowired private lateinit var regions: FakeRegionSource
    @MockitoBean private lateinit var jwtDecoder: JwtDecoder

    @BeforeEach
    fun setUp() {
        listOf(Bench::class.java, Place::class.java, CachedRegion::class.java).forEach { mongo.remove(Query(), it) }
        regions.reset()
        mongo.insert(Place("osm:node:1", "Kirchberg", PlaceKind.TOWN, GeoJsonPoint(7.4078, 49.9439), Instant.now()))
        mongo.insert(Place("osm:node:3", "Simmern", PlaceKind.TOWN, GeoJsonPoint(7.5236, 49.9851), Instant.now()))
        bench("In Kirchberg", 49.944, 7.40)
        bench("In Denzen", 49.951, 7.419) // in the hole of the fake county
        bench("In Simmern", 49.985, 7.523) // ~8 km from Kirchberg
        bench("In Würzburg", 49.79, 9.95)
    }

    private fun bench(name: String, lat: Double, lon: Double) = mongo.insert(Bench(name = name, location = GeoJsonPoint(lon, lat)))

    private fun benchesIn(region: String) = mockMvc.perform(get("/api/v1/benches").param("region", region).param("size", "100"))

    @Test
    fun `countries and their states, alphabetically`() {
        mockMvc.perform(get("/api/v1/regions/countries"))
            .andExpect(jsonPath("$[*].code", contains("DE")))
            .andExpect(jsonPath("$[0].subdivisionType").value("STATE"))
        mockMvc.perform(get("/api/v1/regions/subdivisions?country=de"))
            .andExpect(jsonPath("$.length()").value(16))
            .andExpect(jsonPath("$[1].name").value("Bayern"))
            .andExpect(jsonPath("$[1].id").value("state:DE-BY"))
            .andExpect(jsonPath("$[15].name").value("Thüringen"))
        mockMvc.perform(get("/api/v1/regions/subdivisions?country=CH")).andExpect(status().isNotFound)
    }

    @Test
    fun `search finds circles around places and areas, with or without radius`() {
        mockMvc.perform(get("/api/v1/regions/search").param("q", "Kirchberg, 5 km"))
            .andExpect(jsonPath("$.complete").value(true))
            .andExpect(jsonPath("$.regions[0].name").value("Kirchberg"))
            .andExpect(jsonPath("$.regions[0].kind").value("RADIUS"))
            .andExpect(jsonPath("$.regions[0].radiusMeters").value(5000))
            .andExpect(jsonPath("$.regions[0].id").value("circle:49.94390,7.40780,5000"))
            .andExpect(jsonPath("$.regions[*].kind", everyItem(org.hamcrest.Matchers.`is`("RADIUS"))))

        // Without a radius: the area first, then the circle of the default radius.
        mockMvc.perform(get("/api/v1/regions/search").param("q", "kirchberg"))
            .andExpect(jsonPath("$.regions[0].id").value("osm:relation:100"))
            .andExpect(jsonPath("$.regions[0].kind").value("COUNTY"))
            .andExpect(jsonPath("$.regions[0].context").value("Rheinland-Pfalz"))
            .andExpect(jsonPath("$.regions[*].id", hasItem("circle:49.94390,7.40780,10000")))

        // A postcode: a circle around it.
        mockMvc.perform(get("/api/v1/regions/search").param("q", "55481"))
            .andExpect(jsonPath("$.regions[0].name").value("55481"))
            .andExpect(jsonPath("$.regions[0].kind").value("RADIUS"))
            .andExpect(jsonPath("$.regions[0].radiusMeters").value(10000))

        // Scoped to Bayern (no outline in the fake: its approximate box) — the Hunsrück is outside.
        mockMvc.perform(get("/api/v1/regions/search").param("q", "Kirchberg").param("scope", "state:DE-BY"))
            .andExpect(jsonPath("$.regions.length()").value(0))
    }

    @Test
    fun `results that look alike are told apart by their nearest town`() {
        // Two villages of the same name: one by Kirchberg, one by Simmern.
        mongo.insert(Place("osm:node:91", "Zweiheim", PlaceKind.VILLAGE, GeoJsonPoint(7.39, 49.95), Instant.now()))
        mongo.insert(Place("osm:node:92", "Zweiheim", PlaceKind.VILLAGE, GeoJsonPoint(7.55, 49.99), Instant.now()))
        mockMvc.perform(get("/api/v1/regions/search").param("q", "Zweiheim"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.regions.length()").value(2))
            .andExpect(jsonPath("$.regions[*].near.name", containsInAnyOrder("Kirchberg", "Simmern")))
            .andExpect(jsonPath("$.regions[*].near.distanceKm", everyItem(notNullValue())))
        // Unique results need no hint.
        mockMvc.perform(get("/api/v1/regions/search").param("q", "Simmern"))
            .andExpect(jsonPath("$.regions[0].name").value("Simmern"))
            .andExpect(jsonPath("$.regions[0].near").value(nullValue()))
    }

    @Test
    fun `without Nominatim the search still offers circles around catalogue places`() {
        regions.failing = true
        mockMvc.perform(get("/api/v1/regions/search").param("q", "Simmern 20 km"))
            .andExpect(jsonPath("$.complete").value(false))
            .andExpect(jsonPath("$.regions[0].name").value("Simmern"))
            .andExpect(jsonPath("$.regions[0].radiusMeters").value(20000))
    }

    @Test
    fun `benches are filtered by circle, outline (with holes) and state`() {
        benchesIn("circle:49.94390,7.40780,5000")
            .andExpect(jsonPath("$.content[*].name", contains("In Denzen", "In Kirchberg"))) // sorted by name
            .andExpect(jsonPath("$.totalElements").value(2))
        mockMvc.perform(get("/api/v1/benches").param("region", "circle:49.94390,7.40780,5000").param("size", "1").param("page", "1"))
            .andExpect(jsonPath("$.content[*].name", contains("In Kirchberg")))
            .andExpect(jsonPath("$.totalPages").value(2))

        benchesIn("osm:relation:100").andExpect(jsonPath("$.content[*].name", contains("In Kirchberg")))
        benchesIn("osm:relation:100").andExpect(jsonPath("$.totalElements").value(1))
        assertEquals(1, regions.lookups, "the outline is cached")

        benchesIn("state:DE-RP").andExpect(jsonPath("$.content[*].name", containsInAnyOrder("In Denzen", "In Kirchberg", "In Simmern")))
        mockMvc.perform(get("/api/v1/regions/state:DE-RP"))
            .andExpect(jsonPath("$.name").value("Rheinland-Pfalz"))
            .andExpect(jsonPath("$.approximate").value(false))
            .andExpect(jsonPath("$.outline", notNullValue()))

        // A point without outline: a circle of the default radius (10 km) around it.
        benchesIn("osm:node:300").andExpect(jsonPath("$.content[*].name", containsInAnyOrder("In Denzen", "In Kirchberg", "In Simmern")))
    }

    @Test
    fun `a state without outline falls back to its approximate box`() {
        regions.failing = true
        benchesIn("state:DE-BY").andExpect(jsonPath("$.content[*].name", contains("In Würzburg")))
        mockMvc.perform(get("/api/v1/regions/state:DE-BY"))
            .andExpect(jsonPath("$.approximate").value(true))
            .andExpect(jsonPath("$.outline", nullValue()))
            .andExpect(jsonPath("$.bounds.south").value(47.27))
    }

    @Test
    fun `unknown or invalid regions are rejected, an unavailable outline is reported`() {
        benchesIn("somewhere").andExpect(status().isBadRequest)
        benchesIn("circle:49.9,7.4").andExpect(status().isBadRequest)
        benchesIn("circle:49.9,7.4,500000").andExpect(status().isBadRequest)
        benchesIn("state:DE-XX").andExpect(status().isNotFound)
        benchesIn("osm:relation:999").andExpect(status().isNotFound)
        regions.failing = true
        benchesIn("osm:relation:100").andExpect(status().isServiceUnavailable)
        // Unscoped lists are unaffected.
        mockMvc.perform(get("/api/v1/benches")).andExpect(status().isOk).andExpect(jsonPath("$.totalElements").value(4))
    }
}
