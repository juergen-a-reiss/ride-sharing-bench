// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { createRouter, createWebHistory } from 'vue-router'

// A factory, not a module-level instance: createWebHistory() captures the current URL
// when it's called. main.ts must finish the OIDC callback (and clean the URL) first —
// otherwise the router starts on /auth/callback?code=…, redirects it to the start page
// and carries the code along in the query string.
export function createAppRouter() {
  return createRouter({
    history: createWebHistory(),
    routes: [
      { path: '/', redirect: '/map' },
      { path: '/map', name: 'map', component: () => import('../views/BenchMapView.vue') },
      { path: '/benches', name: 'benches', component: () => import('../views/BenchListView.vue') },
      { path: '/:pathMatch(.*)*', redirect: '/' },
    ],
  })
}
