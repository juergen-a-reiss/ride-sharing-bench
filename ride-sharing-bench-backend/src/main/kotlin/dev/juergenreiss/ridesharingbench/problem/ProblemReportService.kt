// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.problem

import dev.juergenreiss.ridesharingbench.common.CurrentUser
import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.bson.Document
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Upper bound for the admin list — newest first. */
private const val MAX_REPORTS_LISTED = 100

@Service
class ProblemReportService(private val mongo: MongoTemplate, properties: RideSharingBenchProperties) {

    private val log = LoggerFactory.getLogger(ProblemReportService::class.java)
    private val config = properties.problemReports
    private val json = JsonMapper.builder().build()

    fun create(request: ProblemReportRequest, reporter: CurrentUser): ProblemReportCreatedResponse {
        val size = json.writeValueAsBytes(request.diagnostics).size
        if (size > config.maxDiagnosticsBytes) {
            throw ResponseStatusException(
                HttpStatus.CONTENT_TOO_LARGE, "Diagnostics too large ($size bytes, at most ${config.maxDiagnosticsBytes})",
            )
        }
        val report = mongo.insert(
            ProblemReport(
                category = request.category!!,
                description = request.description!!.trim(),
                appVersion = request.appVersion,
                platform = request.platform,
                includesLocation = request.includesLocation,
                diagnostics = Document(mongoSafe(request.diagnostics)),
                createdBy = reporter.id,
                reporterName = reporter.displayName,
                createdAt = Instant.now().truncatedTo(ChronoUnit.MILLIS),
            )
        )
        // Never the description or diagnostics: they may contain personal data.
        log.info("Problem report {} ({}, app {}, {})", report.id, report.category, report.appVersion, report.platform)
        return ProblemReportCreatedResponse(report.id!!, report.createdAt)
    }

    fun list(): List<ProblemReportSummaryResponse> =
        mongo.find(Query().with(Sort.by(Sort.Direction.DESC, "createdAt")).limit(MAX_REPORTS_LISTED), ProblemReport::class.java)
            .map { it.toSummary() }

    fun get(id: String): ProblemReportResponse {
        val report = mongo.findById(id, ProblemReport::class.java)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Problem report $id not found")
        return ProblemReportResponse(report.toSummary(), report.diagnostics)
    }

    companion object {
        /**
         * MongoDB field names must not contain '.' or start with '$' (e.g. storage keys
         * like "driver.startPoints"): replaced by '_' — at every depth.
         */
        fun mongoSafe(value: Any?): Any? = when (value) {
            is Map<*, *> -> value.entries.associate { (key, item) ->
                key.toString().replace('.', '_').replace(Regex("^\\$"), "_") to mongoSafe(item)
            }
            is List<*> -> value.map { mongoSafe(it) }
            else -> value
        }

        @Suppress("UNCHECKED_CAST")
        private fun mongoSafe(map: Map<String, Any?>) = mongoSafe(map as Any?) as Map<String, Any?>
    }
}
