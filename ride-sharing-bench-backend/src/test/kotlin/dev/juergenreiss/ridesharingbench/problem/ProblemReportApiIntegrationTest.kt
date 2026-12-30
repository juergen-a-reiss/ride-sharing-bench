// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.problem

import dev.juergenreiss.ridesharingbench.TestcontainersConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSourceConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_ISSUER
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_MONGODB
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_NO_PRELOAD
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.http.MediaType
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import tools.jackson.databind.json.JsonMapper

// Same context as the other @SpringBootTest classes (shared, cached).
@SpringBootTest(properties = [TEST_PROPERTY_MONGODB, TEST_PROPERTY_ISSUER, TEST_PROPERTY_NO_PRELOAD])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakePlaceSourceConfiguration::class)
class ProblemReportApiIntegrationTest {

    @Autowired private lateinit var mockMvc: MockMvc
    @Autowired private lateinit var mongo: MongoTemplate
    @MockitoBean private lateinit var jwtDecoder: JwtDecoder

    private val json = JsonMapper.builder().build()
    private val user = jwt().jwt { it.subject("user-7").claim("given_name", "Erika") }
    private val admin = jwt().jwt { it.subject("admin-1") }.authorities(SimpleGrantedAuthority("ROLE_bench-admin"))

    @BeforeEach
    fun clean() {
        mongo.remove(Query(), ProblemReport::class.java)
    }

    private fun report(body: Map<String, Any?>) =
        post("/api/v1/problem-reports").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))

    private val valid = mapOf(
        "category" to "DRIVE",
        "description" to "Fahrt anbieten bleibt ausgegraut",
        "appVersion" to "0.1.0",
        "platform" to "web",
        "includesLocation" to true,
        "diagnostics" to mapOf(
            // Storage keys contain dots, which MongoDB field names must not.
            "storage" to mapOf("driver.startPoints" to listOf(mapOf("name" to "Zuhause", "latitude" to 49.85))),
            "views" to mapOf("drive" to mapOf("target" to mapOf("name" to "Würzburg"), "offerBlocker" to "Wähle ein Ziel")),
        ),
    )

    @Test
    fun `a logged-in user reports, a bench admin reads it with the diagnostics`() {
        val created = mockMvc.perform(report(valid).with(user))
            .andExpect(status().isCreated)
            .andReturn().response.contentAsString
        val id = json.readTree(created).path("id").asString()

        mockMvc.perform(get("/api/v1/problem-reports").with(admin))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].id").value(id))
            .andExpect(jsonPath("$[0].createdBy").value("user-7"))
            .andExpect(jsonPath("$[0].reporterName").value("Erika"))
            .andExpect(jsonPath("$[0].category").value("DRIVE"))
        mockMvc.perform(get("/api/v1/problem-reports/$id").with(admin))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.summary.description").value("Fahrt anbieten bleibt ausgegraut"))
            .andExpect(jsonPath("$.diagnostics.views.drive.target.name").value("Würzburg"))
            .andExpect(jsonPath("$.diagnostics.storage.driver_startPoints[0].name").value("Zuhause"))
    }

    @Test
    fun `reports may contain personal data - only bench admins read them, only logged-in users write`() {
        mockMvc.perform(report(valid)).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/v1/problem-reports")).andExpect(status().isUnauthorized)
        mockMvc.perform(get("/api/v1/problem-reports").with(user)).andExpect(status().isForbidden)
    }

    @Test
    fun `a description is required and the diagnostics are limited in size`() {
        mockMvc.perform(report(valid + ("description" to "kurz")).with(user)).andExpect(status().isBadRequest)
        val huge = valid + ("diagnostics" to mapOf("log" to "x".repeat(300 * 1024)))
        mockMvc.perform(report(huge).with(user))
            .andExpect(status().isContentTooLarge)
            .andExpect(jsonPath("$.detail", containsString("too large")))
    }
}
