#!/usr/bin/env python3
"""Adds street names, road classes and the Calgary basemap to the 5 x 5 test grid.

Usage: python3 scripts/annotate_sample_grid.py
Rewrites data/sample/district-grid.json in place. Only map annotations change ("name" and
"roadClass" on each edge, and "basemap"); nodes, edges, lengths, priorities and passes are left
exactly as they are, so every test and experiment on the grid gives the same results.

The grid is synthetic (400 m blocks, A2 §12.2 fallback). It sits between 13 and 29 Avenue SW
and 12 and 2 Street SW, so its streets carry the names of the nearest real ones; the river,
parks and trails around it come from calgary_basemap.py.
"""
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import calgary_basemap as cb  # noqa: E402

ROW_NAMES = ["13 Avenue SW", "18 Avenue SW", "22 Avenue SW", "26 Avenue SW", "29 Avenue SW"]
COL_NAMES = ["12 Street SW", "10 Street SW", "7 Street SW", "5 Street SW", "2 Street SW"]
CLASS = {1: "arterial", 2: "collector", 3: "local"}

if __name__ == "__main__":
    path = Path(__file__).resolve().parent.parent / "data" / "sample" / "district-grid.json"
    net = json.loads(path.read_text(encoding="utf-8"))
    for e in net["edges"]:
        a, b = (e["from"] - 1) // 5, (e["to"] - 1) // 5          # rows
        ca, cbb = (e["from"] - 1) % 5, (e["to"] - 1) % 5          # columns
        e["name"] = ROW_NAMES[a] if a == b else COL_NAMES[ca]
        e["roadClass"] = CLASS[e["priority"]]
    net["basemap"] = cb.common()
    net["source"] = ("synthetic directed grid (A2 12.2 fallback); 400 m blocks placed between 13-29 Avenue SW and "
                     "12-2 Street SW in Calgary, named after the nearest streets; basemap from "
                     "scripts/calgary_basemap.py")
    path.write_text(json.dumps(net, indent=1) + "\n", encoding="utf-8")
    print(f"annotated {len(net['edges'])} edges in {path}")
