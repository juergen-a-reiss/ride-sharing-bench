// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { computed, ref, watch } from 'vue'
import type { Bounds, Region, Subdivision } from '../api/client'

/**
 * The region the user works in — one for the whole app (list, map, new benches) and kept
 * across visits: a country, optionally one of its states, optionally an area or a circle
 * inside ("Unterfranken", "Würzburg, 20 km"). The most specific one filters.
 */
export interface RegionScope {
  /** ISO 3166-1 alpha-2. */
  country: string
  state: Subdivision | null
  region: Region | null
}

export const REGION_STORAGE_KEY = 'ride-sharing-bench-region'
const DEFAULT_SCOPE: RegionScope = { country: 'DE', state: null, region: null }

function load(): RegionScope {
  try {
    const stored = JSON.parse(localStorage.getItem(REGION_STORAGE_KEY) ?? 'null') as Partial<RegionScope> | null
    if (stored && typeof stored.country === 'string') {
      return { country: stored.country, state: stored.state ?? null, region: stored.region ?? null }
    }
  } catch {
    // unreadable: start afresh
  }
  return { ...DEFAULT_SCOPE }
}

export const regionScope = ref<RegionScope>(load())
watch(regionScope, (value) => localStorage.setItem(REGION_STORAGE_KEY, JSON.stringify(value)), { deep: true })

/**
 * What the user last typed into the area field, and what it found: reopening the field
 * offers these again (not just the chosen one). The text is kept across visits, the results
 * are fetched again when needed.
 */
export interface RegionSearchState {
  text: string
  results: Region[]
  complete: boolean
}

export const REGION_SEARCH_STORAGE_KEY = 'ride-sharing-bench-region-search'
export const regionSearch = ref<RegionSearchState>({ text: localStorage.getItem(REGION_SEARCH_STORAGE_KEY) ?? '', results: [], complete: true })
watch(
  () => regionSearch.value.text,
  (text) => (text ? localStorage.setItem(REGION_SEARCH_STORAGE_KEY, text) : localStorage.removeItem(REGION_SEARCH_STORAGE_KEY)),
)

/** A new country or state, or the field cleared: the old suggestions no longer apply. */
export function resetRegionSearch() {
  regionSearch.value = { text: '', results: [], complete: true }
}

/** The region id to filter by (GET /benches?region=...); null: the whole country. */
export const scopeRegionId = computed(() => regionScope.value.region?.id ?? regionScope.value.state?.id ?? null)

/** Where the map shows the scope, and where a new bench is placed first; null: the country. */
export const scopeBounds = computed<Bounds | null>(() => regionScope.value.region?.bounds ?? regionScope.value.state?.bounds ?? null)

export function setCountry(country: string) {
  if (country === regionScope.value.country) return
  regionScope.value = { country, state: null, region: null }
  resetRegionSearch()
}

/** A new state: the area inside the old one no longer applies. */
export function setState(state: Subdivision | null) {
  if (state?.id === regionScope.value.state?.id) return
  regionScope.value = { ...regionScope.value, state, region: null }
  resetRegionSearch()
}

export function setRegion(region: Region | null) {
  regionScope.value = { ...regionScope.value, region }
}
