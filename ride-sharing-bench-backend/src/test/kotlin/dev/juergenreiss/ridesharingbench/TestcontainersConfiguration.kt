// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.testcontainers.mongodb.MongoDBContainer

// Spring manages the container's lifecycle; @ServiceConnection points Spring Data at it.
// MongoDBContainer runs a single-node replica set, like production.
@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

    // 7.0 because of the kernel issue described in docker-compose.yaml.
    @Bean
    @ServiceConnection
    fun mongoDbContainer(): MongoDBContainer = MongoDBContainer("mongo:7.0")
}
