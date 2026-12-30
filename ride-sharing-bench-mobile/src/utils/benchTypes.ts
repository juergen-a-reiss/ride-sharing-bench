// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import type { BenchType } from '../api/client'

/**
 * How each bench type looks (mirrors the web app's components/benchTypes.ts). Only BENCH
 * (a real Mitfahrbank) is a solid orange pin; the others are white pins with a coloured
 * symbol: a bus stop, a car park, a marked spot without a bench, or not confirmed.
 */
export interface BenchTypeStyle {
  /** Material Design Icons class, e.g. "mdi-bus-stop". */
  icon: string
  color: string
}

export const BENCH_TYPE_STYLES: Record<BenchType, BenchTypeStyle> = {
  BENCH: { icon: 'mdi-seat-passenger', color: '#e65100' },
  PICKUP_POINT: { icon: 'mdi-hand-wave', color: '#6a1b9a' },
  BUS_STOP: { icon: 'mdi-bus-stop', color: '#00796b' },
  CARPOOL_PARKING: { icon: 'mdi-parking', color: '#1565c0' },
  OTHER: { icon: 'mdi-map-marker-radius', color: '#546e7a' },
  UNKNOWN: { icon: 'mdi-help', color: '#757575' },
}

/** Style of a type; unknown values (an older app, a newer backend) look like UNKNOWN. */
export const benchTypeStyle = (type: BenchType | undefined): BenchTypeStyle =>
  (type && BENCH_TYPE_STYLES[type]) || BENCH_TYPE_STYLES.UNKNOWN
