// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

/** "Denzen (Kirchberg)" for districts, the plain name otherwise. */
export function placeLabel(place: { name: string; parentName?: string | null }): string {
  return place.parentName ? `${place.name} (${place.parentName})` : place.name
}

export function formatKm(meters: number): string {
  return (meters / 1000).toLocaleString(undefined, { maximumFractionDigits: 1 })
}

// The search ranking below is copied to ride-sharing-bench-web/src/utils/placeSearch.ts — keep in sync.

/** Lower case, without accents: "Würzburg" ~ "wurzburg". ß stays (it's no accent). */
export function normalizeForSearch(text: string): string {
  return text.normalize('NFD').replace(/\p{M}/gu, '').toLocaleLowerCase('de')
}

/**
 * How well a place matches what was typed — lower is better, null = no match.
 * The place's own name counts first; its parent ("Grombühl (Würzburg)") only after all
 * name matches: who types "Würzburg" wants Würzburg, who wants Grombühl types "Grom".
 */
function matchRank(place: { name: string; parentName?: string | null }, query: string): number | null {
  const name = normalizeForSearch(place.name)
  if (name === query) return 0
  if (name.startsWith(query)) return 1
  if (name.split(/[\s\-/(),.]+/).some((word) => word.startsWith(query))) return 2
  if (name.includes(query)) return 3
  if (place.parentName && normalizeForSearch(place.parentName).includes(query)) return 4
  return null
}

/**
 * The places matching the typed text, best first; within the same quality places before
 * their districts, among names starting with the text the shorter first ("Würzb":
 * Würzburg before Würzburg-Heuchelhof), otherwise in the given order (the catalogue's).
 * Empty text: all, unchanged.
 */
export function rankPlaces<T extends { name: string; parentName?: string | null }>(places: readonly T[], text: string): T[] {
  const query = normalizeForSearch(text.trim())
  if (!query) return [...places]
  return places
    .map((place, index) => ({ place, index, rank: matchRank(place, query) }))
    .filter((entry): entry is { place: T; index: number; rank: number } => entry.rank !== null)
    .sort(
      (a, b) =>
        a.rank - b.rank ||
        Number(!!a.place.parentName) - Number(!!b.place.parentName) ||
        (a.rank === 1 ? a.place.name.length - b.place.name.length : 0) ||
        a.index - b.index,
    )
    .map((entry) => entry.place)
}

/**
 * The ranked places plus the selected ones that don't match the text (at the end): the
 * autocomplete needs them in its items to show the selection (chip / input text).
 */
export function withSelected<T extends { id: string }>(ranked: readonly T[], selected: readonly (T | null | undefined)[]): T[] {
  const ids = new Set(ranked.map((p) => p.id))
  return [...ranked, ...selected.filter((p): p is T => !!p && !ids.has(p.id))]
}
