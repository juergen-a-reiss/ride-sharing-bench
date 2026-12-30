// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.trip

import dev.juergenreiss.ridesharingbench.common.requireUser
import dev.juergenreiss.ridesharingbench.common.toCurrentUser
import dev.juergenreiss.ridesharingbench.config.SECURITY_SCHEME_NAME
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import org.springframework.web.servlet.support.ServletUriComponentsBuilder
import java.time.Instant

@RestController
@RequestMapping("/api/v1/trips")
@Tag(name = "Trips", description = "Drivers' offers, shown at the benches on the way")
class TripController(private val service: TripService) {

    @PostMapping("/preview")
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "Calculate an offer (benches on the way, times) without storing it")
    fun preview(@Valid @RequestBody request: TripRequest): TripPreviewResponse = service.preview(request)

    @PostMapping
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "Offer a trip; the start point is used for the calculation only")
    fun offer(@Valid @RequestBody request: TripRequest, @AuthenticationPrincipal jwt: Jwt?): ResponseEntity<TripResponse> {
        val created = service.offer(request, jwt?.toCurrentUser())
        val location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id).toUri()
        return ResponseEntity.created(location).body(created)
    }

    @GetMapping("/mine")
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "As a driver: the caller's current and upcoming trips (not cancelled ones)")
    fun mine(@AuthenticationPrincipal jwt: Jwt?): List<TripResponse> = service.findMine(jwt.requireUser().id)

    @GetMapping("/accepted")
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "As a passenger: the trips the caller accepted (also rejected / cancelled ones)")
    fun accepted(@AuthenticationPrincipal jwt: Jwt?): List<TripResponse> = service.findAccepted(jwt.requireUser().id)

    @GetMapping
    @Operation(summary = "Offers passengers at a bench can still catch; optionally only those arriving at the bench between from and to")
    fun atBench(
        @RequestParam benchId: String,
        @RequestParam(required = false) from: Instant?,
        @RequestParam(required = false) to: Instant?,
        @AuthenticationPrincipal jwt: Jwt?,
    ): List<TripResponse> = service.findAtBench(benchId, from, to, jwt?.subject)

    @GetMapping("/{id}")
    fun findById(@PathVariable id: String, @AuthenticationPrincipal jwt: Jwt?): TripResponse =
        service.findById(id, jwt?.subject)

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "Cancel a trip (driver only); waiting passengers are notified")
    fun cancel(@PathVariable id: String, @AuthenticationPrincipal jwt: Jwt?) = service.cancel(id, jwt?.subject)

    @PostMapping("/{id}/views")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "Count a passenger looking at the offer")
    fun view(@PathVariable id: String) = service.countView(id)

    @PostMapping("/{id}/passengers")
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "Accept the offer as a passenger, waiting at one of its benches; the driver is notified")
    fun accept(@PathVariable id: String, @Valid @RequestBody request: AcceptTripRequest, @AuthenticationPrincipal jwt: Jwt?): TripResponse =
        service.accept(id, jwt.requireUser(), request.benchId!!.trim(), request.targetId!!.trim())

    @PostMapping("/{id}/passengers/{acceptanceId}/confirm")
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "Driver: confirm a passenger; the passenger is notified")
    fun confirm(@PathVariable id: String, @PathVariable acceptanceId: String, @AuthenticationPrincipal jwt: Jwt?): TripResponse =
        service.decide(id, acceptanceId, jwt.requireUser().id, confirm = true)

    @PostMapping("/{id}/passengers/{acceptanceId}/reject")
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "Driver: reject a passenger (can't pick them up); the passenger is notified")
    fun reject(@PathVariable id: String, @PathVariable acceptanceId: String, @AuthenticationPrincipal jwt: Jwt?): TripResponse =
        service.decide(id, acceptanceId, jwt.requireUser().id, confirm = false)

    @DeleteMapping("/{id}/passengers/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    @Operation(summary = "Withdraw the caller's acceptance (until 15 min after the expected arrival); the driver is notified")
    fun withdraw(@PathVariable id: String, @AuthenticationPrincipal jwt: Jwt?) = service.withdraw(id, jwt.requireUser().id)
}
