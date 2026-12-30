// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { describe, expect, it } from 'vitest'
import { LANGUAGES, pickLocale } from './languages'

describe('languages', () => {
  it('are named in themselves and sorted by name, ignoring case', () => {
    expect(LANGUAGES.map((l) => l.name)).toEqual(['Deutsch', 'English'])
  })

  it('start with the stored choice', () => {
    expect(pickLocale('de', ['en-US'])).toBe('de')
    expect(pickLocale('en', ['de-DE'])).toBe('en')
  })

  it('use the first browser language we speak on the first visit', () => {
    expect(pickLocale(null, ['de-AT', 'en'])).toBe('de')
    expect(pickLocale(null, ['fr-FR', 'DE'])).toBe('de')
    expect(pickLocale(null, ['en_GB'])).toBe('en')
  })

  it('fall back to English', () => {
    expect(pickLocale(null, ['fr-FR', 'it'])).toBe('en')
    expect(pickLocale(null, [])).toBe('en')
    expect(pickLocale('xx', [])).toBe('en') // a language no longer offered
  })
})
