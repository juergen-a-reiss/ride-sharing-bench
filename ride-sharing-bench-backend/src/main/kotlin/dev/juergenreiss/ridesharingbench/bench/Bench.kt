// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import org.springframework.data.annotation.CreatedBy
import org.springframework.data.annotation.CreatedDate
import org.springframework.data.annotation.Id
import org.springframework.data.annotation.LastModifiedBy
import org.springframework.data.annotation.LastModifiedDate
import org.springframework.data.annotation.Version
import dev.juergenreiss.ridesharingbench.place.PlaceKind
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.mapping.Document
import java.time.Instant

/**
 * A Mitfahrbank: a marked bench at the roadside where people wait to be picked up by
 * passing drivers, usually with fold-out signs showing the direction / destination.
 */
@Document(BENCH_COLLECTION)
class Bench(
    @Id
    val id: String? = null,
    var name: String,
    var description: String? = null,
    /** GeoJSON point — NOTE: GeoJSON order is (longitude, latitude). */
    var location: GeoJsonPoint,
    var address: Address? = null,
    /**
     * Where drivers can drop passengers off: cities, towns, villages or districts within
     * 20 km. A snapshot of the catalogue entry, so a bench never depends on it for reads.
     */
    var targets: List<Target> = emptyList(),
    /**
     * The side of the road: traffic towards this place stops here ("Richtung Würzburg").
     * Null: both directions. With a direction, only targets that lie that way qualify.
     */
    var direction: Target? = null,
    /** What the pickup point is: a real Mitfahrbank, or a bus stop, car park etc. used as one. */
    var type: BenchType = BenchType.BENCH,
    var status: BenchStatus = BenchStatus.ACTIVE,
    /** Optimistic locking; null means "not yet persisted" to Spring Data. */
    @Version
    var version: Long? = null,
    @CreatedDate
    var createdAt: Instant? = null,
    @LastModifiedDate
    var modifiedAt: Instant? = null,
    @CreatedBy
    var createdBy: String? = null,
    @LastModifiedBy
    var modifiedBy: String? = null,
)

const val BENCH_COLLECTION = "benches"

/** Subdocument of a bench: a snapshot of a catalogue place (its targets and its direction). */
data class Target(
    /** Catalogue id, e.g. "osm:node:240109189". */
    val id: String,
    val name: String,
    val kind: PlaceKind,
    /** For districts: the city or town they belong to. */
    val parentName: String? = null,
    val location: GeoJsonPoint,
)

data class Address(
    val street: String? = null,
    val postalCode: String? = null,
    val city: String? = null,
    val countryCode: String = "DE",
)

/**
 * What kind of pickup point a "bench" is. Only [BENCH] is a real Mitfahrbank; the others
 * are places used — or mapped in OpenStreetMap — as one, and are shown with their own icon.
 */
enum class BenchType {
    /** A real Mitfahrbank: set up for ride-sharing, usually with fold-out direction signs. */
    BENCH,
    /** A marked pickup spot without a bench ("Mitfahrpunkt"), e.g. a sign or a painted area. */
    PICKUP_POINT,
    /** A bus stop that doubles as pickup point. */
    BUS_STOP,
    /** A (commuter) car park for car pools: Pendlerparkplatz, P+M, Mitfahrerparkplatz. */
    CARPOOL_PARKING,
    /** Something else, e.g. a lay-by or a petrol station. */
    OTHER,
    /** Not confirmed: e.g. an ordinary bench that is only named "Mitfahrerbank" in OpenStreetMap. */
    UNKNOWN,
}

enum class BenchStatus {
    /** Approved but not yet installed. */
    PLANNED,
    ACTIVE,
    /** Temporarily unusable, e.g. construction work. */
    INACTIVE,
    /** Removed permanently; kept for history instead of being deleted. */
    RETIRED,
}
