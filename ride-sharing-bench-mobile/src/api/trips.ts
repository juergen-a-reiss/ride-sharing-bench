// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { api, type Trip, type TripPreview, type TripRequest } from './client'
import { unwrap } from './problem'

export async function previewTrip(request: TripRequest, signal?: AbortSignal): Promise<TripPreview> {
  return unwrap(await api.POST('/api/v1/trips/preview', { body: request, signal }))
}

export async function offerTrip(request: TripRequest): Promise<Trip> {
  return unwrap(await api.POST('/api/v1/trips', { body: request }))
}

export async function myTrips(): Promise<Trip[]> {
  return unwrap(await api.GET('/api/v1/trips/mine'))
}

export async function cancelTrip(id: string): Promise<void> {
  unwrap(await api.DELETE('/api/v1/trips/{id}', { params: { path: { id } } }))
}

// --- passenger ---------------------------------------------------------------------

/** Offers arriving at the bench between from and to. */
export async function offersAt(benchId: string, from: Date, to: Date, signal?: AbortSignal): Promise<Trip[]> {
  return unwrap(
    await api.GET('/api/v1/trips', {
      params: { query: { benchId, from: from.toISOString(), to: to.toISOString() } },
      signal,
    }),
  )
}

export async function countView(id: string): Promise<void> {
  unwrap(await api.POST('/api/v1/trips/{id}/views', { params: { path: { id } } }))
}

export async function acceptTrip(id: string, benchId: string, targetId: string): Promise<Trip> {
  return unwrap(await api.POST('/api/v1/trips/{id}/passengers', { params: { path: { id } }, body: { benchId, targetId } }))
}

export async function withdrawAcceptance(id: string): Promise<void> {
  unwrap(await api.DELETE('/api/v1/trips/{id}/passengers/me', { params: { path: { id } } }))
}

export async function acceptedTrips(): Promise<Trip[]> {
  return unwrap(await api.GET('/api/v1/trips/accepted'))
}

// --- driver: decide on passengers ---------------------------------------------------

export async function confirmPassenger(id: string, acceptanceId: string): Promise<Trip> {
  return unwrap(await api.POST('/api/v1/trips/{id}/passengers/{acceptanceId}/confirm', { params: { path: { id, acceptanceId } } }))
}

export async function rejectPassenger(id: string, acceptanceId: string): Promise<Trip> {
  return unwrap(await api.POST('/api/v1/trips/{id}/passengers/{acceptanceId}/reject', { params: { path: { id, acceptanceId } } }))
}
