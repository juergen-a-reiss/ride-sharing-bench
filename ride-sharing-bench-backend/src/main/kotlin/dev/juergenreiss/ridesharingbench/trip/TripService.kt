// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.trip

import dev.juergenreiss.ridesharingbench.bench.Bench
import dev.juergenreiss.ridesharingbench.bench.BenchStatus
import dev.juergenreiss.ridesharingbench.bench.Target
import dev.juergenreiss.ridesharingbench.bench.servesTrip
import dev.juergenreiss.ridesharingbench.bench.GeoPointDto
import dev.juergenreiss.ridesharingbench.common.CurrentUser
import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import dev.juergenreiss.ridesharingbench.notification.NotificationService
import dev.juergenreiss.ridesharingbench.notification.NotificationType
import dev.juergenreiss.ridesharingbench.config.SYSTEM_AUDITOR
import dev.juergenreiss.ridesharingbench.place.PlaceDirectory
import dev.juergenreiss.ridesharingbench.riderequest.RideRequestService
import dev.juergenreiss.ridesharingbench.routing.LatLon
import dev.juergenreiss.ridesharingbench.routing.RoutePlan
import dev.juergenreiss.ridesharingbench.routing.RoutePlanner
import dev.juergenreiss.ridesharingbench.routing.Waypoint
import org.slf4j.LoggerFactory
import org.springframework.dao.OptimisticLockingFailureException
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.geo.GeoJsonPoint
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Upper bound for list endpoints; trips are short-lived, so a page is plenty. */
private const val MAX_TRIPS_LISTED = 100

/** An offer stays visible at a bench a little after the expected arrival (drivers are late). */
private val OFFER_GRACE = Duration.ofMinutes(10)

