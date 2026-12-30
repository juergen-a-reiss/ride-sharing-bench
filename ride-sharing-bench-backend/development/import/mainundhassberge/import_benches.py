#!/usr/bin/env python3
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Imports the geocoded benches (benches.geocoded.json, see geocode.py) through the
backend API — the same validation as the web app (targets, directions).

    python3 development/import/mainundhassberge/import_benches.py --dry-run
    python3 development/import/mainundhassberge/import_benches.py [--backend http://localhost:8080]
    python3 development/import/mainundhassberge/import_benches.py --remove

Targets (the source has none): the towns and cities within 20 km of the bench — for a
bench with a direction only those that lie that way. Benches that exist already (same
name) are skipped, so the import can be repeated. Logs in as the dev user bench-admin.
"""
import argparse
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from benchimport import Api, MAX_DIRECTION_METERS, login, suggest_targets  # noqa: E402

HERE = Path(__file__).resolve().parent


def find_direction(api: Api, bench: dict) -> dict | None:
    if not bench["direction"]:
        return None
    places = api.nearby_places(bench["latitude"], bench["longitude"], MAX_DIRECTION_METERS, ["CITY", "TOWN", "VILLAGE"])
    wanted = bench["direction"]
    matches = [p for p in places if p["name"] == wanted or p["name"].startswith(wanted + " ")]
    if not matches:
        raise RuntimeError(f"direction '{wanted}' not found near {bench['name']}")
    return min(matches, key=lambda p: p["distanceMeters"])


def describe(source: dict, bench: dict) -> str:
    return (f"Aus der Liste „Mitfahrbänke – Standorte“ von {source['publisher']} "
            f"({source['source']}, abgerufen {source['retrieved']}). Position: {bench['note']}. "
            "Ziele automatisch vorgeschlagen (Städte im Umkreis von 20 km"
            + (", nur in Fahrtrichtung" if bench["direction"] else "") + ") — bitte prüfen.")


def existing(api: Api, name: str) -> dict | None:
    for found in api.call("GET", "/api/v1/benches/search", query={"q": name}):
        if found["name"] == name:
            return found
    return None


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--backend", default="http://localhost:8080")
    parser.add_argument("--dry-run", action="store_true", help="show what would be created")
    parser.add_argument("--remove", action="store_true", help="delete the benches of this import (by name)")
    args = parser.parse_args()

    source = json.loads((HERE / "benches.geocoded.json").read_text())
    api = Api(args.backend, None if args.dry_run else login())

    if args.remove:
        removed = 0
        for bench in source["benches"]:
            found = existing(api, bench["name"])
            if found:
                api.call("DELETE", f"/api/v1/benches/{found['id']}")
                removed += 1
        print(f"Removed {removed} benches.")
        return

    created = skipped = 0
    for bench in source["benches"]:
        if "latitude" not in bench:
            print(f"  ! no position: {bench['name']} — skipped")
            continue
        if existing(api, bench["name"]):
            skipped += 1
            continue
        direction = find_direction(api, bench)
        targets = suggest_targets(api, bench["latitude"], bench["longitude"], direction)
        body = {
            "name": bench["name"],
            "description": describe(source, bench),
            "location": {"latitude": bench["latitude"], "longitude": bench["longitude"]},
            "address": {"street": bench.get("street"), "city": bench.get("village") or bench["place"], "countryCode": "DE"},
            "targetIds": [t["id"] for t in targets],
            "directionId": direction["id"] if direction else None,
            "type": "BENCH",  # an official list of the district
            "status": "ACTIVE",
        }
        summary = f"{bench['name']}: {len(targets)} Ziele" + (f", Richtung {direction['name']}" if direction else "")
        if args.dry_run:
            print("  would create", summary, "—", ", ".join(t["name"] for t in targets))
        else:
            api.call("POST", "/api/v1/benches", body)
            print("  created", summary)
        created += 1
    print(f"{'Would create' if args.dry_run else 'Created'} {created}, skipped {skipped} (exist already).")


if __name__ == "__main__":
    main()
