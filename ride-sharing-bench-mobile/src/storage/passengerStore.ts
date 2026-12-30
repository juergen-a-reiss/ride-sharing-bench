// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { computed, ref } from 'vue'
import { readPref, writePref } from './prefs'

// The passenger's personal data — on the phone only, like the driver's (driverStore.ts).

export interface RememberedBench {
  id: string
  name: string
}

export interface IgnoredDriver {
  /** The backend's stable pseudonym (TripResponse.driverRef). */
  ref: string
  name: string
}

const KEYS = {
  benchHistory: 'passenger.benchHistory',
  ignoredDrivers: 'passenger.ignoredDrivers',
  timeWindow: 'passenger.timeWindowMinutes',
} as const

export const BENCH_HISTORY_LIMIT = 10
export const TIME_WINDOW_OPTIONS = [30, 60, 90, 120] as const
export const DEFAULT_TIME_WINDOW = 60

/** Benches selected before, most recent first. */
export const benchHistory = ref<RememberedBench[]>([])
export const ignoredDrivers = ref<IgnoredDriver[]>([])
/** Offers are shown if they arrive at the bench within requested time +/- this. */
export const timeWindowMinutes = ref<number>(DEFAULT_TIME_WINDOW)

export const ignoredDriverRefs = computed(() => new Set(ignoredDrivers.value.map((d) => d.ref)))

export async function loadPassengerData(): Promise<void> {
  benchHistory.value = await readPref(KEYS.benchHistory, [])
  ignoredDrivers.value = await readPref(KEYS.ignoredDrivers, [])
  timeWindowMinutes.value = await readPref(KEYS.timeWindow, DEFAULT_TIME_WINDOW)
}

export async function rememberBench(bench: RememberedBench): Promise<void> {
  benchHistory.value = [bench, ...benchHistory.value.filter((b) => b.id !== bench.id)].slice(0, BENCH_HISTORY_LIMIT)
  await writePref(KEYS.benchHistory, benchHistory.value)
}

export async function setDriverIgnored(driver: IgnoredDriver, ignored: boolean): Promise<void> {
  const others = ignoredDrivers.value.filter((d) => d.ref !== driver.ref)
  ignoredDrivers.value = ignored ? [...others, driver] : others
  await writePref(KEYS.ignoredDrivers, ignoredDrivers.value)
}

export async function setTimeWindow(minutes: number): Promise<void> {
  timeWindowMinutes.value = minutes
  await writePref(KEYS.timeWindow, minutes)
}
