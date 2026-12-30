// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import dev.juergenreiss.ridesharingbench.common.distanceMeters

data class LatLon(val latitude: Double, val longitude: Double) {
    fun distanceTo(other: LatLon) = distanceMeters(latitude, longitude, other.latitude, other.longitude)
}

/** A circle that contains every point a planner could consider "on the way". */
data class SearchArea(val center: LatLon, val radiusMeters: Double)

data class RouteEstimate(val distanceMeters: Int, val durationSeconds: Int)

/** A point the driver could pass, e.g. a bench. */
data class Waypoint(val key: String, val location: LatLon)

data class WaypointOnRoute(
    val key: String,
    /** Extra meters the driver needs to pass this point compared to the direct route. */
    val detourMeters: Int,
    /** From the start to this point (via the route, not including other stops). */
    val fromStart: RouteEstimate,
)

data class RoutePlan(
    /** The direct route start -> target. */
    val direct: RouteEstimate,
    /** The waypoints within the allowed detour, in driving order. */
    val onRoute: List<WaypointOnRoute>,
    /** The model that produced this plan — may differ from the configured one after a fallback. */
    val strategy: String,
)

/**
 * Decides which waypoints lie on the way from start to target, and how long it takes.
 * Selected by `ride-sharing-bench.routing.strategy` (see RoutingConfig); the trip logic
 * stays the same for every strategy.
 */
interface RoutePlanner {
    /** Name of the strategy, stored with each trip (which model produced its times). */
    val strategy: String

    /** Candidates must lie within this area — the caller pre-filters with a geo query. */
    fun searchArea(start: LatLon, target: LatLon): SearchArea

    fun plan(start: LatLon, target: LatLon, candidates: List<Waypoint>): RoutePlan

    /**
     * Which way the driver travels when passing each of [benches] on the way start ->
     * target (compass degrees, by key). Missing keys: unknown — e.g. without a road network.
     */
    fun travelHeadings(start: LatLon, target: LatLon, benches: List<Waypoint>): Map<String, Double> = emptyMap()

    /** The road route through [points] for the map, or null without a road network. */
    fun route(points: List<LatLon>): List<LatLon>? = null
}
