// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Component
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.math.roundToInt

const val PLACE_PRELOAD_COLLECTION = "place_preload"

/** How often an instance waiting for another one's lock checks back. */
private val LOCK_CHECK_INTERVAL = Duration.ofMinutes(5)

/** Lock and progress of the preload — one document, shared by all backend instances. */
@Document(PLACE_PRELOAD_COLLECTION)
data class PlacePreloadStatus(
    @Id val id: String,
    val lockedBy: String? = null,
    val lockedUntil: Instant? = null,
    val blocksTotal: Int = 0,
    val blocksDone: Int = 0,
    val blocksFailed: Int = 0,
    val placesImported: Int = 0,
    val completedAt: Instant? = null,
)

/**
 * Fills the place catalogue for a whole region (default: Germany) in the background after
 * startup, so target lookups never wait for OpenStreetMap there. Works in blocks of grid
 * cells, skips blocks that are imported already — an interrupted preload simply continues
 * on the next start — and only one backend instance at a time does the work (MongoDB lock).
 */
@Component
@ConditionalOnBooleanProperty(name = ["ride-sharing-bench.places.preload.enabled"], matchIfMissing = true)
class PlacePreloader(
    private val directory: PlaceDirectory,
    private val mongo: MongoTemplate,
    properties: RideSharingBenchProperties,
) {
    private val log = LoggerFactory.getLogger(PlacePreloader::class.java)
    private val config = properties.places.preload
    private val instanceId = UUID.randomUUID().toString()
    private val lockDuration = Duration.ofMinutes(30)
    private val statusId = "region:${config.south},${config.west},${config.north},${config.east}"

    init {
        val tilesPerBlock = config.blockDegrees / PlaceGrid.TILE_DEGREES
        require(tilesPerBlock >= 1 && tilesPerBlock == tilesPerBlock.roundToInt().toDouble()) {
            "ride-sharing-bench.places.preload.block-degrees must be a multiple of ${PlaceGrid.TILE_DEGREES}"
        }
    }

    @Volatile private var worker: Thread? = null

    /**
     * Background thread: startup and readiness don't wait for it. While another instance
     * holds the lock, check back regularly — if that instance dies, its lock expires and
     * this one takes over; once the preload is complete, there's nothing left to do.
     */
    @EventListener(ApplicationReadyEvent::class)
    fun startInBackground() {
        worker = Thread.ofVirtual().name("place-preload").start {
            try {
                if (status()?.completedAt != null) {
                    // Complete already: one cheap check pass (no Overpass call for imported
                    // blocks) fills anything cleared since; skipped if another instance runs.
                    run()
                } else {
                    while (!run()) Thread.sleep(LOCK_CHECK_INTERVAL)
                }
            } catch (_: InterruptedException) {
                // application shutting down
            } catch (e: Exception) {
                log.error("Place preload aborted — it continues on the next start", e)
            }
        }
    }

    /** Graceful shutdown (e.g. stopping it in the IDE): free the lock for the next start. */
    @PreDestroy
    fun stop() {
        worker?.interrupt()
        releaseLock()
    }

    /** Runs the preload synchronously; returns false if another instance holds the lock. */
    fun run(): Boolean {
        if (!acquireLock()) {
            log.info("Place preload: another instance is working on it")
            return false
        }
        try {
            // A production server may run for weeks: don't leave failed blocks to the next
            // restart, give them further rounds (on-demand imports cover the gap meanwhile).
            for (round in 1..config.maxRounds) {
                if (runRound(round) == 0) break
                if (round < config.maxRounds) {
                    log.info("Place preload: next round in {}", config.roundDelay)
                    if (!config.roundDelay.isZero) Thread.sleep(config.roundDelay)
                    renewLock()
                }
            }
            return true
        } finally {
            releaseLock()
        }
    }

    /** One pass over all blocks, importing those not imported yet; returns the number that failed. */
    private fun runRound(round: Int): Int {
        val blocks = blocks()
        var done = 0
        var failed = 0
        var places = 0
        log.info("Place preload round {}: {} blocks of {}° for {}", round, blocks.size, config.blockDegrees, statusId)
        for ((index, block) in blocks.withIndex()) {
            if (directory.importedTiles(block.tileIds).size == block.tileIds.size) {
                done++
                continue
            }
            val imported = importWithRetry(block)
            if (imported == null) failed++ else {
                done++
                places += imported
                log.info("Place preload: block {}/{} ({}) — {} places", index + 1, blocks.size, block.box, imported)
            }
            updateStatus(blocks.size, done, failed, places, completed = false)
            if (!config.pause.isZero) Thread.sleep(config.pause)
        }
        updateStatus(blocks.size, done, failed, places, completed = failed == 0)
        if (failed == 0) {
            log.info("Place preload complete: {} blocks, {} places imported in this round", blocks.size, places)
        } else {
            log.warn("Place preload round {}: {} of {} blocks failed", round, failed, blocks.size)
        }
        return failed
    }

    fun status(): PlacePreloadStatus? = mongo.findById(statusId, PlacePreloadStatus::class.java)

    /** The region as blocks of whole grid cells. */
    internal fun blocks(): List<PlaceGrid.Cells> {
        val size = (config.blockDegrees / PlaceGrid.TILE_DEGREES).roundToInt()
        val rows = PlaceGrid.cell(config.south)..PlaceGrid.cell(config.north)
        val columns = PlaceGrid.cell(config.west)..PlaceGrid.cell(config.east)
        return rows.chunked(size).flatMap { blockRows ->
            columns.chunked(size).map { blockColumns ->
                PlaceGrid.Cells(blockRows.first()..blockRows.last(), blockColumns.first()..blockColumns.last())
            }
        }
    }

    private fun importWithRetry(block: PlaceGrid.Cells): Int? {
        var backoff = config.retryBackoff
        repeat(config.maxAttempts) { attempt ->
            try {
                renewLock()
                return directory.importCells(block)
            } catch (e: PlaceSourceUnavailableException) {
                log.warn("Place preload: block {} failed (attempt {}/{}): {}", block.box, attempt + 1, config.maxAttempts, e.message)
                if (attempt + 1 < config.maxAttempts && !backoff.isZero) {
                    Thread.sleep(backoff)
                    backoff = backoff.multipliedBy(2)
                }
            }
        }
        return null
    }

    private fun acquireLock(): Boolean {
        val now = Instant.now()
        val free = Criteria().orOperator(
            Criteria.where("lockedUntil").exists(false),
            Criteria.where("lockedUntil").`is`(null),
            Criteria.where("lockedUntil").lt(now),
        )
        return try {
            // Matches only a free lock; if it's held, the upsert collides with the
            // existing _id instead of taking it over.
            mongo.findAndModify(
                Query(Criteria.where("_id").`is`(statusId).andOperator(free)),
                Update().set("lockedBy", instanceId).set("lockedUntil", now.plus(lockDuration)),
                FindAndModifyOptions.options().upsert(true).returnNew(true),
                PlacePreloadStatus::class.java,
            )?.lockedBy == instanceId
        } catch (_: DuplicateKeyException) {
            false
        }
    }

    private fun renewLock() {
        mongo.updateFirst(
            Query(Criteria.where("_id").`is`(statusId).and("lockedBy").`is`(instanceId)),
            Update().set("lockedUntil", Instant.now().plus(lockDuration)),
            PlacePreloadStatus::class.java,
        )
    }

    private fun releaseLock() {
        mongo.updateFirst(
            Query(Criteria.where("_id").`is`(statusId).and("lockedBy").`is`(instanceId)),
            Update().unset("lockedBy").unset("lockedUntil"),
            PlacePreloadStatus::class.java,
        )
    }

    private fun updateStatus(total: Int, done: Int, failed: Int, places: Int, completed: Boolean) {
        val update = Update()
            .set("blocksTotal", total).set("blocksDone", done).set("blocksFailed", failed).set("placesImported", places)
        if (completed) update.set("completedAt", Instant.now())
        mongo.updateFirst(Query(Criteria.where("_id").`is`(statusId)), update, PlacePreloadStatus::class.java)
    }
}
