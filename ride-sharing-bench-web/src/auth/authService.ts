// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { computed, ref } from 'vue'
import { UserManager, WebStorageStateStore, type User } from 'oidc-client-ts'
import { oidcAuthority, oidcClientId } from '../config/runtimeConfig'

// OpenID Connect, authorization code flow with PKCE (public client, no secret in the
// browser). Tokens live in sessionStorage: gone when the tab closes; a new tab logs in
// again with one click thanks to Keycloak's SSO session.
const userManager = new UserManager({
  authority: oidcAuthority,
  client_id: oidcClientId,
  redirect_uri: `${window.location.origin}/auth/callback`,
  post_logout_redirect_uri: `${window.location.origin}/`,
  response_type: 'code',
  scope: 'openid profile email',
  // Renews shortly before expiry with the refresh token — no hidden iframe needed.
  automaticSilentRenew: true,
  userStore: new WebStorageStateStore({ store: window.sessionStorage }),
})

const currentUser = ref<User | null>(null)

userManager.events.addUserLoaded((user) => {
  currentUser.value = user
})
userManager.events.addUserUnloaded(() => {
  currentUser.value = null
})
userManager.events.addSilentRenewError(async () => {
  // Refresh token expired or session ended in Keycloak: back to anonymous.
  await userManager.removeUser()
  currentUser.value = null
})

export const isAuthenticated = computed(() => currentUser.value !== null && !currentUser.value.expired)
/** Your own name in the app bar (the username is the email address — the fallback only). */
export const displayName = computed(() => {
  const profile = currentUser.value?.profile
  return profile?.given_name || profile?.name || profile?.email || ''
})

export async function restoreSession(): Promise<void> {
  const user = await userManager.getUser()
  currentUser.value = user && !user.expired ? user : null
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

/** Ends the Keycloak session too (not just the local one). */
export function logout(): Promise<void> {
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
  if (user && (user.expires_in ?? 0) < 30) {
    try {
      user = await userManager.signinSilent()
    } catch {
      await userManager.removeUser()
      user = null
    }
    currentUser.value = user
  }
  return user && !user.expired ? user.access_token : null
}
