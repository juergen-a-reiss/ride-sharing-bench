// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { APP_URL } from './ports'
import { test as base, expect, type APIRequestContext, type Page } from '@playwright/test'

export const KEYCLOAK = 'https://login.ride-sharing-bench.juergenareiss.dev/realms/ride-sharing-bench'
export interface TestUser {
  username: string
  password: string
  displayName: string
  firstName: string
}
// development/keycloak/configure_keycloak.py: the email is the username; the app shows
// the first name. Each device project has its own pair of users: Keycloak refuses (and
// briefly locks) a login while another login of the same user is in progress — its
// brute-force protection against race attacks — and the projects run in parallel.
const PASSWORD = 'Mitfahrbank-Test-2026'
const USERS: Record<string, [driver: string, passenger: string]> = {
  android: ['public1', 'public2'],
  iphone: ['public3', 'public4'],
}
function testUser(role: 0 | 1): TestUser {
  return {
    get username() {
      const pair = USERS[base.info().project.name] ?? USERS.android
      return `${pair[role]}@ride-sharing-bench.juergenareiss.dev`
    },
    password: PASSWORD,
    displayName: 'Public',
    firstName: 'Public',
  }
}
/** Drives in the tests. */
export const TEST_USER: TestUser = testUser(0)
/** Rides along in the tests. */
export const PASSENGER: TestUser = testUser(1)

/** The simulated GPS position (playwright.config.ts) and a target 9 km away. */
export const KIRCHBERG = { latitude: 49.9466, longitude: 7.4089 }
export const SIMMERN = { latitude: 49.9851, longitude: 7.5236 }

const EMPTY_TILE = Buffer.from(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=',
  'base64',
)

export const test = base.extend<{ testApi: TestApi; passengerApi: TestApi }>({
  page: async ({ page }, use) => {
    await page.route('https://tile.openstreetmap.org/**', (route) =>
      route.fulfill({ status: 200, contentType: 'image/png', body: EMPTY_TILE }),
    )
    await use(page)
  },
  testApi: async ({ request }, use) => {
    const api = new TestApi(request, await fetchToken(request, TEST_USER))
    await use(api)
    await api.cleanup()
  },
  passengerApi: async ({ request }, use) => {
    const api = new TestApi(request, await fetchToken(request, PASSENGER))
    await use(api)
    await api.cleanup()
  },
})

async function fetchToken(request: APIRequestContext, user: TestUser): Promise<string> {
  const response = await request.post(`${KEYCLOAK}/protocol/openid-connect/token`, {
    form: { client_id: 'ride-sharing-bench', grant_type: 'password', username: user.username, password: user.password },
  })
  expect(response.ok()).toBeTruthy()
  return ((await response.json()) as { access_token: string }).access_token
}

