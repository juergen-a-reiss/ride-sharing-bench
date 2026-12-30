// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

// What a problem report carries besides the user's description: versions, device, the
// last API calls, errors and screens, the data the app keeps on the phone, and the state
// of the open forms (views register a provider). Location data — start points (a home!),
// GPS, a trip's start — only with the user's consent (`includeLocation`).
//
// Never collected: tokens, passwords, the content of API requests (they may hold a start).

import { Capacitor } from '@capacitor/core'
import { isAuthenticated } from '../auth/authService'
import { ignoredBenches, lastStart, startPoints, targetHistory } from '../storage/driverStore'
import { benchHistory, ignoredDrivers, timeWindowMinutes } from '../storage/passengerStore'

export interface ApiCall {
  at: string
  method: string
  /** Without the query — it may hold coordinates. */
  path: string
  status: number | 'network-error'
  ms: number
  /** The Problem Details `detail` of an error response. */
  problem?: string
}

export interface CapturedError {
  at: string
  source: string
  message: string
  stack?: string
}

/** Options a view's provider gets: leave out everything that reveals a location unless allowed. */
export interface CollectOptions {
  includeLocation: boolean
}

type Provider = (options: CollectOptions) => unknown

const MAX_API_CALLS = 40
const MAX_ERRORS = 20
const MAX_NAVIGATION = 15

const apiCalls: ApiCall[] = []
const errors: CapturedError[] = []
const navigation: { at: string; path: string }[] = []
const providers = new Map<string, Provider>()

function remember<T>(list: T[], entry: T, max: number) {
  list.push(entry)
  if (list.length > max) list.splice(0, list.length - max)
}

export function recordApiCall(call: ApiCall): void {
  remember(apiCalls, call, MAX_API_CALLS)
}

export function recordError(source: string, error: unknown): void {
  const e = error instanceof Error ? error : new Error(String(error))
  remember(errors, { at: new Date().toISOString(), source, message: e.message, stack: e.stack?.split('\n').slice(0, 6).join('\n') }, MAX_ERRORS)
}

export function recordNavigation(path: string): void {
  remember(navigation, { at: new Date().toISOString(), path }, MAX_NAVIGATION)
}

/** A view's current state for reports; returns the function to unregister it. */
export function registerDiagnostics(name: string, provider: Provider): () => void {
  providers.set(name, provider)
  return () => {
    if (providers.get(name) === provider) providers.delete(name)
  }
}

/** package.json's version (vite.config.ts). */
export const APP_VERSION: string = import.meta.env.VITE_APP_VERSION ?? 'dev'

export function collectDiagnostics(options: CollectOptions, extra: Record<string, unknown> = {}): Record<string, unknown> {
  const views: Record<string, unknown> = {}
  for (const [name, provider] of providers) {
    try {
      views[name] = provider(options)
    } catch (error) {
      views[name] = { collectFailed: String(error) }
    }
  }
  return {
    collectedAt: new Date().toISOString(),
    app: { version: APP_VERSION, mode: import.meta.env.MODE, platform: Capacitor.getPlatform(), native: Capacitor.isNativePlatform() },
    device: {
      userAgent: navigator.userAgent,
      languages: [...navigator.languages],
      online: navigator.onLine,
      timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
      screen: { width: screen.width, height: screen.height, pixelRatio: devicePixelRatio },
      viewport: { width: innerWidth, height: innerHeight },
    },
    session: { loggedIn: isAuthenticated.value },
    navigation: [...navigation],
    apiCalls: [...apiCalls],
    errors: [...errors],
    phoneData: {
      // The start points are the driver's places — a home; with consent only.
      startPoints: options.includeLocation ? startPoints.value : { count: startPoints.value.length, names: startPoints.value.map((p) => p.name) },
      lastStart: lastStart.value,
      targetHistory: targetHistory.value,
      ignoredBenches: ignoredBenches.value,
      benchHistory: benchHistory.value,
      ignoredDrivers: ignoredDrivers.value,
      timeWindowMinutes: timeWindowMinutes.value,
    },
    views,
    ...extra,
  }
}

/** For tests. */
export function resetDiagnostics(): void {
  apiCalls.length = 0
  errors.length = 0
  navigation.length = 0
  providers.clear()
}
