# CLAUDE.md

Guidance for Claude Code when working in `ride-sharing-bench-backend`.

## Commands

```bash
python3 development/setup-environment.py   # Keycloak, Postgres, MongoDB, Mailpit in minikube (idempotent)
python3 development/setup-environment.py --recreate-realm   # also delete + recreate the Keycloak realm
python3 development/delete-environment.py  # delete the namespace incl. all data
python3 development/dump-benches.py        # benches -> development/data/mongodump (in git; the setup restores it into an empty DB)
./gradlew bootRun         # profile "dev": services via ingress, security on, CORS for :5173
./gradlew bootTestRun     # run against a throwaway Testcontainers MongoDB instead
./gradlew test            # all tests (needs Docker for Testcontainers)
./gradlew test --tests "dev.juergenreiss.ridesharingbench.bench.BenchApiIntegrationTest"
```

## Architecture

Kotlin / Spring Boot 4 / Java 27, modelled on `../../cdrm`. Package root
`dev.juergenreiss.ridesharingbench`, package-by-feature (`bench/`, later `ride/`, ...),
each with `Xxx` (document), `XxxDtos`, `XxxRepository`, `XxxService`, `XxxController`.

- Persistence: Spring Data MongoDB. Documents never leave the service layer; the API
  only speaks DTOs. Indexes are created explicitly in `BenchIndexes` — every new query
  needs an index there. Auditing (`createdAt/By`, `modifiedAt/By`) via `MongoConfig`.
- Concurrency: `@Version` optimistic locking; updates must send the version, mismatch = 409.
- API: `/api/v1/...`, errors as RFC 9457 Problem Details, paged lists as `PageResponse`
  (never serialize `Page` directly). OpenAPI at `/swagger-ui.html`.
- Security: OAuth2 resource server (Keycloak JWT, client roles -> `ROLE_*`). GET/HEAD on
  `/api/v1/**` public, every create/update/delete needs authentication (no role checks
  yet — authorization is planned). On in the dev profile too; `ride-sharing-bench.security.enabled=false`
  opens everything (local experiments only). Keycloak realm (`development/keycloak/`):
  email = username, self-registration with email verification (Mailpit in dev), password
  policy + blacklist, own login theme (password hints), organizations (dummy
  "Beispiel-Verkehrsbetriebe"), optional Google/Facebook/Apple via `local.env`. The display
  name is the `given_name` claim — never fall back to `preferred_username` (the email).
- Place catalogue (`place/`): `PlaceDirectory` answers geo queries from our own `places`
  collection and imports missing grid cells via `PlaceSource` (`OverpassClient`, endpoints
  tried in order). `PlacePreloader` imports Germany in the background after startup
  (resumable, MongoDB lock, rounds). Tests use `testsupport/FakePlaceSource` — never the
  real Overpass API — and disable the preload (`TEST_PROPERTY_NO_PRELOAD`); keep the
  `@SpringBootTest` properties identical so the context is shared.
