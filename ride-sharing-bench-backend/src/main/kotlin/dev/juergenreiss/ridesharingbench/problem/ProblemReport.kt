// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.problem

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.bson.Document
import org.springframework.data.annotation.Id
import java.time.Instant

const val PROBLEM_REPORT_COLLECTION = "problem_reports"

/** Where in the app the problem showed up — chosen by the user. */
enum class ProblemCategory { DRIVE, RIDE, TRIPS, ACCOUNT, MAP, OTHER }

/**
 * A user's problem report: their description plus what the app collected on the phone
 * (versions, device, recent API calls and errors, the state of the forms — see the app's
 * src/diagnostics). Location data (start points, GPS) only if the user agreed
 * ([includesLocation]). Readable by bench admins only; expires (TTL index).
 */
@org.springframework.data.mongodb.core.mapping.Document(PROBLEM_REPORT_COLLECTION)
data class ProblemReport(
    @Id val id: String? = null,
    val category: ProblemCategory,
    val description: String,
    val appVersion: String?,
    val platform: String?,
    val includesLocation: Boolean,
    /** Free-form, as sent by the app (keys made Mongo-safe). */
    val diagnostics: Document,
    /** Token subject of the reporter (look them up in Keycloak), and their first name. */
    val createdBy: String,
    val reporterName: String,
    val createdAt: Instant,
)

data class ProblemReportRequest(
    @field:NotNull
    val category: ProblemCategory?,
    @field:NotBlank @field:Size(min = 10, max = 4000)
    val description: String?,
    @field:Size(max = 50)
    val appVersion: String? = null,
    @field:Size(max = 50)
    val platform: String? = null,
    @Schema(description = "Whether the diagnostics contain location data (start points, GPS) — the user's consent")
    val includesLocation: Boolean = false,
    @Schema(description = "What the app collected: device, versions, recent API calls and errors, form state (free-form JSON)")
    val diagnostics: Map<String, Any?> = emptyMap(),
)

data class ProblemReportCreatedResponse(
    @Schema(description = "Reference for the user (and for us)")
    val id: String,
    val createdAt: Instant,
)

data class ProblemReportSummaryResponse(
    val id: String,
    val createdAt: Instant,
    val createdBy: String,
    val reporterName: String,
    val category: ProblemCategory,
    val description: String,
    val appVersion: String?,
    val platform: String?,
    val includesLocation: Boolean,
)

data class ProblemReportResponse(
    val summary: ProblemReportSummaryResponse,
    @Schema(description = "As collected by the app")
    val diagnostics: Map<String, Any?>,
)

fun ProblemReport.toSummary() = ProblemReportSummaryResponse(
    id!!, createdAt, createdBy, reporterName, category, description, appVersion, platform, includesLocation,
)
