#!/usr/bin/env python3
"""Cuts a country's OpenStreetMap extract into download regions for the offline map.

Used by .github/workflows/maps.yml. For Iraq:
  kurdistan  Duhok, Erbil, Sulaymaniyah, Halabja and Kirkuk governorates, plus the districts
             in KURDISTAN_DISTRICTS (Sheikhan, Akre, Tel Kaif, Hamdaniya, Sinjar, Makhmur,
             Khanaqin, Tuz Khurmatu)
  iraq       the rest of Iraq (it keeps those districts too, so nobody loses them)
Each region is cut a little larger than its border (OVERLAP_DEG) so two downloaded
regions meet without a gap.

Steps (each a sub-command, so the workflow can run osmium/osmosis in between):
  cut    boundaries GeoJSON-seq + country .poly  -> <out>/<id>.geojson cut polygons,
                                                    <out>/regions.json (outlines, bboxes)
  index  regions.json + built .map files          -> maps.json (the list the app reads)
         (+ countries.json from index_country_maps.py: whole-country files of the map
         server, for countries without TerraSync regions; + test copies of a region)
"""

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import sys

from shapely.geometry import MultiPolygon, Point, Polygon, mapping, shape
from shapely.ops import unary_union

# About 2-3 km at Iraq's latitudes.
OVERLAP_DEG = 0.025
# Outline kept in maps.json to tell which region the map is showing (about 1 km detail).
OUTLINE_TOLERANCE_DEG = 0.01

# Governorates (OSM admin_level=4) that make the Kurdistan file; matched on any name tag.
KURDISTAN_GOVERNORATES = {
    "Duhok": r"duhok|dohuk|dahuk|dihok|دهوك|دهۆک",
    "Erbil": r"erbil|arbil|irbil|hewl[eê]r|أربيل|اربيل|هەولێر",
    "Sulaymaniyah": r"sula[iy]mani|slemani|silêmanî|السليمانية|سلێمانی",
    "Halabja": r"halabja|hełebce|helebce|حلبجة|هەڵەبجە",
    "Kirkuk": r"kirkuk|kerkuk|karkuk|كركوك|کەرکووک",
}
# Districts outside those governorates that also go into the Kurdistan file (the user's
# choice for the app). Each is found as the biggest administrative area (admin_level 5-7)
# that holds the town given here and has a matching name. One not found is left out with a
# warning (the maps are still made).
KURDISTAN_DISTRICTS = {
    "Sheikhan": ((36.698, 43.350), r"sh[ei]+kh?[aā]n|ş[eê]x[aā]n|shexan|الشيخان|شيخان|شێخان"),
    "Akre": ((36.741, 43.893), r"\ba[kq]r[eêa]h?\b|akr[eê]|عقرة|ئاکرێ|ئاكرێ|ئاکرە"),
    "Tel Kaif": ((36.492, 43.120), r"t[ae]l+[ -]?k[ae][iy]f|tilkaif|tel ?keppe|تلكيف|تل ?كيف|تلکێف"),
    "Hamdaniya": ((36.271, 43.378), r"hamdan[iy]|الحمدانية|حمدانية|حەمدانی"),
    "Sinjar": ((36.321, 41.875), r"sinjar|shingal|şengal|sindschar|سنجار|شنگال|شەنگال"),
    "Makhmur": ((35.776, 43.581), r"makhm[uo]+r|mexm[uû]r|مخمور|مەخموور|مەخمور"),
    "Khanaqin": ((34.345, 45.390), r"kh[aā]n[aā]q[iī]n|xaneq[iî]n|خانقين|خانەقین"),
    "Tuz Khurmatu": ((34.889, 44.633), r"t[uo]+z\b|tuz ?khurm|طوز|توز|خورماتو"),
}
# Must end up inside / outside the Kurdistan cut (city centres).
INSIDE = {"Duhok": (36.867, 42.990), "Erbil": (36.191, 44.009), "Sulaymaniyah": (35.561, 45.437),
          "Halabja": (35.178, 45.986), "Kirkuk": (35.468, 44.392), "Zakho": (37.144, 42.682)}
OUTSIDE = {"Mosul": (36.340, 43.130), "Baghdad": (33.315, 44.366), "Tikrit": (34.597, 43.677),
           "Basra": (30.508, 47.783)}

NAME_KEYS = ("name", "name:en", "name:ku", "name:ckb", "name:ar", "int_name", "official_name",
             "official_name:en", "alt_name", "old_name")


def read_geojsonseq(path):
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip().lstrip("\x1e")
            if line:
                yield json.loads(line)


