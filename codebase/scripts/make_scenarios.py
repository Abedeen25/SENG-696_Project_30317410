#!/usr/bin/env python3
"""Generates the storm scenario files (A2 §12.2) deterministically.

Usage: python3 scripts/make_scenarios.py
Writes data/sample/storm-6h.json (three disruptions) and data/sample/calm-6h.json (the
no-disruption control with identical snowfall). Disruption ticks, edges and plow ids are fixed
here, before any result is seen.
"""
import json
from pathlib import Path

HORIZON = 360  # ticks of 60 s: six hours


def snowfall(t):
    """Snowfall in cm during tick t: light start, steady core, tapering, dry after tick 300."""
    if t < 20:
        return 0.03
    if t < 120:
        return 0.05
    if t < 240:
        return 0.04
    if t < 300:
        return 0.02
    return 0.0


FORECAST = {0: 1.2, 10: 1.6, 20: 2.4, 60: 4.0, 120: 6.0, 180: 7.5, 240: 8.0, 300: 8.0}


def ticks(disruptions):
    out = []
    for t in range(HORIZON):
        e = {"tick": t, "snowfallCm": round(snowfall(t), 3)}
        if t in FORECAST:
            e["forecastCm"] = FORECAST[t]
        e.update(disruptions.get(t, {}))
        if t in FORECAST or e["snowfallCm"] > 0 or len(e) > 2:
            out.append(e)
    return out


def scenario(name, disruptions):
    return {"formatVersion": 1, "name": name, "seed": 17, "tickSeconds": 60, "horizonTicks": HORIZON,
            "ticks": ticks(disruptions)}


STORM = {
    # 1. class-1 black ice on a central arterial, detectable by a Plow sensor from tick 100
    100: {"incidents": [{"occurrenceId": "occ-ice-1", "edgeId": 15, "category": "ICE", "severity": "HIGH",
                         "detection": "PLOW_SENSOR", "note": "black ice on central arterial"}]},
    # 2. class-2 stalled vehicle from the official feed, towed at tick 220
    150: {"incidents": [{"occurrenceId": "occ-stall-1", "edgeId": 4, "category": "STALLED_VEHICLE",
                         "severity": "HIGH", "detection": "OFFICIAL_FEED", "note": "stalled bus blocking lane"}]},
    220: {"clearances": [{"occurrenceId": "occ-stall-1", "edgeId": 4}]},
    # 3. one Plow breakdown
    200: {"breakdowns": [2]},
}

if __name__ == "__main__":
    root = Path(__file__).resolve().parent.parent / "data" / "sample"
    files = {"storm-6h.json": scenario("Six-hour storm with three disruptions", STORM),
             "calm-6h.json": scenario("Six-hour storm, no disruptions (control)", {})}
    for name, data in files.items():
        (root / name).write_text(json.dumps(data, indent=1) + "\n", encoding="utf-8")
        print("wrote", root / name, len(data["ticks"]), "tick entries")
