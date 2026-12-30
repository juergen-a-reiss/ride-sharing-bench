# Mitfahrbänke Main & Haßberge

Import of the bench list published by ALLIANZ MAIN & HASSBERGE e.V.
(<https://mainundhassberge.de/mitfahrbaenke/standorte/>, 79 benches, retrieved 2026-12-22).

| File | What |
|---|---|
| `benches.source.json` | The list as published (place, location text, direction for 6 benches), plus place aliases. Corrected typo: "Altershauen" → Altershausen. |
| `geocode.py` | Finds coordinates in **our own** OSM services (`ride-sharing-bench-osm`) → `benches.geocoded.json` |
| `benches.geocoded.json` | Result, for review: position, method (`precision`), note, OSM reference |
| `import_benches.py` | Creates the benches through the backend API (as `bench-admin`); skips existing names; `--dry-run`, `--remove` |

```bash
python3 development/import/mainundhassberge/geocode.py
python3 development/import/mainundhassberge/import_benches.py --dry-run
python3 development/import/mainundhassberge/import_benches.py            # backend on :8080
```

Positions: all 79 benches are mapped in OpenStreetMap (`highway=hitchhiking`,
`bench=yes`, `description=<village>`, source "Allianz Main & Hassberge public Mitfahrbank
map; permission by e-mail 2026-10-05") — the script matches them per village to the
listed entries (its own estimate from bus stops / streets / landmarks decides which is
which; the pairs listed once per direction are told apart by the side of the road).

Targets: the page lists none. The import suggests the towns and cities within 20 km
(for benches with a direction only those that lie that way) — to be checked and edited.

Licence: the page itself states none; the positions come from OSM (ODbL, attribution
"© OpenStreetMap contributors"). For production use, agree on the use with the publisher.
