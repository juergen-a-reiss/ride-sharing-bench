// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import dev.juergenreiss.ridesharingbench.TestcontainersConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSourceConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_ISSUER
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_MONGODB
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_NO_PRELOAD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.context.bean.override.mockito.MockitoBean
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Same context as the other @SpringBootTest classes (shared, cached).
@SpringBootTest(properties = [TEST_PROPERTY_MONGODB, TEST_PROPERTY_ISSUER, TEST_PROPERTY_NO_PRELOAD])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakePlaceSourceConfiguration::class)
class RouteLegCacheIntegrationTest {

    @Autowired private lateinit var mongo: MongoTemplate
    @MockitoBean private lateinit var jwtDecoder: JwtDecoder

    private val target = LatLon(50.0, 10.2)

    @BeforeEach
    fun clean() {
        mongo.remove(Query(), CachedRouteLeg::class.java)
    }

    @Test
    fun `stores and finds legs per profile, by point (about 1 m)`() {
        val cache = MongoRouteLegCache(mongo)
        val a = LatLon(50.0, 10.05)
        val b = LatLon(50.0, 10.1)
        cache.store("driving", listOf(RouteLeg(a, target, RouteEstimate(12_000, 800))))

        val found = cache.find("driving", listOf(b, LatLon(50.000001, 10.050001), a), target)

        assertEquals(mapOf(1 to RouteEstimate(12_000, 800), 2 to RouteEstimate(12_000, 800)), found)
        assertTrue(cache.find("cycling", listOf(a), target).isEmpty())

        cache.store("driving", listOf(RouteLeg(a, target, RouteEstimate(11_000, 700)))) // replaced, not duplicated
        assertEquals(1, mongo.count(Query(), CachedRouteLeg::class.java))
    }

    @Test
    fun `cached legs expire (TTL index)`() {
        val ttl = mongo.indexOps(CachedRouteLeg::class.java).indexInfo.first { it.name == "createdAt_ttl" }
        assertEquals(java.time.Duration.ofDays(30), ttl.expireAfter.orElseThrow())
    }
}