def read_poly(path):
    """Osmosis .poly file -> shapely (Multi)Polygon."""
    rings, holes = [], []
    with open(path, encoding="utf-8") as f:
        lines = [l.strip() for l in f if l.strip()]
    i = 1  # first line is the file name
    while i < len(lines):
        if lines[i] == "END":
            break
        name = lines[i]
        i += 1
        pts = []
        while lines[i] != "END":
            x, y = lines[i].split()[:2]
            pts.append((float(x), float(y)))
            i += 1
        i += 1
        (holes if name.startswith("!") else rings).append(pts)
    poly = unary_union([Polygon(r) for r in rings])
    for h in holes:
        poly = poly.difference(Polygon(h))
    return poly


def names_of(props):
    return " | ".join(str(props[k]) for k in NAME_KEYS if props.get(k))


def rounded(geom, digits=4):
    def r(coords):
        return [[round(x, digits), round(y, digits)] for x, y in coords]
    if isinstance(geom, Polygon):
        geom = MultiPolygon([geom])
    polys = []
    for p in geom.geoms:
        polys.append([r(p.exterior.coords)] + [r(h.coords) for h in p.interiors])
    return {"type": "MultiPolygon", "coordinates": polys}


def write_cut(path, geom):
    with open(path, "w", encoding="utf-8") as f:
        json.dump({"type": "Feature", "properties": {}, "geometry": mapping(geom)}, f)


