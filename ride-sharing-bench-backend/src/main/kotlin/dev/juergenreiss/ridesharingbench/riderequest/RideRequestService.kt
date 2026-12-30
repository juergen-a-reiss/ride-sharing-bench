// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.riderequest

import dev.juergenreiss.ridesharingbench.bench.Bench
import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import dev.juergenreiss.ridesharingbench.notification.NotificationService
import dev.juergenreiss.ridesharingbench.notification.NotificationType
import dev.juergenreiss.ridesharingbench.trip.Trip
import dev.juergenreiss.ridesharingbench.trip.TripStatus
import dev.juergenreiss.ridesharingbench.trip.rejectedCriteria
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/** Open requests per passenger — plenty for "today and tomorrow, there and back". */
const val MAX_OPEN_RIDE_REQUESTS = 20

/** An offer still counts a little after its expected arrival at the bench (as in TripService). */
private val OFFER_GRACE = Duration.ofMinutes(10)

@Service
class RideRequestService(
    private val mongo: MongoTemplate,
    private val notifications: NotificationService,
    properties: RideSharingBenchProperties,
) {
    private val log = LoggerFactory.getLogger(RideRequestService::class.java)
    private val config = properties.trips

    fun create(request: RideRequestRequest, userId: String): RideRequestResponse {
        val now = Instant.now()
        val time = request.time!!.truncatedTo(ChronoUnit.SECONDS)
        val window = Duration.ofMinutes(request.windowMinutes!!.toLong())
        if (window > config.maxSearchWindow) throw badRequest("The time window is too large")
        if (time.plus(window).isBefore(now)) throw badRequest("The requested time is over")
        if (time.isAfter(now.plus(config.maxAdvance))) throw badRequest("At most ${config.maxAdvance.toDays()} days ahead")
        val bench = mongo.findById(request.benchId!!, Bench::class.java)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Bench ${request.benchId} not found")
        val target = bench.targets.firstOrNull { it.id == request.targetId }
            ?: throw badRequest("'${request.targetId}' is not a target of bench ${request.benchId}")
        if (mongo.count(open(userId, now), RideRequest::class.java) >= MAX_OPEN_RIDE_REQUESTS) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "At most $MAX_OPEN_RIDE_REQUESTS open requests — delete one first")
        }
        val saved = mongo.insert(
            RideRequest(
                userId = userId,
                benchId = bench.id!!,
                benchName = bench.name,
                targetId = target.id,
                targetName = target.parentName?.let { "${target.name} ($it)" } ?: target.name,
                time = time,
                windowMinutes = request.windowMinutes,
                from = time.minus(window),
                to = time.plus(window),
                createdAt = now.truncatedTo(ChronoUnit.MILLIS),
            )
        )
        log.info("Ride request {} at bench {}", saved.id, saved.benchId)
        return saved.response()
    }

    /** The caller's requests whose window isn't over, soonest first. */
    fun findMine(userId: String): List<RideRequestResponse> =
        mongo.find(open(userId, Instant.now()).with(Sort.by("time")), RideRequest::class.java).map { it.response() }

    fun delete(id: String, userId: String) {
        val removed = mongo.remove(Query(Criteria.where("_id").`is`(id).and("userId").`is`(userId)), RideRequest::class.java)
        // Someone else's request looks the same as a missing one.
        if (removed.deletedCount == 0L) throw ResponseStatusException(HttpStatus.NOT_FOUND, "Ride request $id not found")
    }

    /** A trip was offered: tell every passenger whose request it serves (one notification per request). */
    fun notifyMatches(trip: Trip) {
        val matches = trip.stops.flatMap { stop ->
            mongo.find(
                Query(
                    Criteria.where("benchId").`is`(stop.benchId)
                        .and("from").lte(stop.eta)
                        .and("to").gte(stop.eta)
                        .and("userId").ne(trip.createdBy)
                ),
                RideRequest::class.java,
            ).map { it to stop }
        }
        for ((request, stop) in matches) {
            notifications.notify(
                request.userId, NotificationType.RIDE_REQUEST_MATCHED, trip.id!!,
                mapOf(
                    "driverName" to trip.driverName, "benchName" to stop.benchName, "targetName" to request.targetName,
                    "tripTargetName" to trip.target.name, "eta" to stop.eta.toString(), "requestId" to request.id!!,
                ),
            )
        }
        if (matches.isNotEmpty()) log.info("Trip {} matches {} ride requests", trip.id, matches.size)
    }

    private fun open(userId: String, now: Instant) = Query(Criteria.where("userId").`is`(userId).and("to").gte(now))

    private fun RideRequest.response(): RideRequestResponse {
        val earliest = maxOf(from, Instant.now().minus(OFFER_GRACE))
        val offers = mongo.count(
            Query(
                Criteria.where("status").`is`(TripStatus.OFFERED)
                    .and("createdBy").ne(userId)
                    .and("passengers").not().elemMatch(rejectedCriteria(userId)) // hidden from them
                    .and("stops").elemMatch(Criteria.where("benchId").`is`(benchId).and("eta").gte(earliest).lte(to))
            ),
            Trip::class.java,
        )
        return RideRequestResponse(id!!, benchId, benchName, targetId, targetName, time, windowMinutes, from, to, offers.toInt(), createdAt)
    }

    private fun badRequest(message: String) = ResponseStatusException(HttpStatus.BAD_REQUEST, message)
}
