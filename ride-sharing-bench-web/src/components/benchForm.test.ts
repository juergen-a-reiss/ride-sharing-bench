// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { describe, expect, it } from 'vitest'
import type { Bench } from '../api/client'
import { benchToForm, emptyBenchForm, formToRequest, placeLabel } from './benchForm'

const bench: Bench = {
  id: 'abc',
  name: 'Marktplatz',
  description: null,
  location: { latitude: 49.9, longitude: 7.4 },
  address: { street: null, postalCode: '55481', city: 'Kirchberg', countryCode: 'DE' },
  targets: [
    {
      id: 'osm:node:2',
      name: 'Denzen',
      kind: 'SUBURB',
      parentName: 'Kirchberg',
      location: { latitude: 49.95, longitude: 7.42 },
      distanceMeters: 400,
      near: null,
    },
  ],
  direction: {
    id: 'osm:node:3',
    name: 'Simmern',
    kind: 'TOWN',
    parentName: null,
    location: { latitude: 49.98, longitude: 7.52 },
    distanceMeters: 7600,
    near: null,
  },
  type: 'BUS_STOP',
  status: 'ACTIVE',
  version: 3,
  createdAt: '2026-12-15T10:00:00Z',
  modifiedAt: '2026-12-15T10:00:00Z',
}

describe('benchForm', () => {
  it('round-trips a bench and keeps the version for optimistic locking', () => {
    const request = formToRequest(benchToForm(bench))
    expect(request).toEqual({
      name: 'Marktplatz',
      description: null,
      location: { latitude: 49.9, longitude: 7.4 },
      address: { street: null, postalCode: '55481', city: 'Kirchberg', countryCode: 'DE' },
      targetIds: ['osm:node:2'],
      directionId: 'osm:node:3',
      type: 'BUS_STOP',
      status: 'ACTIVE',
      version: 3,
    })
  })

  it('sends no address when all address fields are blank, and no version for new benches', () => {
    const request = formToRequest({ ...emptyBenchForm(), name: ' Bank ', street: '  ' })
    expect(request.name).toBe('Bank')
    expect(request.type).toBe('BENCH')
    expect(request.address).toBeNull()
    expect(request.version).toBeNull()
    expect(request.directionId).toBeNull() // both sides of the road
  })

  it('sends each target id once', () => {
    const denzen = bench.targets[0]!
    const request = formToRequest({ ...emptyBenchForm(), targets: [denzen, denzen] })
    expect(request.targetIds).toEqual(['osm:node:2'])
  })

  it('labels districts with their town', () => {
    expect(placeLabel(bench.targets[0]!)).toBe('Denzen (Kirchberg)')
    expect(placeLabel({ name: 'Simmern', parentName: null })).toBe('Simmern')
  })
})
