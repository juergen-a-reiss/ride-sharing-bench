// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { api, type NearbyPlaces } from './client'
import { unwrap } from './problem'

/** Maximum line-of-sight distance between a trip's start and target. */
export const MAX_TRIP_DISTANCE_METERS = 30_000

/** Places that can be a trip's target, around the start. The first request for a region may be slow. */
export async function tripTargets(latitude: number, longitude: number, signal?: AbortSignal): Promise<NearbyPlaces> {
  return unwrap(
    await api.GET('/api/v1/places/nearby', {
      params: { query: { latitude, longitude, radiusMeters: MAX_TRIP_DISTANCE_METERS } },
      signal,
    }),
  )
}
