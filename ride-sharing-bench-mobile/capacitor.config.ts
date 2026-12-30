// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

import type { CapacitorConfig } from '@capacitor/cli'

// One web codebase, packaged as a native Android and iOS app (npm run cap:android / cap:ios).
const config: CapacitorConfig = {
  appId: 'dev.juergenreiss.ridesharingbench',
  appName: 'Mitfahrbank',
  webDir: 'dist',
}

export default config
