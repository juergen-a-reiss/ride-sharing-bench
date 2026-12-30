// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2
/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import vuetify from 'vite-plugin-vuetify'

// https://vite.dev/config/
export default defineConfig({
  plugins: [vue(), vuetify({ autoImport: true })],
  // The e2e tests' own dev server gets its own cache (and with it its own Vite lock), so
  // it runs next to the developer's `npm run dev` (playwright.config.ts).
  cacheDir: process.env.VITE_CACHE_DIR ?? 'node_modules/.vite',
  // Lazily loaded views pull these in; without pre-bundling, Vite discovers them on first
  // use and reloads the page — e.g. in the middle of a login (first e2e test after a start).
  optimizeDeps: {
    include: ['leaflet', 'leaflet.markercluster', 'oidc-client-ts', 'openapi-fetch', 'vue-i18n', 'vue-router'],
  },
  server: {
    // Transform the lazily loaded views at startup, so their dependencies are found (and
    // pre-bundled) before the first page needs them — no reload mid-way.
    warmup: { clientFiles: ['./src/views/*.vue', './src/components/*.vue'] },
    port: 5173,
    // Same-origin in dev as in production (nginx proxies /api there too), so the
    // browser never needs CORS. The backend path already starts with /api/v1.
    proxy: {
      // BACKEND_URL: e.g. a second backend instance for tests; default: the one in IntelliJ.
      '/api': { target: process.env.BACKEND_URL ?? 'http://localhost:8080', changeOrigin: true },
    },
  },
  test: {
    environment: 'jsdom',
    include: ['src/**/*.test.ts'],
    server: { deps: { inline: ['vuetify'] } },
  },
})
