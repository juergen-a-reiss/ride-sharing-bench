// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.index.GeoSpatialIndexType
import org.springframework.data.mongodb.core.index.GeospatialIndex
import org.springframework.stereotype.Component

/** Explicit, idempotent index creation for the place catalogue (see BenchIndexes). */
@Component
class PlaceIndexes(private val mongo: MongoTemplate) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        mongo.indexOps(Place::class.java)
            .createIndex(GeospatialIndex("location").typed(GeoSpatialIndexType.GEO_2DSPHERE).named("location_2dsphere"))
    }
}
