#!/usr/bin/env python3
"""Places file for the app's offline place search: the category chips (Restaurants, Fuel,
Mosques, Hospitals, Pharmacies) and search by name (every named place, villages and
neighbourhoods included).

Used by .github/workflows/maps.yml for each region, from the region's OpenStreetMap data
(after places mapped twice were cut to one). Published next to the region's map; the app
downloads it together with the map and the roads, and searches it offline.

Categories (OpenStreetMap tags):
  restaurant  amenity=restaurant, amenity=fast_food
  fuel        amenity=fuel
  mosque      amenity=place_of_worship + religion=muslim (or no religion and a mosque word
              in the name: mosque, masjid, jami, مزگەوت, مسجد, جامع)
  hospital    amenity=hospital or healthcare=hospital
  pharmacy    amenity=pharmacy or healthcare=pharmacy
  place       named city, town, village, hamlet, suburb, neighbourhood, quarter, locality
  other       any other named amenity, shop, tourism, leisure, office, craft, healthcare,
              historic or building (name search only)

Each line also has the place's type (cafe, supermarket, village, ...), shown under its name.

Areas get one position inside the area. The same place listed twice (point + area, or two
points) is listed once: same category and same name within 60 m (villages and neighbourhoods:
1.5 km), unnamed within 30 m, fuel stations within 25 m whatever the names. Unnamed places
are kept only in the five chip categories.

Input:  --features  osmium export GeoJSON-seq (points and areas, all tags); may be given
                    more than once (the chip categories and the named places come
                    from two exports; a place in both is listed once)
Output: --out       gzip TSV, one place per line:
                    category, lat, lng, name, name:en, Kurdish name, name:ar, type
                    (first line: "#terrasync-places<TAB>2", then a "#" column header line)
"""

import argparse
import gzip
import json
import math
import re
import sys
from collections import defaultdict

from shapely.geometry import shape

CATEGORIES = ("restaurant", "fuel", "mosque", "hospital", "pharmacy", "place", "other")
SETTLEMENTS = {"city", "town", "village", "hamlet", "suburb", "neighbourhood", "quarter", "locality",
               "isolated_dwelling", "borough"}
# Keys whose value says what a named place is, in order of preference.
TYPE_KEYS = ("amenity", "shop", "tourism", "leisure", "office", "craft", "healthcare", "historic", "building")
MOSQUE_WORDS = re.compile(r"mosque|masjid|jami|mizgeft|mizgewt|مزگەوت|مزگه‌وت|مزگەفت|مسجد|جامع", re.IGNORECASE)
NAME_KEYS = ("name", "name:en", "name:ckb", "name:ku", "name:kmr", "name:ar")
SAME_NAME_M = 60.0
SETTLEMENT_SAME_NAME_M = 1500.0
UNNAMED_M = 30.0
FUEL_ANY_M = 25.0
METRES_PER_DEGREE = 111_320.0


def read_geojsonseq(path):
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip().lstrip("\x1e")
            if line:
                yield json.loads(line)


def category(props):
    """(category, type) of a feature, or (None, None)."""
    cat = chip_category(props)
    kind = place_type(props)
    if cat:
        return cat, kind
    place = (props.get("place") or "").strip()
    if place in SETTLEMENTS and props.get("name"):
        return "place", place
    if props.get("name") and kind:
        return "other", kind
    return None, None


def place_type(props):
    for k in TYPE_KEYS:
        v = (props.get(k) or "").strip()
        if v and v not in ("yes", "no"):
            return v.split(";")[0].strip()
        if v == "yes" and k == "building":
            return "building"
    return ""


def chip_category(props):
    amenity = (props.get("amenity") or "").strip()
    health = (props.get("healthcare") or "").strip()
    if amenity in ("restaurant", "fast_food"):
        return "restaurant"
    if amenity == "fuel":
        return "fuel"
    if amenity == "place_of_worship":
        religion = (props.get("religion") or "").strip().lower()
        if religion in ("muslim", "moslem", "islam", "islamic"):
            return "mosque"
        if not religion and any(MOSQUE_WORDS.search(props.get(k) or "") for k in NAME_KEYS):
            return "mosque"
        return None
    if amenity == "hospital" or health == "hospital":
        return "hospital"
    if amenity == "pharmacy" or health == "pharmacy":
        return "pharmacy"
    return None


