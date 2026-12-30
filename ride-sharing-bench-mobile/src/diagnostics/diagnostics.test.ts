// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { beforeEach, describe, expect, it } from 'vitest'
import { startPoints } from '../storage/driverStore'
import { collectDiagnostics, recordApiCall, recordError, registerDiagnostics, resetDiagnostics } from './diagnostics'

const HOME = { id: 'sp-1', name: 'Zuhause', latitude: 49.8588, longitude: 10.0108 }

describe('collectDiagnostics', () => {
  beforeEach(() => {
    resetDiagnostics()
    startPoints.value = [HOME]
  })

  it('leaves out every location without consent — start points only by name', () => {
    registerDiagnostics('drive', ({ includeLocation }) => ({ start: includeLocation ? { latitude: 49.85 } : 'set' }))

    const data = collectDiagnostics({ includeLocation: false })
    const json = JSON.stringify(data)
    expect(json).not.toContain('49.8588')
    expect(json).not.toContain('49.85')
    expect(data.phoneData).toMatchObject({ startPoints: { count: 1, names: ['Zuhause'] } })
    expect(data.views).toEqual({ drive: { start: 'set' } })
  })

  it('includes them with consent', () => {
    registerDiagnostics('drive', ({ includeLocation }) => ({ start: includeLocation ? { latitude: 49.85 } : 'set' }))

    const data = collectDiagnostics({ includeLocation: true }, { gps: { latitude: 49.9, longitude: 10.0 } })
    expect(data.phoneData).toMatchObject({ startPoints: [HOME] })
    expect(data.views).toEqual({ drive: { start: { latitude: 49.85 } } })
    expect(data.gps).toEqual({ latitude: 49.9, longitude: 10.0 })
  })

  it('keeps only the latest API calls and errors; a failing view does not break the report', () => {
    for (let i = 0; i < 50; i++) recordApiCall({ at: '', method: 'GET', path: `/api/v1/x/${i}`, status: 200, ms: 1 })
    recordError('test', new Error('kaputt'))
    registerDiagnostics('broken', () => {
      throw new Error('oops')
    })

    const data = collectDiagnostics({ includeLocation: false })
    const calls = data.apiCalls as { path: string }[]
    expect(calls).toHaveLength(40)
    expect(calls.at(-1)!.path).toBe('/api/v1/x/49')
    expect(data.errors).toMatchObject([{ source: 'test', message: 'kaputt' }])
    expect(data.views).toEqual({ broken: { collectFailed: 'Error: oops' } })
  })

  it('unregistering removes a view', () => {
    const unregister = registerDiagnostics('ride', () => ({ bench: null }))
    unregister()
    expect(collectDiagnostics({ includeLocation: false }).views).toEqual({})
  })
})
