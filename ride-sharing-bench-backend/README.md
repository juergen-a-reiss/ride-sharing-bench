# ride-sharing-bench-backend

REST backend for Mitfahrbänke (see https://de.wikipedia.org/wiki/Mitfahrbank).

## Quick start

```bash
python3 development/setup-environment.py   # Keycloak + MongoDB in minikube (see development/README.md)
./gradlew bootRun                          # or IntelliJ, profile "dev" — http://localhost:8080/swagger-ui.html
```

`http/benches.http` contains example requests.

## API (v1)

| Method | Path                     | Auth          | Notes                                    |
|--------|--------------------------|---------------|------------------------------------------|
| GET    | `/api/v1/benches`        | public        | `page`, `size` (max 100), `sort=name[,desc]`, `status` |
| GET    | `/api/v1/benches/{id}`   | public        |                                          |
| POST   | `/api/v1/benches`        | logged in     | 201 + `Location` header                  |
| PUT    | `/api/v1/benches/{id}`   | logged in     | body must include `version` -> 409 on mismatch |
| DELETE | `/api/v1/benches/{id}`   | logged in     | 204                                      |
| GET    | `/api/v1/places/nearby?latitude=&longitude=` | public | places that qualify as targets, nearest first |

### Targets

A bench has up to 20 **targets** — where drivers can drop passengers off. They are stored
as subdocuments of the bench (`targets`), as snapshots of the place catalogue. Rules,
enforced by the backend: only cities, towns, villages and their districts (OSM `place` =
`city|town|village|suburb|quarter`; no hamlets), at most **20 km** line of sight from the
bench. The request sends `targetIds` (from `/places/nearby`); the response returns full
targets with `distanceMeters`, nearest first.

**Place catalogue:** collection `places` (2dsphere index), filled from the OpenStreetMap
Overpass API in 0.25° grid cells (collection `place_tiles` marks imported cells). Every
query is answered from MongoDB alone.

- **Preload (Germany):** after startup, a background job imports Germany's bounding box
  (incl. the border strips of the neighbours) in 1° blocks, ~90 Overpass requests. It is
  resumable (imported blocks are skipped), retries failing blocks with backoff and in
  further rounds (default every 10 min, 6 rounds), and runs on one instance only (lock
  and progress in collection `place_preload`). Startup and readiness don't wait for it.
  Settings: `ride-sharing-bench.places.preload.*` (`enabled`, region `south/west/north/east`,
  `block-degrees`, `pause`, `retry-backoff`, `max-attempts`, `round-delay`, `max-rounds`).
- **On demand:** a region that isn't imported yet (outside Germany, or before the preload
  got there) is imported the first time it's needed — that request can take up to a minute. Districts get their city/town as `parentName` (nearest
city/town within 10 km). Overpass endpoints: `ride-sharing-bench.places.overpass-urls`,
tried in order; when none answers, `/places/nearby` returns 503. Public instances are
meant for light use and are often at capacity — production should run its own Overpass
instance (or import an OSM extract) and point the setting there.

Progress of the preload:

```bash
mongosh "mongodb://mongodb.ride-sharing-bench.juergenareiss.dev:27017/ride-sharing-bench?directConnection=true" \
  --eval 'db.place_preload.find()'
``` Keeping or removing
targets needs no catalogue lookup.

"logged in" = a valid Keycloak access token with `aud: ride-sharing-bench`; no 401 means no
role check yet (authorization comes later).

## Configuration (production)

| Env var                | Meaning                                              |
|------------------------|------------------------------------------------------|
| `MONGODB_URI`          | full connection string incl. replica set / credentials |
| `OIDC_ISSUER_URI`      | Keycloak realm URL, e.g. `https://sso.example/realms/ride-sharing-bench` |
| `OIDC_CLIENT_ID`       | Keycloak client whose roles are mapped (default `ride-sharing-bench`) |
| `CORS_ALLOWED_ORIGINS` | comma separated origins of the web app               |
| `RIDE_SHARING_BENCH_SECURITY_AUDIENCE` | required token audience (default `ride-sharing-bench`) |
| `RIDE_SHARING_BENCH_SECURITY_SSL_BUNDLE` | optional Spring SSL bundle for reaching the issuer (custom CA) |

Health probes: `/actuator/health/liveness`, `/actuator/health/readiness`; metrics: `/actuator/prometheus`.

## Licence

Copyright 2026 Dr. Juergen A. Reiss

Licensed under the [European Union Public Licence (EUPL) v. 1.2](LICENSE) (`SPDX-License-Identifier: EUPL-1.2`).
The EUPL is a copyleft licence: you may use, change and share the software, but modified
versions you distribute — or make available to others over a network — must be published
under the EUPL (or one of the compatible licences listed in its appendix) as well. The
licence is legally valid in all official EU languages; translations, including German, are
available at <https://interoperable-europe.ec.europa.eu/collection/eupl/eupl-text-eupl-12>.

The Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/`) belongs to Gradle and keeps its own licence (Apache-2.0).

Contributions: see [CONTRIBUTING.md](../CONTRIBUTING.md).
