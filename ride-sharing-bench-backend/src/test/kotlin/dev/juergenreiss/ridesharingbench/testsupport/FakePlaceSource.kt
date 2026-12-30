// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.testsupport

import dev.juergenreiss.ridesharingbench.place.BoundingBox
import dev.juergenreiss.ridesharingbench.place.OsmPlace
import dev.juergenreiss.ridesharingbench.place.PlaceKind
import dev.juergenreiss.ridesharingbench.place.PlaceSource
import dev.juergenreiss.ridesharingbench.place.PlaceSourceUnavailableException
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary

// Shared by all @SpringBootTest classes — identical properties let them share one cached
// application context (and one MongoDB container).
const val TEST_PROPERTY_MONGODB = "MONGODB_URI=mongodb://replaced-by-testcontainers"
const val TEST_PROPERTY_ISSUER = "OIDC_ISSUER_URI=http://unused"
// The background preload would otherwise run during every test; tests drive it directly.
const val TEST_PROPERTY_NO_PRELOAD = "ride-sharing-bench.places.preload.enabled=false"

/** A small, fixed piece of the Hunsrück instead of the real Overpass API. */
class FakePlaceSource : PlaceSource {
    var calls = 0
    var failing = false
    var places: List<OsmPlace> = HUNSRUECK

    override fun placesIn(box: BoundingBox): List<OsmPlace> {
        calls++
        if (failing) throw PlaceSourceUnavailableException("fake outage")
        return places.filter { it.latitude in box.south..box.north && it.longitude in box.west..box.east }
    }

    fun reset() {
        calls = 0
        failing = false
        places = HUNSRUECK
    }

    companion object {
        /** A bench location in Kirchberg (Hunsrück). */
        const val BENCH_LAT = 49.95
        const val BENCH_LON = 7.43

        val KIRCHBERG = OsmPlace("osm:node:1", "Kirchberg", PlaceKind.TOWN, 49.9439, 7.4078) // ~1.7 km
        val DENZEN = OsmPlace("osm:node:2", "Denzen", PlaceKind.SUBURB, 49.9512, 7.4194) // district of Kirchberg
        val SIMMERN = OsmPlace("osm:node:3", "Simmern", PlaceKind.TOWN, 49.9851, 7.5236) // ~7.6 km
        val SOHREN = OsmPlace("osm:node:4", "Sohren", PlaceKind.VILLAGE, 49.9345, 7.3186) // ~8 km
        val FAR_AWAY = OsmPlace("osm:node:5", "Weitweg", PlaceKind.VILLAGE, 50.15, 7.43) // ~22 km

        val HUNSRUECK = listOf(KIRCHBERG, DENZEN, SIMMERN, SOHREN, FAR_AWAY)
    }
}

@TestConfiguration(proxyBeanMethods = false)
class FakePlaceSourceConfiguration {
    @Bean
    @Primary
    fun fakePlaceSource() = FakePlaceSource()

    // Here too, so that all @SpringBootTest classes keep sharing one context.
    @Bean
    @Primary
    fun fakeRegionSource() = FakeRegionSource()
}
