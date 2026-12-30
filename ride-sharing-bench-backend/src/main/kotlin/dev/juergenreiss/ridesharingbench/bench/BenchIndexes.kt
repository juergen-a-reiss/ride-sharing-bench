// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.index.GeoSpatialIndexType
import org.springframework.data.mongodb.core.index.GeospatialIndex
import org.springframework.data.mongodb.core.index.Index
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Component

/**
 * Creates the collection's indexes explicitly and idempotently at startup instead of
 * relying on Spring Data's auto-index-creation (off by default, and not recommended in
 * production). Every query the API issues must be backed by one of these.
 */
@Component
class BenchIndexes(private val mongo: MongoTemplate) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(BenchIndexes::class.java)

    override fun run(args: ApplicationArguments) {
        val ops = mongo.indexOps(Bench::class.java)
        // Future "benches near me" queries ($near / $geoWithin).
        ops.createIndex(GeospatialIndex("location").typed(GeoSpatialIndexType.GEO_2DSPHERE).named("location_2dsphere"))
        // List filtered by status, sorted by name.
        ops.createIndex(Index().on("status", Sort.Direction.ASC).on("name", Sort.Direction.ASC).named("status_name"))
        ops.createIndex(Index().on("name", Sort.Direction.ASC).named("name"))
        // Coming queries like "benches that bring me to <place>".
        ops.createIndex(Index().on("targets.id", Sort.Direction.ASC).named("targets_id"))
        log.info("Ensured indexes on collection '{}'", BENCH_COLLECTION)
        // Benches stored before there were types were all entered as real Mitfahrbänke.
        val untyped = mongo.updateMulti(
            Query(Criteria.where("type").exists(false)), Update().set("type", BenchType.BENCH), Bench::class.java,
        ).modifiedCount
        if (untyped > 0) log.info("Set type {} on {} benches stored without a type", BenchType.BENCH, untyped)
    }
}
