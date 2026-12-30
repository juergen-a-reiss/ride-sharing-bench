// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.trip

import dev.juergenreiss.ridesharingbench.TestcontainersConfiguration
import dev.juergenreiss.ridesharingbench.bench.Bench
import dev.juergenreiss.ridesharingbench.bench.Target
import dev.juergenreiss.ridesharingbench.notification.Notification
import dev.juergenreiss.ridesharingbench.place.Place
import dev.juergenreiss.ridesharingbench.place.PlaceKind
import dev.juergenreiss.ridesharingbench.place.PlaceTile
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSource
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSourceConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_ISSUER
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_MONGODB
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_NO_PRELOAD
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.empty
import org.hamcrest.Matchers.everyItem
import org.hamcrest.Matchers.not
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
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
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
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** The passenger side: finding offers, accepting, the driver's decision, withdrawing, notifications. */
@SpringBootTest(properties = [TEST_PROPERTY_MONGODB, TEST_PROPERTY_ISSUER, TEST_PROPERTY_NO_PRELOAD])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakePlaceSourceConfiguration::class)
class PassengerApiIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var mongo: MongoTemplate
    @Autowired private lateinit var placeSource: FakePlaceSource
    @MockitoBean private lateinit var jwtDecoder: JwtDecoder

    private fun user(id: String, firstName: String) = jwt().jwt { it.subject(id).claim("given_name", firstName) }
    private val driver = user("driver-1", "Dora")
    private val otherDriver = user("driver-2", "Dieter")
    private val anna = user("passenger-1", "Anna")
    private val ben = user("passenger-2", "Ben")

    /** Bench on the way Sohren -> Simmern; passengers there want to go to Kirchberg or Denzen. */
    private val middle = "middle"
    private val kirchberg = FakePlaceSource.KIRCHBERG.id

    @BeforeEach
    fun clean() {
        listOf(Trip::class.java, Bench::class.java, Notification::class.java, Place::class.java, PlaceTile::class.java)
            .forEach { mongo.remove(Query(), it) }
        placeSource.reset()
        val targets = listOf(FakePlaceSource.KIRCHBERG, FakePlaceSource.DENZEN).map {
            Target(it.id, it.name, it.kind, if (it.kind == PlaceKind.SUBURB) "Kirchberg" else null, GeoJsonPoint(it.longitude, it.latitude))
        }
        mongo.insert(Bench(id = middle, name = "Bank Mitte", location = GeoJsonPoint(7.4211, 49.9598), targets = targets))
        mongo.insert(Bench(id = "elsewhere", name = "Bank am See", location = GeoJsonPoint(7.0, 49.6)))
    }

    private fun offer(who: RequestPostProcessor = driver, inMinutes: Long = 15): String {
        val departure = Instant.now().plus(inMinutes, ChronoUnit.MINUTES)
        val body = """{"start":{"latitude":${FakePlaceSource.SOHREN.latitude},"longitude":${FakePlaceSource.SOHREN.longitude}},
            "targetId":"${FakePlaceSource.SIMMERN.id}","departureAt":"$departure"}"""
        val json = mockMvc.perform(post("/api/v1/trips").with(who).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated).andReturn().response.contentAsString
        return Regex(""""id":"([0-9a-f]{24})"""").find(json)!!.groupValues[1]
    }

    private fun accept(trip: String, who: RequestPostProcessor, target: String = kirchberg, bench: String = middle): ResultActions =
        mockMvc.perform(
            post("/api/v1/trips/$trip/passengers").with(who).contentType(MediaType.APPLICATION_JSON)
                .content("""{"benchId":"$bench","targetId":"$target"}"""),
        )

    private fun acceptanceId(trip: String, who: RequestPostProcessor): String {
        val json = mockMvc.perform(get("/api/v1/trips/$trip").with(who)).andReturn().response.contentAsString
        return Regex(""""myAcceptance":\{"id":"([^"]+)"""").find(json)!!.groupValues[1]
    }

    private fun inbox(who: RequestPostProcessor) = mockMvc.perform(get("/api/v1/notifications").with(who)).andExpect(status().isOk)

    @Test
    fun `passengers find benches nearby and by name`() {
        mockMvc.perform(get("/api/v1/benches/nearby?latitude=49.96&longitude=7.42"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[*].bench.id", contains(middle)))
            .andExpect(jsonPath("$[0].distanceMeters").value(org.hamcrest.Matchers.lessThan(200)))
        mockMvc.perform(get("/api/v1/benches/search?q=mITT")).andExpect(jsonPath("$[*].id", contains(middle)))
        mockMvc.perform(get("/api/v1/benches/search?q=.*")).andExpect(jsonPath("$", empty<Any>())) // no regex injection
        mockMvc.perform(get("/api/v1/benches/nearby?latitude=49.96&longitude=7.42&radiusMeters=99999")).andExpect(status().isBadRequest)
    }

    @Test
    fun `offers are found by bench and time window`() {
        val soon = offer(inMinutes = 15)
        val later = offer(otherDriver, inMinutes = 180)
        val now = Instant.now()

        mockMvc.perform(get("/api/v1/trips?benchId=$middle")).andExpect(jsonPath("$[*].id", contains(soon, later)))
        mockMvc.perform(get("/api/v1/trips?benchId=$middle&from=${now}&to=${now.plus(1, ChronoUnit.HOURS)}"))
            .andExpect(jsonPath("$[*].id", contains(soon)))
            .andExpect(jsonPath("$[0].driverName").value("Dora"))
        mockMvc.perform(get("/api/v1/trips?benchId=$middle&from=${now.plus(2, ChronoUnit.HOURS)}&to=${now.plus(4, ChronoUnit.HOURS)}"))
            .andExpect(jsonPath("$[*].id", contains(later)))
        mockMvc.perform(get("/api/v1/trips?benchId=$middle&from=${now}&to=${now.plus(24, ChronoUnit.HOURS)}"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `drivers are identified by a stable pseudonym, not their account id`() {
        val first = offer()
        val second = offer()
        val other = offer(otherDriver)
        fun ref(trip: String) = Regex(""""driverRef":"([^"]+)"""")
            .find(mockMvc.perform(get("/api/v1/trips/$trip")).andReturn().response.contentAsString)!!.groupValues[1]

        assertEquals(ref(first), ref(second))
        assertNotEquals(ref(first), ref(other))
        assertNotEquals("driver-1", ref(first))
    }

    @Test
    fun `accept, the driver is notified and confirms, the passenger learns ETA and fellow passengers`() {
        val trip = offer()

        accept(trip, anna, target = "osm:node:999").andExpect(status().isBadRequest) // not a target of the bench
        accept(trip, driver).andExpect(status().isBadRequest) // own trip
        accept(trip, anna).andExpect(status().isOk)
            .andExpect(jsonPath("$.myAcceptance.status").value("PENDING"))
            .andExpect(jsonPath("$.myAcceptance.targetName").value("Kirchberg"))
            .andExpect(jsonPath("$.passengers", empty<Any>())) // only the driver sees who
        accept(trip, anna).andExpect(status().isOk) // idempotent
        accept(trip, ben, target = FakePlaceSource.DENZEN.id).andExpect(status().isOk)
            .andExpect(jsonPath("$.myAcceptance.targetName").value("Denzen (Kirchberg)"))

        inbox(driver)
            .andExpect(jsonPath("$[*].type", contains("PASSENGER_ACCEPTED", "PASSENGER_ACCEPTED")))
            .andExpect(jsonPath("$[1].params.passengerName").value("Anna"))
            .andExpect(jsonPath("$[1].params.benchName").value("Bank Mitte"))
            .andExpect(jsonPath("$[1].params.targetName").value("Kirchberg"))
            .andExpect(jsonPath("$[1].read").value(false))
        mockMvc.perform(get("/api/v1/trips/$trip").with(driver))
            .andExpect(jsonPath("$.passengers[*].name", contains("Anna", "Ben")))
            .andExpect(jsonPath("$.stops[?(@.benchId == 'middle')].waitingPassengers").value(contains(2)))

        val annas = acceptanceId(trip, anna)
        mockMvc.perform(post("/api/v1/trips/$trip/passengers/$annas/confirm").with(otherDriver)).andExpect(status().isForbidden)
        mockMvc.perform(post("/api/v1/trips/$trip/passengers/$annas/confirm").with(driver)).andExpect(status().isOk)

        inbox(anna)
            .andExpect(jsonPath("$[0].type").value("ACCEPTANCE_CONFIRMED"))
            .andExpect(jsonPath("$[0].params.driverName").value("Dora"))
            .andExpect(jsonPath("$[0].params.passengersAtBench").value("2"))
            .andExpect(jsonPath("$[0].params.eta").exists())
        mockMvc.perform(get("/api/v1/trips/accepted").with(anna))
            .andExpect(jsonPath("$[0].id").value(trip))
            .andExpect(jsonPath("$[0].myAcceptance.status").value("CONFIRMED"))
            .andExpect(jsonPath("$[0].myAcceptance.passengersAtBench").value(2))

        mockMvc.perform(post("/api/v1/notifications/read").with(anna)).andExpect(status().isNoContent)
        inbox(anna).andExpect(jsonPath("$[0].read").value(true))
    }

    @Test
    fun `a rejected passenger is told, doesn't see the trip any more and can't ask again`() {
        val trip = offer()
        accept(trip, anna).andExpect(status().isOk)

        mockMvc.perform(post("/api/v1/trips/$trip/passengers/${acceptanceId(trip, anna)}/reject").with(driver)).andExpect(status().isOk)

        inbox(anna).andExpect(jsonPath("$[0].type").value("ACCEPTANCE_REJECTED"))
        mockMvc.perform(get("/api/v1/trips/$trip").with(anna)).andExpect(status().isNotFound)
        mockMvc.perform(get("/api/v1/trips?benchId=$middle").with(anna)).andExpect(jsonPath("$", empty<Any>()))
        mockMvc.perform(get("/api/v1/trips/accepted").with(anna)).andExpect(jsonPath("$", empty<Any>()))
        accept(trip, anna).andExpect(status().isNotFound)
        // Withdrawing doesn't clear the rejection (it would let her accept again).
        mockMvc.perform(delete("/api/v1/trips/$trip/passengers/me").with(anna)).andExpect(status().isNotFound)
        accept(trip, anna).andExpect(status().isNotFound)
        mockMvc.perform(get("/api/v1/trips/$trip").with(driver)).andExpect(jsonPath("$.passengers[0].status").value("REJECTED"))
        // Others still see it.
        mockMvc.perform(get("/api/v1/trips/$trip")).andExpect(jsonPath("$.passengerCount").value(0))
        mockMvc.perform(get("/api/v1/trips?benchId=$middle").with(ben)).andExpect(jsonPath("$[*].id", contains(trip)))
    }

    @Test
    fun `only the driver gets what is measured from the start`() {
        // A second bench on the way, between Sohren and "middle".
        val sohren = FakePlaceSource.SOHREN
        mongo.insert(Bench(id = "early", name = "Bank Anfang", location = GeoJsonPoint((sohren.longitude + 7.4211) / 2, (sohren.latitude + 49.9598) / 2)))
        val trip = offer()
        mockMvc.perform(get("/api/v1/trips/$trip").with(driver)).andExpect(jsonPath("$.stops[*].benchId", contains("early", middle)))
        accept(trip, anna).andExpect(status().isOk)

        for (path in listOf("/api/v1/trips/$trip", "/api/v1/trips?benchId=$middle")) {
            val one = if (path.contains("?")) "$[0]" else "$"
            for (who in listOf(null, ben, anna)) {
                val request = get(path).let { if (who != null) it.with(who) else it }
                mockMvc.perform(request)
                    .andExpect(jsonPath("$one.departureAt").value(nullValue()))
                    .andExpect(jsonPath("$one.expectedArrivalAt").value(nullValue()))
                    .andExpect(jsonPath("$one.distanceMeters").value(nullValue()))
                    .andExpect(jsonPath("$one.expectedDurationSeconds").value(nullValue()))
                    .andExpect(jsonPath("$one.stops[*].detourMeters", everyItem(nullValue())))
            }
        }
        // The time at the bench asked about (or accepted at) only — never the other stops'.
        mockMvc.perform(get("/api/v1/trips?benchId=$middle"))
            .andExpect(jsonPath("$[0].stops[?(@.benchId == 'middle')].expectedArrivalAt", everyItem(notNullValue())))
            .andExpect(jsonPath("$[0].stops[?(@.benchId != 'middle')].expectedArrivalAt", everyItem(nullValue())))
        mockMvc.perform(get("/api/v1/trips/$trip"))
            .andExpect(jsonPath("$.stops[*].expectedArrivalAt", everyItem(nullValue())))
        mockMvc.perform(get("/api/v1/trips/$trip").with(anna))
            .andExpect(jsonPath("$.stops[?(@.benchId == 'middle')].expectedArrivalAt", everyItem(notNullValue())))
            .andExpect(jsonPath("$.myAcceptance.expectedArrivalAt").value(notNullValue()))

        mockMvc.perform(get("/api/v1/trips/$trip").with(driver))
            .andExpect(jsonPath("$.departureAt").value(notNullValue()))
            .andExpect(jsonPath("$.expectedArrivalAt").value(notNullValue()))
            .andExpect(jsonPath("$.distanceMeters").value(notNullValue()))
            .andExpect(jsonPath("$.stops[*].detourMeters", everyItem(notNullValue())))
            .andExpect(jsonPath("$.stops[*].expectedArrivalAt", everyItem(notNullValue())))
    }

    @Test
    fun `withdrawing notifies the driver whether others still wait there`() {
        val trip = offer()
        accept(trip, anna)
        accept(trip, ben)

        mockMvc.perform(delete("/api/v1/trips/$trip/passengers/me").with(ben)).andExpect(status().isNoContent)
        inbox(driver)
            .andExpect(jsonPath("$[0].type").value("PASSENGER_CANCELLED"))
            .andExpect(jsonPath("$[0].params.passengerName").value("Ben"))
            .andExpect(jsonPath("$[0].params.othersWaiting").value("1"))

        mockMvc.perform(delete("/api/v1/trips/$trip/passengers/me").with(anna)).andExpect(status().isNoContent)
        inbox(driver).andExpect(jsonPath("$[0].params.othersWaiting").value("0"))
        mockMvc.perform(get("/api/v1/trips/accepted").with(anna)).andExpect(jsonPath("$[*].id", not(contains(trip))))
    }

    @Test
    fun `withdrawing is possible until 15 minutes after the expected arrival`() {
        val trip = offer()
        accept(trip, anna)
        // The driver passed the bench 20 minutes ago.
        mongo.updateFirst(
            Query(Criteria.where("_id").`is`(trip)),
            Update().set("stops.$[].eta", Instant.now().minus(20, ChronoUnit.MINUTES)),
            Trip::class.java,
        )

        mockMvc.perform(delete("/api/v1/trips/$trip/passengers/me").with(anna)).andExpect(status().isConflict)
        accept(trip, ben).andExpect(status().isConflict) // too late to accept, too
    }

    @Test
    fun `cancelling a trip tells every waiting passenger`() {
        val trip = offer()
        accept(trip, anna)
        accept(trip, ben)
        mockMvc.perform(post("/api/v1/trips/$trip/passengers/${acceptanceId(trip, ben)}/reject").with(driver))

        mockMvc.perform(delete("/api/v1/trips/$trip").with(driver)).andExpect(status().isNoContent)

        inbox(anna).andExpect(jsonPath("$[0].type").value("TRIP_CANCELLED"))
        inbox(ben).andExpect(jsonPath("$[0].type").value("ACCEPTANCE_REJECTED")) // was not waiting anymore
        mockMvc.perform(get("/api/v1/trips/accepted").with(anna)).andExpect(jsonPath("$[0].status").value("CANCELLED"))
    }

    @Test
    fun `notifications need a login`() {
        mockMvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/v1/trips/accepted")).andExpect(status().isUnauthorized)
    }
}
