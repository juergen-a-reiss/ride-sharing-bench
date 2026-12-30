// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { describe, expect, it } from 'vitest'
import { ApiError, unwrap } from './problem'

describe('unwrap', () => {
  it('returns data on success', () => {
    expect(unwrap({ data: 42, response: new Response(null, { status: 200 }) })).toBe(42)
  })

  it('turns a problem detail into an ApiError with its detail as message', () => {
    const call = () =>
      unwrap({ error: { status: 409, title: 'Conflict', detail: 'modified by someone else' }, response: new Response(null, { status: 409 }) })
    expect(call).toThrow(ApiError)
    expect(call).toThrow('modified by someone else')
    try {
      call()
    } catch (e) {
      expect((e as ApiError).isConflict).toBe(true)
    }
  })
})
