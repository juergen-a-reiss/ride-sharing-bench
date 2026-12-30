// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.auditing.DateTimeProvider
import org.springframework.data.domain.AuditorAware
import org.springframework.data.mongodb.config.EnableMongoAuditing
import org.springframework.security.core.context.SecurityContextHolder
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Optional

const val SYSTEM_AUDITOR = "system"

@Configuration
@EnableMongoAuditing(dateTimeProviderRef = "auditingDateTimeProvider")
class MongoConfig {

    // MongoDB stores dates with millisecond precision — truncate up front so the
    // response to a write matches what a later read returns.
    @Bean
    fun auditingDateTimeProvider(): DateTimeProvider =
        DateTimeProvider { Optional.of(Instant.now().truncatedTo(ChronoUnit.MILLIS)) }

    // createdBy/modifiedBy = the JWT subject (stable Keycloak user id), never the
    // display name — names change, ids don't.
    @Bean
    fun auditorAware(): AuditorAware<String> = AuditorAware {
        val auth = SecurityContextHolder.getContext().authentication
        Optional.of(auth?.takeIf { it.isAuthenticated && it.name != "anonymousUser" }?.name ?: SYSTEM_AUDITOR)
    }
}
