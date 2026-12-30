// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.trip

import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.index.Index
import org.springframework.stereotype.Component

@Component
class TripIndexes(private val mongo: MongoTemplate) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(TripIndexes::class.java)

    override fun run(args: ApplicationArguments) {
        val ops = mongo.indexOps(Trip::class.java)
        // Offers at a bench: stops $elemMatch {benchId, eta >= ...}.
        ops.createIndex(Index().on("stops.benchId", Sort.Direction.ASC).on("stops.eta", Sort.Direction.ASC).named("stops_bench_eta"))
        // A driver's trips.
        ops.createIndex(Index().on("createdBy", Sort.Direction.ASC).on("departureAt", Sort.Direction.ASC).named("createdBy_departureAt"))
        // A passenger's accepted trips.
        ops.createIndex(Index().on("passengers.userId", Sort.Direction.ASC).on("departureAt", Sort.Direction.ASC).named("passengers_departureAt"))
        // Coming: matching passenger requests ("to <place>") with offers.
        ops.createIndex(Index().on("target.id", Sort.Direction.ASC).on("departureAt", Sort.Direction.ASC).named("target_departureAt"))
        log.info("Ensured indexes on collection '{}'", TRIP_COLLECTION)
    }
}
