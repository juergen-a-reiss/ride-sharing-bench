// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import dev.juergenreiss.ridesharingbench.common.bearingDegrees
import kotlin.math.cos
import kotlin.math.hypot

/** How a route passes a point: its distance from the route and the travel heading there. */
data class Passing(val offMeters: Double, val headingDegrees: Double)

/** Half the stretch of road the heading is measured over (before and after the closest point). */
private const val HEADING_WINDOW_METERS = 75.0

/**
 * Where the route [line] comes closest to [point], and which way it runs there: the
 * bearing from [HEADING_WINDOW_METERS] before to as far after the closest point, so a
 * kink in the road's geometry doesn't decide. Null for a route without length.
 */
fun passing(line: List<LatLon>, point: LatLon): Passing? {
    if (line.size < 2) return null
    // Local plane around the point (meters) — routes are short, the error is negligible.
    val metersPerDegreeLon = 111_320.0 * cos(Math.toRadians(point.latitude))
    fun x(p: LatLon) = (p.longitude - point.longitude) * metersPerDegreeLon
    fun y(p: LatLon) = (p.latitude - point.latitude) * 110_540.0

    var best = -1
    var bestT = 0.0
    var bestDistance = Double.MAX_VALUE
    for (i in 0 until line.size - 1) {
        val ax = x(line[i]); val ay = y(line[i])
        val dx = x(line[i + 1]) - ax; val dy = y(line[i + 1]) - ay
        val lengthSquared = dx * dx + dy * dy
        val t = if (lengthSquared == 0.0) 0.0 else ((-ax * dx - ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
        val distance = hypot(ax + t * dx, ay + t * dy)
        if (distance < bestDistance) {
            best = i; bestT = t; bestDistance = distance
        }
    }
    val a = line[best]
    val b = line[best + 1]
    val closest = LatLon(a.latitude + bestT * (b.latitude - a.latitude), a.longitude + bestT * (b.longitude - a.longitude))

    // Walk back from the closest point (via a, best-1, ...) and forward (via b, best+2, ...).
    // Stops exactly HEADING_WINDOW_METERS along (or at the route's end).
    fun walk(from: LatLon, vertices: Sequence<LatLon>): LatLon {
        var left = HEADING_WINDOW_METERS
        var current = from
        for (vertex in vertices) {
            val step = current.distanceTo(vertex)
            if (step >= left) {
                val t = left / step
                return LatLon(current.latitude + t * (vertex.latitude - current.latitude), current.longitude + t * (vertex.longitude - current.longitude))
            }
            left -= step
            current = vertex
        }
        return current
    }
    val before = walk(closest, (best downTo 0).asSequence().map { line[it] })
    val after = walk(closest, (best + 1 until line.size).asSequence().map { line[it] })
    if (before == after) return null
    return Passing(bestDistance, bearingDegrees(before.latitude, before.longitude, after.latitude, after.longitude))
}
