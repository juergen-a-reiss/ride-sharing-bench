// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import dev.juergenreiss.ridesharingbench.config.SecurityConfig
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.BDDMockito.given
import org.mockito.Mockito.verifyNoInteractions
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.context.TestPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant

@WebMvcTest(BenchController::class)
@Import(SecurityConfig::class)
@EnableConfigurationProperties(RideSharingBenchProperties::class)
@TestPropertySource(properties = ["OIDC_ISSUER_URI=http://unused"])
class BenchControllerSecurityTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var service: BenchService

    @MockitoBean
    private lateinit var regions: dev.juergenreiss.ridesharingbench.region.RegionService

    // Never invoked: jwt() injects an already-authenticated token. Present only so the
    // resource-server DSL has a JwtDecoder bean to wire up.
    @MockitoBean
    private lateinit var jwtDecoder: JwtDecoder

    // Any authenticated user may modify — no roles needed (authorization comes later).
    private val user = jwt().jwt { it.subject("public1-id") }

    private val validBody = """
        {"name":"Bank am Marktplatz","location":{"latitude":49.95,"longitude":7.43},
         "targetIds":["osm:node:1"]}
    """.trimIndent()

    private fun sample() = BenchResponse(
        id = "665f1c2e8b3a4d5e6f708192",
        name = "Bank am Marktplatz",
        description = null,
        location = GeoPointDto(49.95, 7.43),
        address = null,
        targets = emptyList(),
        direction = null,
        type = BenchType.BENCH,
        status = BenchStatus.ACTIVE,
        version = 0,
        createdAt = Instant.now(),
        modifiedAt = Instant.now(),
    )

    @Test
    fun `anyone may read a bench`() {
        given(service.findById("x")).willReturn(sample())
        mockMvc.perform(get("/api/v1/benches/x")).andExpect(status().isOk)
    }

    @Test
    fun `creating without a token is unauthorized`() {
        mockMvc.perform(post("/api/v1/benches").contentType(MediaType.APPLICATION_JSON).content(validBody))
            .andExpect(status().isUnauthorized)
        verifyNoInteractions(service)
    }

    @Test
    fun `anyone may list benches`() {
        mockMvc.perform(get("/api/v1/benches")).andExpect(status().isOk)
    }

    @Test
    fun `updating and deleting without a token is unauthorized`() {
        mockMvc.perform(put("/api/v1/benches/x").contentType(MediaType.APPLICATION_JSON).content(validBody))
            .andExpect(status().isUnauthorized)
        mockMvc.perform(delete("/api/v1/benches/x")).andExpect(status().isUnauthorized)
        verifyNoInteractions(service)
    }

    @Test
    fun `any authenticated user may create and gets a Location header`() {
        given(service.create(any() ?: dummyRequest())).willReturn(sample())
        mockMvc.perform(post("/api/v1/benches").with(user).contentType(MediaType.APPLICATION_JSON).content(validBody))
            .andExpect(status().isCreated)
            .andExpect { assert(it.response.getHeader("Location")!!.endsWith("/api/v1/benches/665f1c2e8b3a4d5e6f708192")) }
    }

    @Test
    fun `invalid body yields a problem detail listing the violation`() {
        mockMvc.perform(
            post("/api/v1/benches").with(user).contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":" ","location":{"latitude":123,"longitude":7}}""")
        )
            .andExpect(status().isBadRequest)
            .andExpect(jsonPath("$.status").value(400))
        verifyNoInteractions(service)
    }

    @Test
    fun `an authenticated user may delete`() {
        mockMvc.perform(delete("/api/v1/benches/x").with(user)).andExpect(status().isNoContent)
    }

    private fun dummyRequest() = BenchRequest(name = "x", location = GeoPointDto(0.0, 0.0))
}
