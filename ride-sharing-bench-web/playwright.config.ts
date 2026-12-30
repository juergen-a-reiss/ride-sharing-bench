// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2
import { defineConfig, devices } from '@playwright/test'
import { APP_URL, E2E_PORT } from './e2e/ports'

// End-to-end tests in a headless Chromium against the running backend (dev profile:
// security off) through the Vite dev server. Start the backend first:
//   python3 ../ride-sharing-bench-backend/development/setup-environment.py, then the backend
//   in IntelliJ or ./gradlew bootRun (profile dev)
export default defineConfig({
  testDir: 'e2e',
  fullyParallel: false,
  // One test at a time across both projects: the map tests rely on where test benches are
  // (clustering), and desktop + mobile would otherwise put theirs side by side.
  workers: 1,
  forbidOnly: !!process.env.CI,
  retries: process.env.CI ? 1 : 0,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: APP_URL,
    locale: 'de-DE',
    // Keycloak runs behind the ingress with a certificate from the local dev CA, which
    // Playwright's browser doesn't know. Tests only — never do this in app code.
    ignoreHTTPSErrors: true,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    { name: 'desktop', use: { ...devices['Desktop Chrome'] } },
    { name: 'mobile', use: { ...devices['Pixel 7'] } },
  ],
  webServer: {
    // Own dev server (BACKEND_URL is passed on to its /api proxy).
    command: `npx vite --port ${E2E_PORT} --strictPort`,
    env: { VITE_CACHE_DIR: 'node_modules/.vite-e2e' },
    url: APP_URL,
    reuseExistingServer: false,
  },
})
