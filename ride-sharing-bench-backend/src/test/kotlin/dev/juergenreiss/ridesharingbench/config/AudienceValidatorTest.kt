// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.config

import org.junit.jupiter.api.Test
import org.springframework.security.oauth2.jwt.Jwt
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AudienceValidatorTest {

    private val validator = audienceValidator("ride-sharing-bench")

    private fun token(vararg audience: String): Jwt {
        val builder = Jwt.withTokenValue("t").header("alg", "none").subject("u")
        if (audience.isNotEmpty()) builder.audience(audience.toList())
        return builder.build()
    }

    @Test
    fun `accepts a token issued for this API`() {
        assertFalse(validator.validate(token("ride-sharing-bench", "account")).hasErrors())
    }

    @Test
    fun `rejects a token for another client`() {
        assertTrue(validator.validate(token("account")).hasErrors())
    }

    @Test
    fun `rejects a token without audience`() {
        assertTrue(validator.validate(token()).hasErrors())
    }
}
