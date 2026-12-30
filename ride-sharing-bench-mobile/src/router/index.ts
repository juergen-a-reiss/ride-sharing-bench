// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { createRouter, createWebHistory } from 'vue-router'
import { recordNavigation } from '../diagnostics/diagnostics'

// A factory: createWebHistory() captures the current URL, so main.ts finishes the OIDC
// callback (and cleans the URL) before creating the router.
export function createAppRouter() {
  const router = createRouter({
    history: createWebHistory(),
    routes: [
      { path: '/', redirect: '/drive' },
      { path: '/ride', name: 'ride', component: () => import('../views/RideView.vue'), meta: { title: 'nav.ride' } },
      { path: '/drive', name: 'drive', component: () => import('../views/DriveView.vue'), meta: { title: 'nav.drive' } },
      { path: '/trips', name: 'trips', component: () => import('../views/MyTripsView.vue'), meta: { title: 'nav.trips' } },
      {
        path: '/start-points',
        name: 'start-points',
        component: () => import('../views/StartPointsView.vue'),
        meta: { title: 'startPoints.title', back: true },
      },
      { path: '/inbox', name: 'inbox', component: () => import('../views/InboxView.vue'), meta: { title: 'inbox.title', back: true } },
      { path: '/settings', name: 'settings', component: () => import('../views/SettingsView.vue'), meta: { title: 'nav.settings' } },
      { path: '/report', name: 'report', component: () => import('../views/ReportProblemView.vue'), meta: { title: 'report.title', back: true } },
      { path: '/:pathMatch(.*)*', redirect: '/' },
    ],
  })
  router.afterEach((to) => recordNavigation(to.path)) // for problem reports
  return router
}
