// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { computed, ref } from 'vue'
import { ErrorResponse, UserManager, WebStorageStateStore, type User } from 'oidc-client-ts'
import { oidcAuthority, oidcClientId } from '../config/runtimeConfig'

// OpenID Connect, authorization code flow with PKCE (public client, no secret in the
// app). The app logs in once and stays logged in, like a messenger: scope offline_access
// gets an offline refresh token — independent of Keycloak's browser session, valid as long
// as the app is used at least every 180 days (realm setting) — kept in localStorage
// (the app's own storage on the phone) and used to renew the access token after a restart.
// Logging out revokes it.
// TODO native: the redirect via window.location works in the browser and the dev setup
// only; the packaged app needs a custom-scheme redirect (AppAuth / in-app browser), and
// the refresh token belongs in the Keychain / Keystore (secure storage plugin).
const userManager = new UserManager({
  authority: oidcAuthority,
  client_id: oidcClientId,
  redirect_uri: `${window.location.origin}/auth/callback`,
  post_logout_redirect_uri: `${window.location.origin}/`,
  response_type: 'code',
  scope: 'openid profile email offline_access',
  // Renews shortly before expiry with the refresh token — no hidden iframe needed.
  automaticSilentRenew: true,
  userStore: new WebStorageStateStore({ store: window.localStorage }),
})

const currentUser = ref<User | null>(null)

/**
 * Keycloak no longer knows the session (revoked, unused for too long, user disabled) —
 * as opposed to a phone without network, where the session must survive.
 */
function sessionGone(error: unknown): boolean {
  return error instanceof ErrorResponse && (error.error === 'invalid_grant' || error.error === 'unauthorized_client')
}

async function forget() {
  await userManager.removeUser()
  currentUser.value = null
}

/** Renews the access token with the refresh token; logged out only if Keycloak says so. */
async function renew(): Promise<User | null> {
  try {
    const user = await userManager.signinSilent()
    currentUser.value = user
    return user
  } catch (error) {
    if (sessionGone(error)) await forget()
    return null
  }
}

userManager.events.addUserLoaded((user) => {
  currentUser.value = user
})
userManager.events.addUserUnloaded(() => {
  currentUser.value = null
})
userManager.events.addSilentRenewError(async (error) => {
  if (sessionGone(error)) await forget()
})

/** Logged in: a session we can renew — the access token itself may just have expired. */
export const isAuthenticated = computed(() => {
  const user = currentUser.value
  return user !== null && (!user.expired || !!user.refresh_token)
})
/** Your own name in the app (never shown to others — they see the first name only). */
export const displayName = computed(() => {
  const profile = currentUser.value?.profile
  return profile?.given_name || profile?.name || profile?.email || ''
})

/** After a (re)start: the stored session, renewed if its access token has expired meanwhile. */
export async function restoreSession(): Promise<void> {
  const user = await userManager.getUser()
  currentUser.value = user
  if (user?.expired && user.refresh_token) await renew()
  else if (user?.expired) await forget()
}

function redirect(extra: Record<string, string>, locale?: string): Promise<void> {
  return userManager.signinRedirect({
    state: { returnTo: window.location.pathname + window.location.search },
    // Keycloak's pages (login, registration, password) in the app's language.
    extraQueryParams: { ...(locale ? { ui_locales: locale } : {}), ...extra },
  })
}

/** Redirects to the Keycloak login page; comes back to the current page afterwards. */
export function login(locale?: string): Promise<void> {
  return redirect({}, locale)
}

/** Straight to Keycloak's registration form (email, name; the password after verifying the email). */
export function register(locale?: string): Promise<void> {
  return redirect({ prompt: 'create' }, locale)
}

/** Keycloak's "update password" page; back in the app afterwards. */
export function changePassword(locale?: string): Promise<void> {
  return redirect({ kc_action: 'UPDATE_PASSWORD' }, locale)
}

/**
 * Logs out everywhere: revokes the offline refresh token (Keycloak's logout alone would
 * leave the offline session alive), then ends the Keycloak session.
 */
export async function logout(): Promise<void> {
  try {
    await userManager.revokeTokens(['refresh_token'])
  } catch (error) {
    console.warn('Could not revoke the refresh token', error)
  }
  return userManager.signoutRedirect()
}

export function isLoginCallback(): boolean {
  return window.location.pathname === '/auth/callback'
}

export async function handleLoginCallback(): Promise<void> {
  let returnTo = '/'
  try {
    const user = await userManager.signinRedirectCallback()
    currentUser.value = user
    returnTo = (user.state as { returnTo?: string } | null)?.returnTo ?? '/'
  } catch (error) {
    console.error('Login failed', error)
  }
  // Removes code/state from the address bar before the router starts.
  window.history.replaceState({}, document.title, returnTo)
}

/** A currently valid access token, renewed first if it is about to expire; null if anonymous. */
export async function getAccessToken(): Promise<string | null> {
  let user = currentUser.value ?? (await userManager.getUser())
  if (user && (user.expires_in ?? 0) < 30) user = await renew()
  return user && !user.expired ? user.access_token : null
}
