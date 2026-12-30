// Copyright 2026 Dr. Juergen A. Reiss
// SPDX-License-Identifier: EUPL-1.2

// The tests start their own dev server on this port — never the developer's (5173/5174),
// which may point at another backend. Registered in Keycloak and the dev CORS list.
export const E2E_PORT = 5184
export const APP_URL = `http://localhost:${E2E_PORT}`
