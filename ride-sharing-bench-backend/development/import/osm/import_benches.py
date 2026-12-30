#!/usr/bin/env python3
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Imports the pickup points collected from OSM (benches.osm.json, see collect.py) through
the backend API.

    python3 development/import/osm/import_benches.py --dry-run
    python3 development/import/osm/import_benches.py [--backend http://localhost:8080]
    python3 development/import/osm/import_benches.py --remove
    python3 development/import/osm/import_benches.py --update-types [--dry-run]

Bench type (BENCH, PICKUP_POINT, BUS_STOP, CARPOOL_PARKING, UNKNOWN) from the OSM tags,
see benchtype.py; --update-types sets it on the benches imported before there were types.

Direction and targets from the OSM tags:
  destination=A;B   -> targets (those within 20 km); the bench's direction is the farthest
                       of them if all lie that way (one side of the road)
  direction=45 / NE -> the direction is the nearest town in that bearing (±20°)
plus the towns and cities within 20 km (in the direction, if there is one).
Skipped: points within 30 m of a bench the app has already (e.g. the Main & Haßberge
import, a re-run of this one).
"""
import argparse
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from benchimport import (  # noqa: E402
    Api, MAX_DIRECTION_METERS, MAX_TARGET_METERS, angle_between, bearing, distance, in_direction, login, overpass, point,
    suggest_targets,
)
from benchtype import TEXT, bench_type  # noqa: E402

HERE = Path(__file__).resolve().parent
EXISTING_METERS = 30
BEARING_MATCH_DEGREES = 20
MARKER = "Aus OpenStreetMap ("
OSM_REF = re.compile(re.escape(MARKER) + r"(osm:\w+:\d+)")
# The type text in descriptions written before there were bench types.
OLD_KIND_TEXT = ["Mitfahrbank", "Mitfahrpunkt (ohne Bank)", "Mitfahrer- bzw. Pendlerparkplatz"]
COMPASS = {name: i * 22.5 for i, name in enumerate("N NNE NE ENE E ESE SE SSE S SSW SW WSW W WNW NW NNW".split())}


def parse_bearing(value: str | None) -> float | None:
    if not value:
        return None
    value = value.strip().upper()
    if value in COMPASS:
        return COMPASS[value]
    try:
        return float(value) % 360
    except ValueError:
        return None  # "forward", ranges, ...


def matches(place: dict, name: str) -> bool:
    """"Hofheim" matches "Hofheim in Unterfranken"."""
    a, b = place["name"].lower(), name.strip().lower()
    return a == b or a.startswith(b + " ")


def resolve(c: dict, places_50km: list[dict]) -> tuple[dict | None, list[dict], str]:
    """Direction, destination targets and a note for the description."""
    here = (c["latitude"], c["longitude"])
    destinations = [d for d in re.split(r"[;,]", c["tags"].get("destination", "")) if d.strip()]
    if destinations:
        found = []
        for name in destinations:
            candidates = [p for p in places_50km if matches(p, name)]
            if candidates:
                found.append(min(candidates, key=lambda p: p["distanceMeters"]))
        if found:
            farthest = max(found, key=lambda p: p["distanceMeters"])
            one_side = all(in_direction(here, point(farthest), point(p)) for p in found)
            targets = [p for p in found if p["distanceMeters"] <= MAX_TARGET_METERS]
            if one_side and farthest["distanceMeters"] > 1500:
                return farthest, targets, f"Ziele laut OpenStreetMap: {c['tags']['destination']}"
            return None, targets, f"Ziele laut OpenStreetMap (beide Richtungen): {c['tags']['destination']}"
    b = parse_bearing(c["tags"].get("direction"))
    if b is not None:
        towns = [p for p in places_50km if p["kind"] in ("CITY", "TOWN") and p["distanceMeters"] > 2000
                 and angle_between(b, bearing(*here, *point(p))) <= BEARING_MATCH_DEGREES]
        if towns:
            town = min(towns, key=lambda p: p["distanceMeters"])
            return town, [], f"Richtung laut OpenStreetMap: {c['tags']['direction']}"
    return None, [], ""


def twin_tags(candidates: list[dict]) -> None:
    """Tags of the objects collect.py merged into a point — evidence for its type. Older
    collections only list their ids: look them up (best effort)."""
    missing = [c for c in candidates if c.get("duplicates") and "twinTags" not in c]
    if not missing:
        return
    refs = {d for c in missing for d in c["duplicates"]}
    by_type: dict[str, list[str]] = {}
    for ref in refs:
        _, kind, osm_id = ref.split(":")
        by_type.setdefault(kind, []).append(osm_id)
    try:
        elements = overpass("(" + "".join(f"{k}(id:{','.join(v)});" for k, v in by_type.items()) + ");out tags;")
    except Exception as e:
        print(f"  ! tags of merged objects not available ({e}) — types from the point's own tags only")
        return
    tags = {f"osm:{e['type']}:{e['id']}": e.get("tags", {}) for e in elements}
    for c in missing:
        c["twinTags"] = [tags.get(d, {}) for d in c["duplicates"]]


def type_of(c: dict) -> str:
    return bench_type(c["tags"], c.get("twinTags", []))


def update_types(api: Api, candidates: list[dict], existing: list[dict], dry_run: bool) -> None:
    by_ref = {c["osmRef"]: c for c in candidates}
    changed = 0
    counts: dict[str, int] = {}
    for b in existing:
        match = OSM_REF.search(b.get("description") or "")
        c = by_ref.get(match.group(1)) if match else None
        if not c:
            continue
        kind = type_of(c)
        counts[kind] = counts.get(kind, 0) + 1
        if b.get("type") == kind:
            continue
        description = b["description"]
        for old in OLD_KIND_TEXT:
            description = description.replace(f"{old}. {MARKER}", f"{TEXT[kind]}. {MARKER}")
        changed += 1
        if dry_run:
            print(f"  {b['name']}: {b.get('type')} -> {kind}")
            continue
        api.call("PUT", f"/api/v1/benches/{b['id']}", {
            "name": b["name"],
            "description": description,
            "location": b["location"],
            "address": b.get("address"),
            "targetIds": [t["id"] for t in b["targets"]],
            "directionId": b["direction"]["id"] if b.get("direction") else None,
            "type": kind,
            "status": b["status"],
            "version": b["version"],
        })
    print("Types:", ", ".join(f"{k} {v}" for k, v in sorted(counts.items())))
    print(f"{'Would change' if dry_run else 'Changed'} the type of {changed} benches.")


def describe(c: dict, note: str, direction: dict | None) -> str:
    parts = []
    text = (c["tags"].get("description") or "").strip()
    if len(text) > 20:
        parts.append(text)
    parts.append(f"{TEXT[type_of(c)]}. {MARKER}{c['osmRef']}; © OpenStreetMap-Mitwirkende, ODbL), importiert 2026-12-22.")
    if note:
        parts.append(note + ".")
    parts.append("Ziele automatisch vorgeschlagen (Städte im Umkreis von 20 km" + (", nur in Fahrtrichtung" if direction else "") + ") — bitte prüfen.")
    return " ".join(parts)[:2000]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--backend", default="http://localhost:8080")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--remove", action="store_true", help="delete the benches this import created")
    parser.add_argument("--update-types", action="store_true", help="set the bench type on benches this import created")
    args = parser.parse_args()

    candidates = json.loads((HERE / "benches.osm.json").read_text())["benches"]
    api = Api(args.backend, None if args.dry_run else login())
    existing = api.all_benches()
    print(f"{len(candidates)} pickup points, {len(existing)} benches in the app")
    twin_tags(candidates)

    if args.update_types:
        update_types(api, candidates, existing, args.dry_run)
        return

    if args.remove:
        ours = [b for b in existing if MARKER in (b.get("description") or "")]
        for b in ours:
            api.call("DELETE", f"/api/v1/benches/{b['id']}")
        print(f"Removed {len(ours)} benches.")
        return

    created = skipped = failed = 0
    with_direction = 0
    for i, c in enumerate(candidates, 1):
        near = [b for b in existing if distance(c["latitude"], c["longitude"], b["location"]["latitude"], b["location"]["longitude"]) <= EXISTING_METERS]
        if near:
            skipped += 1
            continue
        places = api.nearby_places(c["latitude"], c["longitude"], MAX_DIRECTION_METERS, ["CITY", "TOWN", "VILLAGE", "SUBURB", "QUARTER"])
        direction, fixed, note = resolve(c, places)
        if direction:
            fixed = [p for p in fixed if in_direction((c["latitude"], c["longitude"]), point(direction), point(p))]
        targets = suggest_targets(api, c["latitude"], c["longitude"], direction, fixed)
        name = c["name"] + (f" (Richtung {direction['name']})" if direction else "")
        body = {
            "name": name[:120],
            "description": describe(c, note, direction),
            "location": {"latitude": c["latitude"], "longitude": c["longitude"]},
            "address": {"street": c.get("street"), "postalCode": c.get("postalCode"), "city": c.get("village"), "countryCode": "DE"},
            "targetIds": [t["id"] for t in targets],
            "directionId": direction["id"] if direction else None,
            "type": type_of(c),
            "status": "ACTIVE",
        }
        with_direction += 1 if direction else 0
        if args.dry_run:
            if direction or i % 50 == 0:
                print(f"  {name}: {', '.join(t['name'] for t in targets)}")
            created += 1
            continue
        try:
            saved = api.call("POST", "/api/v1/benches", body)
            existing.append(saved)  # later points near this one count as duplicates
            created += 1
        except RuntimeError as e:
            failed += 1
            print(f"  ! {name}: {e}")
        if i % 100 == 0:
            print(f"  {i}/{len(candidates)}")
    verb = "Would create" if args.dry_run else "Created"
    print(f"{verb} {created} ({with_direction} with direction), skipped {skipped} (already in the app), failed {failed}.")


if __name__ == "__main__":
    main()
