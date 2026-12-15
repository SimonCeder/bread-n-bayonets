#!/usr/bin/env python3
"""Validate network.txt and scenario.txt against docs/CONTRACT.md.

Usage: python3 validate_data.py [data-dir]
Exits non-zero and prints every error found if the data does not hold.
"""
import re
import sys
from collections import defaultdict
from datetime import date
from pathlib import Path

ID = re.compile(r"^[a-z0-9_]+$")
SIDES = {"swedish", "russian"}
UNIT_TYPES = {"infantry", "jaeger", "cavalry", "cossack", "artillery", "militia"}
FIELDS = {
    "node": 11, "edge": 8, "param": 4, "doctrine": 5, "magazine": 8,
    "column": 12, "unit": 8, "reinforcement": 8, "runit": 8, "sea": 6,
    "subcommander": 5,
}
errors = []


def err(where, msg):
    errors.append(f"{where}: {msg}")


def rows(path):
    out = []
    for n, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split("|")
        where = f"{path.name}:{n}"
        if parts[0] not in FIELDS:
            err(where, f"unknown record type {parts[0]!r}")
            continue
        if len(parts) != FIELDS[parts[0]]:
            err(where, f"{parts[0]} has {len(parts)} fields, contract says {FIELDS[parts[0]]}")
            continue
        out.append((where, parts))
    return out


def num(where, label, value, integer=False, lo=None, hi=None):
    try:
        v = int(value) if integer else float(value)
    except ValueError:
        err(where, f"{label} {value!r} is not a number")
        return None
    if lo is not None and v < lo:
        err(where, f"{label} {v} below {lo}")
    if hi is not None and v > hi:
        err(where, f"{label} {v} above {hi}")
    return v


def check_date(where, value):
    try:
        date.fromisoformat(value)
    except ValueError:
        err(where, f"date {value!r} is not YYYY-MM-DD")


def check_id(where, value):
    if not ID.match(value):
        err(where, f"id {value!r} is not lowercase ascii [a-z0-9_]")


