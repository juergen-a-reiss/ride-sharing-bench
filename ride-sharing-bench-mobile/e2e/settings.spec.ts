// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { expect, test } from './fixtures'

test.describe('language', () => {
  test('is chosen in the settings from a dropdown, sorted by name, and kept', async ({ page }) => {
    await page.goto('/settings')
    const title = page.locator('.v-app-bar-title')
    await expect(title).toHaveText('Mehr') // browser language de-DE (playwright.config.ts)
    await page.getByTestId('language-select').click()
    await expect(page.getByRole('option')).toHaveText(['Deutsch', 'English'])
    await page.getByRole('option', { name: 'English' }).click()
    await expect(title).toHaveText('More')
    await page.reload()
    await expect(title).toHaveText('More')
  })

  for (const [browser, expected] of [
    ['en-GB', 'More'],
    ['de-CH', 'Mehr'],
    ['it-IT', 'More'], // not offered: English
  ] as const) {
    test.describe(browser, () => {
      test.use({ locale: browser })
      test(`first start with browser language ${browser} -> ${expected}`, async ({ page }) => {
        await page.goto('/settings')
        await expect(page.locator('.v-app-bar-title')).toHaveText(expected)
      })
    })
  }
})
