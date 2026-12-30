// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import dev.juergenreiss.ridesharingbench.bench.GeoPointDto
import dev.juergenreiss.ridesharingbench.common.distanceMeters
import io.swagger.v3.oas.annotations.media.Schema
import kotlin.math.roundToInt

/** A place — as a candidate around a location, or as a bench's target. */
data class PlaceResponse(
    @Schema(description = "Stable id, e.g. \"osm:node:240109189\"")
    val id: String,
    val name: String,
    val kind: PlaceKind,
    @Schema(description = "For districts (SUBURB, QUARTER): the city or town they belong to")
    val parentName: String?,
    val location: GeoPointDto,
    @Schema(description = "Line-of-sight distance to the bench / requested point, in meters")
    val distanceMeters: Int,
    @Schema(description = "Only when other places in the list look the same (name and town): the nearest town, to tell them apart")
    val near: NearbyTownResponse? = null,
)

/** "bei Waldsassen (8 km)" — tells places / regions with the same name apart. */
data class NearbyTownResponse(val name: String, val distanceKm: Int)

/** Same label this close: one place mapped twice in OpenStreetMap (two nodes for one village). */
private const val DUPLICATE_MAX_METERS = 1_000.0

/**
 * Places shown with the same label ("Mühlhausen" twice) get their nearest town. Duplicates
 * (same label, closer than [DUPLICATE_MAX_METERS]) are listed once — the first, i.e. the
 * nearer one; the other id stays a valid target (e.g. chosen before, in a driver's history).
 */
fun List<PlaceResponse>.distinguished(directory: PlaceDirectory): List<PlaceResponse> {
    fun PlaceResponse.label() = name.lowercase() to parentName?.lowercase()
    fun PlaceResponse.distanceTo(other: PlaceResponse) =
        distanceMeters(location.latitude!!, location.longitude!!, other.location.latitude!!, other.location.longitude!!)
    val listed = mutableListOf<PlaceResponse>()
    for (place in this) {
        if (listed.none { it.label() == place.label() && it.distanceTo(place) < DUPLICATE_MAX_METERS }) listed += place
    }
    val ambiguous = listed.groupBy { it.label() }.filterValues { it.size > 1 }.values.flatten().map { it.id }.toSet()
    if (ambiguous.isEmpty()) return listed
    return listed.map { place ->
        if (place.id !in ambiguous) place
        else place.copy(near = directory.nearestTown(place.location.latitude!!, place.location.longitude!!, place.name))
    }
}

data class NearbyPlacesResponse(
    @Schema(description = "The search radius, in meters")
    val radiusMeters: Int,
    @Schema(description = "Nearest first")
    val places: List<PlaceResponse>,
)

fun NearbyPlace.toResponse() = PlaceResponse(
    id = place.id,
    name = place.name,
    kind = place.kind,
    parentName = parentName,
    location = GeoPointDto(latitude = place.location.y, longitude = place.location.x),
    distanceMeters = distanceMeters.roundToInt(),
)
