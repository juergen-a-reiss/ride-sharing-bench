// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import createClient from 'openapi-fetch'
import { getAccessToken } from '../auth/authService'
import type { components, paths } from './schema'

// Types come from the backend's OpenAPI document (npm run gen:api) — never hand-written,
// so a contract change shows up as a compile error here instead of a runtime surprise.
export type Bench = components['schemas']['BenchResponse']
export type BenchRequest = components['schemas']['BenchRequest']
export type BenchPage = components['schemas']['PageResponseBenchResponse']
export type BenchStatus = Bench['status']
export type BenchType = Bench['type']
export type Place = components['schemas']['PlaceResponse']
export type PlaceKind = Place['kind']
export type NearbyPlaces = components['schemas']['NearbyPlacesResponse']
export type Country = components['schemas']['CountryResponse']
export type Subdivision = components['schemas']['SubdivisionResponse']
export type Region = components['schemas']['RegionResponse']
export type RegionKind = Region['kind']
export type RegionSearch = components['schemas']['RegionSearchResponse']
export type RegionDetail = components['schemas']['RegionDetailResponse']
export type Bounds = Region['bounds']

export const BENCH_STATUSES: readonly BenchStatus[] = ['PLANNED', 'ACTIVE', 'INACTIVE', 'RETIRED']

// Relative base URL: the API is served from the same origin (Vite dev proxy locally,
// nginx in production), so no CORS and no environment-specific URLs in the bundle.
export const api = createClient<paths>({ baseUrl: '' })

// Sends the access token when logged in. Only a valid one: the backend rejects a request
// carrying an expired token with 401 even on public endpoints.
api.use({
  async onRequest({ request }) {
    const token = await getAccessToken()
    if (token) request.headers.set('Authorization', `Bearer ${token}`)
    return request
  },
})
