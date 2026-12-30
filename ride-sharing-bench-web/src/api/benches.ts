// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { api, type Bench, type BenchPage, type BenchRequest, type BenchStatus, type BenchType } from './client'
import { unwrap } from './problem'

export interface BenchQuery {
  page: number
  size: number
  /** e.g. "name,desc" — the backend only allows sorting by name. */
  sort?: string
  status?: BenchStatus
  /** Only benches of these types; empty: all. */
  type?: BenchType[]
  /** Only benches inside this region (GET /api/v1/regions/...). */
  region?: string
  /** Only benches whose name contains this text (case-insensitive). */
  q?: string
}

const BENCHES = '/api/v1/benches'
const BENCH = '/api/v1/benches/{id}'

export async function listBenches(query: BenchQuery): Promise<BenchPage> {
  return unwrap(
    await api.GET(BENCHES, {
      params: {
        query: { page: query.page, size: query.size, status: query.status, type: query.type?.length ? query.type : undefined, q: query.q || undefined, region: query.region, sort: query.sort ? [query.sort] : undefined },
      },
    }),
  )
}

export async function getBench(id: string): Promise<Bench> {
  return unwrap(await api.GET(BENCH, { params: { path: { id } } }))
}

export async function createBench(body: BenchRequest): Promise<Bench> {
  return unwrap(await api.POST(BENCHES, { body }))
}

export async function updateBench(id: string, body: BenchRequest): Promise<Bench> {
  return unwrap(await api.PUT(BENCH, { params: { path: { id } }, body }))
}

export async function deleteBench(id: string): Promise<void> {
  unwrap(await api.DELETE(BENCH, { params: { path: { id } } }))
}
