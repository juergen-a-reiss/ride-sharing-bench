# CLAUDE.md

Guidance for Claude Code when working in `ride-sharing-bench-web`.

## Commands

```bash
npm run dev          # :5173, proxies /api -> backend on :8080 (run that first)
npm run typecheck    # vue-tsc
npm test             # vitest (src/**/*.test.ts)
npm run test:e2e     # playwright, desktop + mobile; needs backend + minikube (Keycloak), logs in as public1
npm run build
npm run gen:api:live # after backend API changes (backend must be running)
```

## Conventions

- Vue 3 `<script setup lang="ts">`, Vuetify 4 (auto-imported components), vue-router,
  vue-i18n (`src/i18n/en.ts` is typed against `de.ts`). No user-visible
  string literals in components — always `$t(...)`.
- Language: `src/i18n/languages.ts` — languages named in themselves, sorted by name
  (case-insensitive); start language = stored choice, else (first visit) the first browser
  language we speak, else English. Chosen in `LanguageSelect.vue` (dropdown; app bar, or the
  overflow menu on small screens, which closes on a choice). A new language: messages file,
  `plugins/i18n.ts`, `LANGUAGE_NAMES` (and Vuetify's locale in `plugins/vuetify.ts`).
- API access only via `src/api/` (openapi-fetch client typed by the generated
  `schema.d.ts`; errors are `ApiError` with the backend's Problem Details).
- Same-origin `/api/v1/...` everywhere (Vite proxy in dev, nginx in production).
- Leaflet directly, no wrapper library; map containers need `z-index: 0` so Vuetify
  overlays stay on top. Never build popup / tooltip HTML from user input — use DOM text nodes
  (`textLabel` in `utils/mapText.ts`; Leaflet writes strings with innerHTML).
- Bench editor: `BenchEditorMap.vue` (bench marker, 20 km circle, candidate places as
  canvas circle markers, selected targets with permanent labels). Markers are kept and
  updated per place id — never clearLayers/re-create on each change (flicker, lingering
  labels). Candidates come from `/api/v1/places/nearby` (first call in a new region can
  take up to a minute). Targets are also selectable via the "Ziele" autocomplete (used by e2e).
- Overview map (`BenchMap.vue`): markers clustered with `leaflet.markercluster` 2.x (ESM;
  its types are partly Leaflet-2-flavoured — add the group with `map.addLayer(... as L.Layer)`),
  own orange cluster icon (`benchClusterIcon`), pins without the pulse ring. e2e tests that
  look for a bench on the map put it where no other bench is (e.g. Friesland, Uckermark),
  and Playwright runs with `workers: 1` so desktop and mobile don't place theirs side by side.
- Bench types: symbol and colour per type in `components/benchTypes.ts` — the one source
  for pins (`benchIcon(type)`), map legend, list icon / filter and the editor's select. A
  real Mitfahrbank is a solid orange pin, everything else a white pin with a coloured
  symbol (unconfirmed: dashed rim). Map popups and legend are plain DOM, rebuilt on a
  language change.
- Region scope (`composables/useRegionScope.ts`, `components/RegionScopeBar.vue`): global
  country / state / area (or radius) choice, kept in localStorage, shown above list and map
  (collapsed to a summary button on small screens). It filters the list (`region=`), scopes
  the map (outline from `/regions/{id}`, view fits it) and is the editor's starting view for
  a new bench. Clearing a level clears the levels below. The last search (`regionSearch`:
  text persisted, results refetched on menu open) is what the area menu offers again after a
  choice; (x) or another country/state resets it. Same-named results show `near`. Dropdowns are sorted with
  `Intl.Collator` (base sensitivity). Vuetify select menus render only visible rows (e2e:
  scroll to an option).
- "Show on map" (list action, for everyone): `/map?bench=<id>` — the bench outside the
  clusters, pulsing, its 20 km target range drawn and fitted, popup open. A scope change
  drops the focus.
- e2e tests start their own dev server on port 5183 (`e2e/ports.ts`), never the developer's
  :5173 (which may proxy to another backend); `BACKEND_URL=http://localhost:8081` for a second
  backend. 5183/5184 are registered in Keycloak and the dev CORS list. List rows are found via
  the name search (`benchRow`) — with hundreds of benches they're rarely on page 1.
- Updates must send the bench's `version`; a 409 means reload (see BenchFormDialog).
- `openapi-typescript` declares a TypeScript 5 peer only; `package.json` `overrides`
  lets it use our TypeScript 6 (generation verified). Don't switch to `--legacy-peer-deps`.
- Login: OIDC code flow + PKCE with oidc-client-ts (`src/auth/authService.ts`), tokens in
  sessionStorage, refresh-token renewal. Controls that create/update/delete are rendered
  only when `isAuthenticated` — the backend enforces it regardless. OIDC settings come
  from `/config.js` at runtime (Docker: env `OIDC_AUTHORITY`, `OIDC_CLIENT_ID`), `.env` in dev.
  Register (`prompt=create`) and change password (`kc_action=UPDATE_PASSWORD`) redirect to
  Keycloak too; every redirect passes the app language as `ui_locales`. The Keycloak login is
  identity-first (organizations on): e2e logs in via `keycloakLogin` in `e2e/fixtures.ts`.
  Users are shown by first name, never by email (the username is the email).
- The router is created in `main.ts` *after* the login callback (`createAppRouter()`);
  never import a router instance at module level — it would capture `/auth/callback?code=…`.
- UI checks: there is no desktop browser to drive — use Playwright (headless Chromium is
  installed) for e2e tests and screenshots, and look at both desktop and mobile layouts.
- Vuetify inputs: `getByLabel` hits the hidden native input of a `v-select`; click the
  visible `.v-select` instead. Wait for `v-menu` to close before reopening it.
- Place fields in the bench editor (direction, targets) rank themselves (`utils/placeSearch.ts`,
  a copy of the mobile `rankPlaces`; `no-filter` on the autocomplete): exact name, name
  prefix, word prefix, contains, then parent matches — "Kirchberg" before
  "Denzen (Kirchberg)"; otherwise by distance. Selected places stay in the items
  (`withSelected`), or Vuetify shows the bare id in the chip.
- Same-named places/regions in the bench form show `near` in the subtitle (`placeSubtitle`
  in BenchFormDialog); the backend drops OSM duplicates < 1 km apart.
- e2e region tests with the OSM server down: every region search waits for Nominatim's
  connect timeout (~6 s) and the tests time out — run the backend with
  `--ride-sharing-bench.regions.nominatim-url=` (catalogue circles only), or start the server.

## Licence

EUPL-1.2 (`LICENSE`). Every new source file starts with `Copyright 2026 Dr. Juergen A. Reiss`
and `SPDX-License-Identifier: EUPL-1.2` (in the file's comment syntax). Third-party files
(e.g. the Gradle wrapper) keep their own licence. Contributions need a CLA (`../CONTRIBUTING.md`).
