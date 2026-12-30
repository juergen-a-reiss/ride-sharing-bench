// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { APP_URL } from './ports'
import { test as base, expect, type APIRequestContext, type Page, type TestInfo } from '@playwright/test'

export const KEYCLOAK = 'https://login.ride-sharing-bench.juergenareiss.dev/realms/ride-sharing-bench'
// development/keycloak/configure_keycloak.py: the email is the username.
export const TEST_USER = { username: 'public1@ride-sharing-bench.juergenareiss.dev', password: 'Mitfahrbank-Test-2026', displayName: 'Public' }

// A 1x1 transparent PNG — served instead of real OpenStreetMap tiles, so tests are
// fast, deterministic and don't put load on OSM's servers.
const EMPTY_TILE = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=',
  'base64',
)

export interface BenchJson {
  id: string
  name: string
  version: number
}

export const test = base.extend<{ benchApi: BenchApi }>({
  page: async ({ page }, use) => {
    await page.route('https://tile.openstreetmap.org/**', (route) =>
      route.fulfill({ status: 200, contentType: 'image/png', body: EMPTY_TILE }),
    )
    await use(page)
  },
  // Creates test data through the API and removes everything it created afterwards.
  benchApi: async ({ request }, use) => {
    const api = new BenchApi(request, await fetchToken(request))
    await use(api)
    await api.cleanup()
  },
})

/** Access token for the test user (password grant — enabled for the dev client only). */
async function fetchToken(request: APIRequestContext): Promise<string> {
  const response = await request.post(`${KEYCLOAK}/protocol/openid-connect/token`, {
    form: { client_id: 'ride-sharing-bench', grant_type: 'password', username: TEST_USER.username, password: TEST_USER.password },
  })
  expect(response.ok()).toBeTruthy()
  return ((await response.json()) as { access_token: string }).access_token
}

/** Logs in through the real Keycloak login page, starting from the app's login control. */
export async function login(page: Page, testInfo: TestInfo) {
  if (testInfo.project.name === 'mobile') {
    await page.getByRole('button', { name: 'Einstellungen' }).click()
    await page.locator('.v-list-item').filter({ hasText: 'Anmelden' }).click()
  } else {
    await page.getByRole('button', { name: 'Anmelden' }).click()
  }
  await keycloakLogin(page, TEST_USER.username, TEST_USER.password)
  await page.waitForURL(`${APP_URL}/**`)
}

/**
 * Keycloak's login form. With organizations enabled it is identity-first: the email on
 * one page, the password on the next (an organization's own login could come in between).
 */
export async function keycloakLogin(page: Page, username: string, password: string) {
  await page.locator('#kc-login').waitFor() // the form has loaded
  // Signing in again (e.g. before a password change) may show the known email read-only.
  const usernameField = page.locator('#username')
  if ((await usernameField.isVisible()) && (await usernameField.isEditable())) await usernameField.fill(username)
  const passwordField = page.locator('#password')
  if (!(await passwordField.isVisible())) {
    await page.locator('#kc-login').click()
    await passwordField.waitFor()
  }
  await passwordField.fill(password)
  await page.locator('#kc-login').click()
}

export class BenchApi {
  private readonly created = new Set<string>()

  constructor(
    private readonly request: APIRequestContext,
    private readonly token: string,
  ) {}

  private get auth() {
    return { Authorization: `Bearer ${this.token}` }
  }

  async create(name: string, extra: Record<string, unknown> = {}): Promise<BenchJson> {
    const response = await this.request.post('/api/v1/benches', {
      headers: this.auth,
      data: { name, location: { latitude: 49.95, longitude: 7.43 }, ...extra },
    })
    expect(response.status()).toBe(201)
    const bench = (await response.json()) as BenchJson
    this.created.add(bench.id)
    return bench
  }

  /** Simulates another user editing the bench. */
  async rename(bench: BenchJson, name: string) {
    const response = await this.request.put(`/api/v1/benches/${bench.id}`, {
      headers: this.auth,
      data: { name, location: { latitude: 49.95, longitude: 7.43 }, version: bench.version },
    })
    expect(response.status()).toBe(200)
  }

  track(id: string) {
    this.created.add(id)
  }

  async cleanup() {
    for (const id of this.created) await this.request.delete(`/api/v1/benches/${id}`, { headers: this.auth })
  }
}

/** The list row of a bench — searched by name first: with hundreds of benches it's rarely on page 1. */
export async function benchRow(page: Page, name: string) {
  await page.getByTestId('bench-search').locator('input').fill(name)
  return page.getByRole('row', { name: new RegExp(name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')) })
}

/** Unique per run, so tests never collide with each other or existing data. */
export const uniqueName = (prefix: string) => `${prefix} ${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`

export { expect }
