// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

/**
 * The languages the app speaks, each named in itself ("Deutsch", "English", "Français"), so
 * everyone finds theirs whatever language is showing. A new language: its messages in
 * i18n/<code>.ts, registered in plugins/i18n.ts, and its name here.
 */
export const LANGUAGE_NAMES = { de: 'Deutsch', en: 'English' } as const

export type Locale = keyof typeof LANGUAGE_NAMES

/** When neither a stored choice nor the browser's languages match. */
export const DEFAULT_LOCALE: Locale = 'en'

const byName = new Intl.Collator(undefined, { sensitivity: 'base' })

/** For the language dropdown: alphabetically by name, ignoring case (and accents). */
export const LANGUAGES: readonly { code: Locale; name: string }[] = (Object.keys(LANGUAGE_NAMES) as Locale[])
  .map((code) => ({ code, name: LANGUAGE_NAMES[code] }))
  .sort((a, b) => byName.compare(a.name, b.name))

export const isLocale = (value: unknown): value is Locale => typeof value === 'string' && Object.hasOwn(LANGUAGE_NAMES, value)

/**
 * The language to start with: the user's earlier choice; on the first visit the first of
 * the browser's preferred languages we speak ("de-AT" -> de); otherwise English.
 */
export function pickLocale(stored: string | null, browserLanguages: readonly string[]): Locale {
  if (isLocale(stored)) return stored
  for (const tag of browserLanguages) {
    const primary = tag.toLowerCase().split(/[-_]/)[0]
    if (isLocale(primary)) return primary
  }
  return DEFAULT_LOCALE
}
