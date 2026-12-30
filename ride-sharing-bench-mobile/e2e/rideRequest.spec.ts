// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { expect, login, PASSENGER, test, uniqueName } from './fixtures'

test.describe('ride requests', () => {
  test('a request for tomorrow is saved, a later offer notifies, the request shows it', async ({ page, testApi: driver, passengerApi }) => {
    const benchName = uniqueName('E2E Bank')
    const benchId = await driver.benchOnTheWay(benchName, 0.5, ['Kirchberg']) // a single target: preselected
    await login(page, PASSENGER)

    await page.getByRole('link', { name: 'Mitfahren' }).click()
    await page.getByRole('tab', { name: 'Suchen' }).click()
    await page.getByTestId('bench-search').locator('input').fill(benchName)
    await page.getByTestId('bench-results').getByText(benchName).click()
    await expect(page.getByTestId('selected-bench')).toContainText(benchName)

    // Tomorrow, this time (local time of the browser).
    const tomorrow = await page.evaluate(() => {
      const date = new Date(Date.now() + 24 * 3600_000)
      return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16)
    })
    await page.getByText('Zeitpunkt …', { exact: true }).click()
    await page.locator('input[type=datetime-local]').fill(tomorrow)
    await expect(page.getByTestId('no-offers')).toBeVisible()

    await page.getByTestId('save-request-button').click()
    await expect(page.getByTestId('request-saved')).toBeVisible()
    const [saved] = (await passengerApi.rideRequests()).filter((r) => r.benchId === benchId)
    expect(saved).toBeTruthy()

    // A driver offers a trip passing the bench tomorrow at about that time.
    const trip = await driver.offerTrip(24 * 60 - 5)
    await expect.poll(async () => (await passengerApi.notifications(trip.id)).map((n) => n.type)).toContain('RIDE_REQUEST_MATCHED')

    // "Fahrten" lists the request with the matching offer.
    await page.getByRole('link', { name: 'Fahrten', exact: true }).click()
    const card = page.locator(`[data-testid=request-card][data-request-id="${saved!.id}"]`)
    await expect(card).toContainText(`${benchName} → Kirchberg`)
    await expect(card.getByTestId('matching-offers')).toHaveText('1 passende Fahrt')

    // The notification opens the request under "Mitfahren", with the offer to accept.
    await page.getByTestId('inbox-button').click()
    await page.locator(`[data-testid=inbox] [data-trip-id="${trip.id}"][data-type=RIDE_REQUEST_MATCHED]`).click()
    await expect(page).toHaveURL(/\/ride$/)
    await expect(page.getByTestId('selected-bench')).toContainText(benchName)
    await expect(page.locator(`[data-testid=offer][data-trip-id="${trip.id}"]`).getByTestId('accept')).toBeEnabled()
    await expect(page.getByTestId('request-saved')).toBeVisible()

    // Delete it.
    await page.getByRole('link', { name: 'Fahrten', exact: true }).click()
    await card.getByTestId('delete-request').click()
    await expect(card).toHaveCount(0)
    expect((await passengerApi.rideRequests()).filter((r) => r.benchId === benchId)).toHaveLength(0)
  })
})
