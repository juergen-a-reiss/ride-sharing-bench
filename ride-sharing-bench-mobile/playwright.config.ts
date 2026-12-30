// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2
import { defineConfig, devices } from '@playwright/test'
import { APP_URL, E2E_PORT } from './e2e/ports'

// End-to-end tests in headless Chromium with a phone viewport, against a running backend
// (default :8080; BACKEND_URL=http://localhost:8081 for a second instance) and Keycloak
// in minikube. GPS is simulated (Kirchberg, Hunsrück).
export default defineConfig({
  testDir: 'e2e',
  fullyParallel: false,
  workers: 1, // one login per user at a time — Keycloak refuses simultaneous ones
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: APP_URL,
    locale: 'de-DE',
    timezoneId: 'Europe/Berlin',
    geolocation: { latitude: 49.9466, longitude: 7.4089 },
    permissions: ['geolocation'],
    // Keycloak's certificate comes from the local dev CA. Tests only.
    ignoreHTTPSErrors: true,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    { name: 'android', use: { ...devices['Pixel 7'] } },
    { name: 'iphone', use: { ...devices['iPhone 15'], browserName: 'chromium' } },
  ],
  webServer: {
    // Own dev server (BACKEND_URL is passed on to its /api proxy).
    command: `npx vite --port ${E2E_PORT} --strictPort`,
    env: { VITE_CACHE_DIR: 'node_modules/.vite-e2e' },
    url: APP_URL,
    reuseExistingServer: false,
  },
})
