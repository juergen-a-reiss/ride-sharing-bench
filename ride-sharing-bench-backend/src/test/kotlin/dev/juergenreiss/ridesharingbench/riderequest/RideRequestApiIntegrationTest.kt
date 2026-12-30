// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.riderequest

import dev.juergenreiss.ridesharingbench.TestcontainersConfiguration
import dev.juergenreiss.ridesharingbench.bench.Bench
import dev.juergenreiss.ridesharingbench.bench.Target
import dev.juergenreiss.ridesharingbench.notification.Notification
import dev.juergenreiss.ridesharingbench.place.Place
import dev.juergenreiss.ridesharingbench.place.PlaceKind
import dev.juergenreiss.ridesharingbench.place.PlaceTile
import dev.juergenreiss.ridesharingbench.trip.Trip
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
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.RequestPostProcessor
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Saved ride requests: create, list with matching offers, notification on a new offer, delete. */
@SpringBootTest(properties = [TEST_PROPERTY_MONGODB, TEST_PROPERTY_ISSUER, TEST_PROPERTY_NO_PRELOAD])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakePlaceSourceConfiguration::class)
class RideRequestApiIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var mongo: MongoTemplate
    @Autowired private lateinit var placeSource: FakePlaceSource
    @MockitoBean private lateinit var jwtDecoder: JwtDecoder

    private fun user(id: String, firstName: String) = jwt().jwt { it.subject(id).claim("given_name", firstName) }
    private val driver = user("driver-1", "Dora")
    private val anna = user("passenger-1", "Anna")
    private val ben = user("passenger-2", "Ben")
    private val middle = "middle"
    private val kirchberg = FakePlaceSource.KIRCHBERG.id

    @BeforeEach
    fun clean() {
        listOf(Trip::class.java, Bench::class.java, Notification::class.java, Place::class.java, PlaceTile::class.java, RideRequest::class.java)
            .forEach { mongo.remove(Query(), it) }
        placeSource.reset()
        val targets = listOf(FakePlaceSource.KIRCHBERG, FakePlaceSource.DENZEN).map {
            Target(it.id, it.name, it.kind, if (it.kind == PlaceKind.SUBURB) "Kirchberg" else null, GeoJsonPoint(it.longitude, it.latitude))
        }
        mongo.insert(Bench(id = middle, name = "Bank Mitte", location = GeoJsonPoint(7.4211, 49.9598), targets = targets))
    }

    private fun offer(inMinutes: Long) {
        val departure = Instant.now().plus(inMinutes, ChronoUnit.MINUTES)
        val body = """{"start":{"latitude":${FakePlaceSource.SOHREN.latitude},"longitude":${FakePlaceSource.SOHREN.longitude}},
            "targetId":"${FakePlaceSource.SIMMERN.id}","departureAt":"$departure"}"""
        mockMvc.perform(post("/api/v1/trips").with(driver).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated)
    }

    private fun request(who: RequestPostProcessor, inMinutes: Long, windowMinutes: Int = 60, target: String = kirchberg): ResultActions =
        mockMvc.perform(
            post("/api/v1/ride-requests").with(who).contentType(MediaType.APPLICATION_JSON).content(
                """{"benchId":"$middle","targetId":"$target","time":"${Instant.now().plus(inMinutes, ChronoUnit.MINUTES)}","windowMinutes":$windowMinutes}""",
            ),
        )

    private fun id(result: ResultActions) = Regex(""""id":"([0-9a-f]{24})"""").find(result.andReturn().response.contentAsString)!!.groupValues[1]

    @Test
    fun `a passenger saves requests for today and tomorrow and sees the matching offers`() {
        offer(inMinutes = 15) // already there when the request is saved
        val tomorrow = id(request(anna, inMinutes = 24 * 60).andExpect(status().isCreated).andExpect(jsonPath("$.matchingOffers").value(0)))
        val today = id(
            request(anna, inMinutes = 20).andExpect(status().isCreated)
                .andExpect(jsonPath("$.benchName").value("Bank Mitte"))
                .andExpect(jsonPath("$.targetName").value("Kirchberg"))
                .andExpect(jsonPath("$.matchingOffers").value(1)),
        )

        mockMvc.perform(get("/api/v1/ride-requests/mine").with(anna))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[*].id", contains(today, tomorrow))) // soonest first
        mockMvc.perform(get("/api/v1/ride-requests/mine").with(ben)).andExpect(jsonPath("$", empty<Any>()))
    }

    @Test
    fun `an offer whose driver rejected the passenger doesn't count for them`() {
        offer(inMinutes = 15)
        val trip = Regex(""""id":"([0-9a-f]{24})"""")
            .find(mockMvc.perform(get("/api/v1/trips?benchId=$middle")).andReturn().response.contentAsString)!!.groupValues[1]
        mockMvc.perform(
            post("/api/v1/trips/$trip/passengers").with(anna).contentType(MediaType.APPLICATION_JSON)
                .content("""{"benchId":"$middle","targetId":"$kirchberg"}"""),
        ).andExpect(status().isOk)
        val acceptance = Regex(""""myAcceptance":\{"id":"([^"]+)"""")
            .find(mockMvc.perform(get("/api/v1/trips/$trip").with(anna)).andReturn().response.contentAsString)!!.groupValues[1]
        mockMvc.perform(post("/api/v1/trips/$trip/passengers/$acceptance/reject").with(driver)).andExpect(status().isOk)

        request(anna, inMinutes = 20).andExpect(status().isCreated).andExpect(jsonPath("$.matchingOffers").value(0))
        request(ben, inMinutes = 20).andExpect(status().isCreated).andExpect(jsonPath("$.matchingOffers").value(1))
    }

    @Test
    fun `a new offer at the bench within the window notifies the passenger`() {
        val tomorrow = id(request(anna, inMinutes = 24 * 60, windowMinutes = 60))
        request(ben, inMinutes = 10, windowMinutes = 30)

        offer(inMinutes = 24 * 60 - 20) // tomorrow: fits Anna's, not Ben's

        mockMvc.perform(get("/api/v1/notifications").with(anna))
            .andExpect(jsonPath("$[*].type", contains("RIDE_REQUEST_MATCHED")))
            .andExpect(jsonPath("$[0].params.requestId").value(tomorrow))
            .andExpect(jsonPath("$[0].params.driverName").value("Dora"))
            .andExpect(jsonPath("$[0].params.benchName").value("Bank Mitte"))
        mockMvc.perform(get("/api/v1/notifications").with(ben)).andExpect(jsonPath("$", empty<Any>()))
    }

    @Test
    fun `only the owner deletes a request`() {
        val mine = id(request(anna, inMinutes = 60))
        mockMvc.perform(delete("/api/v1/ride-requests/$mine").with(ben)).andExpect(status().isNotFound)
        mockMvc.perform(delete("/api/v1/ride-requests/$mine").with(anna)).andExpect(status().isNoContent)
        mockMvc.perform(get("/api/v1/ride-requests/mine").with(anna)).andExpect(jsonPath("$", empty<Any>()))
    }

    @Test
    fun `requests need a login, a target of the bench and a time not over`() {
        mockMvc.perform(post("/api/v1/ride-requests").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized)
        request(anna, inMinutes = 60, target = FakePlaceSource.SIMMERN.id).andExpect(status().isBadRequest)
        request(anna, inMinutes = -120, windowMinutes = 30).andExpect(status().isBadRequest)
        request(anna, inMinutes = 60, windowMinutes = 5).andExpect(status().isBadRequest)
        request(anna, inMinutes = 60 * 24 * 40).andExpect(status().isBadRequest)
    }
}
