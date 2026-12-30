// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.notification

import dev.juergenreiss.ridesharingbench.common.requireUser
import dev.juergenreiss.ridesharingbench.config.SECURITY_SCHEME_NAME
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.tags.Tag
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.*
import java.time.Instant

data class NotificationResponse(
    val id: String,
    val type: NotificationType,
    val tripId: String,
    @Schema(description = "Values for the text, depending on the type (times as ISO-8601)")
    val params: Map<String, String>,
    val createdAt: Instant,
    val read: Boolean,
)

@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications", description = "The caller's inbox (polled by the app until push exists)")
@SecurityRequirement(name = SECURITY_SCHEME_NAME)
class NotificationController(private val service: NotificationService) {

    @GetMapping
    @Operation(summary = "Newest first; `since` returns only newer ones (for polling)")
    fun inbox(@RequestParam(required = false) since: Instant?, @AuthenticationPrincipal jwt: Jwt?): List<NotificationResponse> =
        service.inbox(jwt.requireUser().id, since).map {
            NotificationResponse(it.id!!, it.type, it.tripId, it.params, it.createdAt, it.readAt != null)
        }

    @PostMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Mark all notifications as read")
    fun markAllRead(@AuthenticationPrincipal jwt: Jwt?) = service.markAllRead(jwt.requireUser().id)
}
