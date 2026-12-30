// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { expect, KEYCLOAK, keycloakLogin, login, test, TEST_USER } from './fixtures'
import type { Page } from '@playwright/test'

// The app logs in once and stays logged in (offline session, src/auth/authService.ts).
const USER_KEY = `oidc.user:${KEYCLOAK}:ride-sharing-bench`
const TOKEN_URL = `${KEYCLOAK}/protocol/openid-connect/token`

interface StoredUser {
  scope: string
  expires_at: number
  refresh_token: string
}

const storedUser = async (page: Page) => JSON.parse((await page.evaluate((key) => localStorage.getItem(key), USER_KEY))!) as StoredUser

/** As after a night in the pocket: the access token has expired (the refresh token hasn't). */
async function expireAccessToken(page: Page) {
  await page.evaluate((key) => {
    const user = JSON.parse(localStorage.getItem(key)!)
    user.expires_at = Math.floor(Date.now() / 1000) - 60
    localStorage.setItem(key, JSON.stringify(user))
  }, USER_KEY)
}

test.describe('permanent session', () => {
  test('a restart with an expired access token renews it with the offline token', async ({ page }) => {
    await login(page)
    const user = await storedUser(page)
    expect(user.scope.split(' ')).toContain('offline_access')

    await expireAccessToken(page)
    const renewal = page.waitForRequest((r) => r.url() === TOKEN_URL && (r.postData() ?? '').includes('grant_type=refresh_token'))
    await page.reload()
    await renewal
    await expect(page.getByTestId('account')).toBeVisible()
    expect((await storedUser(page)).expires_at).toBeGreaterThan(Date.now() / 1000)
  })

  test('without network the session survives a failed renewal', async ({ page }) => {
    await login(page)
    await expireAccessToken(page)
    await page.route(TOKEN_URL, (route) => route.abort('internetdisconnected'))
    await page.reload()
    await expect(page.getByTestId('account')).toBeVisible()
    // Back online: renewed on the next start.
    await page.unroute(TOKEN_URL)
    await page.reload()
    await expect(page.getByTestId('account')).toBeVisible()
  })

  test('logging out revokes the offline token', async ({ page, request }) => {
    await login(page)
    const { refresh_token } = await storedUser(page)
    await page.getByTestId('logout').click()
    await expect(page.getByRole('button', { name: 'Anmelden' })).toBeVisible()
    const response = await request.post(TOKEN_URL, {
      form: { client_id: 'ride-sharing-bench', grant_type: 'refresh_token', refresh_token },
    })
    expect(response.status()).toBe(400)
    expect(((await response.json()) as { error: string }).error).toBe('invalid_grant')
  })
})

test.describe('account pages in the app language', () => {
  test('sign-up opens Keycloak\'s registration in German', async ({ page }) => {
    await page.goto('/settings')
    await page.getByTestId('register').click()
    await expect(page.locator('h1')).toHaveText('Registrierung')
    await expect(page.locator('#email')).toBeVisible()
  })

  test('change password: in English after switching the app to English, with our password hint', async ({ page }) => {
    await login(page)
    await page.evaluate(() => localStorage.setItem('ride-sharing-bench-locale', 'en'))
    await page.reload()
    await page.getByTestId('change-password').click()
    // Keycloak wants the current password first.
    await expect(page.locator('h1')).toHaveText('Sign in to your account')
    await keycloakLogin(page, TEST_USER.username, TEST_USER.password)
    await expect(page.locator('h1')).toHaveText('Update password')
    await page.locator('#password-new').fill('too short')
    // Our theme script (development/keycloak/theme) explains the rules.
    await expect(page.locator('#pb-password-hint')).toContainText('At least 12 characters (3 to go)')
  })
})
