// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.trip

import dev.juergenreiss.ridesharingbench.bench.BenchType
import dev.juergenreiss.ridesharingbench.bench.GeoPointDto
import dev.juergenreiss.ridesharingbench.bench.Target
import dev.juergenreiss.ridesharingbench.place.PlaceKind
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.time.Duration
import java.time.Instant

const val MAX_IGNORED_BENCHES = 500

data class TripRequest(
    @field:NotNull @field:Valid
    @Schema(description = "Where the trip starts. Used for the calculation only — not stored.")
    val start: GeoPointDto?,
    @field:NotBlank @field:Size(max = 64)
    @Schema(description = "A place from GET /api/v1/places/nearby (radius = max trip distance)")
    val targetId: String?,
    @field:NotNull
    val departureAt: Instant?,
    @field:Size(max = MAX_IGNORED_BENCHES)
    @Schema(description = "Benches the driver doesn't want to offer the trip at (kept on the phone)")
    val ignoredBenchIds: List<@NotBlank @Size(max = 64) String> = emptyList(),
)

data class TripTargetResponse(
    val id: String,
    val name: String,
    val kind: PlaceKind,
    val parentName: String?,
    val location: GeoPointDto,
)

data class TripStopResponse(
    val benchId: String,
    val benchName: String,
    val location: GeoPointDto,
    val benchType: BenchType,
    @Schema(description = "Extra meters the driver drives to pass this bench — only for the driver (it depends on the start)")
    val detourMeters: Int?,
    @Schema(
        description = "Expected time of arrival at the bench — for the driver at every stop, for others only at the bench " +
            "they asked about (GET /trips?benchId) or accepted at: several times together would reveal the start",
    )
    val expectedArrivalAt: Instant?,
    @Schema(description = "Passengers known to wait here for this trip (pending or confirmed)")
    val waitingPassengers: Int,
)

/** What an offer would look like — computed, nothing stored. */
data class TripPreviewResponse(
    val target: TripTargetResponse,
    val departureAt: Instant,
    val expectedArrivalAt: Instant,
    val distanceMeters: Int,
    val expectedDurationSeconds: Int,
    val routing: String,
    @Schema(description = "Benches on the way the offer would be shown at, in driving order")
    val stops: List<TripStopResponse>,
    @Schema(description = "Benches on the way the driver ignores")
    val ignoredStops: List<TripStopResponse>,
    @Schema(
        description = "The road route start -> stops -> target for the map; null without road routing. " +
            "Only in the preview, never stored with the trip (it begins at the driver's start).",
        nullable = true,
    )
    val route: List<GeoPointDto>? = null,
)

/** For the driver: one passenger's acceptance. */
data class TripPassengerResponse(
    val id: String,
    val name: String,
    val benchId: String,
    val benchName: String,
    val targetName: String,
    val status: AcceptanceStatus,
    val acceptedAt: Instant,
)

/** For a passenger: their own acceptance of this trip. */
data class MyAcceptanceResponse(
    val id: String,
    val benchId: String,
    val benchName: String,
    val targetName: String,
    val status: AcceptanceStatus,
    @Schema(description = "Expected time the driver arrives at the passenger's bench")
    val expectedArrivalAt: Instant,
    @Schema(description = "Passengers known to wait at this bench for this trip, including the caller")
    val passengersAtBench: Int,
    @Schema(description = "Until when the passenger can withdraw")
    val withdrawableUntil: Instant,
)

data class TripResponse(
    val id: String,
    val target: TripTargetResponse,
    @Schema(description = "The driver's first name")
    val driverName: String,
    @Schema(description = "Stable pseudonym of the driver (same for all their trips) — for passengers' ignore lists")
    val driverRef: String,
    @Schema(description = "Only for the driver: with the times at the benches it would reveal the start")
    val departureAt: Instant?,
    @Schema(description = "Expected arrival at the target — only for the driver (see departureAt)")
    val expectedArrivalAt: Instant?,
    @Schema(description = "Route length start -> target — only for the driver")
    val distanceMeters: Int?,
    @Schema(description = "Trip time start -> target — only for the driver")
    val expectedDurationSeconds: Int?,
    val routing: String,
    val stops: List<TripStopResponse>,
    @Schema(description = "How often passengers looked at the offer")
    val views: Long,
    @Schema(description = "Passengers who accepted and weren't rejected")
    val passengerCount: Int,
    @Schema(description = "All acceptances — only for the driver; empty for everyone else")
    val passengers: List<TripPassengerResponse>,
    @Schema(description = "The caller's own acceptance, if any")
    val myAcceptance: MyAcceptanceResponse?,
    @Schema(description = "Whether the caller is the driver")
    val mine: Boolean,
    val status: TripStatus,
    val version: Long,
    val createdAt: Instant,
)

