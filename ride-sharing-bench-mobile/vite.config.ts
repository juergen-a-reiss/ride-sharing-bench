// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2
/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import vuetify from 'vite-plugin-vuetify'
import { readFileSync } from 'node:fs'

const { version } = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf-8')) as { version: string }

// https://vite.dev/config/
export default defineConfig({
  plugins: [vue(), vuetify({ autoImport: true })],
  // The app version in problem reports (src/diagnostics).
  define: { 'import.meta.env.VITE_APP_VERSION': JSON.stringify(version) },
  // The e2e tests' own dev server gets its own cache (and with it its own Vite lock), so
  // it runs next to the developer's `npm run dev` (playwright.config.ts).
  cacheDir: process.env.VITE_CACHE_DIR ?? 'node_modules/.vite',
  // Capacitor plugins load their web implementation lazily; without pre-bundling, Vite
  // discovers them at runtime and reloads the page (mid-flow, e.g. in e2e tests).
  optimizeDeps: {
    include: ['@capacitor/core', '@capacitor/preferences', '@capacitor/geolocation', '@capacitor/local-notifications', 'leaflet', 'oidc-client-ts', 'openapi-fetch', 'vue-i18n', 'vue-router'],
  },
  server: {
    // Transform the lazily loaded views at startup, so their dependencies are found (and
    // pre-bundled) before the first page needs them — no reload mid-way.
    warmup: { clientFiles: ['./src/views/*.vue', './src/components/*.vue'] },
    port: 5174, // the web app uses 5173
    strictPort: true,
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
