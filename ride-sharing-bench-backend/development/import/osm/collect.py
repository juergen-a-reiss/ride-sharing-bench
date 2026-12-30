#!/usr/bin/env python3
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Collects ride-share pickup points from our own OSM data (ride-sharing-bench-osm, i.e. the
imported regions — Bavaria) for import as benches:

    python3 development/import/osm/collect.py   ->  development/import/osm/benches.osm.json

What counts:
  bench     highway=hitchhiking with a bench, amenity=bench named / described "Mitfahr..."
  spot      highway=hitchhiking without a bench, hitchhiking=designated, "Mitfahr..." bus stop platforms
  carpark   amenity=car_pooling, carpool car parks (carpool=yes|designated, "Pendlerparkplatz",
            "P+M", "Mitfahrer-P")
Left out: traffic signs and stop positions (they duplicate a mapped bench), disused objects.
Objects within 15 m of each other count once (the bench wins). Names and addresses come
from the OSM name if it says more than "Mitfahrbank", otherwise from Nominatim (reverse).
"""
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from benchimport import distance, nominatim_reverse, overpass  # noqa: E402

HERE = Path(__file__).resolve().parent
DUPLICATE_METERS = 15
LABELS = {"bench": "Mitfahrbank", "spot": "Mitfahrpunkt", "carpark": "Mitfahrerparkplatz"}
PRIORITY = {"bench": 0, "spot": 1, "carpark": 2}
# Names that only say what it is — replaced by place + street.
GENERIC = re.compile(
    r"^(mitfahr(er)?[ -]?(bank|bankerl|bänkle|bänkchen|bahnk|haltestelle|punkt|parkplatz|-?p)|"
    r"nimm-mich-mit-bank|pendler[ -]?parkplatz|p ?\+ ?m(-parkplatz)?|p\d*|parkplatz)$",
    re.I,
)
QUERY = (
    "("
    "nwr[highway=hitchhiking];"
    'nwr[amenity=bench]["name"~"[Mm]itfahr"];nwr[amenity=bench]["description"~"[Mm]itfahr"];'
    "nwr[hitchhiking=designated];"
    'nwr[public_transport=platform]["name"~"[Mm]itfahr"];'
    "nwr[amenity=car_pooling];"
    'nwr[amenity=parking][carpool~"^(yes|designated)$"];'
    'nwr[amenity=parking]["name"~"Mitfahr|P *\\\\+ *M|Pendler",i];'
    ");out center tags;"
)


def category(tags: dict) -> str | None:
    if tags.get("disused") == "yes" or any(k.startswith(("disused:", "abandoned:", "razed:")) for k in tags):
        return None
    if tags.get("highway") in ("traffic_signals",) or "traffic_sign" in (tags.get("highway"), tags.get("type")):
        return None
    if tags.get("public_transport") == "stop_position":
        return None
    name = (tags.get("name") or "").lower()
    if tags.get("amenity") == "bench" or tags.get("bench") == "yes" or "bank" in name or "bänk" in name:
        return "bench"
    if tags.get("amenity") in ("car_pooling", "parking"):
        return "carpark"
    if tags.get("highway") == "hitchhiking" or tags.get("hitchhiking") == "designated" or tags.get("public_transport") == "platform":
        return "spot"
    return None


def village_of(address: dict) -> str | None:
    for key in ("village", "town", "city", "hamlet", "suburb", "municipality", "isolated_dwelling"):
        if address.get(key):
            return address[key]
    return None


def main() -> None:
    print("Querying our Overpass ...")
    elements = overpass(QUERY)
    candidates = []
    for e in elements:
        tags = e.get("tags", {})
        kind = category(tags)
        if not kind:
            continue
        lat, lon = (e["lat"], e["lon"]) if "lat" in e else (e["center"]["lat"], e["center"]["lon"])
        candidates.append({"osmRef": f"osm:{e['type']}:{e['id']}", "kind": kind, "latitude": round(lat, 6), "longitude": round(lon, 6), "tags": tags})
    print(f"  {len(elements)} objects, {len(candidates)} pickup points")

    # Duplicates: bench + sign + platform mapped for the same spot.
    candidates.sort(key=lambda c: (PRIORITY[c["kind"]], c["osmRef"]))
    kept: list[dict] = []
    for c in candidates:
        twin = next((k for k in kept if distance(c["latitude"], c["longitude"], k["latitude"], k["longitude"]) <= DUPLICATE_METERS), None)
        if twin:
            twin.setdefault("duplicates", []).append(c["osmRef"])
            twin.setdefault("twinTags", []).append(c["tags"])  # evidence for the bench type
            for key in ("destination", "direction", "description"):  # keep information of the twin
                if key in c["tags"] and key not in twin["tags"]:
                    twin["tags"][key] = c["tags"][key]
        else:
            kept.append(c)
    print(f"  {len(kept)} after merging duplicates within {DUPLICATE_METERS} m")

    print("Addresses from our Nominatim ...")
    for i, c in enumerate(kept, 1):
        try:
            address = nominatim_reverse(c["latitude"], c["longitude"]).get("address", {})
        except Exception as e:  # keep going; the import names it by coordinates
            print(f"  ! reverse lookup failed for {c['osmRef']}: {e}")
            address = {}
        c["village"] = village_of(address)
        c["street"] = address.get("road")
        postcode = address.get("postcode", "")
        c["postalCode"] = postcode if re.fullmatch(r"\d{5}", postcode) else None
        c["name"] = bench_name(c)
        if i % 100 == 0:
            print(f"  {i}/{len(kept)}")

    # Unique names: pairs on both sides of a road often only differ by direction, which the
    # import appends; anything still equal gets a number.
    seen: dict[str, int] = {}
    for c in kept:
        key = c["name"] + "|" + (c["tags"].get("destination") or c["tags"].get("direction") or "")
        seen[key] = seen.get(key, 0) + 1
        if seen[key] > 1:
            c["name"] = f"{c['name']} ({seen[key]})"

    out = {"source": "OpenStreetMap via ride-sharing-bench-osm (© OpenStreetMap contributors, ODbL)", "benches": kept}
    (HERE / "benches.osm.json").write_text(json.dumps(out, ensure_ascii=False, indent=1))
    counts: dict[str, int] = {}
    for c in kept:
        counts[c["kind"]] = counts.get(c["kind"], 0) + 1
    print("Kinds:", ", ".join(f"{LABELS[k]} {v}" for k, v in counts.items()))
    print(f"Written: {HERE / 'benches.osm.json'}")


def bench_name(c: dict) -> str:
    name = (c["tags"].get("name") or "").strip()
    village = c.get("village") or ""
    label = LABELS[c["kind"]]
    if name and not GENERIC.match(name):
        # Specific already ("Mitfahrerbank Am Ruhstein", "Pendlerparkplatz Rosenheim").
        return name if not village or village.lower() in name.lower() else f"{village}, {name}"
    if not village:
        return f"{label} {c['latitude']:.4f}, {c['longitude']:.4f}"
    return f"{village}, {label} {c['street']}" if c.get("street") else f"{village}, {label}"


if __name__ == "__main__":
    main()