@Service
class TripService(
    private val mongo: MongoTemplate,
    private val places: PlaceDirectory,
    private val planner: RoutePlanner,
    private val notifications: NotificationService,
    private val pseudonyms: DriverPseudonyms,
    private val rideRequests: RideRequestService,
    properties: RideSharingBenchProperties,
) {
    private val log = LoggerFactory.getLogger(TripService::class.java)
    private val config = properties.trips
    private val directionTolerance = properties.benches.directionToleranceDegrees
    private val travelHeadingTolerance = properties.benches.travelHeadingToleranceDegrees

    private class Calculation(
        val start: LatLon,
        val target: Target,
        val departureAt: Instant,
        val plan: RoutePlan,
        val stops: List<TripStop>,
        val ignoredStops: List<TripStop>,
    )

    fun preview(request: TripRequest): TripPreviewResponse {
        val calc = calculate(request)
        return TripPreviewResponse(
            target = calc.target.toTripTarget(),
            departureAt = calc.departureAt,
            expectedArrivalAt = calc.departureAt.plusSeconds(calc.plan.direct.durationSeconds.toLong()),
            distanceMeters = calc.plan.direct.distanceMeters,
            expectedDurationSeconds = calc.plan.direct.durationSeconds,
            routing = calc.plan.strategy,
            stops = calc.stops.map { it.toResponse() },
            ignoredStops = calc.ignoredStops.map { it.toResponse() },
            route = roadRoute(calc)?.map { GeoPointDto(it.latitude, it.longitude) },
        )
    }

    /**
     * The road route start -> stops -> target for the driver's map — only when the plan
     * came from the road network (not after a fallback). Never stored: it begins at the start.
     */
    private fun roadRoute(calc: Calculation): List<LatLon>? {
        if (calc.plan.strategy != planner.strategy) return null
        val target = LatLon(calc.target.location.y, calc.target.location.x)
        return planner.route(listOf(calc.start) + calc.stops.map { LatLon(it.location.y, it.location.x) } + target)
    }

    fun offer(request: TripRequest, driver: CurrentUser?): TripResponse {
        val calc = calculate(request)
        val trip = mongo.insert(
            Trip(
                target = calc.target,
                driverName = driver?.displayName ?: SYSTEM_AUDITOR,
                departureAt = calc.departureAt,
                arrivalAt = calc.departureAt.plusSeconds(calc.plan.direct.durationSeconds.toLong()),
                distanceMeters = calc.plan.direct.distanceMeters,
                durationSeconds = calc.plan.direct.durationSeconds,
                routing = calc.plan.strategy,
                stops = calc.stops,
            )
        )
        log.info("Trip {} to '{}' offered at {} benches", trip.id, trip.target.name, trip.stops.size)
        rideRequests.notifyMatches(trip)
        return trip.response(driver?.id)
    }

    /** A passenger the driver rejected doesn't see the trip any more. */
    fun findById(id: String, viewerId: String?): TripResponse = loadVisible(id, viewerId).response(viewerId)

    /** The caller's open trips as a driver that haven't arrived yet (and the last hour's), soonest first. */
    fun findMine(userId: String): List<TripResponse> {
        val query = Query(
            Criteria.where("createdBy").`is`(userId)
                .and("status").`is`(TripStatus.OFFERED)
                .and("arrivalAt").gte(Instant.now().minus(Duration.ofHours(1)))
        ).with(Sort.by("departureAt")).limit(MAX_TRIPS_LISTED)
        return mongo.find(query, Trip::class.java).map { it.response(userId) }
    }

    /** The trips the caller accepted as a passenger (also cancelled ones, not those that rejected them), soonest first. */
    fun findAccepted(userId: String): List<TripResponse> {
        val query = Query(
            Criteria.where("passengers").elemMatch(
                Criteria.where("userId").`is`(userId).and("status").ne(AcceptanceStatus.REJECTED)
            ).and("arrivalAt").gte(Instant.now().minus(Duration.ofHours(1)))
        ).with(Sort.by("departureAt")).limit(MAX_TRIPS_LISTED)
        return mongo.find(query, Trip::class.java).map { it.response(userId) }
    }

    /**
     * Offers a passenger at this bench can still catch, soonest first. With [from] / [to]:
     * only those arriving at the bench in that window (the passenger's requested time +/- x).
     */
    fun findAtBench(benchId: String, from: Instant?, to: Instant?, viewerId: String?): List<TripResponse> {
        val earliest = Instant.now().minus(OFFER_GRACE)
        if (from != null && to != null) {
            if (to.isBefore(from)) throw ResponseStatusException(HttpStatus.BAD_REQUEST, "to must not be before from")
            if (Duration.between(from, to) > config.maxSearchWindow.multipliedBy(2)) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "The time window is too large")
            }
        }
        val eta = Criteria.where("eta").gte(maxOf(earliest, from ?: earliest))
        if (to != null) eta.lte(to)
        val criteria = Criteria.where("status").`is`(TripStatus.OFFERED)
            .and("stops").elemMatch(Criteria.where("benchId").`is`(benchId).andOperator(eta))
        if (viewerId != null) criteria.and("passengers").not().elemMatch(rejectedCriteria(viewerId))
        val query = Query(criteria).with(Sort.by("departureAt")).limit(MAX_TRIPS_LISTED)
        return mongo.find(query, Trip::class.java).map { it.response(viewerId, benchId) }
    }

    /** The driver cancels the whole trip; every waiting passenger is told. */
    fun cancel(id: String, userId: String?) {
        val trip = load(id)
        if (trip.createdBy != (userId ?: SYSTEM_AUDITOR)) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only the driver can cancel trip $id")
        }
        if (trip.status == TripStatus.CANCELLED) return
        trip.status = TripStatus.CANCELLED
        try {
            mongo.save(trip)
        } catch (_: OptimisticLockingFailureException) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Trip $id was modified meanwhile — try again")
        }
        trip.passengers.filter { it.status.isActive }.forEach { passenger ->
            val stop = trip.stop(passenger.benchId)
            notifications.notify(
                passenger.userId, NotificationType.TRIP_CANCELLED, id,
                mapOf("driverName" to trip.driverName, "benchName" to (stop?.benchName ?: ""), "eta" to (stop?.eta ?: trip.arrivalAt).toString()),
            )
        }
        log.info("Trip {} cancelled", id)
    }

    /** Counts a passenger looking at the offer. Atomic, no version bump (not a change of the offer). */
    fun countView(id: String) {
        val result = mongo.updateFirst(Query(Criteria.where("_id").`is`(id)), Update().inc("views", 1), Trip::class.java)
        if (result.matchedCount == 0L) throw notFound(id)
    }

    /**
     * A passenger accepts the offer, waiting at [benchId] and wanting to go to [targetId]
     * (one of the bench's targets — it needn't match the trip's target; the passenger
     * decides whether the trip helps). The driver is notified and confirms or rejects.
     */
    fun accept(id: String, passenger: CurrentUser, benchId: String, targetId: String): TripResponse {
        val target = mongo.findById(benchId, Bench::class.java)?.targets?.firstOrNull { it.id == targetId }
            ?: throw ResponseStatusException(HttpStatus.BAD_REQUEST, "'$targetId' is not a target of bench $benchId")
        val acceptance = TripPassenger(
            id = UUID.randomUUID().toString(),
            userId = passenger.id,
            name = passenger.displayName,
            benchId = benchId,
            targetId = target.id,
            targetName = target.parentName?.let { "${target.name} ($it)" } ?: target.name,
            acceptedAt = Instant.now(),
        )
        // One atomic update: open offer, the bench is a stop not passed yet, not the driver, not accepted yet.
        val query = Query(
            Criteria.where("_id").`is`(id)
                .and("status").`is`(TripStatus.OFFERED)
                .and("stops").elemMatch(Criteria.where("benchId").`is`(benchId).and("eta").gte(Instant.now().minus(config.withdrawGrace)))
                .and("createdBy").ne(passenger.id)
                .and("passengers.userId").ne(passenger.id)
        )
        val update = Update().push("passengers", acceptance).inc("version", 1)
        if (mongo.updateFirst(query, update, Trip::class.java).modifiedCount == 0L) {
            // Find out why, for a helpful answer.
            val trip = loadVisible(id, passenger.id)
            val own = trip.passengers.firstOrNull { it.userId == passenger.id }
            when {
                own != null -> return trip.response(passenger.id) // idempotent
                trip.createdBy == passenger.id -> throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Drivers can't accept their own trip")
                trip.status != TripStatus.OFFERED -> throw ResponseStatusException(HttpStatus.CONFLICT, "Trip $id was cancelled")
                trip.stop(benchId) == null ->
                    throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Bench $benchId is not on the way of trip $id")
                else -> throw ResponseStatusException(HttpStatus.CONFLICT, "The driver has passed this bench already")
            }
        }
        val trip = load(id)
        val stop = trip.stop(benchId)!!
        notifications.notify(
            trip.createdBy!!, NotificationType.PASSENGER_ACCEPTED, id,
            mapOf(
                "passengerName" to passenger.displayName, "benchName" to stop.benchName, "targetName" to acceptance.targetName,
                "eta" to stop.eta.toString(), "acceptanceId" to acceptance.id,
            ),
        )
        log.info("Trip {}: passenger accepted at bench {}", id, benchId)
        return trip.response(passenger.id)
    }

    /** The driver confirms or rejects a pending acceptance; the passenger is notified. */
    fun decide(id: String, acceptanceId: String, driverId: String, confirm: Boolean): TripResponse {
        val status = if (confirm) AcceptanceStatus.CONFIRMED else AcceptanceStatus.REJECTED
        val query = Query(
            Criteria.where("_id").`is`(id)
                .and("createdBy").`is`(driverId)
                .and("status").`is`(TripStatus.OFFERED)
                .and("passengers").elemMatch(Criteria.where("id").`is`(acceptanceId).and("status").`is`(AcceptanceStatus.PENDING))
        )
        val update = Update().set("passengers.$.status", status).set("passengers.$.decidedAt", Instant.now()).inc("version", 1)
        if (mongo.updateFirst(query, update, Trip::class.java).modifiedCount == 0L) {
            val trip = load(id)
            val acceptance = trip.passengers.firstOrNull { it.id == acceptanceId }
            when {
                trip.createdBy != driverId -> throw ResponseStatusException(HttpStatus.FORBIDDEN, "Only the driver decides on passengers")
                acceptance == null -> throw ResponseStatusException(HttpStatus.NOT_FOUND, "The passenger has withdrawn")
                acceptance.status == status -> return trip.response(driverId) // idempotent
                trip.status != TripStatus.OFFERED -> throw ResponseStatusException(HttpStatus.CONFLICT, "Trip $id was cancelled")
                else -> throw ResponseStatusException(HttpStatus.CONFLICT, "Already decided: ${acceptance.status}")
            }
        }
        val trip = load(id)
        // The passenger may have withdrawn right after the decision: nobody left to tell.
        val acceptance = trip.passengers.firstOrNull { it.id == acceptanceId } ?: return trip.response(driverId)
        val stop = trip.stop(acceptance.benchId)
        val params = mutableMapOf("driverName" to trip.driverName, "benchName" to (stop?.benchName ?: ""))
        if (confirm) {
            params["eta"] = (stop?.eta ?: trip.arrivalAt).toString()
            params["passengersAtBench"] = trip.waitingAt(acceptance.benchId).toString()
        }
        notifications.notify(
            acceptance.userId, if (confirm) NotificationType.ACCEPTANCE_CONFIRMED else NotificationType.ACCEPTANCE_REJECTED, id, params,
        )
        log.info("Trip {}: acceptance {} {}", id, acceptanceId, status)
        return trip.response(driverId)
    }

    /**
     * The passenger withdraws — possible until shortly after the expected arrival at the
     * bench. The driver is notified, including whether others still wait at that bench.
     */
    fun withdraw(id: String, userId: String) {
        val trip = loadVisible(id, userId)
        val acceptance = trip.passengers.firstOrNull { it.userId == userId } ?: return
        val stop = trip.stop(acceptance.benchId)
        val deadline = (stop?.eta ?: trip.arrivalAt).plus(config.withdrawGrace)
        if (Instant.now().isAfter(deadline)) {
            throw ResponseStatusException(HttpStatus.CONFLICT, "Too late to withdraw — the trip is over")
        }
        // Never removes a rejection: that would let the passenger accept again.
        val ownActive = org.bson.Document("userId", userId).append("status", org.bson.Document("\$ne", AcceptanceStatus.REJECTED.name))
        val update = Update().pull("passengers", ownActive).inc("version", 1)
        mongo.updateFirst(Query(Criteria.where("_id").`is`(id)), update, Trip::class.java)
        // An ended trip needs no message.
        if (trip.status == TripStatus.OFFERED) {
            val othersWaiting = trip.passengers.count { it.userId != userId && it.benchId == acceptance.benchId && it.status.isActive }
            notifications.notify(
                trip.createdBy!!, NotificationType.PASSENGER_CANCELLED, id,
                mapOf(
                    "passengerName" to acceptance.name, "benchName" to (stop?.benchName ?: ""),
                    "eta" to (stop?.eta ?: trip.arrivalAt).toString(), "othersWaiting" to othersWaiting.toString(),
                ),
            )
        }
        log.info("Trip {}: passenger withdrew", id)
    }

    private fun Trip.response(viewerId: String?, benchId: String? = null) =
        toResponse(viewerId, pseudonyms.of(createdBy), config.withdrawGrace, benchId)

    private fun calculate(request: TripRequest): Calculation {
        val now = Instant.now()
        val departureAt = request.departureAt!!.truncatedTo(ChronoUnit.SECONDS)
        if (departureAt.isBefore(now.minus(config.pastTolerance))) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "departureAt lies in the past")
        }
        if (departureAt.isAfter(now.plus(config.maxAdvance))) {
            throw ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Trips can be offered at most ${config.maxAdvance.toDays()} days ahead",
            )
        }

        val start = LatLon(request.start!!.latitude!!, request.start.longitude!!)
        val target = targetOf(request.targetId!!.trim(), start)
        val targetPoint = LatLon(target.location.y, target.location.x)

        val area = planner.searchArea(start, targetPoint)
        val benches = mongo.find(
            Query(
                Criteria.where("location")
                    .nearSphere(GeoJsonPoint(area.center.longitude, area.center.latitude))
                    .maxDistance(area.radiusMeters)
                    .and("status").`is`(BenchStatus.ACTIVE)
            ),
            Bench::class.java,
        ).associateBy { it.id!! }

        fun Bench.waypoint() = Waypoint(id!!, LatLon(location.y, location.x))
        val plan = planner.plan(start, targetPoint, benches.values.map { it.waypoint() })

        // A bench serving one side of the road only gets trips passing it that way: by the
        // driver's travel heading there (road routing, after no fallback), else by line of sight.
        val oneSided = plan.onRoute.map { benches.getValue(it.key) }.filter { it.direction != null }
        val headings = if (oneSided.isEmpty() || plan.strategy != planner.strategy) emptyMap()
        else planner.travelHeadings(start, targetPoint, oneSided.map { it.waypoint() })
        val onRoute = plan.onRoute.filter { onRoute ->
            val bench = benches.getValue(onRoute.key)
            servesTrip(bench.location, bench.direction, target.location, headings[bench.id], directionTolerance, travelHeadingTolerance)
        }

        val ignored = request.ignoredBenchIds.toSet()
        val (ignoredStops, stops) = onRoute.map { onRoute ->
            val bench = benches.getValue(onRoute.key)
            TripStop(
                benchId = bench.id!!,
                benchName = bench.name,
                location = bench.location,
                benchType = bench.type,
                detourMeters = onRoute.detourMeters,
                eta = departureAt.plusSeconds(onRoute.fromStart.durationSeconds.toLong()),
            )
        }.partition { it.benchId in ignored }
        return Calculation(start, target, departureAt, plan, stops, ignoredStops)
    }

    /** The target must be a catalogue place within the maximum trip distance of the start. */
    private fun targetOf(targetId: String, start: LatLon): Target {
        val place = places.nearby(start.latitude, start.longitude, config.maxDistanceMeters)
            .firstOrNull { it.place.id == targetId }
            ?: throw ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Unknown target '$targetId' — trip targets must be cities, towns, villages or districts within " +
                    "${config.maxDistanceMeters / 1000} km of the start",
            )
        return Target(place.place.id, place.place.name, place.place.kind, place.parentName, place.place.location)
    }

    private fun load(id: String): Trip = mongo.findById(id, Trip::class.java) ?: throw notFound(id)

    /** Like [load], but a passenger the driver rejected gets "not found". */
    private fun loadVisible(id: String, viewerId: String?): Trip = load(id).also { if (it.rejected(viewerId)) throw notFound(id) }

    private fun notFound(id: String) = ResponseStatusException(HttpStatus.NOT_FOUND, "Trip $id not found")
}
