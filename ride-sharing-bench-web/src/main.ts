// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import { createApp } from 'vue'
import App from './App.vue'
import { handleLoginCallback, isLoginCallback, restoreSession } from './auth/authService'
import { i18n } from './plugins/i18n'
import vuetify from './plugins/vuetify'
import { createAppRouter } from './router'

async function bootstrap() {
  // The login callback is finished before the router starts, so the app never renders
  // the /auth/callback URL with code and state in it.
  if (isLoginCallback()) {
    await handleLoginCallback()
  } else {
    await restoreSession()
  }
  createApp(App).use(vuetify).use(i18n).use(createAppRouter()).mount('#app')
}

bootstrap()
