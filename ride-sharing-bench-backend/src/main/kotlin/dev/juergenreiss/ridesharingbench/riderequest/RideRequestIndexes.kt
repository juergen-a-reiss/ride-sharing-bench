// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.riderequest

import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.index.Index
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class RideRequestIndexes(private val mongo: MongoTemplate) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        val ops = mongo.indexOps(RideRequest::class.java)
        // A passenger's open requests.
        ops.createIndex(Index().on("userId", Sort.Direction.ASC).on("to", Sort.Direction.ASC).named("userId_to"))
        // Requests a new offer serves: benchId, from <= eta <= to.
        ops.createIndex(Index().on("benchId", Sort.Direction.ASC).on("from", Sort.Direction.ASC).named("benchId_from"))
        // Gone a day after the window.
        ops.createIndex(Index().on("to", Sort.Direction.ASC).expire(Duration.ofDays(1)).named("to_ttl"))
    }
}
