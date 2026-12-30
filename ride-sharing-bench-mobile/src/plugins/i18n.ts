// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { createI18n } from 'vue-i18n'
import de from '../i18n/de'
import en from '../i18n/en'
import { DEFAULT_LOCALE, pickLocale } from '../i18n/languages'

export const LOCALE_STORAGE_KEY = 'ride-sharing-bench-locale'

// The choice is stored on every change (App.vue) — so the browser's language only decides
// on the very first visit.
const browserLanguages = navigator.languages?.length ? navigator.languages : [navigator.language]

export const i18n = createI18n({
  legacy: false,
  locale: pickLocale(localStorage.getItem(LOCALE_STORAGE_KEY), browserLanguages),
  fallbackLocale: DEFAULT_LOCALE,
  messages: { de, en },
  datetimeFormats: {
    de: {
      short: { dateStyle: 'medium', timeStyle: 'short' },
      day: { weekday: 'short', day: 'numeric', month: 'short' },
      time: { hour: '2-digit', minute: '2-digit' },
    },
    en: {
      short: { dateStyle: 'medium', timeStyle: 'short' },
      day: { weekday: 'short', day: 'numeric', month: 'short' },
      time: { hour: '2-digit', minute: '2-digit' },
    },
  },
})
