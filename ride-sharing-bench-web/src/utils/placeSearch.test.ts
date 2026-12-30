// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

// Copy of ride-sharing-bench-mobile/src/utils/places.test.ts — keep in sync.

import { describe, expect, it } from 'vitest'
import { placeLabel } from '../components/benchForm'
import { rankPlaces, withSelected } from './placeSearch'

// In the catalogue's order (by distance): the districts happen to come first.
const PLACES = [
  { name: 'Grombühl', parentName: 'Würzburg' },
  { name: 'Frauenland', parentName: 'Würzburg' },
  { name: 'Würzburg-Heuchelhof', parentName: null },
  { name: 'Lengfeld', parentName: 'Würzburg' },
  { name: 'Würzburg', parentName: null },
  { name: 'Bad Würzburgen', parentName: null }, // invented: a word starting with the query
  { name: 'Unterwürzburg', parentName: null }, // invented: contains it
  { name: 'Rottendorf', parentName: null },
]

const labels = (text: string) => rankPlaces(PLACES, text).map(placeLabel)

describe('rankPlaces', () => {
  it('puts the place itself first, its districts last', () => {
    expect(labels('Würzburg')).toEqual([
      'Würzburg',
      'Würzburg-Heuchelhof',
      'Bad Würzburgen',
      'Unterwürzburg',
      'Grombühl (Würzburg)',
      'Frauenland (Würzburg)',
      'Lengfeld (Würzburg)',
    ])
  })

  it('finds a district by the start of its name', () => {
    expect(labels('Grom')).toEqual(['Grombühl (Würzburg)'])
  })

  it('ignores case, accents and surrounding blanks', () => {
    expect(labels('  wurzb ')[0]).toBe('Würzburg')
    expect(labels('GROMBUHL')).toEqual(['Grombühl (Würzburg)'])
  })

  it('places before districts of the same quality', () => {
    const places = [
      { name: 'Altstadt', parentName: 'Würzburg' },
      { name: 'Altstadt', parentName: null },
    ]
    expect(rankPlaces(places, 'altstadt').map(placeLabel)).toEqual(['Altstadt', 'Altstadt (Würzburg)'])
  })

  it('returns everything unchanged without text', () => {
    expect(rankPlaces(PLACES, '')).toEqual(PLACES)
    expect(rankPlaces(PLACES, 'xyz')).toEqual([])
  })
})

describe('withSelected', () => {
  it('appends selected places the text does not match, once', () => {
    const a = { id: 'a' }
    const b = { id: 'b' }
    expect(withSelected([a], [b, a, null])).toEqual([a, b])
  })
})