data class AcceptTripRequest(
    @field:NotBlank @field:Size(max = 64)
    @Schema(description = "The bench (one of the trip's stops) where the passenger waits")
    val benchId: String?,
    @field:NotBlank @field:Size(max = 64)
    @Schema(description = "Where the passenger wants to go: one of the bench's targets")
    val targetId: String?,
)

fun Target.toTripTarget() = TripTargetResponse(
    id = id,
    name = name,
    kind = kind,
    parentName = parentName,
    location = GeoPointDto(latitude = location.y, longitude = location.x),
)

/** [withDetour] / [withEta]: false hides values that depend on the driver's start (see [Trip.toResponse]). */
fun TripStop.toResponse(waitingPassengers: Int = 0, withDetour: Boolean = true, withEta: Boolean = true) = TripStopResponse(
    benchId = benchId,
    benchName = benchName,
    location = GeoPointDto(latitude = location.y, longitude = location.x),
    benchType = benchType,
    detourMeters = detourMeters.takeIf { withDetour },
    expectedArrivalAt = eta.takeIf { withEta },
    waitingPassengers = waitingPassengers,
)

/** Passengers waiting at [benchId] (pending or confirmed). */
fun Trip.waitingAt(benchId: String) = passengers.count { it.benchId == benchId && it.status.isActive }

fun Trip.stop(benchId: String) = stops.firstOrNull { it.benchId == benchId }

/** Whether the driver rejected [userId] on this trip — then the trip is hidden from them. */
fun Trip.rejected(userId: String?) =
    userId != null && passengers.any { it.userId == userId && it.status == AcceptanceStatus.REJECTED }

/**
 * [viewerId]: the caller's subject, or null for anonymous callers. [benchId]: the bench
 * the caller asked about, if any.
 *
 * The start point is never stored, but departure time, route length, detours and the
 * times at several benches together would reveal it (each time minus the departure is a
 * distance from the start). Only the driver gets them; everyone else gets the time at the
 * bench they asked about or accepted at, and nothing that is measured from the start.
 */
fun Trip.toResponse(viewerId: String?, driverRef: String, withdrawGrace: Duration, benchId: String? = null): TripResponse {
    val mine = viewerId != null && viewerId == createdBy
    val own = passengers.firstOrNull { viewerId != null && it.userId == viewerId }
    return TripResponse(
        id = id!!,
        target = target.toTripTarget(),
        driverName = driverName,
        driverRef = driverRef,
        departureAt = departureAt.takeIf { mine },
        expectedArrivalAt = arrivalAt.takeIf { mine },
        distanceMeters = distanceMeters.takeIf { mine },
        expectedDurationSeconds = durationSeconds.takeIf { mine },
        routing = routing,
        stops = stops.map {
            it.toResponse(
                waitingPassengers = waitingAt(it.benchId),
                withDetour = mine,
                withEta = mine || it.benchId == benchId || it.benchId == own?.benchId,
            )
        },
        views = views,
        passengerCount = passengers.count { it.status.isActive },
        passengers = if (!mine) emptyList() else passengers.map {
            TripPassengerResponse(it.id, it.name, it.benchId, stop(it.benchId)?.benchName ?: "?", it.targetName, it.status, it.acceptedAt)
        },
        myAcceptance = own?.let {
            val eta = stop(it.benchId)?.eta ?: arrivalAt
            MyAcceptanceResponse(
                id = it.id,
                benchId = it.benchId,
                benchName = stop(it.benchId)?.benchName ?: "?",
                targetName = it.targetName,
                status = it.status,
                expectedArrivalAt = eta,
                passengersAtBench = waitingAt(it.benchId),
                withdrawableUntil = eta.plus(withdrawGrace),
            )
        },
        mine = mine,
        status = status,
        version = version!!,
        createdAt = createdAt!!,
    )
}
