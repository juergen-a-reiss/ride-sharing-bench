// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

// Settings that differ per installation are read at runtime, not compiled into the
// bundle — one image works against any Keycloak. /config.js (loaded by index.html before
// the app) sets window.__RIDE_SHARING_BENCH_CONFIG__.

interface RuntimeConfig {
  oidcAuthority?: string
  oidcClientId?: string
  apiBaseUrl?: string
}

declare global {
  interface Window {
    __RIDE_SHARING_BENCH_CONFIG__?: RuntimeConfig
  }
}

const runtime = window.__RIDE_SHARING_BENCH_CONFIG__ ?? {}

export const oidcAuthority: string = runtime.oidcAuthority || import.meta.env.VITE_OIDC_AUTHORITY
export const oidcClientId: string = runtime.oidcClientId || import.meta.env.VITE_OIDC_CLIENT_ID || 'ride-sharing-bench'
// '' = same origin (browser); the native app needs an absolute URL.
export const apiBaseUrl: string = runtime.apiBaseUrl || import.meta.env.VITE_API_BASE_URL || ''
