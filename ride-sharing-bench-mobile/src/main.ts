// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { createApp } from 'vue'
import App from './App.vue'
import { handleLoginCallback, isLoginCallback, restoreSession } from './auth/authService'
import { i18n } from './plugins/i18n'
import vuetify from './plugins/vuetify'
import { createAppRouter } from './router'
import { startNotificationCenter } from './notifications/notificationCenter'
import { loadDriverData } from './storage/driverStore'
import { loadPassengerData } from './storage/passengerStore'
import { recordError } from './diagnostics/diagnostics'

// For problem reports: errors the user may not even have noticed.
window.addEventListener('error', (event) => recordError('window', event.error ?? event.message))
window.addEventListener('unhandledrejection', (event) => recordError('promise', event.reason))

async function bootstrap() {
  // The login callback is finished before the router starts (see router/index.ts).
  if (isLoginCallback()) {
    await handleLoginCallback()
  } else {
    await restoreSession()
  }
  await Promise.all([loadDriverData(), loadPassengerData()])
  await startNotificationCenter()
  const app = createApp(App)
  app.config.errorHandler = (error, _instance, info) => {
    recordError(`vue:${info}`, error)
    console.error(error)
  }
  app.use(vuetify).use(i18n).use(createAppRouter()).mount('#app')
}

bootstrap()
