#!/usr/bin/env python3
"""One icon per place: finds places mapped twice in OpenStreetMap and keeps one.

Used by .github/workflows/maps.yml before the map files are written. A fuel station is
often mapped as a named point and also as a named area (sometimes also a named building
inside it); the map then shows two or three icons for one station. Here a named point or
area is dropped when it lies inside a bigger named area with the same tag (for example
amenity=fuel inside amenity=fuel). The outer area keeps its name and icon.

  amenity, shop, aeroway         same tag is enough (two different stations inside each
                                 other does not happen)
  tourism, historic, leisure     the names must match too (a park can hold a different
                                 attraction)

Also, for amenity / shop / aeroway: two named places with the same tag and the same name
within 60 m are one place mapped twice. Fuel stations also when the names differ, within
25 m (two fuel icons side by side in one station; two real stations are never that close,
unlike two restaurants next door). The one kept is an area if there is one (the biggest),
otherwise the point with the most tags.

The dropped copy loses only that tag and its name tags; everything else (a building's
outline, other tags) stays.

Input:  --features  osmium export GeoJSON-seq of the tagged places (with @type/@id)
        --opl       the same places as OPL (osmium cat -f opl)
Output: --out       OPL change file for osmium apply-changes (changed objects, version + 1)
"""

import argparse
import json
import math
import re
import sys
from collections import defaultdict

from shapely.geometry import shape
from shapely.strtree import STRtree

SAME_TAG_KEYS = ("amenity", "shop", "aeroway")
SAME_NAME_KEYS = ("tourism", "historic", "leisure")
# Inner area counts as inside when this much of it lies in the outer one.
INSIDE_SHARE = 0.9
NAME_KEY = re.compile(r"^(name|int_name|official_name|alt_name|old_name|short_name|loc_name)(:.*)?$")
TYPE_LETTER = {"node": "n", "way": "w", "relation": "r"}
# Close places with the same tag: same name within NEAR_SAME_NAME_M; for the tags in
# NEAR_ANY_TAGS (fuel) any names within NEAR_ANY_M.
NEAR_SAME_NAME_M = 60.0
NEAR_ANY_M = 25.0
NEAR_ANY_TAGS = {("amenity", "fuel")}
METRES_PER_DEGREE = 111_320.0


def read_geojsonseq(path):
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip().lstrip("\x1e")
            if line:
                yield json.loads(line)


def norm(name):
    return re.sub(r"\s+", " ", (name or "").strip().casefold())


def find_duplicates(features):
    """features: iterable of GeoJSON features -> {("n"|"w"|"r", id): set(keys to drop)}."""
    groups = defaultdict(list)  # (key, value) -> [(ref, geom, area, name)]
    for f in features:
        props = f.get("properties") or {}
        name = props.get("name")
        letter = TYPE_LETTER.get(props.get("@type"))
        if not name or letter is None or props.get("@id") is None:
            continue
        try:
            geom = shape(f["geometry"])
            if not geom.is_valid:
                geom = geom.buffer(0)
        except Exception:
            continue
        if geom.is_empty:
            continue
        ref = (letter, int(props["@id"]))
        tag_count = sum(1 for k in props if not k.startswith("@"))
        for key in SAME_TAG_KEYS + SAME_NAME_KEYS:
            value = props.get(key)
            if value:
                groups[(key, value)].append((ref, geom, geom.area, norm(name), tag_count))

    drop = defaultdict(set)
    for (key, value), items in groups.items():
        if key in SAME_TAG_KEYS and len(items) >= 2:
            near_duplicates(key, (key, value) in NEAR_ANY_TAGS, items, drop)
        areas = [it for it in items if it[2] > 0]
        if not areas or len(items) < 2:
            continue
        tree = STRtree([it[1] for it in areas])
        need_same_name = key in SAME_NAME_KEYS
        for ref, geom, area, name, _ in items:
            if key in drop.get(ref, ()):
                continue
            for idx in tree.query(geom, predicate="intersects"):
                oref, ogeom, oarea, oname, _ = areas[int(idx)]
                if oref == ref or oarea <= area:
                    continue
                if need_same_name and oname != name:
                    continue
                try:
                    inside = (ogeom.covers(geom) if area == 0
                              else geom.intersection(ogeom).area >= INSIDE_SHARE * area)
                except Exception:
                    inside = False
                if inside:
                    drop[ref].add(key)
                    break
    return drop


