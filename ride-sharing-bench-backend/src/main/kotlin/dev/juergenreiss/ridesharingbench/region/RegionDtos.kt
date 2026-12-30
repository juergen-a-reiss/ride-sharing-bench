// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import dev.juergenreiss.ridesharingbench.place.NearbyTownResponse

import dev.juergenreiss.ridesharingbench.place.BoundingBox
import io.swagger.v3.oas.annotations.media.Schema
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.web.ErrorResponseException

data class BoundsResponse(val south: Double, val west: Double, val north: Double, val east: Double)

fun BoundingBox.toDto() = BoundsResponse(south, west, north, east)

data class CountryResponse(
    @Schema(description = "ISO 3166-1 alpha-2; the client shows the name in its language")
    val code: String,
    @Schema(description = "What the country calls its subdivisions: Bundesland, Kanton, Département ...")
    val subdivisionType: SubdivisionType,
    val bounds: BoundsResponse,
)

data class SubdivisionResponse(
    @Schema(description = "Region id, e.g. state:DE-BY")
    val id: String,
    @Schema(description = "ISO 3166-2, e.g. DE-BY")
    val code: String,
    @Schema(description = "Official name in the country's language")
    val name: String,
    @Schema(description = "Approximate bounding box")
    val bounds: BoundsResponse,
)

data class RegionResponse(
    @Schema(description = "Region id for GET /benches?region=..., e.g. osm:relation:62611 or circle:49.79130,9.95350,20000")
    val id: String,
    val name: String,
    val kind: RegionKind,
    @Schema(description = "Where it lies, e.g. \"Unterfranken, Bayern\"")
    val context: String?,
    val latitude: Double,
    val longitude: Double,
    val bounds: BoundsResponse,
    @Schema(description = "For circles (kind RADIUS)")
    val radiusMeters: Int?,
    @Schema(description = "Only when other results look the same (name, kind, context): the nearest town, to tell them apart")
    val near: NearbyTownResponse? = null,
)

data class RegionSearchResponse(
    val regions: List<RegionResponse>,
    @Schema(description = "False: areas from OpenStreetMap were unavailable — only circles around places")
    val complete: Boolean,
)

data class RegionDetailResponse(
    val id: String,
    val name: String,
    val kind: RegionKind,
    val latitude: Double,
    val longitude: Double,
    val bounds: BoundsResponse,
    val radiusMeters: Int?,
    @Schema(description = "Outline as GeoJSON geometry (Polygon / MultiPolygon), if known")
    val outline: String?,
    @Schema(description = "True: only an approximate box was available (OSM server unreachable or no data there)")
    val approximate: Boolean,
)

class RegionUnavailableException : ErrorResponseException(
    HttpStatus.SERVICE_UNAVAILABLE,
    ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, "The region's outline can't be loaded right now — please try again later."),
    null,
)
