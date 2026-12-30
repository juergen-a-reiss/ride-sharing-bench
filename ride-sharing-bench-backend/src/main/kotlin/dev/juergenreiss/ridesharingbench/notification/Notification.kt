// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.notification

import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.mapping.Document
import java.time.Instant

const val NOTIFICATION_COLLECTION = "notifications"

/**
 * A message to one user. The text is rendered by the app (in the user's language) from
 * [type] and [params]; the server stays language-neutral. Expires automatically (TTL index).
 */
@Document(NOTIFICATION_COLLECTION)
data class Notification(
    @Id val id: String? = null,
    val userId: String,
    val type: NotificationType,
    val tripId: String,
    /** e.g. benchName, passengerName, eta (ISO-8601) — see NotificationType. */
    val params: Map<String, String>,
    val createdAt: Instant,
    val readAt: Instant? = null,
)

enum class NotificationType {
    /** To the driver: a passenger accepted (params: passengerName, benchName, targetName, eta, acceptanceId). */
    PASSENGER_ACCEPTED,

    /** To the driver: a passenger withdrew (params: passengerName, benchName, eta, othersWaiting). */
    PASSENGER_CANCELLED,

    /** To the passenger: the driver confirmed (params: driverName, benchName, eta, passengersAtBench). */
    ACCEPTANCE_CONFIRMED,

    /** To the passenger: the driver can't pick them up (params: driverName, benchName). */
    ACCEPTANCE_REJECTED,

    /** To the passengers: the driver cancelled the whole trip (params: driverName, benchName, eta). */
    TRIP_CANCELLED,

    /**
     * To the passenger: a new offer fits one of their ride requests (params: driverName,
     * benchName, eta, targetName = the request's, tripTargetName, requestId).
     */
    RIDE_REQUEST_MATCHED,
}