def cmd_cut(args):
    country = read_poly(args.poly)
    found = {}
    # District -> (area, names, level) of the biggest matching area holding its town.
    districts = {}
    print("Administrative areas (admin_level 3-4) in the extract:")
    for feat in read_geojsonseq(args.boundaries):
        props = feat.get("properties", {})
        level = str(props.get("admin_level", ""))
        names = names_of(props)
        if level in ("5", "6", "7"):
            geom = None
            for district, ((lat, lng), pattern) in KURDISTAN_DISTRICTS.items():
                if not re.search(pattern, names, re.IGNORECASE):
                    continue
                try:
                    if geom is None:
                        geom = shape(feat["geometry"]).buffer(0)
                except Exception:
                    break
                if not geom.contains(Point(lng, lat)):
                    continue
                print(f"  district {district}: level {level}: {names} ({geom.area:.4f} sq deg)")
                if district not in districts or geom.area > districts[district][0].area:
                    districts[district] = (geom, names, level)
            continue
        if level not in ("3", "4"):
            continue
        print(f"  level {level}: {names}")
        if level != "4":
            continue
        for gov, pattern in KURDISTAN_GOVERNORATES.items():
            if re.search(pattern, names, re.IGNORECASE):
                found.setdefault(gov, []).append(shape(feat["geometry"]))

    missing = [g for g in KURDISTAN_GOVERNORATES if g not in found and g != "Halabja"]
    if missing:
        sys.exit(f"Governorate boundary not found in the extract: {', '.join(missing)}")
    for gov, geoms in found.items():
        print(f"Using {gov}: {len(geoms)} area(s)")

    core = unary_union([g for geoms in found.values() for g in geoms]).buffer(0)
    for district in KURDISTAN_DISTRICTS:
        if district in districts:
            geom, names, level = districts[district]
            print(f"Adding district {district}: level {level}: {names}")
        else:
            print(f"::warning::District {district} not found in the boundaries; left out of Kurdistan")
    kurdistan = unary_union([core] + [d[0] for d in districts.values()]).buffer(0)
    inside = dict(INSIDE)
    inside.update({name: town for name, (town, _) in KURDISTAN_DISTRICTS.items() if name in districts})
    for city, (lat, lng) in inside.items():
        if not kurdistan.contains(Point(lng, lat)):
            sys.exit(f"Check failed: {city} is not inside the Kurdistan region")
    for city, (lat, lng) in OUTSIDE.items():
        if kurdistan.contains(Point(lng, lat)):
            sys.exit(f"Check failed: {city} is inside the Kurdistan region")

    # The Iraq file keeps the added districts (it leaves out only the five governorates).
    rest = country.difference(core).buffer(0)
    regions = [
        ("kurdistan", "Kurdistan", kurdistan),
        ("iraq", "Iraq", rest),
    ]
    os.makedirs(args.out, exist_ok=True)
    meta = []
    for rid, name, area in regions:
        cut = area.buffer(OVERLAP_DEG).intersection(country).buffer(0)
        write_cut(os.path.join(args.out, f"{rid}.geojson"), cut)
        min_lng, min_lat, max_lng, max_lat = cut.bounds
        meta.append({
            "id": rid,
            "name": name,
            "country": "Iraq",
            # writer bbox: minLat,minLon,maxLat,maxLon
            "writerBbox": f"{min_lat:.5f},{min_lng:.5f},{max_lat:.5f},{max_lng:.5f}",
            "bbox": [round(min_lng, 5), round(min_lat, 5), round(max_lng, 5), round(max_lat, 5)],
            "outline": rounded(area.simplify(OUTLINE_TOLERANCE_DEG, preserve_topology=True)),
        })
        print(f"{rid}: bbox {cut.bounds}")
    with open(os.path.join(args.out, "regions.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f)


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def checked_map(args, map_id):
    name = f"{map_id}-{args.date}.map"
    path = os.path.join(args.maps_dir, name)
    size = os.path.getsize(path)
    with open(path, "rb") as f:
        magic = f.read(20)
    if magic != b"mapsforge binary OSM" or size < 1_000_000:
        sys.exit(f"{name} is not a valid map file ({size} bytes)")
    print(f"{name}: {size / 1048576:.1f} MB")
    return name, path, size


def cmd_index(args):
    with open(args.regions, encoding="utf-8") as f:
        meta = json.load(f)
    out = []
    for m in meta:
        name, path, size = checked_map(args, m["id"])
        entry = {
            "id": m["id"],
            "name": m["name"],
            "country": m["country"],
            "date": args.date,
            "dataDate": args.data_date,
            "file": name,
            "url": f"{args.base_url}/{name}",
            "bytes": size,
            "sha256": sha256_of(path),
            "bbox": m["bbox"],
            "outline": m["outline"],
        }
        if args.version:
            entry["version"] = args.version
        # The region's road graph (offline routing), downloaded together with the map.
        roads = f"roads-{m['id']}-{args.date}.tsr"
        roads_path = os.path.join(args.maps_dir, roads)
        if os.path.exists(roads_path):
            with open(roads_path, "rb") as f:
                if f.read(2) != b"\x1f\x8b":
                    sys.exit(f"{roads} is not a road graph file")
            entry["roads"] = {
                "file": roads,
                "url": f"{args.base_url}/{roads}",
                "bytes": os.path.getsize(roads_path),
                "sha256": sha256_of(roads_path),
            }
            print(f"{roads}: {os.path.getsize(roads_path) / 1048576:.1f} MB")
        # The region's places (category search), downloaded together with the map.
        places = f"places-{m['id']}-{args.date}.tsv.gz"
        places_path = os.path.join(args.maps_dir, places)
        if os.path.exists(places_path):
            with open(places_path, "rb") as f:
                if f.read(2) != b"\x1f\x8b":
                    sys.exit(f"{places} is not a places file")
            entry["places"] = {
                "file": places,
                "url": f"{args.base_url}/{places}",
                "bytes": os.path.getsize(places_path),
                "sha256": sha256_of(places_path),
            }
            print(f"{places}: {os.path.getsize(places_path) / 1024:.0f} KB")
        out.append(entry)
    # Test copies of a region (same area, made differently), used by the app's test switch.
    tests = []
    for spec in args.test or []:
        test_id, replaces = spec.split("=", 1)
        name, path, size = checked_map(args, test_id)
        tests.append({
            "id": test_id,
            "replaces": replaces,
            "date": args.date,
            "dataDate": args.data_date,
            "file": name,
            "url": f"{args.base_url}/{name}",
            "bytes": size,
            "sha256": sha256_of(path),
        })
    countries = []
    if args.countries and os.path.exists(args.countries):
        with open(args.countries, encoding="utf-8") as f:
            countries = json.load(f)
    print(f"{len(countries)} whole-country maps listed")
    index = {
        "version": 1,
        "generated": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "attribution": "Map data © OpenStreetMap contributors (ODbL)",
        "regions": out,
        "tests": tests,
        "countries": countries,
    }
    with open(args.output, "w", encoding="utf-8") as f:
        json.dump(index, f, ensure_ascii=False, separators=(",", ":"))


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)
    c = sub.add_parser("cut")
    c.add_argument("--boundaries", required=True, help="osmium export GeoJSON-seq of boundary areas")
    c.add_argument("--poly", required=True, help="country .poly file (Geofabrik)")
    c.add_argument("--out", required=True)
    c.set_defaults(func=cmd_cut)
    i = sub.add_parser("index")
    i.add_argument("--regions", required=True)
    i.add_argument("--maps-dir", required=True)
    i.add_argument("--date", required=True)
    i.add_argument("--data-date", required=True)
    i.add_argument("--base-url", required=True)
    i.add_argument("--output", required=True)
    i.add_argument("--countries", help="countries.json from index_country_maps.py (optional)")
    i.add_argument("--version", help="build stamp; tells the app a file changed on the same date")
    i.add_argument("--test", action="append", metavar="TEST_ID=REGION_ID",
                   help="test copy of a region, e.g. kurdistan-prepared=kurdistan")
    i.set_defaults(func=cmd_index)
    args = p.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
