// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.place

import dev.juergenreiss.ridesharingbench.TestcontainersConfiguration
import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSource
import dev.juergenreiss.ridesharingbench.testsupport.FakePlaceSourceConfiguration
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_ISSUER
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_MONGODB
import dev.juergenreiss.ridesharingbench.testsupport.TEST_PROPERTY_NO_PRELOAD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.data.mongodb.core.MongoTemplate
import org.springframework.data.mongodb.core.query.Query
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Same context configuration as BenchApiIntegrationTest (shared, cached context); the
// preloader is created per test with a small region and no pauses.
@SpringBootTest(properties = [TEST_PROPERTY_MONGODB, TEST_PROPERTY_ISSUER, TEST_PROPERTY_NO_PRELOAD])
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration::class, FakePlaceSourceConfiguration::class)
class PlacePreloaderTest {

    @Autowired private lateinit var mongo: MongoTemplate
    @Autowired private lateinit var directory: PlaceDirectory
    @Autowired private lateinit var source: FakePlaceSource
    @MockitoBean private lateinit var jwtDecoder: JwtDecoder

    /** ~1° x 1° around the Hunsrück fixtures, in 0.5° blocks. */
    private fun preloader(rounds: Int = 1) = PlacePreloader(directory, mongo, preloaderProperties(rounds))

    private fun preloaderProperties(rounds: Int) = RideSharingBenchProperties(
            places = RideSharingBenchProperties.Places(
                preload = RideSharingBenchProperties.Preload(
                    south = 49.5, west = 7.0, north = 50.4, east = 7.9,
                    blockDegrees = 0.5, pause = Duration.ZERO, retryBackoff = Duration.ZERO, maxAttempts = 2,
                    roundDelay = Duration.ZERO, maxRounds = rounds,
                ),
            ),
        )

    @BeforeEach
    fun clean() {
        listOf(Place::class.java, PlaceTile::class.java, PlacePreloadStatus::class.java).forEach { mongo.remove(Query(), it) }
        source.reset()
    }

    @Test
    fun `imports every block once, then nearby needs no source at all`() {
        val preloader = preloader()
        val blocks = preloader.blocks()

        assertTrue(preloader.run())

        assertEquals(blocks.size, source.calls)
        assertEquals(FakePlaceSource.HUNSRUECK.size.toLong(), mongo.count(Query(), Place::class.java))
        val status = assertNotNull(preloader.status())
        assertEquals(blocks.size, status.blocksDone)
        assertNotNull(status.completedAt)
        assertNull(status.lockedBy) // released

        source.calls = 0
        assertEquals(4, directory.nearby(FakePlaceSource.BENCH_LAT, FakePlaceSource.BENCH_LON).size)
        preloader.run()
        assertEquals(0, source.calls, "neither nearby nor a second preload may call the source again")
    }

    @Test
    fun `an interrupted preload continues with the missing blocks`() {
        val preloader = preloader()
        val blocks = preloader.blocks()
        directory.importCells(blocks.first()) // done before the "crash"
        source.calls = 0

        preloader.run()

        assertEquals(blocks.size - 1, source.calls)
    }

    @Test
    fun `failing blocks are retried, counted and picked up by the next run`() {
        val preloader = preloader()
        val blocks = preloader.blocks()
        source.failing = true

        preloader.run()

        assertEquals(blocks.size * 2, source.calls) // maxAttempts = 2
        val status = assertNotNull(preloader.status())
        assertEquals(blocks.size, status.blocksFailed)
        assertNull(status.completedAt)

        source.failing = false
        preloader.run()
        assertNotNull(preloader.status()?.completedAt)
        assertEquals(FakePlaceSource.HUNSRUECK.size.toLong(), mongo.count(Query(), Place::class.java))
    }

    @Test
    fun `only one instance preloads at a time, an expired lock is taken over`() {
        val preloader = preloader()
        preloader.run() // creates the status document
        val statusId = assertNotNull(preloader.status()).id
        mongo.remove(Query(), PlaceTile::class.java)
        source.calls = 0

        fun lockBy(owner: String, until: Instant) = mongo.updateFirst(
            Query(org.springframework.data.mongodb.core.query.Criteria.where("_id").`is`(statusId)),
            org.springframework.data.mongodb.core.query.Update().set("lockedBy", owner).set("lockedUntil", until),
            PlacePreloadStatus::class.java,
        )

        lockBy("other-instance", Instant.now().plusSeconds(600))
        assertFalse(preloader.run())
        assertEquals(0, source.calls)

        lockBy("crashed-instance", Instant.now().minusSeconds(1))
        assertTrue(preloader.run())
        assertTrue(source.calls > 0)
    }

    @Test
    fun `blocks failing in one round are imported in the next round of the same run`() {
        val preloader = preloader(rounds = 3)
        val blocks = preloader.blocks()
        // Fails both attempts of the first block, then recovers.
        var failuresLeft = 2
        val healthy = FakePlaceSource.HUNSRUECK
        val flaky = object : PlaceSource {
            override fun placesIn(box: BoundingBox): List<OsmPlace> {
                if (failuresLeft-- > 0) throw PlaceSourceUnavailableException("at capacity")
                return healthy.filter { it.latitude in box.south..box.north && it.longitude in box.west..box.east }
            }
        }
        val flakyPreloader = PlacePreloader(PlaceDirectory(mongo, flaky), mongo, preloaderProperties(rounds = 3))

        flakyPreloader.run()

        val status = assertNotNull(flakyPreloader.status())
        assertNotNull(status.completedAt, "the second round must import the block that failed in the first")
        assertEquals(blocks.size, status.blocksDone)
        assertEquals(FakePlaceSource.HUNSRUECK.size.toLong(), mongo.count(Query(), Place::class.java))
    }
}
