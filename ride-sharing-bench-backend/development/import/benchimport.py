# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Shared by the bench imports in this directory: our own OSM services, the backend API
(as the dev user bench-admin), geometry and the target / direction rules."""
import json
import math
import ssl
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from devlib import config  # noqa: E402

OSM = f"https://osm.{config.DOMAIN}"
SSL = ssl.create_default_context(cafile=str(config.CERT_DIR / "dev-ca.crt"))
TOKEN_URL = f"https://login.{config.DOMAIN}/realms/ride-sharing-bench/protocol/openid-connect/token"

# Mirror the backend (RideSharingBenchProperties.Benches, BenchDirection.kt, BenchDtos.kt).
DIRECTION_TOLERANCE_DEGREES = 60
DIRECTION_NEAR_METERS = 1000
MAX_DIRECTION_METERS = 50_000
MAX_TARGET_METERS = 20_000
MAX_TARGETS = 20
# Suggested targets: towns and cities, not the bench's own town.
TARGET_KINDS = {"CITY", "TOWN"}
MIN_TARGET_DISTANCE_METERS = 1500
# Fewer suggestions than this: fill up with villages, to this many.
MIN_SUGGESTED = 3
FILL_UP_TO = 5


# --- HTTP --------------------------------------------------------------------------------------

def http_json(url: str, data: bytes | None = None, context=SSL):
    request = urllib.request.Request(url, data=data, headers={"User-Agent": "ride-sharing-bench-dev-import"})
    with urllib.request.urlopen(request, timeout=300, context=context) as response:
        return json.loads(response.read())


def overpass(query: str) -> list[dict]:
    body = urllib.parse.urlencode({"data": f"[out:json][timeout:300];{query}"}).encode()
    return http_json(f"{OSM}/overpass/api/interpreter", body)["elements"]


def nominatim_reverse(lat: float, lon: float) -> dict:
    params = {"lat": lat, "lon": lon, "format": "jsonv2", "zoom": 18, "addressdetails": 1}
    return http_json(f"{OSM}/nominatim/reverse?" + urllib.parse.urlencode(params))


class Api:
    """The backend API; without a token for reading only (dry runs)."""

    def __init__(self, base: str, token: str | None):
        self.base, self.token = base.rstrip("/"), token

    def call(self, method: str, path: str, body=None, query=None):
        url = self.base + path + ("?" + urllib.parse.urlencode(query, doseq=True) if query else "")
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        data = json.dumps(body).encode() if body is not None else None
        request = urllib.request.Request(url, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=300) as response:
                raw = response.read()
                return json.loads(raw) if raw else None
        except urllib.error.HTTPError as e:
            detail = e.read().decode(errors="replace")
            raise RuntimeError(f"{method} {path}: {e.code} {detail[:300]}") from None

    def all_benches(self) -> list[dict]:
        benches, page = [], 0
        while True:
            result = self.call("GET", "/api/v1/benches", query={"page": page, "size": 100})
            benches += result["content"]
            page += 1
            if page >= result["totalPages"]:
                return benches

    def nearby_places(self, lat: float, lon: float, radius: int = MAX_TARGET_METERS, kinds=None) -> list[dict]:
        query = {"latitude": lat, "longitude": lon, "radiusMeters": radius}
        if kinds:
            query["kinds"] = list(kinds)
        return self.call("GET", "/api/v1/places/nearby", query=query)["places"]


def login(user: str = f"bench-admin@{config.DOMAIN}", password: str = "Mitfahrbank-Test-2026") -> str:
    """Token of a test user (keycloak/configure_keycloak.py: email = username)."""
    form = urllib.parse.urlencode({"client_id": "ride-sharing-bench", "grant_type": "password", "username": user, "password": password})
    with urllib.request.urlopen(urllib.request.Request(TOKEN_URL, data=form.encode()), timeout=30, context=SSL) as response:
        return json.loads(response.read())["access_token"]


# --- geometry ------------------------------------------------------------------------------------

def distance(lat1, lon1, lat2, lon2) -> float:
    p1, p2 = math.radians(lat1), math.radians(lat2)
    h = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(lon2 - lon1) / 2) ** 2
    return 2 * 6_371_008.8 * math.asin(math.sqrt(h))


def bearing(lat1, lon1, lat2, lon2) -> float:
    p1, p2, dl = math.radians(lat1), math.radians(lat2), math.radians(lon2 - lon1)
    y = math.sin(dl) * math.cos(p2)
    x = math.cos(p1) * math.sin(p2) - math.sin(p1) * math.cos(p2) * math.cos(dl)
    return (math.degrees(math.atan2(y, x)) + 360) % 360


def angle_between(a: float, b: float) -> float:
    diff = abs(a - b) % 360
    return min(diff, 360 - diff)


def point(place: dict) -> tuple[float, float]:
    return place["location"]["latitude"], place["location"]["longitude"]


def in_direction(bench: tuple[float, float], direction: tuple[float, float], place: tuple[float, float]) -> bool:
    if distance(*bench, *place) <= DIRECTION_NEAR_METERS:
        return True
    return angle_between(bearing(*bench, *direction), bearing(*bench, *place)) <= DIRECTION_TOLERANCE_DEGREES


# --- targets -------------------------------------------------------------------------------------

def suggest_targets(api: Api, lat: float, lon: float, direction: dict | None, fixed: list[dict] = ()) -> list[dict]:
    """[fixed] (e.g. OSM destinations) first, then the towns and cities within 20 km —
    for a bench with a direction only those that lie that way."""
    here = (lat, lon)
    chosen = {p["id"]: p for p in fixed}
    places = sorted(api.nearby_places(lat, lon), key=lambda p: p["distanceMeters"])

    def qualifies(p: dict) -> bool:
        return p["distanceMeters"] >= MIN_TARGET_DISTANCE_METERS and (direction is None or in_direction(here, point(direction), point(p)))

    for p in places:
        if p["kind"] in TARGET_KINDS and qualifies(p):
            chosen.setdefault(p["id"], p)
    # Few towns that way (rural, or the direction's town is further than 20 km): add the
    # nearest villages, so passengers there have something to choose.
    if len(chosen) < MIN_SUGGESTED:
        for p in places:
            if len(chosen) >= FILL_UP_TO:
                break
            if p["kind"] == "VILLAGE" and qualifies(p):
                chosen.setdefault(p["id"], p)
    return list(chosen.values())[:MAX_TARGETS]
