// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Min
import org.springframework.http.HttpStatus
import org.springframework.web.server.ResponseStatusException
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/places")
@Tag(name = "Places", description = "Cities, towns, villages and districts that can be a bench's target")
class PlaceController(private val directory: PlaceDirectory, private val properties: RideSharingBenchProperties) {

    @GetMapping("/nearby")
    @Operation(
        summary = "Places that qualify as targets around a location",
        description = "Default radius: a bench's targets (20 km). Trip targets: radius = the maximum trip distance " +
            "(30 km). A bench's direction: up to 50 km, usually with kinds=CITY,TOWN,VILLAGE.",
    )
    fun nearby(
        @RequestParam @DecimalMin("-90.0") @DecimalMax("90.0") latitude: Double,
        @RequestParam @DecimalMin("-180.0") @DecimalMax("180.0") longitude: Double,
        @RequestParam(required = false) @Min(1) radiusMeters: Int?,
        @RequestParam(required = false) kinds: Set<PlaceKind>?,
    ): NearbyPlacesResponse {
        val radius = radiusMeters ?: MAX_TARGET_DISTANCE_METERS
        val max = maxOf(MAX_TARGET_DISTANCE_METERS, properties.trips.maxDistanceMeters, properties.benches.maxDirectionDistanceMeters)
        if (radius > max) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "radiusMeters must be at most $max")
        return NearbyPlacesResponse(
            radiusMeters = radius,
            places = directory.nearby(latitude, longitude, radius)
                .filter { kinds.isNullOrEmpty() || it.place.kind in kinds }
                .map { it.toResponse() }
                .distinguished(directory),
        )
    }
}
