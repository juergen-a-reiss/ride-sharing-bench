// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

/** Minutes before the driver's ETA at the bench at which the passenger is reminded. */
export const REMINDER_MINUTES = [30, 10, 0] as const

/** The reminders still ahead of [now] for a pickup at [eta]. */
export function upcomingReminders(eta: Date, now: Date = new Date()): { minutesBefore: number; at: Date }[] {
  return REMINDER_MINUTES.map((minutesBefore) => ({ minutesBefore, at: new Date(eta.getTime() - minutesBefore * 60_000) })).filter(
    (r) => r.at.getTime() > now.getTime(),
  )
}

/** A stable positive 31-bit id (local notifications need integer ids). */
export function numericId(text: string): number {
  let hash = 0
  for (let i = 0; i < text.length; i++) hash = (Math.imul(31, hash) + text.charCodeAt(i)) | 0
  return Math.abs(hash) % 1_000_000_000
}

/** Countdown state for a pickup: visible from 30 minutes before the ETA. */
export function countdown(eta: Date, now: Date = new Date()): { visible: boolean; minutes: number } {
  const minutes = Math.ceil((eta.getTime() - now.getTime()) / 60_000)
  return { visible: minutes <= REMINDER_MINUTES[0], minutes: Math.max(0, minutes) }
}
