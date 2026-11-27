#!/usr/bin/env python3
"""Generates the representative ~300-edge Calgary district and its storm scenarios (A2 §12.2).

Usage: python3 scripts/make_district.py
Writes data/calgary/beltline-district.json, storm-6h.json and calm-6h.json.

The district is Calgary's Beltline: the seven avenues 10, 11, 12, 13, 14, 15 and 17 Avenue SW
between 14 Street SW and Macleod Trail SE (13 north-south streets), with real names and the
known one-way pairs (11 Avenue westbound / 12 Avenue eastbound, Macleod Trail northbound /
1 Street SE southbound). Node positions follow the city's numbered grid at sketch-map accuracy
(see calgary_basemap.py); lengths are computed from them. The basemap around it (downtown,
Mission, the Bow and Elbow rivers, the CPR line, Crowchild and Deerfoot Trail, parks and
landmarks) is cartographic background only.

Data source and licence: no third-party street data or map tiles are used; the geometry is
hand-placed from the public street grid and released with the project. It is an approximation
for simulation (A2 §12.2 representative district), not survey data. The run records the file's
SHA-256 hash (metrics.txt: networkHash).

Service rules: arterials and Macleod Trail are class 1 (17 Avenue, the busiest, needs two
passes), collectors class 2, local streets class 3, one pass each. Salt: 0.06 kg per metre per
pass. The depot is a works yard at 10 Avenue and Macleod Trail SE (illustrative).
"""
import json
import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import calgary_basemap as cb  # noqa: E402

AVENUES = [  # (number, road class, priority, one-way: -1 westbound, +1 eastbound, 0 two-way, passes)
    (10, "collector", 2, 0, 1),
    (11, "arterial", 1, -1, 1),
    (12, "arterial", 1, +1, 1),
    (13, "local", 3, 0, 1),
    (14, "local", 3, 0, 1),
    (15, "local", 3, 0, 1),
    (17, "arterial", 1, 0, 2),
]
STREETS = [  # (name, longitude, road class, priority, one-way: -1 southbound, +1 northbound, 0 two-way)
    ("14 Street SW", cb.street_lon(14), "arterial", 1, 0),
    ("12 Street SW", cb.street_lon(12), "local", 3, 0),
    ("11 Street SW", cb.street_lon(11), "collector", 2, 0),
    ("10 Street SW", cb.street_lon(10), "local", 3, 0),
    ("8 Street SW", cb.street_lon(8), "collector", 2, 0),
    ("7 Street SW", cb.street_lon(7), "local", 3, 0),
    ("6 Street SW", cb.street_lon(6), "local", 3, 0),
    ("5 Street SW", cb.street_lon(5), "collector", 2, 0),
    ("4 Street SW", cb.street_lon(4), "arterial", 1, 0),
    ("2 Street SW", cb.street_lon(2), "local", 3, 0),
    ("1 Street SW", cb.street_lon(1), "collector", 2, 0),
    ("1 Street SE", cb.street_lon(1, "SE"), "collector", 2, -1),
    ("Macleod Trail SE", cb.MACLEOD_LON, "highway", 1, +1),
]
COLS, ROWS = len(STREETS), len(AVENUES)
DEPOT = (COLS - 1, 0)      # 10 Avenue and Macleod Trail SE
SALT_PER_M = 0.06


def node_id(c, r):
    return r * COLS + c + 1


def coord(c, r):
    return [STREETS[c][1], cb.AVENUE_LAT[AVENUES[r][0]]]


def length_m(a, b):
    lat = math.radians((a[1] + b[1]) / 2)
    dx = (b[0] - a[0]) * 111320 * math.cos(lat)
    dy = (b[1] - a[1]) * 110540
    return round(math.hypot(dx, dy), 1)