def clean(text):
    return re.sub(r"\s+", " ", (text or "").replace("\t", " ")).strip()


def norm(text):
    return clean(text).casefold()


def metres_between(a, b):
    x = math.radians(b[1] - a[1]) * math.cos(math.radians((a[0] + b[0]) / 2))
    y = math.radians(b[0] - a[0])
    return math.hypot(x, y) * 6_371_000.0


def collect(features):
    """-> list of dicts: cat, lat, lng, names, area, tags (more = better copy to keep)."""
    places = []
    for f in features:
        props = f.get("properties") or {}
        cat, kind = category(props)
        if cat is None:
            continue
        try:
            geom = shape(f["geometry"])
            if geom.is_empty:
                continue
            if geom.geom_type == "Point":
                pos = geom
                area = 0.0
            else:
                if not geom.is_valid:
                    geom = geom.buffer(0)
                pos = geom.representative_point()
                area = geom.area
        except Exception:
            continue
        lat, lng = pos.y, pos.x
        if not (-90 <= lat <= 90 and -180 <= lng <= 180):
            continue
        ku = props.get("name:ckb") or props.get("name:ku") or props.get("name:kmr")
        places.append({
            "cat": cat,
            "lat": lat,
            "lng": lng,
            "name": clean(props.get("name")),
            "en": clean(props.get("name:en")),
            "ku": clean(ku),
            "ar": clean(props.get("name:ar")),
            "type": clean(kind),
            "area": area,
            "tags": len(props),
        })
    return places


def drop_doubles(places):
    """One entry per real place (see the module notes)."""
    by_cat = defaultdict(list)
    for p in places:
        by_cat[p["cat"]].append(p)
    kept = []
    for cat, items in by_cat.items():
        same_name_m = SETTLEMENT_SAME_NAME_M if cat == "place" else SAME_NAME_M
        cell = same_name_m / METRES_PER_DEGREE
        grid = defaultdict(list)
        for i, p in enumerate(items):
            grid[(int(p["lat"] // cell), int(p["lng"] // cell))].append(i)
        # Named first, then areas (biggest), then the copy with the most tags.
        order = sorted(range(len(items)), key=lambda i: (not items[i]["name"], -items[i]["area"], -items[i]["tags"]))
        gone = set()
        for i in order:
            if i in gone:
                continue
            a = items[i]
            kept.append(a)
            ca = (int(a["lat"] // cell), int(a["lng"] // cell))
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    for j in grid.get((ca[0] + dy, ca[1] + dx), ()):
                        if j == i or j in gone:
                            continue
                        b = items[j]
                        m = metres_between((a["lat"], a["lng"]), (b["lat"], b["lng"]))
                        same = bool(a["name"]) and norm(a["name"]) == norm(b["name"])
                        if (same and m <= same_name_m) or (not b["name"] and m <= UNNAMED_M) \
                                or (cat == "fuel" and m <= FUEL_ANY_M):
                            gone.add(j)
    return kept


def write(places, out):
    places = sorted(places, key=lambda p: (CATEGORIES.index(p["cat"]), round(p["lat"], 3), p["lng"]))
    with open(out, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", mtime=0) as gz:
        gz.write("#terrasync-places\t2\n".encode())
        gz.write("#category\tlat\tlng\tname\tname:en\tname:ku\tname:ar\ttype\n".encode())
        for p in places:
            row = [p["cat"], f"{p['lat']:.6f}", f"{p['lng']:.6f}", p["name"], p["en"], p["ku"], p["ar"], p["type"]]
            gz.write(("\t".join(row) + "\n").encode("utf-8"))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--features", required=True, action="append")
    ap.add_argument("--out", required=True)
    args = ap.parse_args()
    places = []
    for path in args.features:
        places += collect(read_geojsonseq(path))
    found = len(places)
    places = drop_doubles(places)
    counts = defaultdict(int)
    for p in places:
        counts[p["cat"]] += 1
    print(f"{len(places)} places ({found - len(places)} listed twice dropped): "
          + ", ".join(f"{c} {counts[c]}" for c in CATEGORIES))
    if not places:
        sys.exit("no places found")
    write(places, args.out)


if __name__ == "__main__":
    main()
