// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

package dev.juergenreiss.ridesharingbench.common

import org.springframework.data.domain.Page

// A stable, explicit JSON shape for paged lists — serializing Spring's PageImpl
// directly is discouraged (its JSON is an implementation detail that may change).
data class PageResponse<T : Any>(
    val content: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
)

fun <S : Any, T : Any> Page<S>.toPageResponse(mapper: (S) -> T) = PageResponse(
    content = content.map(mapper),
    page = number,
    size = size,
    totalElements = totalElements,
    totalPages = totalPages,
)
