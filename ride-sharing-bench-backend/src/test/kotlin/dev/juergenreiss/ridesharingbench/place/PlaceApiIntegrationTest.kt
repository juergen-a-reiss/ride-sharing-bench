// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_ISSUER
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_MONGODB
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_NO_PRELOAD
import dev.juergenreiss.ridesharingbench.TestcontainersConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSourceConfiguration
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.hamcrest.Matchers.nullValue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

// Same context as the other @SpringBootTest classes (shared, cached).
@SpringBootTest(properties = [TEST_PROPERTY_MONGODB, TEST_PROPERTY_ISSUER, TEST_PROPERTY_NO_PRELOAD])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakePlaceSourceConfiguration::class)
class PlaceApiIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var mongo: MongoTemplate
    @MockitoBean private lateinit var jwtDecoder: JwtDecoder

    private fun nearby() = mockMvc.perform(get("/api/v1/places/nearby").param("latitude", "49.96").param("longitude", "7.47"))

    @Test
    fun `places with the same name are told apart by their nearest town`() {
        nearby().andExpect(status().isOk) // imports the fake region first
        mongo.remove(Query(Criteria.where("name").`in`("Zweiheim", "Doppelheim", "Kirchberg", "Simmern")), Place::class.java)
        mongo.insert(Place("osm:node:1", "Kirchberg", PlaceKind.TOWN, GeoJsonPoint(7.4078, 49.9439), Instant.now()))
        mongo.insert(Place("osm:node:3", "Simmern", PlaceKind.TOWN, GeoJsonPoint(7.5236, 49.9851), Instant.now()))
        // Two villages "Zweiheim": one by Kirchberg, one by Simmern.
        mongo.insert(Place("osm:node:91", "Zweiheim", PlaceKind.VILLAGE, GeoJsonPoint(7.39, 49.95), Instant.now()))
        mongo.insert(Place("osm:node:92", "Zweiheim", PlaceKind.VILLAGE, GeoJsonPoint(7.55, 49.99), Instant.now()))

        // ... and one village mapped twice, 130 m apart: listed once (the nearer entry).
        mongo.insert(Place("osm:node:93", "Doppelheim", PlaceKind.VILLAGE, GeoJsonPoint(7.4518, 49.9601), Instant.now()))
        mongo.insert(Place("osm:node:94", "Doppelheim", PlaceKind.VILLAGE, GeoJsonPoint(7.45, 49.96), Instant.now()))

        nearby()
            .andExpect(jsonPath("$.places[?(@.name == 'Zweiheim')].near.name", containsInAnyOrder("Kirchberg", "Simmern")))
            .andExpect(jsonPath("$.places[?(@.name == 'Doppelheim')].id", contains("osm:node:93")))
            .andExpect(jsonPath("$.places[?(@.name == 'Simmern')].near", contains(nullValue()))) // unique: no hint
    }
}