- Trips (`trip/`): a driver's offer to a catalogue place (so offers and passenger requests
  match by `target.id`), stored with the benches on the way (`stops`, ETA each), views and
  accepting passengers — but **never the start point** (stays on the phone). `RoutePlanner`
  (`routing/`) decides what's on the way; `ride-sharing-bench.routing.strategy` selects it
  (`RoutingConfig`): `corridor` (line of sight, estimated times; default and tests) or
  `osrm` (road routing, dev profile: our own OSRM from `../ride-sharing-bench-osm`). OSRM
  falls back to the corridor when it's down or start/target lie outside its data (snap
  distance); each trip stores the model used (`routing`). Bench -> target legs are
  cached in `route_legs` (TTL 30 days) — legs from the start are **never** cached (the
  start may be the driver's home). Limits in `ride-sharing-bench.trips` (30 km, 30 days ahead).
- Dev profile uses our own OSM server (`osm.<dev domain>`, dev CA via SSL bundle) for
  Overpass and OSRM; it only holds the imported regions (Bavaria), so the place preload
  covers Bavaria only.
- Passengers: find offers by bench and time window (`GET /trips?benchId&from&to`), accept
  with one of the bench's targets (needn't match the trip's target). Acceptance workflow
  PENDING -> CONFIRMED / REJECTED by the driver; withdrawing removes it (until ETA + 15 min).
  Atomic updates on `passengers.$` with a version bump. Drivers appear to others only by
  first name and `driverRef` (HMAC pseudonym, `DriverPseudonyms`) — never the account id.
  A rejected passenger never sees the trip again (404 on detail / accept / withdraw, left out
  of lists and ride-request counts — `rejectedCriteria`); withdrawing never removes a rejection.
- Start privacy in responses (`Trip.toResponse`): departure, arrival at the target, distance,
  duration and detours are measured from the start — only the driver gets them. Others get
  the ETA only at the bench they asked about (`GET /trips?benchId`) or accepted at; several
  ETAs together would locate the start.
- Ride requests (`riderequest/`, `/api/v1/ride-requests`): a passenger's saved request —
  bench, one of its targets, time ± window (stored as `from`/`to`), at most 20 open per
  user, TTL a day after the window. `TripService.offer` calls `notifyMatches`: every request
  whose bench is a stop with an ETA in its window gets `RIDE_REQUEST_MATCHED` (not the
  driver's own). The list counts matching open offers live. Only public places + a time.
- Notifications (`notification/`): an inbox per user (TTL 30 days), language-neutral
  (`type` + `params`, the app renders the text). Every state change of an acceptance
  notifies the other side. Real push (FCM / APNs) is a further channel in `NotificationService`.
- Only European Overpass instances (see `application*.yaml`) — no Russian services.
  Bench targets are snapshots (subdocuments); rules in `BenchService.resolveTargets`.
- Bench direction (optional, `Bench.direction`, a place up to 50 km away): the side of
  the road. Then only targets within ±60° of the direction's bearing qualify
  (`isInDirection`, `ride-sharing-bench.benches`); the web editor mirrors that rule
  (`utils/geo.ts`). Trips are offered there only when the driver passes the bench
  travelling towards the direction place (`servesTrip`): with OSRM by the travel heading
  where the route passes the bench (`travelHeadings`, `routing/Polyline.kt`; for benches on
  a detour the route via the bench), ±90° of the bearing to the direction place — the
  trip's target needn't lie in that direction. Without road routing (corridor, fallback)
  the line-of-sight rule with the target decides. Don't judge it by routes *from* the
  bench: OSRM snaps benches to one carriageway / an access road, so they all leave the same way.
- Trip preview `route`: the road route start -> stops -> target for the driver's map (OSRM
  route service, live). Never cached or stored with the trip — it begins at the start.
- Bench type (`BenchType`): `BENCH` = a real Mitfahrbank; `PICKUP_POINT`, `BUS_STOP`,
  `CARPOOL_PARKING`, `OTHER`, `UNKNOWN` (unconfirmed) are places used / mapped as one.
  Default `BENCH`; documents without a type get it at startup (`BenchIndexes`). The list
  filters by `type`; trip stops carry a snapshot (`benchType`).
- Regions (`region/`, `/api/v1/regions`): countries + subdivisions from `RegionCatalog`
  (Germany only so far; `SubdivisionType` names the level — Bundesland / Kanton /
  Département), search ("Würzburg, 20 km", "Unterfranken", "Rhön", "97070") over the place
  catalogue (→ circles; works without Nominatim) and Nominatim (`RegionSource`, our own
  server; areas with outline). Region ids: `state:DE-BY`, `osm:<type>:<id>`,
  `circle:lat,lon,meters`. Outlines are cached in `regions` (TTL 30 days); a state without
  Nominatim falls back to its approximate box (`approximate`). `GET /benches?region=<id>`:
  bbox query on the geo index, exact point-in-polygon in memory, then paging. Search results
  must be distinguishable: label nodes of an outlined area are dropped (`withoutLabelPoints`),
  results with the same name/kind/context get `near` (nearest town/city). Tests use
  `testsupport/FakeRegionSource`. DTOs used only in responses end in `Response` (OpenAPI
  marks their fields required — the customizer goes by name).
- Place lists (`/api/v1/places`) are distinguishable too (`distinguished` in `PlaceDtos.kt`):
  OSM duplicates (same name + parent < 1 km) are dropped, the rest of a same-named group
  gets `near` — `PlaceDirectory.nearestTown`, shared with the region search.
- Problem reports (`problem/`, `/api/v1/problem-reports`): any logged-in user POSTs a
  description + the app's free-form `diagnostics` (≤ 256 KB, keys made Mongo-safe — no
  `.`/leading `$`); GET list/detail is role `bench-admin` only (matcher before the public
  GET rule in `SecurityConfig`). TTL 90 days (`ride-sharing-bench.problem-reports`) — they may
  contain a home location; never log description or diagnostics. Read them with
  `python3 development/problem-reports.py [<id>] [--api http://localhost:8081]`.
- Bench imports: `development/import/<source>/` (source data, geocoding against our own
  OSM services, import through the API; shared code in `benchimport.py`). Main & Haßberge:
  79 benches; `osm/`: all pickup points mapped in OSM (Bavaria, ~470 incl. carpool car parks).
- Spring Boot 4 is modular: e.g. `RestClient.Builder` needs `spring-boot-starter-restclient`.
- Config: `application.yaml` reads env vars (`MONGODB_URI`, `OIDC_ISSUER_URI`, ...),
  `application-dev.yaml` holds local defaults.

## Gotchas

- GeoJSON is (longitude, latitude); the API exposes explicit `latitude`/`longitude`.
- Dev environment: see `development/README.md`. Scripts are Python and use the Kubernetes
  HTTP API (`development/devlib/kube.py`), never kubectl. Host names
  `<service>.ride-sharing-bench.juergenareiss.dev` (Keycloak = `login.`), dev CA in
  `development/certs/` (trusted via the Spring SSL bundle `dev-ca`).
- Tokens must carry `aud: ride-sharing-bench` (audience validation in `SecurityConfig`).
- Keycloak's Postgres is 19 (dev only; nothing else uses it).
- MongoDB is 7.0 (dev and tests): 8.x is affected by a bug on kernels 6.19.0-7.0.13
  (SERVER-121912), which this dev machine runs. Don't use 8.x-only features yet.
- `bootRun` ignores env vars set after the configuration cache entry was stored — pass
  settings as `--args='--key=value'` instead.
- Don't `pkill -f bootRun` from a shell whose own command line contains "bootRun";
  stop the app with `fuser -k 8080/tcp`.
- Java 27 needs Kotlin >= 2.5 (JVM_27 target); Spring Boot 4.2.1 still manages Kotlin 2.4.21,
  so `build.gradle.kts` sets `extra["kotlin.version"] = "2.5.0"`. Remove it once Boot manages >= 2.5.
- `RestTemplate` is deprecated (Spring Framework 7.1), but `NimbusJwtDecoder` only takes
  `RestOperations` — `SecurityConfig` suppresses the warning; switch to `RestClient` when Security allows.

## Licence

EUPL-1.2 (`LICENSE`). Every new source file starts with `Copyright 2026 Dr. Juergen A. Reiss`
and `SPDX-License-Identifier: EUPL-1.2` (in the file's comment syntax). Third-party files
(e.g. the Gradle wrapper) keep their own licence. Contributions need a CLA (`../CONTRIBUTING.md`).
