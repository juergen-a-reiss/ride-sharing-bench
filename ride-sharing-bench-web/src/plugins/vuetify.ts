// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import 'vuetify/styles'
import '@mdi/font/css/materialdesignicons.css'
import { createVuetify } from 'vuetify'
import { de, en } from 'vuetify/locale'

export const THEME_STORAGE_KEY = 'ride-sharing-bench-theme'

const vuetify = createVuetify({
  icons: { defaultSet: 'mdi' },
  locale: { locale: 'en', fallback: 'en', messages: { de, en } }, // set from vue-i18n in App.vue
  theme: {
    themes: {
      light: { colors: { primary: '#2e7d32', secondary: '#f9a825' } },
      dark: { dark: true, colors: { primary: '#66bb6a', secondary: '#fdd835' } },
    },
  },
})

// Before mount, so the first paint already has the right theme (no flash).
const stored = localStorage.getItem(THEME_STORAGE_KEY)
const prefersDark = window.matchMedia('(prefers-color-scheme: dark)').matches
vuetify.theme.change(stored === 'light' || stored === 'dark' ? stored : prefersDark ? 'dark' : 'light')

export default vuetify
