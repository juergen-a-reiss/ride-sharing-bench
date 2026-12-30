# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""The bench type (backend BenchType) of a pickup point collected from OSM.

  BENCH            highway=hitchhiking with a bench; or a bench (amenity=bench / bench=yes) with
                   evidence that it is a real Mitfahrbank: an operator, a note / description about
                   the municipality, signs or destinations, or a highway=hitchhiking object mapped
                   at the same spot
  PICKUP_POINT     highway=hitchhiking / hitchhiking=designated without a bench
  BUS_STOP         highway=bus_stop / public_transport=platform (also an unconfirmed bench at one)
  CARPOOL_PARKING  amenity=parking, amenity=car_pooling (Pendlerparkplatz, P+M)
  UNKNOWN          anything else, e.g. an ordinary bench only *named* "Mitfahrerbank"
"""
import re

TEXT = {
    "BENCH": "Mitfahrbank",
    "PICKUP_POINT": "Mitfahrpunkt (ohne Bank)",
    "BUS_STOP": "Bushaltestelle, als Mitfahrpunkt genutzt",
    "CARPOOL_PARKING": "Mitfahrer- bzw. Pendlerparkplatz",
    "OTHER": "Sonstiger Mitfahrpunkt",
    "UNKNOWN": "Nicht bestätigt: in OpenStreetMap nur als „Mitfahrbank“ benannt",
}
EVIDENCE = re.compile(r"gemeinde|markt |stadt |schild|zielanzeige|anzeigetafel|richtung|mitgenommen|mitfahrgelegenheit", re.I)


def _hitchhiking(tags: dict) -> bool:
    return tags.get("highway") == "hitchhiking" or tags.get("hitchhiking") == "designated"


def _bus_stop(tags: dict) -> bool:
    return tags.get("highway") == "bus_stop" or tags.get("public_transport") == "platform"


def bench_type(tags: dict, twins: list[dict] = ()) -> str:
    """[twins]: tags of objects mapped at the same spot (merged by collect.py)."""
    amenity = tags.get("amenity")
    name = (tags.get("name") or "").lower()
    has_bench = tags.get("bench") == "yes" or amenity == "bench"
    if _bus_stop(tags):
        return "BUS_STOP"
    if amenity == "parking":
        return "CARPOOL_PARKING"
    if _hitchhiking(tags):
        if tags.get("bench") == "no":
            return "PICKUP_POINT"
        return "BENCH" if has_bench or "bank" in name or "bänk" in name else "PICKUP_POINT"
    if has_bench:
        texts = " ".join(tags.get(k, "") for k in ("note", "description"))
        if tags.get("operator") or EVIDENCE.search(texts) or any(_hitchhiking(t) for t in twins):
            return "BENCH"
        return "BUS_STOP" if any(_bus_stop(t) for t in twins) else "UNKNOWN"
    if amenity == "car_pooling":
        return "UNKNOWN" if "bank" in name or "bänk" in name else "CARPOOL_PARKING"
    return "UNKNOWN"