def build():
    nodes = [{"nodeId": node_id(c, r), "lon": coord(c, r)[0], "lat": coord(c, r)[1]}
             for r in range(ROWS) for c in range(COLS)]
    edges = []
    segments = []
    for r, (ave, cls, prio, oneway, passes) in enumerate(AVENUES):
        for c in range(COLS - 1):
            ends = [((c, r), (c + 1, r)), ((c + 1, r), (c, r))]
            if oneway:
                ends = [ends[0]] if oneway > 0 else [ends[1]]
            segments.append((ends, f"{ave} Avenue SW", cls, prio, passes))
    for c, (name, _, cls, prio, oneway) in enumerate(STREETS):
        for r in range(ROWS - 1):
            south_to_north = ((c, r + 1), (c, r))
            ends = [south_to_north, (south_to_north[1], south_to_north[0])]
            if oneway:
                ends = [ends[0]] if oneway > 0 else [ends[1]]
            segments.append((ends, name, cls, prio, 1))
    eid = 1
    for ends, name, cls, prio, passes in segments:
        ids = []
        for f, t in ends:
            pa, pb = coord(*f), coord(*t)
            ln = length_m(pa, pb)
            edges.append({"edgeId": eid, "from": node_id(*f), "to": node_id(*t), "lengthM": ln,
                          "priority": prio, "passes": passes, "saltKgPerPass": round(ln * SALT_PER_M, 1),
                          "geometry": [pa, pb], "name": name, "roadClass": cls})
            ids.append(eid)
            eid += 1
        if len(ids) == 2:
            edges[-2]["twin"], edges[-1]["twin"] = ids[1], ids[0]
    basemap = cb.merge(cb.common(), {"lines": cb.downtown_and_mission()})
    return {"formatVersion": 1, "name": "Calgary Beltline district",
            "source": "Calgary Beltline street grid (10-17 Avenue SW, 14 Street SW to Macleod Trail SE), real "
                      "street names and one-way pairs, positions hand-placed at sketch-map accuracy by "
                      "scripts/make_district.py; no third-party map data (A2 12.2 representative district)",
            "depot": {"depotId": 1, "nodeId": node_id(*DEPOT)}, "nodes": nodes, "edges": edges,
            "basemap": basemap}


def find_edge(net, name, frm, to):
    for e in net["edges"]:
        if e["from"] == node_id(*frm) and e["to"] == node_id(*to):
            assert e["name"] == name, (e["name"], name)
            return e["edgeId"]
    raise KeyError((frm, to))


def scenarios(net):
    import importlib.util
    spec = importlib.util.spec_from_file_location("ms", Path(__file__).with_name("make_scenarios.py"))
    ms = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(ms)
    col = {s[0]: i for i, s in enumerate(STREETS)}
    row = {a[0]: i for i, a in enumerate(AVENUES)}
    ice = find_edge(net, "17 Avenue SW", (col["8 Street SW"], row[17]), (col["7 Street SW"], row[17]))
    stall = find_edge(net, "8 Street SW", (col["8 Street SW"], row[13]), (col["8 Street SW"], row[12]))
    storm = {
        100: {"incidents": [{"occurrenceId": "occ-ice-1", "edgeId": ice, "category": "ICE", "severity": "HIGH",
                             "detection": "PLOW_SENSOR", "note": "black ice on 17 Avenue SW at 8 Street"}]},
        150: {"incidents": [{"occurrenceId": "occ-stall-1", "edgeId": stall, "category": "STALLED_VEHICLE",
                             "severity": "HIGH", "detection": "OFFICIAL_FEED",
                             "note": "stalled bus on 8 Street SW at 13 Avenue"}]},
        220: {"clearances": [{"occurrenceId": "occ-stall-1", "edgeId": stall}]},
        200: {"breakdowns": [2]},
    }
    return (ms.scenario("Six-hour storm with three disruptions (Beltline)", storm),
            ms.scenario("Six-hour storm, no disruptions (Beltline control)", {}))


if __name__ == "__main__":
    out = Path(__file__).resolve().parent.parent / "data" / "calgary"
    out.mkdir(parents=True, exist_ok=True)
    net = build()
    storm, calm = scenarios(net)
    (out / "beltline-district.json").write_text(json.dumps(net, indent=1) + "\n", encoding="utf-8")
    (out / "storm-6h.json").write_text(json.dumps(storm, indent=1) + "\n", encoding="utf-8")
    (out / "calm-6h.json").write_text(json.dumps(calm, indent=1) + "\n", encoding="utf-8")
    req = [e for e in net["edges"] if e["passes"] > 0]
    print(f"district: {len(net['nodes'])} nodes, {len(net['edges'])} directed edges, {len(req)} required, "
          f"{sum(e['passes'] for e in req)} passes, {sum(e['lengthM'] for e in net['edges'])/1000:.1f} km; "
          f"basemap {len(net['basemap']['lines'])} lines, {len(net['basemap']['areas'])} areas")
