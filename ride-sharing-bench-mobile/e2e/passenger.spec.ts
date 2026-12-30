// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { expect, login, PASSENGER, test, uniqueName } from './fixtures'

test.describe('passenger', () => {
  test('find a bench, accept an offer, get confirmed with countdown, withdraw', async ({ page, testApi: driver }) => {
    const benchName = uniqueName('E2E Bank')
    await driver.benchOnTheWay(benchName, 0.5, ['Kirchberg', 'Simmern'])
    const trip = await driver.offerTrip(5) // passes the bench in ~10 minutes
    await login(page, PASSENGER)

    // Bench via search, target from the bench's targets, "now"
    await page.getByRole('link', { name: 'Mitfahren' }).click()
    await page.getByRole('tab', { name: 'Suchen' }).click()
    await page.getByTestId('bench-search').locator('input').fill(benchName)
    await page.getByTestId('bench-results').getByText(benchName).click()
    await expect(page.getByTestId('selected-bench')).toContainText(benchName)
    await page.getByTestId('ride-targets').getByText('Kirchberg', { exact: true }).click()

    const offer = page.locator(`[data-testid=offer][data-trip-id="${trip.id}"]`)
    await expect(offer).toContainText('nach Simmern')
    await offer.getByTestId('accept').click()
    await expect(offer.getByTestId('acceptance-status')).toHaveText('Wartet auf Bestätigung')

    // The driver is notified and confirms.
    await expect.poll(async () => (await driver.notifications(trip.id)).map((n) => n.type)).toContain('PASSENGER_ACCEPTED')
    const acceptance = (await driver.trip(trip.id)).passengers[0]!
    expect(acceptance.name).toBe(PASSENGER.firstName)
    await driver.decide(trip.id, acceptance.id, true)

    // Confirmed: ETA countdown (pick-up within 30 min) and the passengers known at the bench.
    await page.getByRole('link', { name: 'Fahrten', exact: true }).click()
    const ride = page.locator(`[data-testid=ride-card][data-trip-id="${trip.id}"]`)
    await expect(ride.getByTestId('acceptance-status')).toHaveText('Bestätigt')
    await expect(ride.getByTestId('pickup-countdown')).toContainText('Abholung in')
    await expect(ride.getByTestId('passengers-at-bench')).toContainText('nur du wartest dort')

    // The notification is in the inbox.
    await page.getByTestId('inbox-button').click()
    await expect(page.locator(`[data-testid=inbox] [data-trip-id="${trip.id}"][data-type=ACCEPTANCE_CONFIRMED]`)).toContainText('holt dich ab')

    // Withdraw: the driver learns that nobody else waits there.
    await page.getByRole('link', { name: 'Fahrten', exact: true }).click()
    await ride.getByTestId('withdraw').click()
    await expect(ride).toHaveCount(0)
    await expect.poll(async () => (await driver.notifications(trip.id))[0]?.type).toBe('PASSENGER_CANCELLED')
    expect((await driver.notifications(trip.id))[0]!.params.othersWaiting).toBe('0')
  })

  test('a pickup point that is no real bench shows its type', async ({ page, testApi: driver }) => {
    const benchName = uniqueName('E2E Haltestelle')
    await driver.benchOnTheWay(benchName, 0.4, ['Kirchberg'], { type: 'BUS_STOP' })
    await page.goto('/ride')
    await page.getByRole('tab', { name: 'Suchen' }).click()
    await page.getByTestId('bench-search').locator('input').fill(benchName)
    const result = page.getByTestId('bench-results').locator('.v-list-item', { hasText: benchName })
    await expect(result.locator('.mdi-bus-stop')).toBeVisible()
    await result.click()
    await expect(page.getByTestId('selected-bench')).toContainText(benchName)
    await expect(page.getByTestId('bench-type')).toHaveText('Bushaltestelle')
  })

  test('offers of ignored drivers are greyed out and cannot be accepted', async ({ page, testApi: driver }) => {
    const benchName = uniqueName('E2E Bank')
    await driver.benchOnTheWay(benchName, 0.5, ['Kirchberg'])
    const trip = await driver.offerTrip(5)
    await login(page, PASSENGER)

    await page.getByRole('link', { name: 'Mitfahren' }).click()
    await page.getByRole('tab', { name: 'Suchen' }).click()
    await page.getByTestId('bench-search').locator('input').fill(benchName)
    await page.getByTestId('bench-results').getByText(benchName).click()
    // A bench with a single target preselects it.
    const offer = page.locator(`[data-testid=offer][data-trip-id="${trip.id}"]`)
    await expect(offer.getByTestId('accept')).toBeEnabled()

    await offer.getByRole('button', { name: 'Fahrer' }).click()
    await page.getByText(`${trip.driverName} ausblenden`).click()
    await expect(offer).toContainText('Fahrer ausgeblendet')
    await expect(offer).toHaveClass(/offer--ignored/)
    await expect(offer.getByTestId('accept')).toBeDisabled()

    // Listed in the settings; showing the driver again enables the offer.
    await page.getByRole('link', { name: 'Mehr' }).click()
    const ignored = page.getByTestId('ignored-driver').filter({ hasText: trip.driverName })
    await ignored.getByRole('button', { name: 'Wieder zeigen' }).click()
    await expect(ignored).toHaveCount(0)

    // Back on the tab, the bench is still chosen (the view is kept alive) ...
    await page.getByRole('link', { name: 'Mitfahren' }).click()
    await expect(page.getByTestId('selected-bench')).toContainText(benchName)
    await expect(page.locator(`[data-testid=offer][data-trip-id="${trip.id}"]`).getByTestId('accept')).toBeEnabled()
    // ... and in the passenger's history.
    await page.getByTestId('selected-bench').getByRole('button').click()
    await page.getByRole('tab', { name: 'Zuletzt' }).click()
    await page.getByTestId('bench-history').getByText(benchName).click()
    await expect(page.locator(`[data-testid=offer][data-trip-id="${trip.id}"]`).getByTestId('accept')).toBeEnabled()
  })

  test('the driver sees the request, rejects it, and the passenger is told', async ({ page, testApi: driver, passengerApi }) => {
    const benchId = await driver.benchOnTheWay(uniqueName('E2E Bank'), 0.5, ['Kirchberg'])
    const trip = await driver.offerTrip(5)
    await passengerApi.accept(trip.id, benchId, 'Kirchberg')
    await login(page) // the driver

    await expect(page.getByTestId('inbox-button')).toBeVisible()
    await page.getByTestId('inbox-button').click()
    await expect(page.locator(`[data-testid=inbox] [data-trip-id="${trip.id}"][data-type=PASSENGER_ACCEPTED]`)).toContainText(
      'möchte mitfahren',
    )

    await page.getByRole('link', { name: 'Fahrten', exact: true }).click()
    const card = page.locator(`[data-testid=trip-card][data-trip-id="${trip.id}"]`)
    const passenger = card.getByTestId('passenger-list').locator('.v-list-item').first()
    await expect(passenger).toContainText('→ Kirchberg')
    await passenger.getByRole('button', { name: 'Ablehnen' }).click()
    await expect(passenger).toContainText('Abgelehnt')

    await expect.poll(async () => (await passengerApi.notifications(trip.id))[0]?.type).toBe('ACCEPTANCE_REJECTED')
  })
})
