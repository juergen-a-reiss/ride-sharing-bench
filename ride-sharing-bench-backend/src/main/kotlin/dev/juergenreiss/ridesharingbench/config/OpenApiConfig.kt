// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.config

import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

const val SECURITY_SCHEME_NAME = "bearer-jwt"

@Configuration
class OpenApiConfig {

    @Bean
    fun openApi(): OpenAPI = OpenAPI()
        .info(Info().title("Ride-Sharing Bench API").version("v1").description("Mitfahrbank backend"))
        .components(
            Components().addSecuritySchemes(
                SECURITY_SCHEME_NAME,
                SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT"),
            )
        )

    // Response DTOs always serialize every property (null included), so mark them all
    // required — otherwise generated clients (openapi-typescript) type every field as
    // optional. Nullability itself is expressed separately (type: [x, "null"]).
    @Bean
    fun responseFieldsRequired(): OpenApiCustomizer = OpenApiCustomizer { api ->
        api.components?.schemas?.forEach { (name, schema) ->
            if (name.endsWith("Response")) schema.required = schema.properties?.keys?.toList()
        }
    }
}
