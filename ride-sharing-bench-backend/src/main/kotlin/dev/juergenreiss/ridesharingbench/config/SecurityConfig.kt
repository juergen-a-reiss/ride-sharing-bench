// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.config

import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.ssl.SslBundles
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2ErrorCodes
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtValidators
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.security.oauth2.jwt.SupplierJwtDecoder
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter
import org.springframework.security.web.SecurityFilterChain
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.client.RestTemplate
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import java.net.http.HttpClient

@Configuration
class SecurityConfig(private val properties: RideSharingBenchProperties) {

    private val log = LoggerFactory.getLogger(SecurityConfig::class.java)

    @Bean
    fun filterChain(http: HttpSecurity): SecurityFilterChain {
        http {
            csrf { disable() } // stateless bearer-token API, no cookies
            cors { }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            if (properties.security.enabled) {
                authorizeHttpRequests {
                    authorize("/v3/api-docs/**", permitAll)
                    authorize("/swagger-ui.html", permitAll)
                    authorize("/swagger-ui/**", permitAll)
                    authorize("/actuator/health/**", permitAll)
                    authorize("/actuator/prometheus", permitAll)
                    // Problem reports may contain personal data: bench admins only.
                    authorize(HttpMethod.GET, "/api/v1/problem-reports/**", hasRole("bench-admin"))
                    // Reading is public: bench locations are public information.
                    authorize(HttpMethod.GET, "/api/v1/**", permitAll)
                    authorize(HttpMethod.HEAD, "/api/v1/**", permitAll)
                    // Create / update / delete: any logged-in user. Role-based
                    // authorization (who may change what) comes later; client roles are
                    // already mapped to ROLE_* authorities for it.
                    authorize(anyRequest, authenticated)
                }
                oauth2ResourceServer {
                    jwt { jwtAuthenticationConverter = keycloakJwtAuthenticationConverter() }
                }
            } else {
                log.warn("ride-sharing-bench.security.enabled=false — ALL endpoints are open. Local development only!")
                authorizeHttpRequests { authorize(anyRequest, permitAll) }
            }
        }
        return http.build()
    }

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val config = CorsConfiguration().apply {
            allowedOrigins = properties.cors.allowedOrigins.filter { it.isNotBlank() }
            allowedMethods = listOf("GET", "POST", "PUT", "DELETE", "OPTIONS")
            allowedHeaders = listOf("Authorization", "Content-Type")
            maxAge = 3600
        }
        return UrlBasedCorsConfigurationSource().apply { registerCorsConfiguration("/api/**", config) }
    }

    /**
     * Replaces Boot's default decoder to add audience validation and an optional SSL
     * bundle (dev: trust the local CA without touching the JVM truststore). Lazy, so the
     * app starts even while Keycloak is still down.
     */
    @Bean
    fun jwtDecoder(
        @Value("\${spring.security.oauth2.resourceserver.jwt.issuer-uri}") issuerUri: String,
        sslBundles: ObjectProvider<SslBundles>,
    ): JwtDecoder {
        // RestTemplate is deprecated since Spring Framework 7.1, but NimbusJwtDecoder still only
        // takes RestOperations (Spring Security 7.2). Switch to RestClient once Security allows it.
        val httpClient = HttpClient.newBuilder()
        properties.security.sslBundle?.let { bundleName ->
            httpClient.sslContext(sslBundles.getObject().getBundle(bundleName).createSslContext())
        }
        @Suppress("DEPRECATION")
        val restTemplate = RestTemplate(JdkClientHttpRequestFactory(httpClient.build()))
        return SupplierJwtDecoder {
            NimbusJwtDecoder.withIssuerLocation(issuerUri).restOperations(restTemplate).build().apply {
                setJwtValidator(
                    DelegatingOAuth2TokenValidator(
                        JwtValidators.createDefaultWithIssuer(issuerUri),
                        audienceValidator(properties.security.audience),
                    )
                )
            }
        }
    }

    private fun keycloakJwtAuthenticationConverter(): JwtAuthenticationConverter {
        val converter = JwtAuthenticationConverter()
        converter.setJwtGrantedAuthoritiesConverter { jwt ->
            val resourceAccess = jwt.getClaimAsMap("resource_access") ?: emptyMap()
            val clientAccess = resourceAccess[properties.security.clientId] as? Map<*, *>
            val roles = clientAccess?.get("roles") as? Collection<*> ?: emptyList<Any>()
            roles.map { SimpleGrantedAuthority("ROLE_$it") }
        }
        return converter
    }
}

/**
 * Accepts a token only if it was issued for this API: "aud" must contain [audience].
 * Without this check any token of the realm — e.g. one minted for another client — would do.
 */
fun audienceValidator(audience: String) = OAuth2TokenValidator<Jwt> { jwt ->
    if (jwt.audience?.contains(audience) == true) {
        OAuth2TokenValidatorResult.success()
    } else {
        OAuth2TokenValidatorResult.failure(
            OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "The token was not issued for audience '$audience'", null)
        )
    }
}
