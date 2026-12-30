// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { api } from './client'
import { unwrap } from './problem'
import type { components } from './schema'

export type RideRequest = components['schemas']['RideRequestResponse']

/** A passenger's saved request; new matching offers notify them (RIDE_REQUEST_MATCHED). */
export async function saveRideRequest(benchId: string, targetId: string, time: Date, windowMinutes: number): Promise<RideRequest> {
  return unwrap(await api.POST('/api/v1/ride-requests', { body: { benchId, targetId, time: time.toISOString(), windowMinutes } }))
}

export async function myRideRequests(): Promise<RideRequest[]> {
  return unwrap(await api.GET('/api/v1/ride-requests/mine'))
}

export async function deleteRideRequest(id: string): Promise<void> {
  unwrap(await api.DELETE('/api/v1/ride-requests/{id}', { params: { path: { id } } }))
}
