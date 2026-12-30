// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.riderequest

import dev.juergenreiss.ridesharingbench.common.requireUser
import dev.juergenreiss.ridesharingbench.config.SECURITY_SCHEME_NAME
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/ride-requests")
@Tag(name = "Ride requests", description = "A passenger's saved requests; new matching offers notify them")
@SecurityRequirement(name = SECURITY_SCHEME_NAME)
class RideRequestController(private val service: RideRequestService) {

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Save a request: a bench, one of its targets, a time and window")
    fun create(@Valid @RequestBody request: RideRequestRequest, @AuthenticationPrincipal jwt: Jwt?): RideRequestResponse =
        service.create(request, jwt.requireUser().id)

    @GetMapping("/mine")
    @Operation(summary = "The caller's requests whose window isn't over, soonest first, with the matching offers")
    fun mine(@AuthenticationPrincipal jwt: Jwt?): List<RideRequestResponse> = service.findMine(jwt.requireUser().id)

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete one of the caller's requests")
    fun delete(@PathVariable id: String, @AuthenticationPrincipal jwt: Jwt?) = service.delete(id, jwt.requireUser().id)
}
