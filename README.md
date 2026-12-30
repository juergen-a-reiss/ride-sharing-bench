# ride-sharing-bench

A service for Mitfahrbänke ("ride-share benches", https://de.wikipedia.org/wiki/Mitfahrbank or https://en.wikipedia.org/wiki/Ride-sharing_bench).

| Directory                  | What                                   | Status  |
|----------------------------|----------------------------------------|---------|
| `ride-sharing-bench-backend/` | Kotlin / Spring Boot 4 / MongoDB API   | started |
| `ride-sharing-bench-web/`     | Vue 3 + Vuetify 4 web site             | started |
| `ride-sharing-bench-mobile/`  | Capacitor + Vue/Vuetify app (Android, iOS) — driver process | started |
| `ride-sharing-bench-osm/`     | Ansible: own Overpass, Nominatim, OSRM on a server in minikube | started |

The backend's OpenAPI document (`/v3/api-docs`) is the contract between them; clients
generate their API types from it.

## Local development

```bash
python3 ride-sharing-bench-backend/development/setup-environment.py         # minikube services
cd ride-sharing-bench-backend && ./gradlew bootRun                          # :8080 (or any IDE)
cd ride-sharing-bench-web && npm install && npm run dev                      # :5173 (web application)
cd ride-sharing-bench-mobile && npm install && npm run dev                   # :5174 (phone layout)
```

## Licence

Copyright 2026 Dr. Juergen A. Reiss

Licensed under the [European Union Public Licence (EUPL) v. 1.2](LICENSE) (`SPDX-License-Identifier: EUPL-1.2`).
The EUPL is a copyleft licence: you may use, change and share the software, but modified
versions you distribute — or make available to others over a network — must be published
under the EUPL (or one of the compatible licences listed in its appendix) as well. The
licence is legally valid in all official EU languages; translations, including German, are
available at <https://interoperable-europe.ec.europa.eu/collection/eupl/eupl-text-eupl-12>.

Contributions: see [CONTRIBUTING.md](CONTRIBUTING.md).
