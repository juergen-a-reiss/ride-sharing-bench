// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.trip

import dev.juergenreiss.ridesharingbench.bench.BenchType
import dev.juergenreiss.ridesharingbench.bench.Target
import org.springframework.data.annotation.CreatedBy
import org.springframework.data.annotation.CreatedDate
import org.springframework.data.annotation.Id
import org.springframework.data.annotation.LastModifiedBy
import org.springframework.data.annotation.LastModifiedDate
import org.springframework.data.annotation.Version
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.query.Criteria
import java.time.Instant

const val TRIP_COLLECTION = "trips"

/**
 * A driver's offer: "I drive to <target>, leaving at <departureAt>". Offered at every
 * bench on the way. Deliberately without the start point — the driver's home or work
 * address stays on the phone; the server only keeps what passengers need to see.
 * The driver is `createdBy` (the token's subject).
 */
@Document(TRIP_COLLECTION)
class Trip(
    @Id
    val id: String? = null,
    /** A place from the catalogue (snapshot), so offers and passenger requests can be matched by its id. */
    val target: Target,
    /** The driver's first name, shown to passengers. */
    val driverName: String,
    val departureAt: Instant,
    /** Expected arrival at the target. */
    val arrivalAt: Instant,
    /** Expected route length and trip time, start -> target. */
    val distanceMeters: Int,
    val durationSeconds: Int,
    /** The routing strategy that produced the estimates, e.g. "corridor". */
    val routing: String,
    /** The benches the offer is shown at, in driving order. */
    val stops: List<TripStop>,
    /** How often passengers looked at the offer. */
    val views: Long = 0,
    val passengers: List<TripPassenger> = emptyList(),
    var status: TripStatus = TripStatus.OFFERED,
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

/** Subdocument: a bench on the way. Bench name, type and location are snapshots. */
data class TripStop(
    val benchId: String,
    val benchName: String,
    val location: GeoJsonPoint,
    /** Default: trips stored before benches had types. */
    val benchType: BenchType = BenchType.BENCH,
    /** Extra meters the driver drives to pass this bench. */
    val detourMeters: Int,
    /** Expected time of arrival at the bench. */
    val eta: Instant,
)

/**
 * Subdocument: a passenger who accepted the offer. Removed when the passenger withdraws;
 * a rejected one stays (so the same passenger can't ask again and again), and the trip
 * is hidden from them from then on.
 */
data class TripPassenger(
    /** Addresses this acceptance (the driver confirms / rejects it). */
    val id: String,
    /** The passenger's token subject. */
    val userId: String,
    /** First name, shown to the driver. */
    val name: String,
    /** Where the driver picks the passenger up — one of the trip's stops. */
    val benchId: String,
    /** Where the passenger wants to go: one of the bench's targets (needn't be the trip's target). */
    val targetId: String,
    val targetName: String,
    val status: AcceptanceStatus = AcceptanceStatus.PENDING,
    val acceptedAt: Instant,
    val decidedAt: Instant? = null,
)

enum class AcceptanceStatus {
    /** Waiting for the driver's answer. */
    PENDING,
    CONFIRMED,
    /** The driver can't pick the passenger up. */
    REJECTED;

    /** Counts as "waiting at the bench". */
    val isActive get() = this != REJECTED
}

enum class TripStatus { OFFERED, CANCELLED }

/** Matches [userId]'s rejected acceptance in `passengers` (for `elemMatch`, usually negated). */
fun rejectedCriteria(userId: String): Criteria =
    Criteria.where("userId").`is`(userId).and("status").`is`(AcceptanceStatus.REJECTED)
