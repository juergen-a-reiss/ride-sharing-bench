// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { computed, ref } from 'vue'
import type { TripTarget } from '../api/client'
import { readPref as read, writePref as write } from './prefs'
import { recordTargetUse, suggestedTargets, type TargetUse } from './targetHistory'

// The driver's personal data lives on the phone only (Capacitor Preferences: native
// key-value storage on Android/iOS, localStorage in the browser). The server never sees
// home or work addresses — a trip offer is computed from the start point and stored without it.

export interface StartPoint {
  id: string
  name: string
  latitude: number
  longitude: number
}

export interface IgnoredBench {
  id: string
  name: string
}

const KEYS = {
  startPoints: 'driver.startPoints',
  targetHistory: 'driver.targetHistory',
  ignoredBenches: 'driver.ignoredBenches',
  lastStart: 'driver.lastStart',
} as const

/** The start point "where I am now" — always there, resolved via GPS when used. */
export const CURRENT_LOCATION = 'current-location'

export const startPoints = ref<StartPoint[]>([])
export const targetHistory = ref<TargetUse[]>([])
export const ignoredBenches = ref<IgnoredBench[]>([])
/** Id of the start point used last (or CURRENT_LOCATION). */
export const lastStart = ref<string>(CURRENT_LOCATION)

export const suggestions = computed(() => suggestedTargets(targetHistory.value))
export const ignoredBenchIds = computed(() => new Set(ignoredBenches.value.map((b) => b.id)))

/** Called once at startup. */
export async function loadDriverData(): Promise<void> {
  startPoints.value = await read(KEYS.startPoints, [])
  targetHistory.value = await read(KEYS.targetHistory, [])
  ignoredBenches.value = await read(KEYS.ignoredBenches, [])
  lastStart.value = await read(KEYS.lastStart, CURRENT_LOCATION)
}

export async function saveStartPoint(point: Omit<StartPoint, 'id'> & { id?: string }): Promise<StartPoint> {
  const saved: StartPoint = { ...point, id: point.id ?? crypto.randomUUID() }
  const exists = startPoints.value.some((p) => p.id === saved.id)
  startPoints.value = exists
    ? startPoints.value.map((p) => (p.id === saved.id ? saved : p))
    : [...startPoints.value, saved]
  await write(KEYS.startPoints, startPoints.value)
  return saved
}

export async function deleteStartPoint(id: string): Promise<void> {
  startPoints.value = startPoints.value.filter((p) => p.id !== id)
  await write(KEYS.startPoints, startPoints.value)
  if (lastStart.value === id) await rememberStart(CURRENT_LOCATION)
}

export async function rememberStart(id: string): Promise<void> {
  lastStart.value = id
  await write(KEYS.lastStart, id)
}

export async function recordTarget(place: TripTarget): Promise<void> {
  targetHistory.value = recordTargetUse(targetHistory.value, place)
  await write(KEYS.targetHistory, targetHistory.value)
}

export async function setBenchIgnored(bench: IgnoredBench, ignored: boolean): Promise<void> {
  const others = ignoredBenches.value.filter((b) => b.id !== bench.id)
  ignoredBenches.value = ignored ? [...others, bench] : others
  await write(KEYS.ignoredBenches, ignoredBenches.value)
}
