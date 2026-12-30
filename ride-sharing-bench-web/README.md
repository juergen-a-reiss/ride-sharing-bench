# ride-sharing-bench-web

Web site for Mitfahrbänke: Vue 3, Vuetify 4, Vite, TypeScript, Leaflet/OpenStreetMap.

## Quick start

```bash
# backend first: python3 ../ride-sharing-bench-backend/development/setup-environment.py, then run it (IntelliJ or ./gradlew bootRun)
npm install
npm run dev        # http://localhost:5173 — /api is proxied to localhost:8080
```

| Script                 | What                                                        |
|------------------------|-------------------------------------------------------------|
| `npm run dev`          | dev server with hot reload                                  |
| `npm run build`        | type check + production build to `dist/`                    |
| `npm test`             | unit tests (Vitest)                                         |
| `npm run test:e2e`     | end-to-end tests in headless Chromium, desktop + Pixel 7 (Playwright; backend must run) |
| `npm run test:e2e:install` | one-time download of the headless Chromium (~130 MB, to `~/.cache/ms-playwright`) |
| `npm run gen:api`      | regenerate `src/api/schema.d.ts` from `openapi/ride-sharing-bench-api.json` |
| `npm run gen:api:live` | fetch the spec from the running backend first, then generate |

## End-to-end tests

`e2e/` runs against the real backend (dev profile) and the real Keycloak in minikube,
through the Vite dev server, which Playwright starts itself if it isn't running. Tests log
in through Keycloak's login page as `public1@ride-sharing-bench.juergenareiss.dev` / `Mitfahrbank-Test-2026` (`ignoreHTTPSErrors`, because the
test browser doesn't know the local dev CA). Every test creates its own uniquely named
benches via the API and deletes them afterwards. OpenStreetMap tiles are stubbed. On a
failure, `npx playwright show-report` shows screenshots and a step-by-step trace.

## API contract

`openapi/ride-sharing-bench-api.json` is a committed snapshot of the backend's OpenAPI
document; `src/api/schema.d.ts` is generated from it — never edit it by hand. After a
backend API change run `npm run gen:api:live`; the compiler then shows every place
that must be adapted.

## Deployment

`Dockerfile` builds a static nginx image (port 8080, non-root). nginx serves the SPA and
proxies `/api/` to the host `backend:8080`, so browser and API share one origin.

Runtime configuration (env vars of the container, written to `/config.js` at start):

| Env var          | Meaning                                                                  |
|------------------|--------------------------------------------------------------------------|
| `OIDC_AUTHORITY` | Keycloak realm URL as the browser reaches it (required)                  |
| `OIDC_CLIENT_ID` | public OIDC client (default `ride-sharing-bench`)                           |

## Login

"Anmelden" redirects to Keycloak (OIDC authorization code flow with PKCE) and back to
the page you came from. Logged in, the create/edit/delete controls appear; the backend
rejects those requests without a valid token anyway. Dev user: `public1@ride-sharing-bench.juergenareiss.dev` / `Mitfahrbank-Test-2026`.

Note: the map uses OpenStreetMap's public tile servers, which is fine for development
only. Production needs a tile provider or own tile server (OSM tile usage policy).

## Licence

Copyright 2026 Dr. Juergen A. Reiss

Licensed under the [European Union Public Licence (EUPL) v. 1.2](LICENSE) (`SPDX-License-Identifier: EUPL-1.2`).
The EUPL is a copyleft licence: you may use, change and share the software, but modified
versions you distribute — or make available to others over a network — must be published
under the EUPL (or one of the compatible licences listed in its appendix) as well. The
licence is legally valid in all official EU languages; translations, including German, are
available at <https://interoperable-europe.ec.europa.eu/collection/eupl/eupl-text-eupl-12>.

Map data © OpenStreetMap contributors (ODbL) — the attribution on the map must stay visible.

Contributions: see [CONTRIBUTING.md](../CONTRIBUTING.md).
