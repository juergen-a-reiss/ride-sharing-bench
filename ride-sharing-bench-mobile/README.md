# ride-sharing-bench-mobile

The Mitfahrbank app for Android and iOS: one Vue 3 + Vuetify codebase, packaged with
[Capacitor](https://capacitorjs.com). First version: the driver process.

- **Fahren:** choose a starting point ("Mein Standort" via GPS or a saved one), a target
  (a place from the catalogue within 30 km; the last 3 and the 10 most used are suggested)
  and the departure (now, in 15 min, in 1 h, or a date/time). The preview shows the benches
  on the way (at most 1 km detour) with expected times; tap one to hide it permanently.
  Then offer the trip.
- **Fahrten:** as a passenger: your rides (status, countdown, people waiting, cancel); as a
  driver: your open trips with views and passengers (confirm / reject), cancel.
- **Mehr:** login, starting points, hidden benches, language, theme.
- **Mitfahren:** choose a bench (nearby by GPS, recently used, or search by name), your
  target among the bench's targets and the time (now, in 15 min, in 1 h, or a date/time).
  Offers passing the bench within ± 60 min (setting) are shown; accept one — the driver
  confirms or rejects. Hidden drivers' offers are greyed out.
- **Notifications** (bell): requests, confirmations, rejections, cancellations; reminders
  30, 10 and 0 minutes before a confirmed pick-up, plus a countdown in "Fahrten".

Starting points, target history, hidden benches, bench history and hidden drivers stay on
the phone. Notifications are polled while the app is open — real push (FCM / APNs) is next.

## Development

```bash
npm install
npm run dev            # http://localhost:5174 — use the browser's device mode
```

Needs the backend (:8080) and Keycloak (minikube) — see the root README.

## Native apps

```bash
npx cap add android    # once; needs Android Studio / SDK
npm run cap:android
npx cap add ios        # once; macOS + Xcode
npm run cap:ios
```

Open points before a store build: native login (custom-scheme redirect or device-based
login), the backend URL (`VITE_API_BASE_URL`) and CORS for `capacitor://localhost` / `https://localhost`.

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
