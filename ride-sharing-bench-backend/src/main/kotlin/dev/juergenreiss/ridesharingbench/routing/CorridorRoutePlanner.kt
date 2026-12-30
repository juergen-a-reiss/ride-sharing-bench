// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import kotlin.math.roundToInt

const val CORRIDOR_STRATEGY = "corridor"

/**
 * Routing without a road network: a waypoint is on the way if start -> waypoint -> target
 * is at most `maxDetourMeters` longer than start -> target, all in line of sight (i.e.
 * the waypoint lies inside an ellipse with start and target as foci). Road distances and
 * times are estimated with a detour factor and an average speed.
 *
 * Good enough to sketch the process and as the fallback of OsrmRoutePlanner; it
 * misjudges rivers, motorways and valleys.
 */
class CorridorRoutePlanner(properties: RideSharingBenchProperties) : RoutePlanner {

    private val maxDetour = properties.routing.maxDetourMeters.toDouble()
    private val factor = properties.routing.corridor.detourFactor
    private val metersPerSecond = properties.routing.corridor.averageSpeedKmh / 3.6

    override val strategy = CORRIDOR_STRATEGY

    /** The ellipse lies within the circle around its center with half its major axis. */
    override fun searchArea(start: LatLon, target: LatLon) = SearchArea(
        center = LatLon((start.latitude + target.latitude) / 2, (start.longitude + target.longitude) / 2),
        radiusMeters = (start.distanceTo(target) + maxDetour) / 2,
    )

    override fun plan(start: LatLon, target: LatLon, candidates: List<Waypoint>): RoutePlan {
        val direct = start.distanceTo(target)
        val onRoute = candidates.mapNotNull { waypoint ->
            val toWaypoint = start.distanceTo(waypoint.location)
            val detour = toWaypoint + waypoint.location.distanceTo(target) - direct
            if (detour > maxDetour) null
            else WaypointOnRoute(waypoint.key, detour.roundToInt(), estimate(toWaypoint))
        }.sortedBy { it.fromStart.distanceMeters }
        return RoutePlan(estimate(direct), onRoute, strategy)
    }

    private fun estimate(lineOfSightMeters: Double): RouteEstimate {
        val road = lineOfSightMeters * factor
        return RouteEstimate(road.roundToInt(), (road / metersPerSecond).roundToInt())
    }
}
