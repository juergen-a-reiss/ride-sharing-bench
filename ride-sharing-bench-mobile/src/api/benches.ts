// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { api, type Bench, type NearbyBench } from './client'
import { unwrap } from './problem'

/** Active benches around a point, nearest first. */
export async function nearbyBenches(latitude: number, longitude: number, radiusMeters = 10_000): Promise<NearbyBench[]> {
  return unwrap(await api.GET('/api/v1/benches/nearby', { params: { query: { latitude, longitude, radiusMeters } } }))
}

/** Active benches whose name contains the text (at least 2 characters). */
export async function searchBenches(q: string, signal?: AbortSignal): Promise<Bench[]> {
  return unwrap(await api.GET('/api/v1/benches/search', { params: { query: { q } }, signal }))
}

export async function getBench(id: string): Promise<Bench> {
  return unwrap(await api.GET('/api/v1/benches/{id}', { params: { path: { id } } }))
}
