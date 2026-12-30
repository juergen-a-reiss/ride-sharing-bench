// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.riderequest

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document
import java.time.Instant

const val RIDE_REQUEST_COLLECTION = "ride_requests"

/**
 * A passenger's saved request: "I wait at <bench> around <time>, to <target>" — e.g. one
 * for today and one for tomorrow. Offers stopping at the bench within the window match;
 * a newly offered one notifies the passenger. Only public places (bench, target) and a
 * time — nothing about where the passenger lives. Expires after the window (TTL on [to]).
 */
@Document(RIDE_REQUEST_COLLECTION)
data class RideRequest(
    @Id val id: String? = null,
    /** The passenger's token subject. */
    val userId: String,
    val benchId: String,
    /** Snapshots, for the list. */
    val benchName: String,
    /** One of the bench's targets. */
    val targetId: String,
    val targetName: String,
    /** The requested time; offers arriving at the bench in [from, to] match. */
    val time: Instant,
    val windowMinutes: Int,
    val from: Instant,
    val to: Instant,
    val createdAt: Instant,
)

data class RideRequestRequest(
    @field:NotBlank @field:Size(max = 64)
    val benchId: String?,
    @field:NotBlank @field:Size(max = 64)
    @Schema(description = "Where the passenger wants to go: one of the bench's targets")
    val targetId: String?,
    @field:NotNull
    @Schema(description = "When the passenger wants to be picked up")
    val time: Instant?,
    @field:NotNull @field:Min(15) @field:Max(360)
    @Schema(description = "Offers arriving at the bench up to this many minutes before / after the time match")
    val windowMinutes: Int?,
)

data class RideRequestResponse(
    val id: String,
    val benchId: String,
    val benchName: String,
    val targetId: String,
    val targetName: String,
    val time: Instant,
    val windowMinutes: Int,
    val from: Instant,
    val to: Instant,
    @Schema(description = "Open offers (not the caller's own) stopping at the bench within the window, right now")
    val matchingOffers: Int,
    val createdAt: Instant,
)
