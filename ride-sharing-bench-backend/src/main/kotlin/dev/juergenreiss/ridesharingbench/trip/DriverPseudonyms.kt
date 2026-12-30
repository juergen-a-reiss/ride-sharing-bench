// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.trip

import dev.juergenreiss.ridesharingbench.config.RideSharingBenchProperties
import org.springframework.stereotype.Component
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * A stable, non-reversible id per driver (HMAC of the account id): passengers can ignore a
 * driver across all their trips without learning the account id.
 */
@Component
class DriverPseudonyms(properties: RideSharingBenchProperties) {

    private val key = SecretKeySpec(properties.trips.pseudonymKey.toByteArray(), "HmacSHA256")

    fun of(userId: String?): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(key) }
        val digest = mac.doFinal((userId ?: "").toByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest.copyOf(12))
    }
}
