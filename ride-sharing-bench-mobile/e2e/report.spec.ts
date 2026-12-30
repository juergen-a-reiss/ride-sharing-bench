// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { expect, KEYCLOAK, KIRCHBERG, login, test } from './fixtures'
import { APP_URL } from './ports'

test.describe('problem report', () => {
  test('a report carries what the app knows — and the team can read it', async ({ page, request }) => {
    await login(page)
    // Something entered on "Fahren", then off to report it.
    await page.getByRole('link', { name: 'Fahren', exact: true }).click()
    await page.getByTestId('target-search').locator('input[type=text]').fill('Simmern')
    await page.getByRole('option', { name: /^Simmern/ }).first().click()
    await expect(page.getByTestId('bench-count')).toBeVisible({ timeout: 30_000 })

    await page.getByRole('link', { name: 'Mehr' }).click()
    await page.getByTestId('report-problem').click()
    await page.getByTestId('report-category').click()
    await page.getByRole('option', { name: 'Fahren (Fahrt anbieten)' }).click()
    await page.getByTestId('report-description').locator('textarea').fill('E2E: die Bank an der B19 fehlt in der Vorschau')

    // Without consent the data shows no start coordinates; with it, they are there.
    await page.getByTestId('report-data').getByRole('button').click()
    const data = page.getByTestId('report-data-json')
    await expect(data).toContainText('"name": "Simmern"')
    await expect(data).not.toContainText(String(KIRCHBERG.latitude))
    await page.getByTestId('report-location').locator('input').check()
    await expect(data).toContainText(String(KIRCHBERG.latitude))
    await expect(data).not.toContainText('eyJ') // never a token

    await page.getByTestId('report-send').click()
    const id = (await page.getByTestId('report-id').textContent())!.trim()
    expect(id).toMatch(/^[0-9a-f]{24}$/)

    // Readable by bench admins only.
    const token = await adminToken(request)
    const response = await request.get(`${APP_URL}/api/v1/problem-reports/${id}`, { headers: { Authorization: `Bearer ${token}` } })
    expect(response.ok()).toBeTruthy()
    const report = (await response.json()) as {
      summary: { category: string; includesLocation: boolean; description: string }
      diagnostics: { views: { drive: { target: { name: string }; start: { latitude: number } } }; apiCalls: { path: string }[] }
    }
    expect(report.summary).toMatchObject({ category: 'DRIVE', includesLocation: true, description: 'E2E: die Bank an der B19 fehlt in der Vorschau' })
    expect(report.diagnostics.views.drive.target.name).toBe('Simmern')
    expect(report.diagnostics.views.drive.start.latitude).toBeCloseTo(KIRCHBERG.latitude, 3)
    expect(report.diagnostics.apiCalls.map((c) => c.path)).toContain('/api/v1/trips/preview')
  })
})

async function adminToken(request: import('@playwright/test').APIRequestContext): Promise<string> {
  const response = await request.post(`${KEYCLOAK}/protocol/openid-connect/token`, {
    form: {
      client_id: 'ride-sharing-bench',
      grant_type: 'password',
      username: 'bench-admin@ride-sharing-bench.juergenareiss.dev',
      password: 'Mitfahrbank-Test-2026',
    },
  })
  expect(response.ok()).toBeTruthy()
  return ((await response.json()) as { access_token: string }).access_token
}
