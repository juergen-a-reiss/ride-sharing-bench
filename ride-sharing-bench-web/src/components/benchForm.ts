// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import type { Bench, BenchRequest, BenchStatus, BenchType, Place } from '../api/client'

/** Flat, form-friendly shape of a bench (text fields are never null). */
export interface BenchForm {
  name: string
  description: string
  latitude: number | null
  longitude: number | null
  street: string
  postalCode: string
  city: string
  /** Selected targets (full place data, for map and chips); only the ids are sent. */
  targets: Place[]
  /** The side of the road: traffic towards this place stops here. Null: both directions. */
  direction: Place | null
  /** What it is: a real Mitfahrbank or a bus stop, car park, ... used as one. */
  type: BenchType
  status: BenchStatus
  version: number | null
}

export function emptyBenchForm(): BenchForm {
  return {
    name: '',
    description: '',
    latitude: null,
    longitude: null,
    street: '',
    postalCode: '',
    city: '',
    targets: [],
    direction: null,
    type: 'BENCH',
    status: 'ACTIVE',
    version: null,
  }
}

export function benchToForm(bench: Bench): BenchForm {
  return {
    name: bench.name,
    description: bench.description ?? '',
    latitude: bench.location.latitude,
    longitude: bench.location.longitude,
    street: bench.address?.street ?? '',
    postalCode: bench.address?.postalCode ?? '',
    city: bench.address?.city ?? '',
    targets: [...bench.targets],
    direction: bench.direction ?? null,
    type: bench.type,
    status: bench.status,
    version: bench.version,
  }
}

const blankToNull = (value: string) => (value.trim() === '' ? null : value.trim())

export function formToRequest(form: BenchForm): BenchRequest {
  const street = blankToNull(form.street)
  const postalCode = blankToNull(form.postalCode)
  const city = blankToNull(form.city)
  return {
    name: form.name.trim(),
    description: blankToNull(form.description),
    location: { latitude: form.latitude, longitude: form.longitude },
    address: street || postalCode || city ? { street, postalCode, city, countryCode: 'DE' } : null,
    targetIds: [...new Set(form.targets.map((t) => t.id))],
    directionId: form.direction?.id ?? null,
    type: form.type,
    status: form.status,
    version: form.version,
  }
}

/** "Denzen (Kirchberg)" for districts, the plain name otherwise. */
export function placeLabel(place: Pick<Place, 'name' | 'parentName'>): string {
  return place.parentName ? `${place.name} (${place.parentName})` : place.name
}
