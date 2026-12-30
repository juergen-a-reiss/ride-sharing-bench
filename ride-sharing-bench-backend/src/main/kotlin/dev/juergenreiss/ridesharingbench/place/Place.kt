// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.mapping.Document
import java.time.Instant

const val PLACE_COLLECTION = "places"
const val PLACE_TILE_COLLECTION = "place_tiles"

/** The kinds of places that may be a bench's target (OSM tag "place"). Hamlets are not. */
enum class PlaceKind(val osmValue: String) {
    CITY("city"),
    TOWN("town"),
    VILLAGE("village"),

    /** A district of a city or town, e.g. Denzen (Kirchberg). */
    SUBURB("suburb"),

    /** A smaller part of a city. */
    QUARTER("quarter");

    val isDistrict get() = this == SUBURB || this == QUARTER
    val isCityOrTown get() = this == CITY || this == TOWN

    companion object {
        fun ofOsm(value: String?): PlaceKind? = entries.firstOrNull { it.osmValue == value }
    }
}

/** Our own place catalogue (gazetteer), filled region by region from OpenStreetMap. */
@Document(PLACE_COLLECTION)
data class Place(
    /** "osm:node:<id>" — stable across imports. */
    @Id val id: String,
    val name: String,
    val kind: PlaceKind,
    /** GeoJSON order: (longitude, latitude). */
    val location: GeoJsonPoint,
    val importedAt: Instant,
)

/** Marks a region (grid cell) whose places have been imported. */
@Document(PLACE_TILE_COLLECTION)
data class PlaceTile(@Id val id: String, val importedAt: Instant)
