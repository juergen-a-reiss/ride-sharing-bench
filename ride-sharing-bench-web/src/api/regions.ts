// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { api, type Country, type RegionDetail, type RegionSearch, type Subdivision } from './client'
import { unwrap } from './problem'

export async function countries(): Promise<Country[]> {
  return unwrap(await api.GET('/api/v1/regions/countries'))
}

/** A country's states (Bundesländer, Kantone, ...), alphabetically. */
export async function subdivisions(country: string): Promise<Subdivision[]> {
  return unwrap(await api.GET('/api/v1/regions/subdivisions', { params: { query: { country } } }))
}

/** "Würzburg, 20 km", "Unterfranken", "Rhön", "97070" — inside [scope] (a region id) if given. */
export async function searchRegions(q: string, country: string, scope: string | null, signal?: AbortSignal): Promise<RegionSearch> {
  return unwrap(await api.GET('/api/v1/regions/search', { params: { query: { q, country, scope: scope ?? undefined } }, signal }))
}

/** A region with its outline (GeoJSON), for drawing it on the map. */
export async function regionDetail(id: string, signal?: AbortSignal): Promise<RegionDetail> {
  return unwrap(await api.GET('/api/v1/regions/{id}', { params: { path: { id } }, signal }))
}
