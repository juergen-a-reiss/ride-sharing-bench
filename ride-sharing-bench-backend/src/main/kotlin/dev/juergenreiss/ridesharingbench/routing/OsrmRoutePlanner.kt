// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.slf4j.LoggerFactory

const val OSRM_STRATEGY = "osrm"

/**
 * Road routing with OSRM: a bench is on the way if driving start -> bench -> target is at
 * most `maxDetourMeters` longer than driving start -> target; times are OSRM's.
 *
 * Per trip: one live request for the legs from the start (never cached — see
 * RouteLegCache), and the bench -> target legs from the cache, asking OSRM only for the
 * missing ones. Falls back to [fallback] when OSRM is unreachable or the start / target
 * lies outside its road data.
 */
class OsrmRoutePlanner(
    private val network: RoadNetwork,
    private val cache: RouteLegCache,
    private val fallback: RoutePlanner?,
    properties: RideSharingBenchProperties,
) : RoutePlanner {

    private val log = LoggerFactory.getLogger(OsrmRoutePlanner::class.java)
    private val maxDetour = properties.routing.maxDetourMeters
    private val config = properties.routing.osrm

    override val strategy = OSRM_STRATEGY

    /** Like the corridor's, but wider: a road detour of 1000 m may be a longer one in line of sight. */
    override fun searchArea(start: LatLon, target: LatLon) = SearchArea(
        center = LatLon((start.latitude + target.latitude) / 2, (start.longitude + target.longitude) / 2),
        radiusMeters = (start.distanceTo(target) * config.searchFactor + maxDetour) / 2,
    )

    override fun plan(start: LatLon, target: LatLon, candidates: List<Waypoint>): RoutePlan = try {
        planOnRoads(start, target, candidates)
    } catch (e: RoadNetworkUnavailableException) {
        if (fallback == null) throw e
        log.warn("Road routing not possible ({}) — using the {} model", e.message, fallback.strategy)
        fallback.plan(start, target, candidates)
    }

    private fun planOnRoads(start: LatLon, target: LatLon, candidates: List<Waypoint>): RoutePlan {
        // Live: start -> target and start -> every bench. Never cached.
        val fromStart = network.table(listOf(start), listOf(target) + candidates.map { it.location })
        if (fromStart.sourceSnapMeters.first() > config.maxSnapMeters || fromStart.destinationSnapMeters.first() > config.maxSnapMeters) {
            throw RoadNetworkUnavailableException("start or target outside the road data")
        }
        val direct = fromStart[0, 0] ?: throw RoadNetworkUnavailableException("no road route to the target")

        val toTarget = legsToTarget(candidates, target)
        val onRoute = candidates.withIndex().mapNotNull { (i, waypoint) ->
            if (fromStart.destinationSnapMeters[i + 1] > config.maxSnapMeters) return@mapNotNull null // off the road data
            val first = fromStart[0, i + 1] ?: return@mapNotNull null
            val second = toTarget[i] ?: return@mapNotNull null
            val detour = first.distanceMeters + second.distanceMeters - direct.distanceMeters
            if (detour > maxDetour) null else WaypointOnRoute(waypoint.key, maxOf(0, detour), first)
        }.sortedBy { it.fromStart.durationSeconds }
        return RoutePlan(direct, onRoute, strategy)
    }

    /**
     * The heading where the direct route passes a bench; for a bench further than
     * `passingMeters` off it (on a detour), where the route via that bench passes it.
     * Live requests only — every route here begins at the driver's start.
     */
    override fun travelHeadings(start: LatLon, target: LatLon, benches: List<Waypoint>): Map<String, Double> {
        if (benches.isEmpty()) return emptyMap()
        return try {
            val direct = network.route(listOf(start, target)).geometry
            benches.mapNotNull { bench ->
                val onDirect = passing(direct, bench.location)
                val heading = if (onDirect != null && onDirect.offMeters <= config.passingMeters) onDirect.headingDegrees
                else passing(network.route(listOf(start, bench.location, target)).geometry, bench.location)?.headingDegrees
                heading?.let { bench.key to it }
            }.toMap()
        } catch (e: RoadNetworkUnavailableException) {
            log.warn("Travel headings not available ({}) — judging bench directions by line of sight", e.message)
            emptyMap()
        }
    }

    override fun route(points: List<LatLon>): List<LatLon>? = try {
        network.route(points).geometry
    } catch (e: RoadNetworkUnavailableException) {
        log.warn("No road route for the map ({})", e.message)
        null
    }

    /** Bench -> target, from the cache where possible (public points only). */
    private fun legsToTarget(candidates: List<Waypoint>, target: LatLon): Map<Int, RouteEstimate> {
        val locations = candidates.map { it.location }
        val cached = cache.find(config.profile, locations, target)
        val missing = locations.indices.filter { it !in cached }
        if (missing.isEmpty()) return cached

        val matrix = network.table(missing.map { locations[it] }, listOf(target))
        val computed = missing.withIndex().mapNotNull { (row, index) -> matrix[row, 0]?.let { index to it } }.toMap()
        cache.store(config.profile, computed.map { (index, estimate) -> RouteLeg(locations[index], target, estimate) })
        return cached + computed
    }
}
