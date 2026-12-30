// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import type { TripTarget } from '../api/client'

/** How often and when the driver chose a target — kept on the phone only. */
export interface TargetUse {
  place: TripTarget
  uses: number
  /** ISO timestamp */
  lastUsedAt: string
}

/** The last ones used are always offered, on top. */
export const ALWAYS_OFFERED_RECENT = 3
/** Then the most used ones — up to 3 + 10 = 13 suggestions. */
export const MOST_USED = 10
/** Older entries are dropped so the counts can't grow forever. */
export const HISTORY_LIMIT = 50

/** Records that [place] was chosen; returns the new history (newest first). */
export function recordTargetUse(history: TargetUse[], place: TripTarget, now: Date = new Date()): TargetUse[] {
  const existing = history.find((entry) => entry.place.id === place.id)
  const updated: TargetUse = { place, uses: (existing?.uses ?? 0) + 1, lastUsedAt: now.toISOString() }
  return [updated, ...history.filter((entry) => entry.place.id !== place.id)].slice(0, HISTORY_LIMIT)
}

/**
 * The targets to offer: the 3 used last (most recent first), then up to 10 further ones
 * by number of uses (ties: more recent first).
 */
export function suggestedTargets(history: TargetUse[]): TargetUse[] {
  const byRecency = [...history].sort((a, b) => b.lastUsedAt.localeCompare(a.lastUsedAt))
  const recent = byRecency.slice(0, ALWAYS_OFFERED_RECENT)
  const mostUsed = byRecency
    .slice(ALWAYS_OFFERED_RECENT)
    .sort((a, b) => b.uses - a.uses || b.lastUsedAt.localeCompare(a.lastUsedAt))
    .slice(0, MOST_USED)
  return [...recent, ...mostUsed]
}
