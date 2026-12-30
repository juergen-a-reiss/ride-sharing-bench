// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.problem

import dev.juergenreiss.ridesharingbench.common.requireUser
import dev.juergenreiss.ridesharingbench.config.SECURITY_SCHEME_NAME
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/problem-reports")
@Tag(name = "Problem reports", description = "Users report problems with what the app collected; bench admins read them")
@SecurityRequirement(name = SECURITY_SCHEME_NAME)
class ProblemReportController(private val service: ProblemReportService) {

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Report a problem (any logged-in user)")
    fun create(@Valid @RequestBody request: ProblemReportRequest, @AuthenticationPrincipal jwt: Jwt?): ProblemReportCreatedResponse =
        service.create(request, jwt.requireUser())

    @GetMapping
    @Operation(summary = "The newest reports (role bench-admin)")
    fun list(): List<ProblemReportSummaryResponse> = service.list()

    @GetMapping("/{id}")
    @Operation(summary = "One report with its diagnostics (role bench-admin)")
    fun get(@PathVariable id: String): ProblemReportResponse = service.get(id)
}
