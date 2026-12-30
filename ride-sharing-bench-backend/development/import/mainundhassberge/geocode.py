#!/usr/bin/env python3
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Finds coordinates for the benches in benches.source.json (the list on mainundhassberge.de
has none) in our own OSM services (ride-sharing-bench-osm: Overpass + Nominatim).

    python3 development/import/mainundhassberge/geocode.py   ->  benches.geocoded.json

Per entry, in this order:
  osm_bench     a Mitfahrbank mapped in OSM for the same village (highway=hitchhiking,
                description=<village>; mapped from the publisher's own map) — exact.
                Several in one village: assigned by distance to the estimate below; the
                pairs listed once per direction by side of the road.
  bus_stop      "Bushaltestelle ..." -> the bus stop with matching name words
                (for entries with a direction: the stop on the right-hand side of the road)
  intersection  "Kreuzung A / B" -> where the two streets meet
  street        a street name -> the point of that street nearest the village centre
  poi           anything else ("Dorfplatz", "Shell Tankstelle", ...) -> Nominatim
  village       the village centre (OSM place node)
Everything is restricted to the Haßberge district; ambiguous village names are resolved
by the nearest one to the municipality's main place.
"""
import json
import math
import re
import ssl
import sys
import urllib.parse
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
from devlib import config  # noqa: E402

HERE = Path(__file__).resolve().parent
OSM = f"https://osm.{config.DOMAIN}"
SSL = ssl.create_default_context(cafile=str(config.CERT_DIR / "dev-ca.crt"))
# Landkreis Haßberge with a margin; places a bit wider (directions like Schweinfurt).
BBOX = (49.88, 10.25, 50.32, 10.95)
PLACE_BBOX = (49.80, 10.05, 50.40, 11.05)
STOPWORDS = {"bushaltestelle", "mitfahrbank", "ortsmitte", "kreuzung", "dorf", "an", "der", "die", "das", "am", "zum", "ev"}
STREET_SUFFIX = re.compile(r"(straße|strasse|gasse|weg|platz|ring|allee|steige|leite)$", re.I)


def http_json(url: str, data: bytes | None = None):
    request = urllib.request.Request(url, data=data, headers={"User-Agent": "ride-sharing-bench-dev-import"})
    with urllib.request.urlopen(request, timeout=120, context=SSL) as response:
        return json.loads(response.read())


def overpass(query: str) -> list[dict]:
    body = urllib.parse.urlencode({"data": f"[out:json][timeout:120];{query}"}).encode()
    return http_json(f"{OSM}/overpass/api/interpreter", body)["elements"]


def nominatim(q: str, near: tuple[float, float], km: float = 4) -> list[dict]:
    lat, lon = near
    d_lat, d_lon = km / 111.0, km / (111.0 * math.cos(math.radians(lat)))
    params = {"q": q, "format": "jsonv2", "limit": 5, "countrycodes": "de", "bounded": 1,
              "viewbox": f"{lon - d_lon},{lat + d_lat},{lon + d_lon},{lat - d_lat}"}
    return http_json(f"{OSM}/nominatim/search?" + urllib.parse.urlencode(params))


def distance(a: tuple[float, float], b: tuple[float, float]) -> float:
    (lat1, lon1), (lat2, lon2) = a, b
    p1, p2 = math.radians(lat1), math.radians(lat2)
    h = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(lon2 - lon1) / 2) ** 2
    return 2 * 6_371_008.8 * math.asin(math.sqrt(h))


def bbox(b) -> str:
    return f"({b[0]},{b[1]},{b[2]},{b[3]})"


def words(text: str) -> set[str]:
    text = text.lower().replace("str.", "straße ").replace("ß", "ss")
    return {w for w in re.split(r"[^a-zäöü0-9]+", text) if w and w not in STOPWORDS}


def street_names(text: str) -> list[str]:
    """Street-like parts of a location text, abbreviations expanded."""
    text = re.sub(r"(?i)\bmitfahrbank\b|\bkreuzung\b|\bbushaltestelle\b|\bortsmitte\b", " ", text)
    parts = re.split(r"[,/–()]|\s-\s", text)
    names = []
    for part in parts:
        part = re.sub(r"\s+", " ", part).strip()
        part = re.sub(r"(?i)str\.$", "straße", part).replace("Str. ", "Straße ").replace("str. ", "straße ")
        if part and (STREET_SUFFIX.search(part) or re.match(r"(?i)^(am|zum|zur|an der) ", part)):
            names.append(part)
    return names


# --- OSM data for the whole district, fetched once -------------------------------------------

def load_places() -> dict[str, list[tuple[float, float, int]]]:
    places: dict[str, list] = {}
    q = f'node{bbox(PLACE_BBOX)}[place~"^(city|town|village|hamlet|suburb|isolated_dwelling|neighbourhood)$"][name];out body;'
    for e in overpass(q):
        places.setdefault(e["tags"]["name"], []).append((e["lat"], e["lon"], e["id"]))
    return places


def load_stops() -> list[dict]:
    q = f'(node{bbox(BBOX)}[highway=bus_stop][name];node{bbox(BBOX)}[public_transport=platform][name];);out body;'
    seen, stops = set(), []
    for e in overpass(q):
        if e["id"] not in seen:
            seen.add(e["id"])
            stops.append({"id": e["id"], "name": e["tags"]["name"], "lat": e["lat"], "lon": e["lon"]})
    return stops


def load_osm_benches() -> list[dict]:
    """Mitfahrbänke mapped in OSM; "village" is their description (the place they belong to)."""
    q = f'nwr{bbox(BBOX)}[highway=hitchhiking];out center tags;'
    result = []
    for e in overpass(q):
        lat, lon = (e["lat"], e["lon"]) if "lat" in e else (e["center"]["lat"], e["center"]["lon"])
        result.append({"ref": f"osm:{e['type']}:{e['id']}", "lat": lat, "lon": lon,
                       "village": e.get("tags", {}).get("description"), "source": e.get("tags", {}).get("source")})
    return result


def assign_osm_benches(results: list[dict], osm_benches: list[dict], places) -> None:
    """Replaces estimates by mapped benches of the same village (see module doc)."""
    by_village: dict[str, list[dict]] = {}
    for b in osm_benches:
        by_village.setdefault(b["village"], []).append(b)
    for village, benches in by_village.items():
        entries = [r for r in results if r.get("place") == village and "latitude" in r]
        free = list(benches)
        # Pairs: the same stop listed once per direction -> the two nearest benches, by side.
        pairs: dict[str, list[dict]] = {}
        for r in entries:
            if r["direction"]:
                pairs.setdefault(r["location"], []).append(r)
        for pair in pairs.values():
            if len(pair) != 2 or len(free) < 2:
                continue
            estimate = (pair[0]["latitude"], pair[0]["longitude"])
            two = sorted(free, key=lambda b: distance((b["lat"], b["lon"]), estimate))[:2]
            if distance((two[1]["lat"], two[1]["lon"]), estimate) > 600:
                continue
            for r in pair:
                d = find_village(r["direction"], estimate, places) or find_village(r["direction"] + " in Unterfranken", estimate, places)
                if not d:
                    break
                b = right_hand_platform([{**x} for x in two if x in free] or two, (d[0], d[1]))
                _apply(r, b, f", Straßenseite Richtung {r['direction']}")
                free.remove(b)
        # The rest: shortest distances first, each bench used once.
        rest = [r for r in entries if r["precision"] != "osm_bench"]
        candidates = sorted(
            ((distance((b["lat"], b["lon"]), (r["latitude"], r["longitude"])), id(r), r, b) for r in rest for b in free),
            key=lambda t: t[0],
        )
        done_r, done_b = set(), set()
        for d, _, r, b in candidates:
            limit = 2500 if r["precision"] == "village" else 800
            if id(r) in done_r or b["ref"] in done_b or d > limit:
                continue
            _apply(r, b, "")
            done_r.add(id(r)); done_b.add(b["ref"])
        # Left over on both sides: the mapped bench of that very village beats a poor estimate.
        for d, _, r, b in candidates:
            if id(r) in done_r or b["ref"] in done_b or d > 5000:
                continue
            _apply(r, b, "")
            done_r.add(id(r)); done_b.add(b["ref"])

    # Benches mapped without the village name: only right next to an estimate.
    villages = {r.get("place") for r in results}
    anonymous = [b for b in osm_benches if b["village"] not in villages]
    for b in anonymous:
        rest = [r for r in results if "latitude" in r and r["precision"] != "osm_bench"]
        if not rest:
            break
        r = min(rest, key=lambda r: distance((b["lat"], b["lon"]), (r["latitude"], r["longitude"])))
        if distance((b["lat"], b["lon"]), (r["latitude"], r["longitude"])) <= 150:
            _apply(r, b, "")


def _apply(r: dict, b: dict, suffix: str) -> None:
    r["estimate"] = {"precision": r["precision"], "note": r["note"], "latitude": r["latitude"], "longitude": r["longitude"]}
    r["latitude"], r["longitude"] = round(b["lat"], 6), round(b["lon"], 6)
    r["precision"], r["osmRef"] = "osm_bench", b["ref"]
    r["note"] = f"in OSM erfasst ({b['ref']}{', ' + b['source'] if b['source'] else ''}){suffix}"
    r["estimateOffsetMeters"] = round(distance((b["lat"], b["lon"]), (r["estimate"]["latitude"], r["estimate"]["longitude"])))


# --- per entry ------------------------------------------------------------------------------------

def find_village(name: str, anchor: tuple[float, float], places) -> tuple[float, float, int] | None:
    candidates = places.get(name, [])
    if not candidates:
        return None
    return min(candidates, key=lambda p: distance((p[0], p[1]), anchor))


def find_stop(text: str, village_name: str, village: tuple[float, float], stops) -> list[dict]:
    """The best-matching stop (all its platforms) within 2.5 km of the village centre."""
    wanted = words(text) - words(village_name)
    nearby = [s for s in stops if distance((s["lat"], s["lon"]), village) <= 2500]
    best, best_score = [], 0.0
    for s in nearby:
        name_words = words(s["name"]) - words(village_name)
        if wanted:
            score = len(wanted & name_words) / len(wanted)
        else:  # "Bushaltestelle Oberhohenried": any stop named after the village
            score = 0.5 if words(village_name) & words(s["name"]) else 0.0
        score -= distance((s["lat"], s["lon"]), village) / 1e6  # tie-break: nearer the centre
        if score > best_score + 1e-9:
            best, best_score = [s], score
        elif best and abs(score - best_score) < 1e-3 and s["name"] == best[0]["name"]:
            best.append(s)
    if best_score < 0.5 - 1e-3:
        return []
    # All platforms of that stop (both sides of the road).
    first = best[0]
    return [s for s in nearby if s["name"] == first["name"] and distance((s["lat"], s["lon"]), (first["lat"], first["lon"])) <= 250]


def right_hand_platform(platforms: list[dict], towards: tuple[float, float]) -> dict:
    """Driving on the right: the platform on the right-hand side when heading towards the place."""
    c_lat = sum(p["lat"] for p in platforms) / len(platforms)
    c_lon = sum(p["lon"] for p in platforms) / len(platforms)
    k = math.cos(math.radians(c_lat))
    hx, hy = (towards[1] - c_lon) * k, towards[0] - c_lat  # heading, east/north
    def side(p):  # < 0: right of the heading
        ox, oy = (p["lon"] - c_lon) * k, p["lat"] - c_lat
        return hx * oy - hy * ox
    return min(platforms, key=side)


def find_intersection(names: list[str], village: tuple[float, float]) -> tuple[float, float] | None:
    if len(names) < 2:
        return None
    a, b = (re.escape(n) for n in names[:2])
    lat, lon = village
    q = (f'way(around:3000,{lat},{lon})[highway][name~"^{a}$",i]->.a;way(around:3000,{lat},{lon})[highway][name~"^{b}$",i]->.b;'
         f'node(w.a)->.na;node(w.b)->.nb;node.na.nb;out body;')
    nodes = overpass(q)
    if not nodes:
        return None
    n = min(nodes, key=lambda n: distance((n["lat"], n["lon"]), village))
    return n["lat"], n["lon"]


def find_street(name: str, village: tuple[float, float]) -> tuple[float, float] | None:
    lat, lon = village
    q = f'way(around:3000,{lat},{lon})[highway][name~"^{re.escape(name)}$",i];out geom;'
    points = [(g["lat"], g["lon"]) for w in overpass(q) for g in w.get("geometry", [])]
    return min(points, key=lambda p: distance(p, village)) if points else None


def find_poi(text: str, village_name: str, village: tuple[float, float]) -> tuple[float, float, str] | None:
    text = re.sub(r"(?i)\bmitfahrbank\b|\bortsmitte\b", " ", text).strip(" ,–-")
    if not text:
        return None
    if re.search(r"(?i)\bkirche\b", text):
        lat, lon = village
        churches = overpass(f'nwr(around:1500,{lat},{lon})[amenity=place_of_worship];out center;')
        if churches:
            c = min(churches, key=lambda e: distance(_latlon(e), village))
            return (*_latlon(c), "Kirche (OSM)")
    for result in nominatim(f"{text}, {village_name}", village):
        point = (float(result["lat"]), float(result["lon"]))
        if distance(point, village) <= 3000:
            return (*point, result.get("display_name", "").split(",")[0])
    return None


def _latlon(e: dict) -> tuple[float, float]:
    return (e["lat"], e["lon"]) if "lat" in e else (e["center"]["lat"], e["center"]["lon"])


def bench_name(entry: dict) -> str:
    location = re.sub(r"^Mitfahrbank\s+", "", entry["location"]).strip()
    name = f"{entry['place']}, {location}" if location else entry["place"]
    return f"{name} (Richtung {entry['direction']})" if entry["direction"] else name


def main() -> None:
    source = json.loads((HERE / "benches.source.json").read_text())
    aliases, anchors = source["placeAliases"], source["groupAnchors"]
    print("Loading places, bus stops and mapped benches from our Overpass ...")
    places, stops, osm_benches = load_places(), load_stops(), load_osm_benches()
    print(f"  {sum(len(v) for v in places.values())} places, {len(stops)} stops, {len(osm_benches)} mapped Mitfahrbänke")
    center = ((BBOX[0] + BBOX[2]) / 2, (BBOX[1] + BBOX[3]) / 2)
    results = []

    for entry in source["benches"]:
        anchor_place = find_village(anchors[entry["group"]], center, places)
        anchor = (anchor_place[0], anchor_place[1]) if anchor_place else center
        village_name = aliases.get(entry["place"], entry["place"])
        village = find_village(village_name, anchor, places)
        if not village:
            results.append({**entry, "name": bench_name(entry), "precision": "missing", "note": f"village '{village_name}' not found"})
            continue
        v = (village[0], village[1])
        text = entry["location"]
        point, precision, note, street = None, None, "", None

        if re.search(r"(?i)bushaltestelle", text):
            platforms = find_stop(text, village_name, v, stops)
            if platforms:
                towards = None
                if entry["direction"]:
                    d = find_village(aliases.get(entry["direction"], entry["direction"]), v, places) or \
                        find_village(entry["direction"] + " in Unterfranken", v, places)
                    towards = (d[0], d[1]) if d else None
                if towards and len(platforms) > 1:
                    p = right_hand_platform(platforms, towards)
                    note = f"Bushaltestelle „{p['name']}“ (OSM), Straßenseite Richtung {entry['direction']}"
                else:
                    p = platforms[0]
                    note = f"Bushaltestelle „{p['name']}“ (OSM)" + (", Straßenseite nicht bestimmt" if entry["direction"] else "")
                point, precision = (p["lat"], p["lon"]), "bus_stop"
        names = street_names(text)
        if point is None and (re.search(r"(?i)kreuzung", text) or ("/" in text and len(names) >= 2)):
            found = find_intersection(names, v)
            if found:
                point, precision, note = found, "intersection", f"Kreuzung {names[0]} / {names[1]} (OSM)"
        if point is None and names:
            for name in names:
                found = find_street(name, v)
                if found:
                    point, precision, note, street = found, "street", f"{name}, Punkt nahe der Ortsmitte (OSM)", name
                    break
        if point is None:
            found = find_poi(text, village_name, v)
            if found:
                point, precision, note = (found[0], found[1]), "poi", f"„{found[2]}“ (Nominatim)"
        if point is None:
            point, precision, note = v, "village", "Ortsmitte (OSM)"
        if names and street is None:
            street = names[0]

        results.append({
            **entry, "name": bench_name(entry), "village": village_name, "street": street,
            "latitude": round(point[0], 6), "longitude": round(point[1], 6),
            "precision": precision, "note": note,
            "offsetFromVillageMeters": round(distance(point, v)),
        })

    assign_osm_benches(results, osm_benches, places)
    names = [r["name"] for r in results]
    assert len(names) == len(set(names)), "bench names must be unique"
    out = {k: source[k] for k in ("source", "publisher", "retrieved", "note")} | {"benches": results}
    (HERE / "benches.geocoded.json").write_text(json.dumps(out, ensure_ascii=False, indent=1))
    counts: dict[str, int] = {}
    for r in results:
        counts[r["precision"]] = counts.get(r["precision"], 0) + 1
    print("Precision:", ", ".join(f"{k} {v}" for k, v in sorted(counts.items(), key=lambda kv: -kv[1])))
    print(f"Written: {HERE / 'benches.geocoded.json'}")


if __name__ == "__main__":
    main()
