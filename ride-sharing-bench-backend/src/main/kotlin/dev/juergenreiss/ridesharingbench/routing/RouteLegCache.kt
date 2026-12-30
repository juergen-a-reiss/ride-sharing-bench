// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.BulkOperations
import org.springframework.data.mongodb.core.FindAndReplaceOptions
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import java.time.Instant
import java.util.Locale

const val ROUTE_LEG_COLLECTION = "route_legs"

/** A road route between two points, as computed by a routing engine. */
data class RouteLeg(val from: LatLon, val to: LatLon, val estimate: RouteEstimate)

/**
 * Remembers road routes between PUBLIC points only (benches, catalogue places) — never
 * anything involving a driver's start, which may be their home: a stored distance from
 * a point to many benches would give that point away.
 */
interface RouteLegCache {
    /** The cached estimates for [from] -> [to], by index into [from]. */
    fun find(profile: String, from: List<LatLon>, to: LatLon): Map<Int, RouteEstimate>

    fun store(profile: String, legs: List<RouteLeg>)
}

@Document(ROUTE_LEG_COLLECTION)
data class CachedRouteLeg(
    /** profile|from|to, coordinates with 5 decimals (~1 m). */
    @Id val id: String,
    val distanceMeters: Int,
    val durationSeconds: Int,
    /** TTL index: cached routes expire (new OSM data, changed roads). */
    val createdAt: Instant,
)

class MongoRouteLegCache(private val mongo: MongoTemplate) : RouteLegCache {

    override fun find(profile: String, from: List<LatLon>, to: LatLon): Map<Int, RouteEstimate> {
        if (from.isEmpty()) return emptyMap()
        val ids = from.map { key(profile, it, to) }
        val found = mongo.find(Query(Criteria.where("_id").`in`(ids)), CachedRouteLeg::class.java).associateBy { it.id }
        return ids.withIndex().mapNotNull { (index, id) ->
            found[id]?.let { index to RouteEstimate(it.distanceMeters, it.durationSeconds) }
        }.toMap()
    }

    override fun store(profile: String, legs: List<RouteLeg>) {
        if (legs.isEmpty()) return
        val now = Instant.now()
        val bulk = mongo.bulkOps(BulkOperations.BulkMode.UNORDERED, CachedRouteLeg::class.java)
        legs.forEach { leg ->
            val id = key(profile, leg.from, leg.to)
            bulk.replaceOne(
                Query(Criteria.where("_id").`is`(id)),
                CachedRouteLeg(id, leg.estimate.distanceMeters, leg.estimate.durationSeconds, now),
                FindAndReplaceOptions.options().upsert(),
            )
        }
        bulk.execute()
    }

    private fun key(profile: String, from: LatLon, to: LatLon) = "$profile|${point(from)}|${point(to)}"

    private fun point(p: LatLon) = String.format(Locale.ROOT, "%.5f,%.5f", p.latitude, p.longitude)
}
