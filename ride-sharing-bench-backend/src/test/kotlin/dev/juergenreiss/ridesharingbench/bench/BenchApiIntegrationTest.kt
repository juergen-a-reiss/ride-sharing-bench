// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import dev.juergenreiss.ridesharingbench.TestcontainersConfiguration
import dev.juergenreiss.ridesharingbench.place.Place
import dev.juergenreiss.ridesharingbench.place.PlaceTile
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSource
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSourceConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_ISSUER
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_MONGODB
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_NO_PRELOAD
import org.springframework.data.mongodb.core.query.Query
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.http.MediaType
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.bson.Document
import org.springframework.boot.DefaultApplicationArguments
import kotlin.test.assertEquals

// Full stack against a real MongoDB (replica set, as in production): mapping, auditing,
// optimistic locking and the startup index creation.
@SpringBootTest(properties = [TEST_PROPERTY_MONGODB, TEST_PROPERTY_ISSUER, TEST_PROPERTY_NO_PRELOAD])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakePlaceSourceConfiguration::class)
class BenchApiIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var mongoTemplate: MongoTemplate
    @Autowired private lateinit var placeSource: FakePlaceSource
    @Autowired private lateinit var indexes: BenchIndexes
    @MockitoBean private lateinit var jwtDecoder: JwtDecoder

    private val admin = jwt().jwt { it.subject("user-42") } // any authenticated user may write

    @BeforeEach
    fun clean() {
        listOf(Bench::class.java, Place::class.java, PlaceTile::class.java).forEach { mongoTemplate.remove(Query(), it) }
        placeSource.reset()
    }

    private fun body(
        name: String,
        version: Long? = null,
        targetIds: List<String> = emptyList(),
        latitude: Double = FakePlaceSource.BENCH_LAT,
        longitude: Double = FakePlaceSource.BENCH_LON,
    ) = """
        {"name":"$name","location":{"latitude":$latitude,"longitude":$longitude},
         "address":{"city":"Kirchberg","postalCode":"55481"},
         "targetIds":[${targetIds.joinToString(",") { "\"$it\"" }}]${version?.let { ""","version":$it""" } ?: ""}}
    """.trimIndent()

    private fun create(name: String, targetIds: List<String> = emptyList()): String {
        val json = mockMvc.perform(post("/api/v1/benches").with(admin).contentType(MediaType.APPLICATION_JSON).content(body(name, targetIds = targetIds)))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.version").value(0))
            .andReturn().response.contentAsString
        return Regex(""""id":"([0-9a-f]{24})"""").find(json)!!.groupValues[1]
    }

    @Test
    fun `full CRUD lifecycle`() {
        val id = create("Bank am Marktplatz")

        mockMvc.perform(get("/api/v1/benches/$id"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.location.latitude").value(49.95))
            .andExpect(jsonPath("$.location.longitude").value(7.43))
            .andExpect(jsonPath("$.address.countryCode").value("DE"))

        val stored = mongoTemplate.findById(id, Bench::class.java)!!
        assertEquals("user-42", stored.createdBy)

        mockMvc.perform(put("/api/v1/benches/$id").with(admin).contentType(MediaType.APPLICATION_JSON).content(body("Neuer Name", version = 0)))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.name").value("Neuer Name"))
            .andExpect(jsonPath("$.version").value(1))

        mockMvc.perform(delete("/api/v1/benches/$id").with(admin)).andExpect(status().isNoContent)
        mockMvc.perform(get("/api/v1/benches/$id")).andExpect(status().isNotFound)
    }

    @Test
    fun `stale version is rejected with 409`() {
        val id = create("Bank")
        mockMvc.perform(put("/api/v1/benches/$id").with(admin).contentType(MediaType.APPLICATION_JSON).content(body("A", version = 0)))
            .andExpect(status().isOk)
        mockMvc.perform(put("/api/v1/benches/$id").with(admin).contentType(MediaType.APPLICATION_JSON).content(body("B", version = 0)))
            .andExpect(status().isConflict)
    }

    @Test
    fun `list is paged, sorted by name and filterable by status`() {
        listOf("Cbank", "Abank", "Bbank").forEach { create(it) }

        mockMvc.perform(get("/api/v1/benches?size=2"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.content[0].name").value("Abank"))
            .andExpect(jsonPath("$.content[1].name").value("Bbank"))
            .andExpect(jsonPath("$.totalElements").value(3))
            .andExpect(jsonPath("$.totalPages").value(2))

        mockMvc.perform(get("/api/v1/benches?status=RETIRED")).andExpect(jsonPath("$.totalElements").value(0))
        // Name search: contains, case-insensitive, no regex injection, paged like the rest.
        mockMvc.perform(get("/api/v1/benches?q=BBAN&size=1"))
            .andExpect(jsonPath("$.content[0].name").value("Bbank"))
            .andExpect(jsonPath("$.totalElements").value(1))
        mockMvc.perform(get("/api/v1/benches?q=bank&size=2"))
            .andExpect(jsonPath("$.content[*].name", org.hamcrest.Matchers.contains("Abank", "Bbank")))
            .andExpect(jsonPath("$.totalElements").value(3))
        mockMvc.perform(get("/api/v1/benches?q=.*")).andExpect(jsonPath("$.totalElements").value(0))
        mockMvc.perform(get("/api/v1/benches?q=bank&status=RETIRED")).andExpect(jsonPath("$.totalElements").value(0))
        mockMvc.perform(get("/api/v1/benches?sort=description")).andExpect(status().isBadRequest)
    }

    @Test
    fun `benches have a type, default BENCH, and the list filters by type`() {
        create("Echte Bank")
        mockMvc.perform(
            post("/api/v1/benches").with(admin).contentType(MediaType.APPLICATION_JSON)
                .content(body("Pendlerparkplatz").replace("\"targetIds\"", "\"type\":\"CARPOOL_PARKING\",\"targetIds\"")),
        ).andExpect(status().isCreated).andExpect(jsonPath("$.type").value("CARPOOL_PARKING"))

        mockMvc.perform(get("/api/v1/benches?q=Echte")).andExpect(jsonPath("$.content[0].type").value("BENCH"))
        mockMvc.perform(get("/api/v1/benches?type=CARPOOL_PARKING"))
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].name").value("Pendlerparkplatz"))
        mockMvc.perform(get("/api/v1/benches?type=BENCH,BUS_STOP")).andExpect(jsonPath("$.totalElements").value(1))
        mockMvc.perform(get("/api/v1/benches?type=SOFA")).andExpect(status().isBadRequest)
    }

    @Test
    fun `benches stored without a type become BENCH at startup`() {
        val id = create("Alte Bank")
        mongoTemplate.getCollection(BENCH_COLLECTION).updateOne(Document("name", "Alte Bank"), Document("\$unset", Document("type", "")))
        indexes.run(DefaultApplicationArguments())
        assertEquals(BenchType.BENCH, mongoTemplate.findById(id, Bench::class.java)!!.type)
        mockMvc.perform(get("/api/v1/benches?type=BENCH")).andExpect(jsonPath("$.totalElements").value(1))
    }

    @Test
    fun `OpenAPI marks all response fields as required for generated clients`() {
        mockMvc.perform(get("/v3/api-docs"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.components.schemas.BenchResponse.required", org.hamcrest.Matchers.hasItems("id", "name", "version", "description")))
            .andExpect(jsonPath("$.components.schemas.PageResponseBenchResponse.required", org.hamcrest.Matchers.hasItems("content", "totalElements")))
    }

    // --- targets -----------------------------------------------------------------------

    @Test
    fun `nearby places are within 20 km, nearest first, districts with their town`() {
        mockMvc.perform(get("/api/v1/places/nearby?latitude=${FakePlaceSource.BENCH_LAT}&longitude=${FakePlaceSource.BENCH_LON}"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.radiusMeters").value(20000))
            .andExpect(jsonPath("$.places[*].name", org.hamcrest.Matchers.contains("Denzen", "Kirchberg", "Simmern", "Sohren")))
            .andExpect(jsonPath("$.places[0].kind").value("SUBURB"))
            .andExpect(jsonPath("$.places[0].parentName").value("Kirchberg"))
            .andExpect(jsonPath("$.places[1].parentName").doesNotExist())
        assertEquals(1, placeSource.calls)

        // The region is in our catalogue now — no second trip to OpenStreetMap.
        mockMvc.perform(get("/api/v1/places/nearby?latitude=49.96&longitude=7.44")).andExpect(status().isOk)
        assertEquals(1, placeSource.calls)
    }

    @Test
    fun `an unavailable place source is reported as 503 problem`() {
        placeSource.failing = true
        mockMvc.perform(get("/api/v1/places/nearby?latitude=49.95&longitude=7.43"))
            .andExpect(status().isServiceUnavailable)
            .andExpect(jsonPath("$.status").value(503))
    }

    @Test
    fun `targets are stored as snapshots and returned nearest first with distances`() {
        val id = create("Bank", targetIds = listOf("osm:node:3", "osm:node:2"))

        mockMvc.perform(get("/api/v1/benches/$id"))
            .andExpect(jsonPath("$.targets[*].name", org.hamcrest.Matchers.contains("Denzen", "Simmern")))
            .andExpect(jsonPath("$.targets[0].parentName").value("Kirchberg"))
            .andExpect(jsonPath("$.targets[1].kind").value("TOWN"))
            .andExpect(jsonPath("$.targets[1].distanceMeters", org.hamcrest.Matchers.both(org.hamcrest.Matchers.greaterThan(6000)).and(org.hamcrest.Matchers.lessThan(9000))))

        val stored = mongoTemplate.findById(id, Bench::class.java)!!
        assertEquals(listOf("Simmern", "Denzen"), stored.targets.map { it.name })
    }

    @Test
    fun `places outside 20 km, unknown ids and hamlets are rejected`() {
        for (targetId in listOf("osm:node:5", "osm:node:999")) {
            mockMvc.perform(post("/api/v1/benches").with(admin).contentType(MediaType.APPLICATION_JSON).content(body("Bank", targetIds = listOf(targetId))))
                .andExpect(status().isBadRequest)
                .andExpect(jsonPath("$.detail", org.hamcrest.Matchers.containsString("within 20 km")))
        }
    }

    @Test
    fun `moving a bench too far from a kept target is rejected`() {
        val id = create("Bank", targetIds = listOf("osm:node:4")) // Sohren, west of the bench
        mockMvc.perform(
            put("/api/v1/benches/$id").with(admin).contentType(MediaType.APPLICATION_JSON)
                .content(body("Bank", version = 0, targetIds = listOf("osm:node:4"), longitude = 7.65))
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail", org.hamcrest.Matchers.containsString("'Sohren' is")))
    }

    @Test
    fun `keeping and removing targets needs no place lookup`() {
        val id = create("Bank", targetIds = listOf("osm:node:2", "osm:node:3"))
        placeSource.failing = true // OpenStreetMap down: editing must still work
        mongoTemplate.remove(Query(), Place::class.java)
        mongoTemplate.remove(Query(), PlaceTile::class.java)

        mockMvc.perform(
            put("/api/v1/benches/$id").with(admin).contentType(MediaType.APPLICATION_JSON)
                .content(body("Bank", version = 0, targetIds = listOf("osm:node:3")))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.targets[*].name", org.hamcrest.Matchers.contains("Simmern")))
    }

    // --- direction ---------------------------------------------------------------------

    private fun withDirection(name: String, direction: String?, targetIds: List<String>) = """
        {"name":"$name","location":{"latitude":${FakePlaceSource.BENCH_LAT},"longitude":${FakePlaceSource.BENCH_LON}},
         ${direction?.let { """"directionId":"$it",""" } ?: ""}
         "targetIds":[${targetIds.joinToString(",") { "\"$it\"" }}]}
    """.trimIndent()

    @Test
    fun `a bench with a direction offers only targets that lie that way`() {
        val simmern = FakePlaceSource.SIMMERN.id // north-east of the bench
        val sohren = FakePlaceSource.SOHREN.id // west-south-west
        val kirchberg = FakePlaceSource.KIRCHBERG.id // west-south-west, 1.7 km

        // Richtung Sohren: Kirchberg lies that way, Simmern the other way.
        mockMvc.perform(post("/api/v1/benches").with(admin).contentType(MediaType.APPLICATION_JSON)
            .content(withDirection("Bank Richtung Sohren", sohren, listOf(kirchberg, sohren))))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.direction.name").value("Sohren"))
            .andExpect(jsonPath("$.direction.distanceMeters").value(org.hamcrest.Matchers.greaterThan(7000)))
        mockMvc.perform(post("/api/v1/benches").with(admin).contentType(MediaType.APPLICATION_JSON)
            .content(withDirection("Bank Richtung Sohren 2", sohren, listOf(simmern))))
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("direction")))

        // Without a direction, both are fine.
        mockMvc.perform(post("/api/v1/benches").with(admin).contentType(MediaType.APPLICATION_JSON)
            .content(withDirection("Bank beide Seiten", null, listOf(kirchberg, simmern))))
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.direction").doesNotExist())

        // Unknown direction
        mockMvc.perform(post("/api/v1/benches").with(admin).contentType(MediaType.APPLICATION_JSON)
            .content(withDirection("Bank", "osm:node:999", emptyList())))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `directions can lie up to 50 km away, filtered by kind`() {
        mockMvc.perform(get("/api/v1/places/nearby?latitude=${FakePlaceSource.BENCH_LAT}&longitude=${FakePlaceSource.BENCH_LON}&radiusMeters=50000&kinds=TOWN,VILLAGE"))
            .andExpect(status().isOk)
            // Weitweg (~22 km) is within 50 km; the district Denzen is filtered out.
            .andExpect(jsonPath("$.places[*].name", org.hamcrest.Matchers.contains("Kirchberg", "Simmern", "Sohren", "Weitweg")))
    }
}
