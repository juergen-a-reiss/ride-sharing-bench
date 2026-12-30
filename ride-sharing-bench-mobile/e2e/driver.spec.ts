// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { expect, login, test, uniqueName } from './fixtures'

test.describe('driver', () => {
  test('the disabled offer button says what is missing', async ({ page, context }) => {
    await login(page)
    await page.getByRole('link', { name: 'Fahren', exact: true }).click()
    await expect(page.getByTestId('offer-blocker')).toHaveText('Wähle ein Ziel, dann kannst du die Fahrt anbieten.')
    // Without location access (e.g. a desktop browser without a location service): no start.
    await context.clearPermissions()
    await context.setGeolocation(null)
    await page.reload()
    await expect(page.getByTestId('offer-blocker')).toHaveText('Zum Anbieten fehlt noch der Startpunkt (siehe oben).', { timeout: 20_000 })
    await expect(page.getByTestId('offer-trip')).toBeDisabled()
  })

  test('anonymous users are asked to log in before offering', async ({ page }) => {
    await page.goto('/drive')
    await expect(page.getByText('Melde dich an, um eine Fahrt anzubieten.')).toBeVisible()
    await expect(page.getByTestId('offer-trip')).toBeDisabled()
  })

  test('offer a trip from my location, hide a bench, see and cancel it', async ({ page, testApi }) => {
    const early = uniqueName('E2E früh')
    const late = uniqueName('E2E spät')
    await testApi.benchOnTheWay(early, 0.3)
    await testApi.benchOnTheWay(late, 0.7)
    await login(page)

    await page.getByRole('link', { name: 'Fahren', exact: true }).click()
    // Start: "Mein Standort" (simulated GPS in Kirchberg) is the default.
    await expect(page.getByTestId('start-select')).toContainText('Mein Standort')

    // Target: search the catalogue (places within 30 km).
    const search = page.getByTestId('target-search').locator('input')
    await search.fill('Simmern')
    await page.getByRole('option', { name: /^Simmern/ }).first().click()

    await page.getByText('In 15 Min.').click()

    // Preview: both test benches are on the way, in driving order.
    const benches = page.getByTestId('bench-list')
    await expect(benches.getByText(early)).toBeVisible({ timeout: 30_000 })
    await expect(benches.getByText(late)).toBeVisible()
    await expect(page.getByTestId('trip-summary')).toContainText('Ankunft')
    await expect(page.getByTestId('trip-preview-map').locator('.bench-pin').first()).toBeVisible()

    // Hide the later bench: it stays in the list, greyed out, and is remembered on the phone.
    await page.getByRole('checkbox', { name: `Angebot an ${late} zeigen` }).click()
    await expect(page.getByRole('checkbox', { name: `Angebot an ${late} zeigen` })).not.toBeChecked()
    await expect(page.getByTestId('trip-preview-map').locator('.bench-pin--muted')).toHaveCount(1)

    const offered = page.waitForResponse((r) => r.url().endsWith('/api/v1/trips') && r.request().method() === 'POST')
    await page.getByTestId('offer-trip').click()
    const trip = (await (await offered).json()) as { id: string; stops: { benchName: string }[] }
    testApi.trackTrip(trip.id)
    expect(trip.stops.map((s) => s.benchName)).toContain(early)
    expect(trip.stops.map((s) => s.benchName)).not.toContain(late)

    // My trips
    await expect(page).toHaveURL(/\/trips$/)
    const card = page.locator(`[data-trip-id="${trip.id}"]`)
    await expect(card).toContainText('Nach Simmern')
    await expect(card).not.toContainText(late)
    await expect(card).toContainText('nicht angesehen')
    await expect(card).toContainText('keine Mitfahrer')

    // The target is now suggested on top; the hidden bench is listed in the settings.
    await page.getByRole('link', { name: 'Fahren', exact: true }).click()
    await expect(page.getByTestId('target-suggestions').getByText('Simmern')).toBeVisible()
    await page.getByRole('link', { name: 'Mehr' }).click()
    const ignored = page.getByTestId('ignored-bench').filter({ hasText: late })
    await expect(ignored).toBeVisible()
    await ignored.getByRole('button', { name: 'Wieder zeigen' }).click()
    await expect(ignored).toHaveCount(0)

    // Cancel
    await page.getByRole('link', { name: 'Fahrten', exact: true }).click()
    await card.getByRole('button', { name: 'Absagen' }).click()
    await page.getByRole('dialog').getByRole('button', { name: 'Absagen' }).click()
    await expect(page.getByText('Fahrt abgesagt')).toBeVisible()
    await expect(card).toHaveCount(0) // cancelled trips leave the list
  })

  test('the trip being entered survives a look at the trips; the place itself comes before its districts', async ({ page }) => {
    await login(page)
    await page.getByRole('link', { name: 'Fahren', exact: true }).click()
    const search = page.getByTestId('target-search').locator('input[type=text]')
    await search.fill('Kirchberg')
    const options = page.getByRole('option')
    await expect(options.first()).toHaveText('Kirchberg')
    await expect(options.filter({ hasText: '(Kirchberg)' }).first()).toBeVisible() // its districts follow
    await options.first().click()
    await page.getByText('In 15 Min.').click()

    await page.getByRole('link', { name: 'Fahrten', exact: true }).click()
    await page.getByRole('link', { name: 'Fahren', exact: true }).click()
    await expect(search).toHaveValue('Kirchberg')
    await expect(page.locator('.v-chip', { hasText: 'In 15 Min.' })).toHaveClass(/text-primary/)
  })

  test('the preview map shows the road route when the backend sends one', async ({ page }) => {
    // Kirchberg lies outside our OSRM data (the tests run with the corridor model): add a route.
    await page.route('**/api/v1/trips/preview', async (route) => {
      const response = await route.fetch()
      const body = (await response.json()) as Record<string, unknown>
      body.route = [
        { latitude: 49.9466, longitude: 7.4089 },
        { latitude: 49.96, longitude: 7.45 },
        { latitude: 49.9851, longitude: 7.5236 },
      ]
      await route.fulfill({ response, json: body })
    })
    await login(page)
    await page.getByRole('link', { name: 'Fahren', exact: true }).click()
    await page.getByTestId('target-search').locator('input[type=text]').fill('Simmern')
    await page.getByRole('option', { name: /^Simmern/ }).first().click()
    const map = page.getByTestId('trip-preview-map')
    await expect(map.locator('.trip-route')).toBeVisible({ timeout: 30_000 })
    await expect(map.locator('.trip-line')).toHaveCount(0) // no straight line then
  })

  test('starting points are managed on the phone and offered as start', async ({ page }) => {
    const name = uniqueName('Zuhause')
    await page.goto('/start-points')
    await page.getByTestId('add-start-point').click()
    await page.getByTestId('start-point-name').locator('input').fill(name)
    await expect(page.getByTestId('save-start-point')).toBeDisabled() // no point yet
    await page.getByRole('button', { name: 'Meine Position' }).click()
    await page.getByTestId('save-start-point').click()
    await expect(page.getByTestId('start-point-list')).toContainText(name)

    // Survives a restart of the app.
    await page.reload()
    await expect(page.getByTestId('start-point-list')).toContainText(name)

    await page.getByRole('link', { name: 'Fahren', exact: true }).click()
    await page.getByTestId('start-select').click()
    await page.getByRole('option', { name }).click()
    await expect(page.getByTestId('start-select')).toContainText(name)

    await page.goto('/start-points')
    await page.getByRole('button', { name: `${name} löschen` }).click()
    await expect(page.getByTestId('start-point-list')).not.toContainText(name)
  })
})
