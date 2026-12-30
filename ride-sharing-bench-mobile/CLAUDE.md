# CLAUDE.md

Guidance for Claude Code when working in `ride-sharing-bench-mobile`.

## Commands

```bash
npm run dev          # :5174, phone layout in the browser; proxies /api -> BACKEND_URL (default :8080)
npm run typecheck
npm test             # vitest
npm run test:e2e     # playwright, Pixel 7 + iPhone 15 viewports, simulated GPS (Kirchberg); logs in as public1
BACKEND_URL=http://localhost:8081 npm run test:e2e   # against a second backend instance
npm run gen:api:live # after backend API changes
npm run cap:android  # build + open in Android Studio (needs the Android SDK; `npx cap add android` once)
npm run cap:ios      # build + open in Xcode (macOS only; `npx cap add ios` once)
```

## Conventions

- Same stack and conventions as `../ride-sharing-bench-web` (see its CLAUDE.md): Vue 3
  `<script setup>`, Vuetify 4, vue-i18n (no string literals in components), openapi-fetch
  with generated types, Leaflet directly. Shared files are copies for now
  (`api/problem.ts`, `auth/authService.ts`, `plugins/*`, `styles/map.css`, `utils/benchTypes.ts`
  = web `components/benchTypes.ts`, `rankPlaces` in `utils/places.ts` = web `utils/placeSearch.ts`, `i18n/languages.ts`, `components/LanguageSelect.vue`) — keep them in
  sync, or extract a shared package once they diverge.
- One account, both roles: bottom navigation Mitfahren / Fahren / Fahrten / Mehr.
- The driver's personal data (starting points, target history, ignored benches) lives on
  the phone only: `src/storage/driverStore.ts` (Capacitor Preferences). Never send it to
  the backend beyond what a request needs (the start point is used for the calculation and
  not stored there).
- Passenger data on the phone too: bench history, ignored drivers (by `driverRef`),
  time window (`src/storage/passengerStore.ts`).
- Notifications: `src/notifications/notificationCenter.ts` polls the inbox (30 s, on
  resume) and shows new entries as local notifications; ETA reminders (30/10/0 min before
  the pick-up) are scheduled locally for confirmed rides and cancelled on withdraw /
  rejection / cancellation. Texts are rendered from `type` + `params` (i18n `notification.*`).
- e2e users: public1@… drives, public2@… rides on the Android project, public3/4 on the
  iPhone project (email = username, password `Mitfahrbank-Test-2026`, `e2e/fixtures.ts`):
  Keycloak refuses and briefly locks simultaneous logins of one user. The tests run their own
  dev server on port 5184 (`e2e/ports.ts`), never the developer's :5174.
- RideView and DriveView are kept alive (`<keep-alive>` in App.vue, `defineOptions({ name })`):
  input survives a tab switch; `onActivated` reloads offers / the preview. DriveView clears
  the form after offering.
- Place search ranks itself (`rankPlaces` in `utils/places.ts`, `no-filter` on the
  autocomplete): exact name, name prefix (shorter first), word prefix, contains, and only
  then a parent match — "Würzburg" before "Grombühl (Würzburg)".
- Trip preview map: the backend's road route (`preview.route`, OSRM) as a line; without it
  (corridor model) a dashed straight line. The e2e GPS (Kirchberg) lies outside our OSRM
  data, so e2e always sees the corridor — the route drawing is tested with a stubbed preview.
- Target suggestions: the last 3 used on top, then up to 10 by number of uses
  (`src/storage/targetHistory.ts`, unit-tested).
- Native APIs only through Capacitor plugins (`@capacitor/geolocation`, `/preferences`);
  they fall back to web APIs in the browser. List new ones in `optimizeDeps.include`
  (vite.config.ts) — otherwise Vite reloads the page when it discovers them.
- Permanent session: `offline_access` scope, user in localStorage; an expired access token
  is renewed with the offline token, only `invalid_grant` ends the session (no network keeps
  it); logout revokes the offline token (`src/auth/authService.ts`, `e2e/session.spec.ts`).
- Login works in the browser only (redirect to Keycloak and back to :5174); the packaged
  app needs native login (custom-scheme redirect) and secure token storage — not done yet.
- e2e against the dev profile: with the OSM server down, every trip preview waits a few
  seconds for OSRM to fail before the corridor fallback, and the driver test can time out —
  then run the backend with `--ride-sharing-bench.routing.strategy=corridor`.
- e2e: one worker (Keycloak refuses simultaneous logins of one user); the device projects
  share the benches and trips of the backend — address data by id (e.g. `[data-trip-id]`), not by
  text that another test may also produce.
- Problem reports (Mehr → Problem melden, `views/ReportProblemView.vue`): description +
  category + `collectDiagnostics()` (`src/diagnostics/`): app version (package.json via
  vite `define`), device, last 40 API calls (path without query, status, problem detail —
  middleware in `api/client.ts`), errors (Vue/window/promise), navigation, phone data and
  the state views register with `registerDiagnostics` (DriveView, RideView). Location
  (start points, GPS, the trip's start) only with the user's opt-in checkbox; the user sees
  the exact JSON before sending. Never tokens or request bodies. New views with tricky
  state should register a provider.
- Same-named places in the target list show `near` ("bei Würzburg (9 km)") as subtitle.
- Ride requests: "Gesuch speichern" in RideView (bench + target + time, the window from the
  settings), listed under Fahrten → "Meine Gesuche" (matching offers, Anzeigen / Löschen).
  `/ride?request=<id>` fills RideView from a saved request (its own window until the time is
  changed); the RIDE_REQUEST_MATCHED notification links there. e2e `TestApi.cleanup` deletes
  the test user's requests.

## Licence

EUPL-1.2 (`LICENSE`). Every new source file starts with `Copyright 2026 Dr. Juergen A. Reiss`
and `SPDX-License-Identifier: EUPL-1.2` (in the file's comment syntax). Third-party files
(e.g. the Gradle wrapper) keep their own licence. Contributions need a CLA (`../CONTRIBUTING.md`).