/** Logs in through the real Keycloak login page, from the settings tab. */
export async function login(page: Page, user: TestUser = TEST_USER) {
  await page.goto('/settings')
  await page.getByRole('button', { name: 'Anmelden' }).click()
  await keycloakLogin(page, user.username, user.password)
  await page.waitForURL(`${APP_URL}/settings`)
  await expect(page.getByTestId('account')).toContainText(user.displayName)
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

export interface TripJson {
  id: string
  driverName: string
  passengers: { id: string; name: string; status: string }[]
}

export interface NotificationJson {
  type: string
  tripId: string
  params: Record<string, string>
}

/** Creates benches and cleans up benches and trips afterwards. */
export class TestApi {
  private readonly benches = new Set<string>()
  private readonly trips = new Set<string>()

  constructor(
    private readonly request: APIRequestContext,
    private readonly token: string,
  ) {}

  private get auth() {
    return { Authorization: `Bearer ${this.token}` }
  }

  /** A bench at fraction [t] of the straight line Kirchberg -> Simmern, with the given targets (place names). */
  async benchOnTheWay(name: string, t: number, targets: string[] = [], extra: Record<string, unknown> = {}): Promise<string> {
    const location = {
      latitude: KIRCHBERG.latitude + (SIMMERN.latitude - KIRCHBERG.latitude) * t,
      longitude: KIRCHBERG.longitude + (SIMMERN.longitude - KIRCHBERG.longitude) * t,
    }
    const targetIds = await Promise.all(targets.map((target) => this.placeId(target, location)))
    const response = await this.request.post('/api/v1/benches', { headers: this.auth, data: { name, location, targetIds, ...extra } })
    expect(response.status()).toBe(201)
    const { id } = (await response.json()) as { id: string }
    this.benches.add(id)
    return id
  }

  /** Catalogue id of a place (city / town / village) near the point. */
  async placeId(name: string, near: { latitude: number; longitude: number }, radiusMeters = 30_000): Promise<string> {
    const response = await this.request.get('/api/v1/places/nearby', { params: { ...near, radiusMeters } })
    expect(response.ok()).toBeTruthy()
    const { places } = (await response.json()) as { places: { id: string; name: string; parentName: string | null }[] }
    const place = places.find((p) => p.name === name && !p.parentName)
    expect(place, `place ${name}`).toBeTruthy()
    return place!.id
  }

  /** Offers a trip Kirchberg -> Simmern, departing in [minutes]. */
  async offerTrip(minutes = 5): Promise<TripJson> {
    const targetId = await this.placeId('Simmern', KIRCHBERG)
    const departureAt = new Date(Date.now() + minutes * 60_000).toISOString()
    const response = await this.request.post('/api/v1/trips', { headers: this.auth, data: { start: KIRCHBERG, targetId, departureAt } })
    expect(response.status()).toBe(201)
    const trip = (await response.json()) as TripJson
    this.trips.add(trip.id)
    return trip
  }

  async trip(id: string): Promise<TripJson> {
    return (await (await this.request.get(`/api/v1/trips/${id}`, { headers: this.auth })).json()) as TripJson
  }

  async accept(tripId: string, benchId: string, targetName: string) {
    const bench = (await (await this.request.get(`/api/v1/benches/${benchId}`)).json()) as { targets: { id: string; name: string }[] }
    const targetId = bench.targets.find((p) => p.name === targetName)!.id
    const response = await this.request.post(`/api/v1/trips/${tripId}/passengers`, { headers: this.auth, data: { benchId, targetId } })
    expect(response.status()).toBe(200)
  }

  async decide(tripId: string, acceptanceId: string, confirm: boolean) {
    const response = await this.request.post(`/api/v1/trips/${tripId}/passengers/${acceptanceId}/${confirm ? 'confirm' : 'reject'}`, {
      headers: this.auth,
    })
    expect(response.status()).toBe(200)
  }

  /** The user's notifications about one trip, newest first. */
  async notifications(tripId: string): Promise<NotificationJson[]> {
    const response = await this.request.get('/api/v1/notifications', { headers: this.auth })
    expect(response.ok()).toBeTruthy()
    return ((await response.json()) as NotificationJson[]).filter((n) => n.tripId === tripId)
  }

  trackTrip(id: string) {
    this.trips.add(id)
  }

  /** The user's saved ride requests. */
  async rideRequests(): Promise<{ id: string; benchId: string; matchingOffers: number }[]> {
    const response = await this.request.get('/api/v1/ride-requests/mine', { headers: this.auth })
    expect(response.ok()).toBeTruthy()
    return (await response.json()) as { id: string; benchId: string; matchingOffers: number }[]
  }

  async cleanup() {
    // Ride requests the test (or the UI) left behind.
    for (const r of await this.rideRequests()) await this.request.delete(`/api/v1/ride-requests/${r.id}`, { headers: this.auth })
    // Trips can't be deleted (they're history) — cancel the ones the test offered.
    for (const id of this.trips) await this.request.delete(`/api/v1/trips/${id}`, { headers: this.auth })
    for (const id of this.benches) await this.request.delete(`/api/v1/benches/${id}`, { headers: this.auth })
  }
}

export const uniqueName = (prefix: string) => `${prefix} ${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`

export { expect }
