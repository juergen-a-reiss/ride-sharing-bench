// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import dev.juergenreiss.ridesharingbench.common.angleBetween
import dev.juergenreiss.ridesharingbench.common.bearingDegrees
import dev.juergenreiss.ridesharingbench.common.distanceMeters
import org.springframework.data.mongodb.core.geo.GeoJsonPoint

/** Places this close to the bench (its own village, a district next door) are always "in direction". */
const val DIRECTION_NEAR_METERS = 1_000

/**
 * Whether [place] lies in the direction of [direction] as seen from the bench at
 * [bench]: the bearings differ by at most [toleranceDegrees]. A bench serves one side
 * of the road — "Richtung Würzburg" or "Richtung Schweinfurt".
 */
fun isInDirection(bench: GeoJsonPoint, direction: Target, place: GeoJsonPoint, toleranceDegrees: Double): Boolean {
    if (distanceMeters(bench.y, bench.x, place.y, place.x) <= DIRECTION_NEAR_METERS) return true
    val towardsDirection = bearingDegrees(bench.y, bench.x, direction.location.y, direction.location.x)
    val towardsPlace = bearingDegrees(bench.y, bench.x, place.y, place.x)
    return angleBetween(towardsDirection, towardsPlace) <= toleranceDegrees
}

/**
 * Whether a trip to [target] is offered at a bench serving [direction] (null: both ways).
 * With the driver's [travelHeading] at the bench (road routing): the driver must pass
 * it travelling towards the direction place — whatever the trip's final target is
 * ("Richtung Würzburg" also serves a trip to Veitshöchheim along the same road). Without
 * it: the line-of-sight rule [isInDirection] with the target.
 */
fun servesTrip(
    bench: GeoJsonPoint,
    direction: Target?,
    target: GeoJsonPoint,
    travelHeading: Double?,
    directionToleranceDegrees: Double,
    travelHeadingToleranceDegrees: Double,
): Boolean {
    if (direction == null) return true
    if (travelHeading == null) return isInDirection(bench, direction, target, directionToleranceDegrees)
    if (distanceMeters(bench.y, bench.x, target.y, target.x) <= DIRECTION_NEAR_METERS) return true
    val towardsDirection = bearingDegrees(bench.y, bench.x, direction.location.y, direction.location.x)
    return angleBetween(towardsDirection, travelHeading) <= travelHeadingToleranceDegrees
}
