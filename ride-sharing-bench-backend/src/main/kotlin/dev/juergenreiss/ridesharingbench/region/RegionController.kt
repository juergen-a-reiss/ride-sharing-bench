// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import org.springframework.validation.annotation.Validated
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@Validated
@RequestMapping("/api/v1/regions")
@Tag(name = "Regions", description = "Scope for list, map and editor: countries, states, areas, circles")
class RegionController(private val service: RegionService) {

    @GetMapping("/countries")
    @Operation(summary = "The countries the app covers")
    fun countries(): List<CountryResponse> = service.countries()

    @GetMapping("/subdivisions")
    @Operation(summary = "A country's states (Bundesländer, Kantone, ...), alphabetically")
    fun subdivisions(@RequestParam @Pattern(regexp = "^[A-Za-z]{2}$") country: String): List<SubdivisionResponse> =
        service.subdivisions(country)

    @GetMapping("/search")
    @Operation(summary = "Areas and circles: \"Unterfranken\", \"Rhön-Grabfeld\", \"97070\", \"Würzburg, 20 km\"")
    fun search(
        @RequestParam @Size(min = 1, max = 100) q: String,
        @RequestParam(defaultValue = "DE") @Pattern(regexp = "^[A-Za-z]{2}$") country: String,
        @RequestParam(required = false) @Size(max = 100)
        @Parameter(description = "Only inside this region, e.g. state:DE-BY")
        scope: String?,
    ): RegionSearchResponse = service.search(q, country.uppercase(), scope).let { RegionSearchResponse(it.regions, it.complete) }

    @GetMapping("/{id}")
    @Operation(summary = "A region with its outline")
    fun detail(@PathVariable @Size(max = 100) id: String): RegionDetailResponse = service.detail(id)
}
