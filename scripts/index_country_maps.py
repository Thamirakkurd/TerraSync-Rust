#!/usr/bin/env python3
"""Lists the whole-country offline map files of the Mapsforge map server.

Used by .github/workflows/maps.yml for countries TerraSync has not cut into its own regions.
Walks the server's folders, and for every .map file reads the first 64 bytes of its header
(one small range request) for its size, date and bounding box. Writes a JSON list:
  [{"id", "name", "url", "bytes", "date", "bbox": [minLng, minLat, maxLng, maxLat]}]
Standard library only.
"""

import argparse
import datetime as dt
import html.parser
import json
import struct
import sys
import time
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

USER_AGENT = "TerraSync-MapBuilder/1.0 (https://github.com/Thamirakkurd/TerraSync-Rust)"
# Parts of names written in capitals.
UPPER = {"us", "usa", "uk", "uae", "drc"}


class Links(html.parser.HTMLParser):
    def __init__(self):
        super().__init__()
        self.hrefs = []

    def handle_starttag(self, tag, attrs):
        if tag == "a":
            for k, v in attrs:
                if k == "href" and v:
                    self.hrefs.append(v)


def get(url, headers=None, tries=3):
    last = None
    for attempt in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, **(headers or {})})
            with urllib.request.urlopen(req, timeout=40) as r:
                return r.read()
        except Exception as e:  # noqa: BLE001 - retried, then reported
            last = e
            time.sleep(2 + attempt * 3)
    raise RuntimeError(f"{url}: {last}")


def walk(base):
    """All .map file paths under base (relative to base)."""
    found, folders = [], [""]
    while folders:
        folder = folders.pop()
        page = get(base + folder).decode("utf-8", "replace")
        parser = Links()
        parser.feed(page)
        for href in parser.hrefs:
            if href.startswith(("?", "/", "..", "http:", "https:", "#")):
                continue
            path = folder + urllib.parse.unquote(href)
            if href.endswith("/"):
                folders.append(path)
            elif href.endswith(".map"):
                found.append(path)
    return sorted(found)


def display_name(path):
    parts = path[:-4].split("/")
    words = lambda s: " ".join(w.upper() if w in UPPER else w.capitalize() for w in s.split("-"))
    name = words(parts[-1])
    # europe/germany/bayern -> "Bayern (Germany)"; asia/turkey -> "Turkey"
    if len(parts) >= 3:
        name = f"{name} ({words(parts[-2])})"
    return name


def header(base, path):
    b = get(base + urllib.parse.quote(path), {"Range": "bytes=0-63"})
    if len(b) < 60 or b[:20] != b"mapsforge binary OSM":
        raise RuntimeError(f"{path}: not a map file header")
    size, date_ms = struct.unpack(">qq", b[28:44])
    min_lat, min_lng, max_lat, max_lng = (v / 1e6 for v in struct.unpack(">iiii", b[44:60]))
    return {
        "id": path[:-4],
        "name": display_name(path),
        "url": base + urllib.parse.quote(path),
        "bytes": size,
        "date": dt.datetime.fromtimestamp(date_ms / 1000, dt.timezone.utc).strftime("%Y-%m-%d"),
        "bbox": [round(min_lng, 5), round(min_lat, 5), round(max_lng, 5), round(max_lat, 5)],
    }


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--base", default="https://download.mapsforge.org/maps/v5/")
    p.add_argument("--skip", action="append", default=[], help="file path to leave out (e.g. asia/iraq.map)")
    p.add_argument("--output", required=True)
    args = p.parse_args()

    paths = [x for x in walk(args.base) if x not in set(args.skip)]
    print(f"{len(paths)} map files on {args.base}")
    out, failed = [], []
    with ThreadPoolExecutor(max_workers=4) as pool:
        for path, result in zip(paths, pool.map(lambda x: _safe(args.base, x), paths)):
            (failed if isinstance(result, str) else out).append(result)
    for f in failed:
        print("  skipped:", f)
    if not out or len(failed) > len(paths) // 10:
        sys.exit(f"Too many files could not be read ({len(failed)} of {len(paths)})")
    with open(args.output, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
    print(f"Listed {len(out)} country maps")


def _safe(base, path):
    try:
        return header(base, path)
    except Exception as e:  # noqa: BLE001
        return f"{path}: {e}"


if __name__ == "__main__":
    main()
