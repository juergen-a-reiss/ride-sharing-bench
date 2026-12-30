// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { describe, expect, it } from 'vitest'
import { countdown, numericId, upcomingReminders } from './reminders'

const at = (hh: number, mm: number) => new Date(Date.UTC(2026, 11, 16, hh, mm))

describe('pickup reminders', () => {
  it('reminds 30, 10 and 0 minutes before the ETA — only those still ahead', () => {
    expect(upcomingReminders(at(9, 0), at(8, 0)).map((r) => r.minutesBefore)).toEqual([30, 10, 0])
    expect(upcomingReminders(at(9, 0), at(8, 45)).map((r) => r.minutesBefore)).toEqual([10, 0])
    expect(upcomingReminders(at(9, 0), at(9, 1))).toEqual([])
    expect(upcomingReminders(at(9, 0), at(8, 0))[0]!.at).toEqual(at(8, 30))
  })

  it('shows the countdown from 30 minutes before', () => {
    expect(countdown(at(9, 0), at(8, 20))).toEqual({ visible: false, minutes: 40 })
    expect(countdown(at(9, 0), at(8, 30))).toEqual({ visible: true, minutes: 30 })
    expect(countdown(at(9, 0), at(9, 5))).toEqual({ visible: true, minutes: 0 })
  })

  it('derives stable integer ids', () => {
    expect(numericId('abc')).toBe(numericId('abc'))
    expect(numericId('abc')).not.toBe(numericId('abd'))
    expect(numericId('x'.repeat(100))).toBeGreaterThanOrEqual(0)
  })
})
