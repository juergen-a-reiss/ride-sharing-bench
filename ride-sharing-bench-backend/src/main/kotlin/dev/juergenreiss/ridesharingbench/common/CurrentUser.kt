// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.common

import org.springframework.http.HttpStatus
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.server.ResponseStatusException

/** The caller: the token's subject (stable id) and the name other users get to see. */
data class CurrentUser(val id: String, val displayName: String)

/**
 * Only the first name is shown to other users (driver <-> passenger) — enough to recognise
 * each other at the bench, no more personal data than needed. Never the username: it is
 * the email address.
 */
fun Jwt.toCurrentUser() = CurrentUser(
    id = requireNotNull(subject) { "token without subject" },
    displayName = getClaimAsString("given_name")?.takeIf { it.isNotBlank() } ?: "?",
)

fun Jwt?.requireUser(): CurrentUser = this?.toCurrentUser() ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED)
