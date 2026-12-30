// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import type { BenchType } from '../api/client'

/**
 * How each bench type looks — one place for map pins, legend, list and form. Only BENCH
 * (a real Mitfahrbank) is a solid orange pin; the others are white pins with a coloured
 * symbol, so "real bench or not" reads at a glance and the symbol tells what it is.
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

/** In this order in lists, legend and filters. */
export const BENCH_TYPES = Object.keys(BENCH_TYPE_STYLES) as BenchType[]
