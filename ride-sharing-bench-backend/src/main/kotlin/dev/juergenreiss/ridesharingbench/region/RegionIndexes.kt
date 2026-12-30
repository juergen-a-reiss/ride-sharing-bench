// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.index.Index
import org.springframework.stereotype.Component

/** Cached outlines expire, so changed boundaries arrive eventually. */
@Component
class RegionIndexes(private val mongo: MongoTemplate) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        mongo.indexOps(CachedRegion::class.java).createIndex(
            Index().on("fetchedAt", Sort.Direction.ASC).expire(RegionService.CACHE_TTL).named("fetchedAt_ttl"),
        )
    }
}
