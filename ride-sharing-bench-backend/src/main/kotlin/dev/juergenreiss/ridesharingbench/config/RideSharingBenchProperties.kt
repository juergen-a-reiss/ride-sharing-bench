// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("ride-sharing-bench")
data class RideSharingBenchProperties(
    val security: Security = Security(),
    val cors: Cors = Cors(),
    val places: Places = Places(),
    val benches: Benches = Benches(),
    val trips: Trips = Trips(),
    val routing: Routing = Routing(),
    val regions: Regions = Regions(),
    val problemReports: ProblemReports = ProblemReports(),
) {
    data class ProblemReports(
        /** Reports are deleted after this (they may contain a home location). */
        val retention: Duration = Duration.ofDays(90),
        /** Upper bound for the diagnostics the app sends (JSON). */
        val maxDiagnosticsBytes: Int = 256 * 1024,
    )

    data class Benches(
        /**
         * A bench with a direction (the side of the road traffic towards that place stops
         * at) offers only targets whose bearing differs from the direction's by at most this.
         */
        val directionToleranceDegrees: Double = 60.0,
        /**
         * With road routing: a bench with a direction gets a trip if the driver passes it
         * travelling towards the direction place — the travel heading at the bench differs
         * from the bearing bench -> direction place by at most this (opposite ways: ~180°).
         */
        val travelHeadingToleranceDegrees: Double = 90.0,
        /** The direction place may lie further away than targets (e.g. "Richtung Schweinfurt"). */
        val maxDirectionDistanceMeters: Int = 50_000,
    )

    data class Trips(
        /** Line-of-sight distance start -> target; we do short distance rides. */
        val maxDistanceMeters: Int = 30_000,
        /** How far ahead a trip can be offered. */
        val maxAdvance: Duration = Duration.ofDays(30),
        /** A departure this far in the past still counts as "now" (clock skew, slow typing). */
        val pastTolerance: Duration = Duration.ofMinutes(5),
        /** A passenger can withdraw until this long after the expected arrival at the bench. */
        val withdrawGrace: Duration = Duration.ofMinutes(15),
        /** Largest time window passengers may search offers in (requested time +/- window). */
        val maxSearchWindow: Duration = Duration.ofHours(6),
        /**
         * Secret for the drivers' pseudonyms (passengers ignore drivers by it, without
         * learning their account id). Changing it resets all passengers' ignore lists.
         */
        val pseudonymKey: String = "dev-only-pseudonym-key",
    )

    /**
     * Which benches are on the way, and when the driver gets there. The strategy is
     * pluggable: "corridor" (line of sight, no extra service) for now; real road routing
     * (e.g. an own OSRM instance) is a further RoutePlanner implementation for production.
     */
    /** Region scope (list, map, editor): outlines and area search from Nominatim. */
    data class Regions(
        /** Our own Nominatim (ride-sharing-bench-osm). Unset: only circles around catalogue places. */
        val nominatimUrl: String? = null,
        /** e.g. the dev CA for our own OSM server. */
        val sslBundle: String? = null,
        /** Short: a sleeping OSM server must not hold up every search. */
        val connectTimeout: Duration = Duration.ofSeconds(3),
        val timeout: Duration = Duration.ofSeconds(20),
        /** Outline simplification (degrees, ~500 m). */
        val outlineToleranceDegrees: Double = 0.005,
        /** "Würzburg" without a radius: this circle around the place. */
        val defaultRadiusMeters: Int = 10_000,
        val maxRadiusMeters: Int = 100_000,
        val searchLimit: Int = 10,
    )

    data class Routing(
        val strategy: String = "corridor",
        /** A bench is on the way if visiting it costs the driver at most this many extra meters. */
        val maxDetourMeters: Int = 1_000,
        val corridor: Corridor = Corridor(),
        val osrm: Osrm = Osrm(),
    )

    /** Road routing with an OSRM server (strategy "osrm"). */
    data class Osrm(
        /** Base URL, e.g. https://osm.example/osrm — the API paths (/table/v1/...) are appended. */
        val url: String = "http://localhost:5000",
        /** The OSRM service profile in the URL; the server decides which profile it has loaded. */
        val profile: String = "driving",
        /** Optional Spring SSL bundle to trust (e.g. the dev CA). */
        val sslBundle: String? = null,
        val timeout: Duration = Duration.ofSeconds(10),
        /** Roads are longer than straight lines: benches are searched in a correspondingly wider area. */
        val searchFactor: Double = 1.5,
        /**
         * A point further than this from the nearest road OSRM knows lies outside its data
         * (e.g. outside the imported region): start / target -> fallback, bench -> skipped.
         */
        val maxSnapMeters: Int = 1_000,
        /** A bench this close to the direct route is passed on it (its travel heading is taken there). */
        val passingMeters: Int = 100,
        /** Use the corridor model when OSRM is unreachable or the trip lies outside its data. */
        val fallbackToCorridor: Boolean = true,
        /** Cached bench -> target legs expire after this (new OSM data, changed roads). */
        val cacheTtl: Duration = Duration.ofDays(30),
    )

    data class Corridor(
        /** Road distance ~ line of sight x this factor (typical for rural Germany: 1.2-1.4). */
        val detourFactor: Double = 1.3,
        val averageSpeedKmh: Double = 50.0,
    )

    data class Places(
        /** Overpass API endpoints, tried in order (public instances are often at capacity). */
        val overpassUrls: List<String> = listOf("https://overpass-api.de/api/interpreter"),
        val timeout: Duration = Duration.ofSeconds(60),
        /** Optional Spring SSL bundle to trust, e.g. the dev CA for an own Overpass server. */
        val sslBundle: String? = null,
        val preload: Preload = Preload(),
    )

    /** Fills the place catalogue for a whole region in the background after startup. */
    data class Preload(
        val enabled: Boolean = true,
        /** Default: Germany's bounding box (includes border strips of the neighbours). */
        val south: Double = 47.2,
        val west: Double = 5.8,
        val north: Double = 55.1,
        val east: Double = 15.1,
        /** Size of one Overpass request; a multiple of the 0.25° catalogue grid. */
        val blockDegrees: Double = 1.0,
        /** Pause between two requests — public Overpass servers are a shared resource. */
        val pause: Duration = Duration.ofSeconds(2),
        /** A failing block is retried after this, then twice the time, ... */
        val retryBackoff: Duration = Duration.ofSeconds(30),
        val maxAttempts: Int = 3,
        /** Blocks still failing after all attempts get further rounds, this far apart. */
        val roundDelay: Duration = Duration.ofMinutes(10),
        val maxRounds: Int = 6,
    )

    data class Security(
        val enabled: Boolean = true,
        /** Keycloak client whose client roles become authorities (ROLE_<role>). */
        val clientId: String = "ride-sharing-bench",
        /** Required value in the token's "aud" claim. */
        val audience: String = "ride-sharing-bench",
        /**
         * Optional Spring SSL bundle (spring.ssl.bundle.*) to trust when fetching the
         * issuer's metadata and signing keys — e.g. the local dev CA. Null: JVM defaults.
         */
        val sslBundle: String? = null,
    )

    data class Cors(
        val allowedOrigins: List<String> = emptyList(),
    )
}
