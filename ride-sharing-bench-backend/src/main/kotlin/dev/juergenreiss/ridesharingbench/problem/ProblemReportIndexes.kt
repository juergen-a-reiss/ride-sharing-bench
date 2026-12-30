// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.problem

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.index.Index
import org.springframework.stereotype.Component

/** Reports expire (TTL on createdAt — they may contain a home location); the index also sorts the list. */
@Component
class ProblemReportIndexes(private val mongo: MongoTemplate, private val properties: RideSharingBenchProperties) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        val ops = mongo.indexOps(ProblemReport::class.java)
        val retention = properties.problemReports.retention
        val existing = ops.indexInfo.firstOrNull { it.name == "createdAt_ttl" }
        if (existing != null && existing.expireAfter.orElse(null) != retention) ops.dropIndex("createdAt_ttl") // retention changed
        ops.createIndex(Index().on("createdAt", Sort.Direction.ASC).expire(retention).named("createdAt_ttl"))
    }
}
