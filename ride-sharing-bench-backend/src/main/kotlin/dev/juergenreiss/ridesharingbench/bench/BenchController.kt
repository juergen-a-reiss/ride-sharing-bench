// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import dev.juergenreiss.ridesharingbench.region.RegionService
import dev.juergenreiss.ridesharingbench.common.PageResponse
import dev.juergenreiss.ridesharingbench.config.SECURITY_SCHEME_NAME
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.constraints.DecimalMax
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Size
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
import org.springframework.data.domain.Pageable
import org.springframework.data.web.PageableDefault
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import org.springframework.web.servlet.support.ServletUriComponentsBuilder

@RestController
@RequestMapping("/api/v1/benches")
@Tag(name = "Benches", description = "Mitfahrbänke")
class BenchController(private val service: BenchService, private val regions: RegionService) {

    @GetMapping
    fun findAll(
        @RequestParam(required = false) status: BenchStatus?,
        @RequestParam(required = false)
        @Parameter(description = "Only benches of these types (repeat the parameter or separate by commas)")
        type: Set<BenchType>?,
        @RequestParam(required = false) @Size(max = 100)
        @Parameter(description = "Only benches whose name contains this text (case-insensitive)")
        q: String?,
        @RequestParam(required = false) @Size(max = 100)
        @Parameter(description = "Only benches inside this region (GET /api/v1/regions/...), e.g. state:DE-BY")
        region: String?,
        @ParameterObject @PageableDefault(size = 20) pageable: Pageable,
    ): PageResponse<BenchResponse> = service.findAll(status, type, q, region?.let { regions.resolve(it) }, pageable)

    @GetMapping("/nearby")
    @Operation(summary = "Active benches around a point, nearest first (max. 30)")
    fun nearby(
        @RequestParam @DecimalMin("-90.0") @DecimalMax("90.0") latitude: Double,
        @RequestParam @DecimalMin("-180.0") @DecimalMax("180.0") longitude: Double,
        @RequestParam(defaultValue = "5000") @Min(1) @Max(30000) radiusMeters: Int,
    ): List<NearbyBenchResponse> = service.nearby(latitude, longitude, radiusMeters)

    @GetMapping("/search")
    @Operation(summary = "Active benches whose name contains the text (max. 30)")
    fun search(@RequestParam @Size(min = 2, max = 100) q: String): List<BenchResponse> = service.search(q)

    @GetMapping("/{id}")
    fun findById(@PathVariable id: String): BenchResponse = service.findById(id)

    @PostMapping
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    fun create(@Valid @RequestBody request: BenchRequest): ResponseEntity<BenchResponse> {
        val created = service.create(request)
        val location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(created.id).toUri()
        return ResponseEntity.created(location).body(created)
    }

    @PutMapping("/{id}")
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    fun update(@PathVariable id: String, @Valid @RequestBody request: BenchRequest): BenchResponse =
        service.update(id, request)

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = SECURITY_SCHEME_NAME)
    fun delete(@PathVariable id: String) = service.delete(id)
}
