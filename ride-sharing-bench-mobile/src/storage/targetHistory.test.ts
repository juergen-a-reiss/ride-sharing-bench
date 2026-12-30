// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { describe, expect, it } from 'vitest'
import type { TripTarget } from '../api/client'
import { HISTORY_LIMIT, recordTargetUse, suggestedTargets, type TargetUse } from './targetHistory'

const place = (n: number): TripTarget => ({
  id: `osm:node:${n}`,
  name: `Ort ${n}`,
  kind: 'VILLAGE',
  parentName: null,
  location: { latitude: 50, longitude: 7 },
})

/** Uses the places in this order, one minute apart. */
function useInOrder(ids: number[]): TargetUse[] {
  let history: TargetUse[] = []
  ids.forEach((id, i) => {
    history = recordTargetUse(history, place(id), new Date(Date.UTC(2026, 0, 1, 8, i)))
  })
  return history
}

describe('target history', () => {
  it('counts uses per place', () => {
    const history = useInOrder([1, 2, 1, 1])
    expect(history.map((h) => [h.place.id, h.uses])).toEqual([
      ['osm:node:1', 3],
      ['osm:node:2', 1],
    ])
  })

  it('offers the last 3 on top, then up to 10 by number of uses', () => {
    // 20 is used most, but long ago; 30..33 once; the last three are 5, 6, 7.
    const history = useInOrder([20, 20, 20, 21, 21, 30, 31, 32, 33, 40, 41, 42, 43, 44, 45, 46, 5, 6, 7])
    const ids = suggestedTargets(history).map((h) => Number(h.place.id.split(':')[2]))

    expect(ids.slice(0, 3)).toEqual([7, 6, 5])
    expect(ids.slice(3, 5)).toEqual([20, 21])
    expect(ids).toHaveLength(13)
    // the rest: used once each, most recent first
    expect(ids.slice(5)).toEqual([46, 45, 44, 43, 42, 41, 40, 33])
  })

  it('a recent place is not offered twice', () => {
    const ids = suggestedTargets(useInOrder([1, 1, 1, 2, 3])).map((h) => h.place.id)
    expect(ids).toEqual(['osm:node:3', 'osm:node:2', 'osm:node:1'])
  })

  it('keeps the history bounded', () => {
    const history = useInOrder(Array.from({ length: HISTORY_LIMIT + 10 }, (_, i) => i))
    expect(history).toHaveLength(HISTORY_LIMIT)
    expect(history[0]!.place.id).toBe(`osm:node:${HISTORY_LIMIT + 9}`)
  })
})
