// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.notification

import org.slf4j.LoggerFactory
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val MAX_LISTED = 50

/**
 * Delivers notifications. For now an inbox the app polls (and turns into local
 * notifications on the phone); real push (FCM / APNs) will be a further channel here,
 * so callers don't change.
 */
@Service
class NotificationService(private val mongo: MongoTemplate) {

    private val log = LoggerFactory.getLogger(NotificationService::class.java)

    fun notify(userId: String, type: NotificationType, tripId: String, params: Map<String, String>) {
        mongo.insert(Notification(userId = userId, type = type, tripId = tripId, params = params, createdAt = now()))
        log.info("Notification {} for trip {}", type, tripId)
    }

    /** The user's notifications, newest first; with [since] only newer ones. */
    fun inbox(userId: String, since: Instant?): List<Notification> {
        val criteria = Criteria.where("userId").`is`(userId)
        if (since != null) criteria.and("createdAt").gt(since)
        return mongo.find(Query(criteria).with(Sort.by(Sort.Direction.DESC, "createdAt")).limit(MAX_LISTED), Notification::class.java)
    }

    fun markAllRead(userId: String) {
        mongo.updateMulti(
            Query(Criteria.where("userId").`is`(userId).and("readAt").`is`(null)),
            Update().set("readAt", now()),
            Notification::class.java,
        )
    }

    private fun now() = Instant.now().truncatedTo(ChronoUnit.MILLIS)
}
