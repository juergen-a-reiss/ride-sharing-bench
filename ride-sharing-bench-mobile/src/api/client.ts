// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import createClient from 'openapi-fetch'
import { getAccessToken } from '../auth/authService'
import { recordApiCall } from '../diagnostics/diagnostics'
import { apiBaseUrl } from '../config/runtimeConfig'
import type { components, paths } from './schema'

// Types come from the backend's OpenAPI document (npm run gen:api).
export type Place = components['schemas']['PlaceResponse']
export type PlaceKind = Place['kind']
export type NearbyPlaces = components['schemas']['NearbyPlacesResponse']
export type TripRequest = components['schemas']['TripRequest']
export type TripPreview = components['schemas']['TripPreviewResponse']
export type Trip = components['schemas']['TripResponse']
export type TripStop = components['schemas']['TripStopResponse']
export type TripTarget = components['schemas']['TripTargetResponse']
export type TripPassenger = components['schemas']['TripPassengerResponse']
export type MyAcceptance = components['schemas']['MyAcceptanceResponse']
export type AcceptanceStatus = MyAcceptance['status']
export type Bench = components['schemas']['BenchResponse']
export type BenchType = Bench['type']
export type NearbyBench = components['schemas']['NearbyBenchResponse']
export type AppNotification = components['schemas']['NotificationResponse']
export type NotificationType = AppNotification['type']

// In the browser the API is same-origin (Vite proxy); the native app has no such
// origin and calls the backend's absolute URL (VITE_API_BASE_URL).
export const api = createClient<paths>({ baseUrl: apiBaseUrl })

const started = new Map<string, number>()

api.use({
  async onRequest({ request, id }) {
    started.set(id, performance.now())
    const token = await getAccessToken()
    if (token) request.headers.set('Authorization', `Bearer ${token}`)
    return request
  },
  // For problem reports (src/diagnostics): method, path, status, duration, error detail.
  async onResponse({ request, response, id }) {
    let problem: string | undefined
    if (!response.ok) {
      try {
        problem = ((await response.clone().json()) as { detail?: string }).detail
      } catch {
        // not Problem Details
      }
    }
    recordApiCall({ at: new Date().toISOString(), method: request.method, path: new URL(request.url).pathname, status: response.status, ms: elapsed(id), problem })
    return response
  },
  onError({ request, error, id }) {
    recordApiCall({
      at: new Date().toISOString(),
      method: request.method,
      path: new URL(request.url).pathname,
      status: 'network-error',
      ms: elapsed(id),
      problem: error instanceof Error ? error.message : String(error),
    })
  },
})

function elapsed(id: string): number {
  const start = started.get(id)
  started.delete(id)
  return start === undefined ? 0 : Math.round(performance.now() - start)
}
