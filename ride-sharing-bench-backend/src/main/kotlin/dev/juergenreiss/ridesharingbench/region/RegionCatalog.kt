// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.region

import dev.juergenreiss.ridesharingbench.place.BoundingBox
import java.text.Collator
import java.util.Locale

data class Country(
    /** ISO 3166-1 alpha-2, e.g. "DE". */
    val code: String,
    val subdivisionType: SubdivisionType,
    val bounds: BoundingBox,
)

data class Subdivision(
    /** ISO 3166-2, e.g. "DE-BY". */
    val code: String,
    /** The official name in the country's language — as in OpenStreetMap. */
    val name: String,
    /** Approximate — only for the map view and as fallback when the outline is unavailable. */
    val bounds: BoundingBox,
) {
    val regionId get() = "state:$code"
}

/**
 * The countries the app covers and their first-level subdivisions. Germany only for now;
 * another country needs its entry here (and, for the outlines, its OSM data imported on
 * our OSM server). The subdivision type gives the dropdown's label (Bundesland, Kanton,
 * Département).
 */
object RegionCatalog {
    val countries: List<Country> = listOf(
        Country("DE", SubdivisionType.STATE, BoundingBox(47.27, 5.87, 55.06, 15.04)),
    )

    private val subdivisions: Map<String, List<Subdivision>> = mapOf(
        "DE" to listOf(
            Subdivision("DE-BW", "Baden-Württemberg", BoundingBox(47.53, 7.51, 49.79, 10.50)),
            Subdivision("DE-BY", "Bayern", BoundingBox(47.27, 8.98, 50.56, 13.84)),
            Subdivision("DE-BE", "Berlin", BoundingBox(52.34, 13.09, 52.68, 13.76)),
            Subdivision("DE-BB", "Brandenburg", BoundingBox(51.36, 11.27, 53.56, 14.77)),
            Subdivision("DE-HB", "Bremen", BoundingBox(53.01, 8.48, 53.61, 8.99)),
            Subdivision("DE-HH", "Hamburg", BoundingBox(53.39, 8.42, 53.96, 10.33)),
            Subdivision("DE-HE", "Hessen", BoundingBox(49.39, 7.77, 51.66, 10.24)),
            Subdivision("DE-MV", "Mecklenburg-Vorpommern", BoundingBox(53.11, 10.59, 54.69, 14.41)),
            Subdivision("DE-NI", "Niedersachsen", BoundingBox(51.29, 6.65, 53.89, 11.60)),
            Subdivision("DE-NW", "Nordrhein-Westfalen", BoundingBox(50.32, 5.87, 52.53, 9.46)),
            Subdivision("DE-RP", "Rheinland-Pfalz", BoundingBox(48.97, 6.11, 50.94, 8.51)),
            Subdivision("DE-SL", "Saarland", BoundingBox(49.11, 6.36, 49.64, 7.40)),
            Subdivision("DE-SN", "Sachsen", BoundingBox(50.17, 11.87, 51.68, 15.04)),
            Subdivision("DE-ST", "Sachsen-Anhalt", BoundingBox(50.94, 10.56, 53.04, 13.19)),
            Subdivision("DE-SH", "Schleswig-Holstein", BoundingBox(53.36, 7.87, 55.06, 11.31)),
            Subdivision("DE-TH", "Thüringen", BoundingBox(50.20, 9.88, 51.65, 12.65)),
        ),
    )

    fun country(code: String): Country? = countries.firstOrNull { it.code == code.uppercase() }

    /** Alphabetically, ignoring case and accents (as in the country's language). */
    fun subdivisions(countryCode: String): List<Subdivision> {
        val collator = Collator.getInstance(Locale.of(countryCode.lowercase(), countryCode.uppercase())).apply { strength = Collator.PRIMARY }
        return subdivisions[countryCode.uppercase()].orEmpty().sortedWith { a, b -> collator.compare(a.name, b.name) }
    }

    fun subdivision(code: String): Subdivision? = subdivisions.values.flatten().firstOrNull { it.code == code.uppercase() }
}
