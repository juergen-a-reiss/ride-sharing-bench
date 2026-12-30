// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.junit.jupiter.api.Test
import kotlin.math.roundToInt
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class OsrmRoutePlannerTest {

    private val start = LatLon(50.0, 10.0)
    private val target = LatLon(50.0, 10.2)

    /**
     * Fake road network: road distance = line of sight x 1.2, except where [roads]
     * defines a leg explicitly; 15 m/s. Points in [offRoad] are 5 km from any road.
     */
    private class FakeNetwork(
        val roads: Map<Pair<LatLon, LatLon>, Int> = emptyMap(),
        val offRoad: Set<LatLon> = emptySet(),
    ) : RoadNetwork {
        val requests = mutableListOf<Pair<List<LatLon>, List<LatLon>>>()
        val routeRequests = mutableListOf<List<LatLon>>()
        var down = false

        /** Straight lines between the points, subdivided every ~100 m like a road's geometry. */
        override fun route(points: List<LatLon>): RoadRoute {
            if (down) throw RoadNetworkUnavailableException("connection refused")
            routeRequests += points
            val geometry = points.zipWithNext().flatMap { (a, b) ->
                val parts = maxOf(1, (a.distanceTo(b) / 100).toInt())
                (0 until parts).map { i ->
                    val t = i.toDouble() / parts
                    LatLon(a.latitude + t * (b.latitude - a.latitude), a.longitude + t * (b.longitude - a.longitude))
                }
            } + points.last()
            val meters = points.zipWithNext().sumOf { (a, b) -> a.distanceTo(b) }.roundToInt()
            return RoadRoute(geometry, RouteEstimate(meters, meters / 15))
        }

        override fun table(sources: List<LatLon>, destinations: List<LatLon>): RouteMatrix {
            if (down) throw RoadNetworkUnavailableException("connection refused")
            requests += sources to destinations
            val legs = sources.map { s ->
                destinations.map { d ->
                    val meters = roads[s to d] ?: (s.distanceTo(d) * 1.2).roundToInt()
                    RouteEstimate(meters, meters / 15)
                }
            }
            fun snap(points: List<LatLon>) = points.map { if (it in offRoad) 5_000.0 else 3.0 }
            return RouteMatrix(legs, snap(sources), snap(destinations))
        }
    }

    private class MemoryCache : RouteLegCache {
        val legs = mutableMapOf<Pair<LatLon, LatLon>, RouteEstimate>()
        override fun find(profile: String, from: List<LatLon>, to: LatLon) =
            from.withIndex().mapNotNull { (i, p) -> legs[p to to]?.let { i to it } }.toMap()
        override fun store(profile: String, legs: List<RouteLeg>) = legs.forEach { this.legs[it.from to it.to] = it.estimate }
    }

    private val properties = RideSharingBenchProperties()

    private fun planner(network: RoadNetwork, cache: RouteLegCache = MemoryCache(), fallback: RoutePlanner? = CorridorRoutePlanner(properties)) =
        OsrmRoutePlanner(network, cache, fallback, properties)

    @Test
    fun `benches within 1000 m of road detour are on the way, with OSRM's times, in driving order`() {
        val late = LatLon(50.0, 10.15)
        val early = LatLon(50.0005, 10.05)
        val acrossTheRiver = LatLon(50.001, 10.1) // close in line of sight, but the bridge is far
        val network = FakeNetwork(roads = mapOf((start to acrossTheRiver) to 15_000))

        val plan = planner(network).plan(
            start, target,
            listOf(Waypoint("late", late), Waypoint("early", early), Waypoint("river", acrossTheRiver)),
        )

        assertEquals(OSRM_STRATEGY, plan.strategy)
        assertEquals(listOf("early", "late"), plan.onRoute.map { it.key })
        val direct = (start.distanceTo(target) * 1.2).roundToInt()
        assertEquals(direct, plan.direct.distanceMeters)
        assertEquals(direct / 15, plan.direct.durationSeconds)
        assertEquals((start.distanceTo(early) * 1.2).roundToInt() / 15, plan.onRoute[0].fromStart.durationSeconds)
    }

    @Test
    fun `bench to target legs come from the cache, the start's legs are never stored`() {
        val network = FakeNetwork()
        val cache = MemoryCache()
        val benches = listOf(Waypoint("a", LatLon(50.0, 10.05)), Waypoint("b", LatLon(50.0, 10.1)))
        val planner = planner(network, cache)

        planner.plan(start, target, benches)
        assertEquals(2, network.requests.size) // live start legs + the missing bench legs

        network.requests.clear()
        val otherStart = LatLon(49.99, 9.99)
        planner.plan(otherStart, target, benches)
        assertEquals(1, network.requests.size, "the bench -> target legs must come from the cache")

        assertEquals(benches.map { it.location to target }.toSet(), cache.legs.keys)
        assertTrue(cache.legs.keys.none { it.first == start || it.second == start || it.first == otherStart })
    }

    @Test
    fun `falls back to the corridor when OSRM is down or the trip is outside its data`() {
        val down = FakeNetwork().apply { this.down = true }
        assertEquals(CORRIDOR_STRATEGY, planner(down).plan(start, target, emptyList()).strategy)

        val outside = FakeNetwork(offRoad = setOf(target))
        assertEquals(CORRIDOR_STRATEGY, planner(outside).plan(start, target, emptyList()).strategy)

        assertFailsWith<RoadNetworkUnavailableException> { planner(down, fallback = null).plan(start, target, emptyList()) }
    }

    @Test
    fun `benches outside the road data are skipped`() {
        val lost = LatLon(50.0, 10.1)
        val plan = planner(FakeNetwork(offRoad = setOf(lost))).plan(start, target, listOf(Waypoint("lost", lost)))
        assertEquals(OSRM_STRATEGY, plan.strategy)
        assertTrue(plan.onRoute.isEmpty())
    }

    @Test
    fun `search area is wider than the corridor's`() {
        val corridor = CorridorRoutePlanner(properties).searchArea(start, target)
        val osrm = planner(FakeNetwork()).searchArea(start, target)
        assertTrue(osrm.radiusMeters > corridor.radiusMeters)
    }

    @Test
    fun `travel heading where the direct route passes a bench, else where the route via the bench does`() {
        // start (50.0, 10.0) -> target (50.0, 10.2): due east.
        val beside = LatLon(50.0003, 10.05) // ~33 m north of the direct route
        val detour = LatLon(50.006, 10.1) // ~670 m north: the route via it heads east-north-east there... and back
        val network = FakeNetwork()

        val headings = planner(network).travelHeadings(start, target, listOf(Waypoint("beside", beside), Waypoint("detour", detour)))

        assertEquals(90.0, headings.getValue("beside"), 1.0)
        // Via the detour bench: arriving north-east, leaving south-east — east on average.
        assertEquals(90.0, headings.getValue("detour"), 5.0)
        assertEquals(listOf(listOf(start, target), listOf(start, detour, target)), network.routeRequests)
    }

    @Test
    fun `without OSRM there are no travel headings and no route for the map`() {
        val network = FakeNetwork().apply { down = true }
        val planner = planner(network)
        assertTrue(planner.travelHeadings(start, target, listOf(Waypoint("b", LatLon(50.0, 10.1)))).isEmpty())
        assertEquals(null, planner.route(listOf(start, target)))
        assertTrue(CorridorRoutePlanner(properties).travelHeadings(start, target, listOf(Waypoint("b", LatLon(50.0, 10.1)))).isEmpty())
    }
}
