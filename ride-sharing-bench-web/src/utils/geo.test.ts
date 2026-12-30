// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { describe, expect, it } from 'vitest'
import { angleBetween, bearingDegrees, destinationPoint, distanceMeters, isInDirection } from './geo'

// Estenfeld, B19 — Würzburg lies south-west, Schweinfurt north-east.
const bench = { latitude: 49.8557, longitude: 10.019 }
const wuerzburg = { latitude: 49.7913, longitude: 9.9534 }
const schweinfurt = { latitude: 50.0492, longitude: 10.2194 }
const rottendorf = { latitude: 49.7953, longitude: 10.0255 } // south
const bergtheim = { latitude: 49.898, longitude: 10.0696 } // north-east

describe('directions', () => {
  it('computes compass bearings and their differences', () => {
    expect(bearingDegrees(50, 10, 50.1, 10)).toBeCloseTo(0)
    expect(bearingDegrees(50, 10, 50, 10.1)).toBeCloseTo(90, 0)
    expect(angleBetween(350, 10)).toBe(20)
    expect(angleBetween(90, 270)).toBe(180)
  })

  it('offers only targets on the side of the road of the direction', () => {
    expect(isInDirection(bench, wuerzburg, rottendorf)).toBe(true) // ~38° off — within ±60°
    expect(isInDirection(bench, wuerzburg, bergtheim)).toBe(false)
    expect(isInDirection(bench, schweinfurt, bergtheim)).toBe(true)
    expect(isInDirection(bench, schweinfurt, wuerzburg)).toBe(false)
  })

  it('always accepts places right next to the bench', () => {
    const nextDoor = { latitude: 49.86, longitude: 10.025 } // ~650 m, any bearing
    expect(isInDirection(bench, wuerzburg, nextDoor)).toBe(true)
  })

  it('computes points at a distance and bearing (round trip)', () => {
    const p = destinationPoint(bench, 45, 10_000)
    expect(distanceMeters(bench.latitude, bench.longitude, p.latitude, p.longitude)).toBeCloseTo(10_000, -1)
    expect(bearingDegrees(bench.latitude, bench.longitude, p.latitude, p.longitude)).toBeCloseTo(45, 0)
  })
})
