// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.routing

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.ssl.SslBundles
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.index.Index
import org.springframework.web.client.RestClient

/** The RoutePlanner for `ride-sharing-bench.routing.strategy`: "corridor" (default) or "osrm". */
@Configuration
class RoutingConfig {

    private val log = LoggerFactory.getLogger(RoutingConfig::class.java)

    @Bean
    fun routePlanner(
        properties: RideSharingBenchProperties,
        mongo: MongoTemplate,
        restClient: RestClient.Builder,
        sslBundles: ObjectProvider<SslBundles>,
    ): RoutePlanner {
        val corridor = CorridorRoutePlanner(properties)
        return when (val strategy = properties.routing.strategy) {
            CORRIDOR_STRATEGY -> corridor
            OSRM_STRATEGY -> {
                val osrm = properties.routing.osrm
                log.info("Road routing with OSRM at {} (fallback: {})", osrm.url, if (osrm.fallbackToCorridor) CORRIDOR_STRATEGY else "none")
                OsrmRoutePlanner(
                    OsrmClient(restClient, properties, sslBundles.ifAvailable),
                    MongoRouteLegCache(mongo),
                    corridor.takeIf { osrm.fallbackToCorridor },
                    properties,
                )
            }
            else -> error("Unknown ride-sharing-bench.routing.strategy '$strategy' (known: $CORRIDOR_STRATEGY, $OSRM_STRATEGY)")
        }
    }

    /** Cached routes expire, so new OSM data takes effect (TTL index on createdAt). */
    @Bean
    fun routeLegIndexes(mongo: MongoTemplate, properties: RideSharingBenchProperties) = ApplicationRunner { _: ApplicationArguments ->
        val ops = mongo.indexOps(CachedRouteLeg::class.java)
        val ttl = properties.routing.osrm.cacheTtl
        val existing = ops.indexInfo.firstOrNull { it.name == "createdAt_ttl" }
        if (existing != null && existing.expireAfter.orElse(null) != ttl) ops.dropIndex("createdAt_ttl") // TTL changed
        ops.createIndex(Index().on("createdAt", Sort.Direction.ASC).expire(ttl).named("createdAt_ttl"))
    }
}
