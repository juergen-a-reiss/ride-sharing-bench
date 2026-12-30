// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.notification

import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.index.Index
import org.springframework.stereotype.Component
import java.time.Duration

/** Notifications are short-lived: deleted by MongoDB 30 days after creation. */
val NOTIFICATION_RETENTION: Duration = Duration.ofDays(30)

@Component
class NotificationIndexes(private val mongo: MongoTemplate) : ApplicationRunner {
    override fun run(args: ApplicationArguments) {
        val ops = mongo.indexOps(Notification::class.java)
        ops.createIndex(Index().on("userId", Sort.Direction.ASC).on("createdAt", Sort.Direction.DESC).named("userId_createdAt"))
        ops.createIndex(Index().on("createdAt", Sort.Direction.ASC).expire(NOTIFICATION_RETENTION).named("createdAt_ttl"))
    }
}