def main():
    data = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).parent
    net, scen = rows(data / "network.txt"), rows(data / "scenario.txt")

    nodes, edges, seen_edges = {}, [], set()
    for where, p in net:
        if p[0] == "node":
            _, nid, name, x, y, kind, port, cap, will, bake, _ = p
            check_id(where, nid)
            if nid in nodes:
                err(where, f"duplicate node id {nid}")
            nodes[nid] = name
            num(where, "x", x, lo=0, hi=1000)
            num(where, "y", y, lo=0, hi=1000)
            if kind not in {"town", "village", "junction", "fort"}:
                err(where, f"kind {kind!r} outside the small set")
            if port not in {"0", "1"}:
                err(where, f"port {port!r} is not 0/1")
            num(where, "localCapacity", cap, integer=True, lo=0)
            num(where, "will", will, lo=0, hi=100)
            num(where, "bakePerDay", bake, integer=True, lo=0)
        elif p[0] == "edge":
            edges.append((where, p))
        else:
            err(where, f"{p[0]} does not belong in network.txt")

    graph = defaultdict(set)
    for where, p in edges:
        _, a, b, km, half, quality, bridge, _ = p
        for end in (a, b):
            if end not in nodes:
                err(where, f"edge references unknown node {end}")
        if a == b:
            err(where, "edge from a node to itself")
        if frozenset((a, b)) in seen_edges:
            err(where, f"duplicate edge {a}-{b}")
        seen_edges.add(frozenset((a, b)))
        graph[a].add(b)
        graph[b].add(a)
        num(where, "km", km, lo=1)
        num(where, "halfDays", half, integer=True, lo=1)
        if quality not in {"main", "poor"}:
            err(where, f"quality {quality!r} is not main|poor")
        if bridge not in {"0", "1"}:
            err(where, f"bridge {bridge!r} is not 0/1")

    if len(nodes) != 31:
        err("network.txt", f"{len(nodes)} nodes, expected 31")
    if nodes:
        start = next(iter(nodes))
        reached, stack = {start}, [start]
        while stack:
            for nxt in graph[stack.pop()]:
                if nxt not in reached:
                    reached.add(nxt)
                    stack.append(nxt)
        if reached != set(nodes):
            err("network.txt", f"graph not connected, unreached: {sorted(set(nodes) - reached)}")

    params, doctrine, magazines, subcommanders = {}, {}, [], []
    columns, reinforcements, units, runits, sea = {}, {}, defaultdict(list), defaultdict(list), []
    for where, p in scen:
        kind = p[0]
        if kind == "param":
            if p[1] in params:
                err(where, f"duplicate param {p[1]}")
            params[p[1]] = p[2]
        elif kind == "doctrine":
            if p[1] not in SIDES:
                err(where, f"side {p[1]!r}")
            if (p[1], p[2]) in doctrine:
                err(where, f"duplicate doctrine {p[1]} {p[2]}")
            doctrine[(p[1], p[2])] = p[3]
            num(where, "doctrine value", p[3])
        elif kind == "magazine":
            _, side, node, grain, bread, ammo, thr, _ = p
            if side not in SIDES:
                err(where, f"side {side!r}")
            if node not in nodes:
                err(where, f"magazine at unknown node {node}")
            if (side, node) in [(m[0], m[1]) for m in magazines]:
                err(where, f"duplicate magazine {side} {node}")
            magazines.append((side, node))
            for label, v in (("grain", grain), ("bread", bread), ("ammo", ammo), ("throughputPerDay", thr)):
                num(where, label, v, lo=0)
        elif kind == "column":
            _, cid, side, name, _cmdr, node, edge_to, prog, food, ammo, fatigue, _ = p
            check_id(where, cid)
            if cid in columns or cid in reinforcements:
                err(where, f"duplicate column id {cid}")
            columns[cid] = (side, name)
            if side not in SIDES:
                err(where, f"side {side!r}")
            if node not in nodes:
                err(where, f"column at unknown node {node}")
            progress = num(where, "edgeProgressHalfDays", prog, integer=True, lo=0)
            if edge_to in ("", "-"):
                if progress:
                    err(where, "column at a node but progress is not 0")
            else:
                if edge_to not in nodes:
                    err(where, f"edgeTo unknown node {edge_to}")
                elif frozenset((node, edge_to)) not in seen_edges:
                    err(where, f"no edge {node}-{edge_to}")
                else:
                    length = next(int(q[4]) for _, q in edges
                                  if frozenset((q[1], q[2])) == frozenset((node, edge_to)))
                    if progress is not None and progress >= length:
                        err(where, f"progress {progress} not inside edge of {length} half-days")
            num(where, "foodDays", food, lo=0)
            num(where, "ammo", ammo, lo=0)
            num(where, "fatigue", fatigue, lo=0, hi=100)
        elif kind == "reinforcement":
            _, when, side, cid, name, _cmdr, node, _ = p
            check_date(where, when)
            check_id(where, cid)
            if cid in columns or cid in reinforcements:
                err(where, f"duplicate column id {cid}")
            reinforcements[cid] = (side, name, when, node)
            if side not in SIDES:
                err(where, f"side {side!r}")
            if node not in nodes:
                err(where, f"reinforcement at unknown node {node}")
        elif kind in ("unit", "runit"):
            _, cid, utype, name, men, guns, quality, _ = p
            if utype not in UNIT_TYPES:
                err(where, f"unit type {utype!r}")
            m = num(where, "men", men, integer=True, lo=1)
            g = num(where, "guns", guns, integer=True, lo=0)
            num(where, "quality", quality, integer=True, lo=1, hi=5)
            (units if kind == "unit" else runits)[cid].append((where, name, m or 0, g or 0))
        elif kind == "sea":
            _, side, node, from_date, rations, _ = p
            if side not in SIDES:
                err(where, f"side {side!r}")
            if node not in nodes:
                err(where, f"sea supply at unknown node {node}")
            check_date(where, from_date)
            num(where, "rationsPerWeek", rations, lo=0)
            sea.append((side, node, from_date))
        elif kind == "subcommander":
            _, cid, name, quality, _ = p
            num(where, "subcommander quality", quality, integer=True, lo=1, hi=5)
            if not name:
                err(where, "subcommander without a name")
            subcommanders.append((where, cid, name))
        else:
            err(where, f"{kind} does not belong in scenario.txt")

    for cid, us in units.items():
        if cid not in columns:
            err(us[0][0], f"unit references unknown column {cid}")
    for cid, us in runits.items():
        if cid not in reinforcements:
            err(us[0][0], f"runit references unknown reinforcement {cid}")
    for cid in columns:
        if not units[cid]:
            err("scenario.txt", f"column {cid} has no units")
    for cid in reinforcements:
        if not runits[cid]:
            err("scenario.txt", f"reinforcement {cid} has no runits")
    for key in ("iceOutDate", "mudUntil", "startDate", "endDate"):
        if key in params:
            check_date("scenario.txt", params[key])
    for side in SIDES:
        for key in ("carryDays", "transportedShare", "cashShare", "selfSupply",
                    "coercion", "pacificationCap", "scoutFactor", "volunteerFactor"):
            if (side, key) not in doctrine:
                err("scenario.txt", f"missing doctrine {side} {key}")

    print(f"nodes {len(nodes)}, edges {len(edges)}, graph "
          f"{'connected' if not any('not connected' in e for e in errors) else 'NOT connected'}")
    for side in ("swedish", "russian"):
        cols = [c for c, (s, _) in columns.items() if s == side]
        men = sum(u[2] for c in cols for u in units[c])
        guns = sum(u[3] for c in cols for u in units[c])
        print(f"{side}: {len(cols)} columns, {men} men, {guns} guns")
        for c in cols:
            print(f"  {c}: {sum(u[2] for u in units[c])} men, "
                  f"{sum(u[3] for u in units[c])} guns, {len(units[c])} units")
    print(f"magazines {magazines}")
    print(f"sea {sea}")
    for where, cid, name in subcommanders:
        if cid not in columns and cid not in reinforcements:
            err(where, f"subcommander references unknown column {cid}")
    for cid, (side, name, when, node) in sorted(reinforcements.items(), key=lambda kv: kv[1][2]):
        print(f"reinforcement {when} {side} {cid} at {node}: "
              f"{sum(u[2] for u in runits[cid])} men, {sum(u[3] for u in runits[cid])} guns")
    print(f"params {sorted(params)}")
    print(f"doctrine keys {sorted({k for _, k in doctrine})}")
    if errors:
        print(f"\n{len(errors)} ERRORS:")
        for e in errors:
            print(" ", e)
        return 1
    print("\nOK: format, references, ids and connectivity all hold")
    return 0


if __name__ == "__main__":
    sys.exit(main())
