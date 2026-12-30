// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import dev.juergenreiss.ridesharingbench.common.distanceMeters
import dev.juergenreiss.ridesharingbench.place.PlaceResponse
import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.time.Instant
import kotlin.math.roundToInt

const val MAX_TARGETS = 20

fun Target.toResponse(benchLatitude: Double, benchLongitude: Double) = PlaceResponse(
    id = id,
    name = name,
    kind = kind,
    parentName = parentName,
    location = GeoPointDto(latitude = location.y, longitude = location.x),
    distanceMeters = distanceMeters(benchLatitude, benchLongitude, location.y, location.x).roundToInt(),
)

data class GeoPointDto(
    @field:NotNull @field:DecimalMin("-90.0") @field:DecimalMax("90.0")
    val latitude: Double?,
    @field:NotNull @field:DecimalMin("-180.0") @field:DecimalMax("180.0")
    val longitude: Double?,
)

data class AddressDto(
    @field:Size(max = 200) val street: String? = null,
    @field:Pattern(regexp = "^[0-9]{5}$", message = "must be a 5 digit German postal code")
    val postalCode: String? = null,
    @field:Size(max = 120) val city: String? = null,
    @field:Pattern(regexp = "^[A-Z]{2}$", message = "must be an ISO 3166-1 alpha-2 code")
    val countryCode: String = "DE",
)

data class BenchRequest(
    @field:NotBlank @field:Size(max = 120)
    val name: String?,
    @field:Size(max = 2000)
    val description: String? = null,
    @field:NotNull @field:Valid
    val location: GeoPointDto?,
    @field:Valid
    val address: AddressDto? = null,
    @field:Size(max = MAX_TARGETS)
    @Schema(description = "Ids of the bench's targets, from GET /api/v1/places/nearby. Replaces the current list.")
    val targetIds: List<@NotBlank @Size(max = 64) String> = emptyList(),
    @field:Size(max = 64)
    @Schema(
        description = "Optional: a place (GET /api/v1/places/nearby, up to 50 km) the bench's side of the road " +
            "leads to, e.g. \"Richtung Würzburg\". Then all targets must lie in that direction.",
    )
    val directionId: String? = null,
    @Schema(description = "What the pickup point is; default: a real Mitfahrbank.")
    val type: BenchType = BenchType.BENCH,
    val status: BenchStatus = BenchStatus.ACTIVE,
    @Schema(description = "Required on update: the version last read. A mismatch yields 409 Conflict.")
    val version: Long? = null,
)

data class BenchResponse(
    val id: String,
    val name: String,
    val description: String?,
    val location: GeoPointDto,
    val address: AddressDto?,
    @Schema(description = "Nearest first")
    val targets: List<PlaceResponse>,
    @Schema(description = "The side of the road: traffic towards this place stops here. Null: both directions.")
    val direction: PlaceResponse?,
    val type: BenchType,
    val status: BenchStatus,
    val version: Long,
    val createdAt: Instant,
    val modifiedAt: Instant,
)

data class NearbyBenchResponse(
    val bench: BenchResponse,
    @Schema(description = "Line-of-sight distance from the requested point, in meters")
    val distanceMeters: Int,
)

fun Bench.toResponse() = BenchResponse(
    id = id!!,
    name = name,
    description = description,
    location = GeoPointDto(latitude = location.y, longitude = location.x),
    address = address?.let { AddressDto(it.street, it.postalCode, it.city, it.countryCode) },
    targets = targets
        .map { it.toResponse(location.y, location.x) }
        .sortedBy { it.distanceMeters },
    direction = direction?.toResponse(location.y, location.x),
    type = type,
    status = status,
    version = version!!,
    createdAt = createdAt!!,
    modifiedAt = modifiedAt!!,
)
