// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.bench

import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.mongodb.repository.MongoRepository

interface BenchRepository : MongoRepository<Bench, String> {
    fun findByStatus(status: BenchStatus, pageable: Pageable): Page<Bench>
}
