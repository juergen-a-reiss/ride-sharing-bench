// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { api, type NearbyPlaces, type PlaceKind } from './client'
import { unwrap } from './problem'

/**
 * Places that qualify as targets around a location. The first request for a region can
 * take up to a minute (the backend imports it from OpenStreetMap once); later ones are fast.
 */
export async function nearbyPlaces(latitude: number, longitude: number, signal?: AbortSignal): Promise<NearbyPlaces> {
  return unwrap(await api.GET('/api/v1/places/nearby', { params: { query: { latitude, longitude } }, signal }))
}

/** Places a bench's side of the road can lead to ("Richtung …"): towns and villages up to [radiusMeters]. */
export async function directionPlaces(
  latitude: number,
  longitude: number,
  radiusMeters: number,
  signal?: AbortSignal,
): Promise<NearbyPlaces> {
  const kinds: PlaceKind[] = ['CITY', 'TOWN', 'VILLAGE']
  return unwrap(await api.GET('/api/v1/places/nearby', { params: { query: { latitude, longitude, radiusMeters, kinds } }, signal }))
}
