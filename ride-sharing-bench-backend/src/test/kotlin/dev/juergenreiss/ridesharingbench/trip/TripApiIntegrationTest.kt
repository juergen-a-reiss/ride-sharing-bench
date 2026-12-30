// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.trip

import dev.juergenreiss.ridesharingbench.TestcontainersConfiguration
import dev.juergenreiss.ridesharingbench.bench.Bench
import dev.juergenreiss.ridesharingbench.bench.BenchStatus
import dev.juergenreiss.ridesharingbench.place.Place
import dev.juergenreiss.ridesharingbench.place.PlaceTile
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSource
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSourceConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_ISSUER
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_MONGODB
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_NO_PRELOAD
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.empty
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.query.Query
import org.springframework.http.MediaType
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@SpringBootTest(properties = [TEST_PROPERTY_MONGODB, TEST_PROPERTY_ISSUER, TEST_PROPERTY_NO_PRELOAD])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakePlaceSourceConfiguration::class)
class TripApiIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var mongo: MongoTemplate
    @Autowired private lateinit var placeSource: FakePlaceSource
    @MockitoBean private lateinit var jwtDecoder: JwtDecoder

    private val driver = jwt().jwt { it.subject("driver-1") }
    private val passenger = jwt().jwt { it.subject("passenger-1") }

    // From Sohren to Simmern (~16 km); the benches lie along that line.
    private val startLat = FakePlaceSource.SOHREN.latitude
    private val startLon = FakePlaceSource.SOHREN.longitude
    private val simmern = FakePlaceSource.SIMMERN.id

    @BeforeEach
    fun clean() {
        listOf(Trip::class.java, Bench::class.java, Place::class.java, PlaceTile::class.java).forEach { mongo.remove(Query(), it) }
        placeSource.reset()
        bench("middle", 49.9598, 7.4211) // on the line
        bench("near-start", 49.9425, 7.3510, type = dev.juergenreiss.ridesharingbench.bench.BenchType.BUS_STOP) // ~1.6 km after the start, close to the line
        bench("off", 49.9300, 7.4500) // ~3 km south of the line
        bench("closed", 49.9600, 7.4300, BenchStatus.INACTIVE)
        bench("ignored", 49.9700, 7.4600)
        // Same spot as "middle", both sides of the road.
        bench("towards-simmern", 49.9598, 7.4212, direction = FakePlaceSource.SIMMERN)
        bench("towards-sohren", 49.9598, 7.4213, direction = FakePlaceSource.SOHREN)
    }

    private fun bench(
        id: String,
        lat: Double,
        lon: Double,
        status: BenchStatus = BenchStatus.ACTIVE,
        direction: dev.juergenreiss.ridesharingbench.place.OsmPlace? = null,
        type: dev.juergenreiss.ridesharingbench.bench.BenchType = dev.juergenreiss.ridesharingbench.bench.BenchType.BENCH,
    ) = mongo.insert(
        Bench(
            id = id, name = "Bank $id", location = GeoJsonPoint(lon, lat), status = status, type = type,
            direction = direction?.let {
                dev.juergenreiss.ridesharingbench.bench.Target(it.id, it.name, it.kind, null, GeoJsonPoint(it.longitude, it.latitude))
            },
        )
    )

    private fun body(
        targetId: String = simmern,
        departureAt: Instant = Instant.now().plus(15, ChronoUnit.MINUTES),
        ignored: List<String> = listOf("ignored"),
        latitude: Double = startLat,
        longitude: Double = startLon,
    ) = """
        {"start":{"latitude":$latitude,"longitude":$longitude},"targetId":"$targetId","departureAt":"$departureAt",
         "ignoredBenchIds":[${ignored.joinToString(",") { "\"$it\"" }}]}
    """.trimIndent()

    private fun offer(): String {
        val json = mockMvc.perform(post("/api/v1/trips").with(driver).contentType(MediaType.APPLICATION_JSON).content(body()))
            .andExpect(status().isCreated)
            .andReturn().response.contentAsString
        return Regex(""""id":"([0-9a-f]{24})"""").find(json)!!.groupValues[1]
    }

    @Test
    fun `preview lists the active benches on the way in driving order, ignored ones separately`() {
        mockMvc.perform(post("/api/v1/trips/preview").with(driver).contentType(MediaType.APPLICATION_JSON).content(body()))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.target.name").value("Simmern"))
            .andExpect(jsonPath("$.routing").value("corridor"))
            .andExpect(jsonPath("$.stops[*].benchId", contains("near-start", "middle", "towards-simmern")))
            .andExpect(jsonPath("$.stops[*].benchType", contains("BUS_STOP", "BENCH", "BENCH")))
            .andExpect(jsonPath("$.ignoredStops[*].benchId", contains("ignored")))
            .andExpect(jsonPath("$.expectedDurationSeconds").value(org.hamcrest.Matchers.greaterThan(600)))
        assertEquals(0, mongo.count(Query(), Trip::class.java), "a preview stores nothing")
    }

    @Test
    fun `offering stores the trip without the start point`() {
        val id = offer()

        mockMvc.perform(get("/api/v1/trips/$id").with(driver))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.target.id").value(simmern))
            .andExpect(jsonPath("$.stops[*].benchId", contains("near-start", "middle", "towards-simmern")))
            .andExpect(jsonPath("$.views").value(0))
            .andExpect(jsonPath("$.passengerCount").value(0))
            .andExpect(jsonPath("$.mine").value(true))
            .andExpect(jsonPath("$.status").value("OFFERED"))

        val raw = mongo.getCollection(TRIP_COLLECTION).find().first()!!
        assertFalse(raw.toJson().contains(startLon.toString()), "the start must not be stored: $raw")
        assertEquals("driver-1", raw.getString("createdBy"))

        mockMvc.perform(get("/api/v1/trips/mine").with(driver)).andExpect(jsonPath("$[0].id").value(id))
        mockMvc.perform(get("/api/v1/trips/mine").with(passenger)).andExpect(jsonPath("$", empty<Any>()))
        mockMvc.perform(get("/api/v1/trips/mine")).andExpect(status().isUnauthorized)
    }

    @Test
    fun `targets must be catalogue places within 30 km, departures not in the past`() {
        mockMvc.perform(post("/api/v1/trips").with(driver).contentType(MediaType.APPLICATION_JSON).content(body(targetId = "osm:node:999")))
            .andExpect(status().isBadRequest)
        // ~55 km from Simmern
        mockMvc.perform(post("/api/v1/trips").with(driver).contentType(MediaType.APPLICATION_JSON).content(body(latitude = 49.6, longitude = 7.0)))
            .andExpect(status().isBadRequest)
        mockMvc.perform(post("/api/v1/trips").with(driver).contentType(MediaType.APPLICATION_JSON).content(body(departureAt = Instant.now().minus(1, ChronoUnit.HOURS))))
            .andExpect(status().isBadRequest)
        mockMvc.perform(post("/api/v1/trips").contentType(MediaType.APPLICATION_JSON).content(body()))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `only the driver cancels, cancelled offers disappear from the benches`() {
        val id = offer()

        mockMvc.perform(delete("/api/v1/trips/$id").with(passenger)).andExpect(status().isForbidden)
        mockMvc.perform(delete("/api/v1/trips/$id").with(driver)).andExpect(status().isNoContent)

        mockMvc.perform(get("/api/v1/trips/$id")).andExpect(jsonPath("$.status").value("CANCELLED"))
        mockMvc.perform(get("/api/v1/trips?benchId=middle")).andExpect(jsonPath("$", empty<Any>()))
        mockMvc.perform(get("/api/v1/trips/mine").with(driver)).andExpect(jsonPath("$", empty<Any>()))
    }

    @Test
    fun `trip targets can be searched within 30 km`() {
        mockMvc.perform(get("/api/v1/places/nearby?latitude=$startLat&longitude=$startLon&radiusMeters=30000"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.radiusMeters").value(30000))
        mockMvc.perform(get("/api/v1/places/nearby?latitude=$startLat&longitude=$startLon&radiusMeters=50001"))
            .andExpect(status().isBadRequest)
    }
}
