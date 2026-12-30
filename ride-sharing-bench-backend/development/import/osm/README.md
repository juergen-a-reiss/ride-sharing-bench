# Pickup points from OpenStreetMap

Imports ride-share pickup points mapped in OSM — from **our own** OSM services
(`ride-sharing-bench-osm`, i.e. the regions imported there: Bavaria) — as benches.

```bash
python3 development/import/osm/collect.py                  # -> benches.osm.json (for review)
python3 development/import/osm/import_benches.py --dry-run
python3 development/import/osm/import_benches.py           # backend on :8080 (--backend ...)
python3 development/import/osm/import_benches.py --remove  # delete what this import created
python3 development/import/osm/import_benches.py --update-types [--dry-run]  # (re)set the bench type
```

**What counts** (see `collect.py`): `highway=hitchhiking` (with or without a bench),
benches named / described "Mitfahr…", `hitchhiking=designated`, "Mitfahr…" bus stop
platforms, carpool car parks (`amenity=car_pooling`, `carpool=yes|designated`,
"Pendlerparkplatz", "P+M", "Mitfahrer-P"). Left out: traffic signs, stop positions,
disused objects. Objects within 15 m of each other count once.

**Bench type** (`benchtype.py`, backend `BenchType`): `BENCH` only for real Mitfahrbänke —
`highway=hitchhiking` with a bench, or a bench with evidence (operator, a note / description
about the municipality, signs or destinations, a `highway=hitchhiking` object at the same
spot). Otherwise `PICKUP_POINT` (hitchhiking spot without a bench), `BUS_STOP`,
`CARPOOL_PARKING`, or `UNKNOWN` — e.g. an ordinary bench that is only *named*
"Mitfahrerbank". Bavaria, Dec 2026: 318 BENCH, 85 CARPOOL_PARKING, 40 PICKUP_POINT,
4 BUS_STOP, 26 UNKNOWN. The objects merged into a point count as evidence: their tags are
stored by `collect.py` (`twinTags`), or looked up in Overpass for older collections (if
that is down, only the point's own tags count — re-run `--update-types` later).

**Names / addresses**: the OSM name if it says more than "Mitfahrbank", else
"<Ort>, Mitfahrbank|Mitfahrpunkt|Mitfahrerparkplatz <Straße>" from Nominatim (reverse).

**Direction and targets**: `destination=A;B` → targets, and the direction if they all lie
on one side; `direction=45|NE` → the nearest town in that bearing. Plus the towns within
20 km (in the direction), filled up with villages where there are few (`benchimport.py`).

**Re-runs**: points within 30 m of an existing bench are skipped (e.g. the Main & Haßberge
import, or an earlier run). Imported benches carry "Aus OpenStreetMap (osm:…)" in their
description; `--remove` deletes exactly those.

Data: © OpenStreetMap contributors, ODbL — the app must attribute OpenStreetMap.