def metres_between(a, b):
    """Short distances between two (lat, lon) points, in metres (equirectangular)."""
    x = math.radians(b[1] - a[1]) * math.cos(math.radians((a[0] + b[0]) / 2))
    y = math.radians(b[0] - a[0])
    return math.hypot(x, y) * 6_371_000.0


def near_duplicates(key, any_name, items, drop):
    """Same-tag places very close together: keep one (biggest area, else most tags)."""
    centres = []
    for it in items:
        c = it[1].centroid
        centres.append((c.y, c.x))
    # Grid of ~60 m cells: neighbours are in the same or the 8 cells around.
    cell = NEAR_SAME_NAME_M / METRES_PER_DEGREE
    grid = defaultdict(list)
    for i, (la, lo) in enumerate(centres):
        grid[(int(la // cell), int(lo // cell))].append(i)
    order = sorted(range(len(items)), key=lambda i: (-items[i][2], -items[i][4], items[i][0]))
    gone = set()
    for i in order:
        if i in gone:
            continue
        name = items[i][3]
        ci = (int(centres[i][0] // cell), int(centres[i][1] // cell))
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                for j in grid.get((ci[0] + dy, ci[1] + dx), ()):
                    if j == i or j in gone:
                        continue
                    metres = metres_between(centres[i], centres[j])
                    same_name = bool(name) and name == items[j][3]
                    if (any_name and metres <= NEAR_ANY_M) or (same_name and metres <= NEAR_SAME_NAME_M):
                        gone.add(j)
                        drop[items[j][0]].add(key)


ESCAPE = re.compile(r"%([0-9a-fA-F]+)%")


def unescape(s):
    return ESCAPE.sub(lambda m: chr(int(m.group(1), 16)), s)


def rewrite_opl_line(line, keys):
    """Drops the given keys and the name tags from one OPL object; version + 1."""
    fields = line.rstrip("\n").split(" ")
    out = [fields[0]]
    has_version = False
    for field in fields[1:]:
        if field.startswith("v") and field[1:].isdigit():
            field = f"v{int(field[1:]) + 1}"
            has_version = True
        elif field.startswith("T"):
            kept = []
            for pair in field[1:].split(",") if len(field) > 1 else []:
                k = unescape(pair.split("=", 1)[0])
                if k in keys or NAME_KEY.match(k):
                    continue
                kept.append(pair)
            field = "T" + ",".join(kept)
        out.append(field)
    if not has_version:
        out.insert(1, "v1")
    return " ".join(out) + "\n"


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--features", required=True)
    p.add_argument("--opl", required=True)
    p.add_argument("--out", required=True)
    args = p.parse_args()

    drop = find_duplicates(read_geojsonseq(args.features))
    by_kind = defaultdict(int)
    for keys in drop.values():
        for k in keys:
            by_kind[k] += 1
    print(f"{len(drop)} places mapped twice: " + ", ".join(f"{k} {n}" for k, n in sorted(by_kind.items())))

    written = 0
    with open(args.opl, encoding="utf-8") as src, open(args.out, "w", encoding="utf-8") as dst:
        for line in src:
            head = line.split(" ", 1)[0]
            if len(head) < 2 or head[0] not in "nwr":
                continue
            try:
                ref = (head[0], int(head[1:]))
            except ValueError:
                continue
            keys = drop.get(ref)
            if keys:
                dst.write(rewrite_opl_line(line, keys))
                written += 1
    print(f"{written} objects changed")
    if written != len(drop):
        print(f"warning: {len(drop) - written} places not found in the OPL file", file=sys.stderr)


if __name__ == "__main__":
    main()
